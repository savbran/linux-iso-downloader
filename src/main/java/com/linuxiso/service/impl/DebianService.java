package com.linuxiso.service.impl;

import com.linuxiso.model.IsoFile;
import com.linuxiso.model.Distro;
import com.linuxiso.model.Checksum;
import com.linuxiso.service.DistroService;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * Fetches ISO listings from the official Debian CD image server.
 * Sizes are first attempted via ApacheDirParser (HTML); if unavailable,
 * parallel HEAD requests (one virtual thread per ISO) read Content-Length.
 * Each HEAD has a hard 10 s timeout so a slow/hanging server never blocks the UI.
 */
public class DebianService implements DistroService {

    private static final String BASE_URL    = Distro.DEBIAN.getBaseUrl();
    private static final int    HEAD_TIMEOUT_SEC = 10;

    @Override
    public Optional<Checksum> fetchChecksum(IsoFile iso) throws IOException {
        return ChecksumLookup.fetch(iso.getUrl(), "SHA256SUMS", iso.getName());
    }

    @Override
    public List<IsoFile> fetchAvailableIsos() throws IOException {
        Document doc = Jsoup.connect(BASE_URL).timeout(10_000).get();

        // 1. Collect unique ISO entries; try to read size from HTML first
        record Entry(String name, String url, long htmlSize) {}
        List<Entry> entries = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();

        for (Element link : doc.select("a[href$=.iso]")) {
            String href = link.attr("href");
            if (!seen.add(href)) continue;
            String name = href.contains("/")
                    ? href.substring(href.lastIndexOf('/') + 1)
                    : href;
            if (name.isBlank()) continue;
            String url      = href.startsWith("http") ? href : BASE_URL + href;
            long   htmlSize = ApacheDirParser.sizeFromRow(link);   // -1 if not in HTML
            entries.add(new Entry(name, url, htmlSize));
        }

        // 2. For entries whose size is missing from HTML, fire parallel HEAD requests
        List<IsoFile> isos = new ArrayList<>(entries.size());
        List<Entry>   needHead = entries.stream().filter(e -> e.htmlSize() < 0).toList();

        if (needHead.isEmpty()) {
            // All sizes resolved from HTML — no network calls needed
            entries.forEach(e -> isos.add(new IsoFile(e.name(), e.url(), e.htmlSize(), null, null)));
        } else {
            try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
                // Submit HEAD tasks only for entries that need it
                var headFutures = needHead.stream()
                        .collect(java.util.stream.Collectors.toMap(
                                Entry::url,
                                e -> pool.submit(() -> headContentLength(e.url()))));

                pool.shutdown();   // no more tasks; existing ones run to completion

                for (Entry e : entries) {
                    long size = e.htmlSize();
                    if (size < 0) {
                        Future<Long> f = headFutures.get(e.url());
                        try {
                            size = f.get(HEAD_TIMEOUT_SEC, TimeUnit.SECONDS);
                        } catch (Exception ex) {
                            f.cancel(true);   // abort if timed out or failed
                        }
                    }
                    isos.add(new IsoFile(e.name(), e.url(), size, null, null));
                }
            }
        }
        return isos;
    }

    /** Issues a HEAD request and returns the Content-Length, or -1 if unavailable. */
    private static long headContentLength(String url) {
        try {
            HttpURLConnection conn = (HttpURLConnection) URI.create(url).toURL().openConnection();
            conn.setRequestMethod("HEAD");
            conn.setConnectTimeout(8_000);
            conn.setReadTimeout(8_000);
            conn.connect();
            long len = conn.getContentLengthLong();
            conn.disconnect();
            return len;
        } catch (Exception e) {
            return -1;
        }
    }
}
