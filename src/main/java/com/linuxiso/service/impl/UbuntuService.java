package com.linuxiso.service.impl;

import com.linuxiso.model.Checksum;
import com.linuxiso.model.Distro;
import com.linuxiso.model.IsoFile;
import com.linuxiso.service.DistroService;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

import java.io.IOException;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches Ubuntu Desktop LTS ISO (amd64) from https://releases.ubuntu.com/.
 *
 * Strategy:
 *  1. Scan the base page for versioned subdir links in the form "YY.04/" (no point-release
 *     suffix) where year YY is even and >= 24 → selects 24.04/, 26.04/, 28.04/, …
 *     Point-release dirs (24.04.1/, 24.04.4/) are intentionally skipped to avoid duplicates.
 *  2. Enter each version subdir and collect only desktop-amd64 .iso files.
 *  3. Deduplication via LinkedHashSet on href (Apache listing has icon + text link).
 *  4. File size read via ApacheDirParser.sizeFromRow().
 */
public class UbuntuService implements DistroService {

    private static final String BASE_URL = Distro.UBUNTU.getBaseUrl();

    // Matches canonical LTS dirs: "24.04/", "26.04/" — no point-release suffix
    private static final Pattern LTS_DIR_RE =
            Pattern.compile("^(\\d{2})\\.04/$");

    // Minimum LTS year to include (2024 → 24)
    private static final int MIN_YEAR = 24;

    @Override
    public Optional<Checksum> fetchChecksum(IsoFile iso) throws IOException {
        return ChecksumLookup.fetch(iso.getUrl(), "SHA256SUMS", iso.getName());
    }

    @Override
    public List<IsoFile> fetchAvailableIsos() throws IOException {
        Document index = Jsoup.connect(BASE_URL).timeout(10_000).get();
        List<IsoFile> isos = new ArrayList<>();
        for (String ltsDir : ltsDirectories(index)) {
            isos.addAll(fetchDirectoryIsos(ltsDir));
        }
        return isos;
    }

    private static List<String> ltsDirectories(Document index) {
        List<String> ltsDirs = new ArrayList<>();
        for (Element link : index.select("a[href$=/]")) {
            String href = link.attr("href");
            if (isSupportedLtsDirectory(href)) ltsDirs.add(href);
        }
        return ltsDirs;
    }

    private static boolean isSupportedLtsDirectory(String href) {
        Matcher matcher = LTS_DIR_RE.matcher(href);
        if (!matcher.matches()) return false;
        int year = Integer.parseInt(matcher.group(1));
        return year >= MIN_YEAR && year % 2 == 0;
    }

    private static List<IsoFile> fetchDirectoryIsos(String ltsDir) {
        String dirUrl = BASE_URL + ltsDir;
        try {
            Document directory = Jsoup.connect(dirUrl).timeout(10_000).get();
            return parseIsos(directory, dirUrl);
        } catch (IOException _) {
            // Skip unreachable subdirs
            return List.of();
        }
    }

    private static List<IsoFile> parseIsos(Document directory, String dirUrl) {
        List<IsoFile> isos = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (Element link : directory.select("tr a[href*=desktop-amd64][href$=.iso]")) {
            String href = link.attr("href");
            if (seen.add(href)) {
                String name = href.contains("/")
                        ? href.substring(href.lastIndexOf('/') + 1)
                        : href;
                if (!name.isBlank()) {
                    String url = href.startsWith("http") ? href : dirUrl + href;
                    long size = ApacheDirParser.sizeFromRow(link);
                    isos.add(new IsoFile(name, url, size, null, null));
                }
            }
        }
        return isos;
    }
}

