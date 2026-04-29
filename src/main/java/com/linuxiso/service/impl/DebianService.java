package com.linuxiso.service.impl;

import com.linuxiso.model.IsoFile;
import com.linuxiso.model.Distro;
import com.linuxiso.service.DistroService;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Fetches ISO listings from the official Debian CD image server.
 * The page is a custom HTML (not Apache auto-index), so file sizes are
 * retrieved via individual HEAD requests on each ISO URL.
 */
public class DebianService implements DistroService {

    private static final String BASE_URL = Distro.DEBIAN.getBaseUrl();

    @Override
    public List<IsoFile> fetchAvailableIsos() throws IOException {
        Document doc = Jsoup.connect(BASE_URL).timeout(10_000).get();
        List<IsoFile> isos = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();

        for (Element link : doc.select("a[href$=.iso]")) {
            String href = link.attr("href");
            if (!seen.add(href)) continue;
            String name = href.contains("/")
                    ? href.substring(href.lastIndexOf('/') + 1)
                    : href;
            if (name.isBlank()) continue;
            String url  = href.startsWith("http") ? href : BASE_URL + href;
            long size   = headContentLength(url);
            isos.add(new IsoFile(name, url, size, null, null));
        }
        return isos;
    }

    /** Issues a HEAD request and returns the Content-Length, or -1 if unavailable. */
    private static long headContentLength(String url) {
        try {
            HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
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
