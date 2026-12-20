package com.linuxiso.service.impl;

import com.linuxiso.model.Distro;
import com.linuxiso.model.Checksum;
import com.linuxiso.model.IsoFile;
import com.linuxiso.service.DistroService;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Fetches Linux Mint ISOs from the official mirror (pub.linuxmint.io), falling back
 * to other official mirrors (see linuxmint.com/mirrors.php) if it is unreachable.
 * The listing has version sub-directories ("22.3/", "27/"); the newest version
 * that actually contains ISOs is listed (freshly created dirs may still be empty).
 */
public class LinuxMintService implements DistroService {

    static final List<String> MIRRORS = List.of(
            Distro.LINUX_MINT.getBaseUrl(),                  // official: https://pub.linuxmint.io/stable/
            "https://mirror.dogado.de/linuxmint-cd/stable/", // exact byte sizes in listing
            "https://mirrors.kernel.org/linuxmint/stable/");

    private static final int TIMEOUT_MS = 10_000;
    private static final String RELEASES_URL = "https://linuxmint.com/download_all.php";
    private static final String DOWNLOAD_URL = "https://linuxmint.com/download.php";

    /** Finds the official download links for the exact ISO, without slowing ISO listing. */
    public List<String> fetchMirrors(IsoFile iso) throws IOException {
        String path = releasePath(iso.getUrl())
                .orElseThrow(() -> new IOException("Invalid Linux Mint ISO URL: " + iso.getUrl()));
        String version = path.split("/")[2];
        Document releases = Jsoup.connect(RELEASES_URL).timeout(TIMEOUT_MS).get();
        List<String> pages = new ArrayList<>(editionPages(releases, version));
        if (iso.getName().contains("-edge-") || pages.isEmpty()) {
            Document download = Jsoup.connect(DOWNLOAD_URL).timeout(TIMEOUT_MS).get();
            for (Element link : download.select("a[href^=edition.php?id=]")) {
                String url = link.absUrl("href");
                if (!pages.contains(url)) pages.add(url);
            }
        }
        IOException last = null;
        for (String page : pages) {
            try {
                Document edition = Jsoup.connect(page).timeout(TIMEOUT_MS).get();
                List<String> mirrors = parseMirrors(edition, iso.getUrl());
                if (!mirrors.isEmpty()) {
                    Set<String> result = new LinkedHashSet<>();
                    result.add(iso.getUrl());
                    result.addAll(mirrors);
                    return List.copyOf(result);
                }
            } catch (IOException e) {
                last = e;
            }
        }
        throw new IOException("No official mirror list found for " + iso.getName(), last);
    }

    static List<String> editionPages(Document releases, String version) {
        Set<String> pages = new LinkedHashSet<>();
        String currentVersion = "";
        for (Element row : releases.select("table tr")) {
            Element first = row.selectFirst("td[rowspan]");
            if (first != null && first.text().matches("\\d+(?:\\.\\d+)*")) {
                currentVersion = first.text();
            }
            if (!version.equals(currentVersion)) continue;
            for (Element link : row.select("a[href^=edition.php?id=]")) {
                pages.add(link.absUrl("href"));
            }
        }
        return List.copyOf(pages);
    }

    static List<String> parseMirrors(Document page, String originalUrl) {
        Set<String> mirrors = new LinkedHashSet<>();
        for (Element link : page.select("a[href]")) {
            try {
                URI uri = URI.create(page.baseUri()).resolve(link.attr("href"));
                String url = uri.toString();
                if ("https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null
                        && uri.getUserInfo() == null && uri.getRawQuery() == null
                        && uri.getRawFragment() == null && sameReleaseIso(originalUrl, url)) {
                    mirrors.add(url);
                }
            } catch (IllegalArgumentException _) {
                // Ignore malformed links in the edition page.
            }
        }
        return List.copyOf(mirrors);
    }

    public static boolean sameReleaseIso(String first, String second) {
        if (first.equals(second)) return true;
        Optional<String> path = releasePath(first);
        return path.isPresent() && path.equals(releasePath(second));
    }

    private static Optional<String> releasePath(String url) {
        try {
            URI uri = URI.create(url);
            String path = uri.getRawPath();
            if (uri.getHost() == null || path == null) return Optional.empty();
            int start = path.indexOf("/stable/");
            if (start < 0) return Optional.empty();
            String relative = path.substring(start);
            return relative.matches("/stable/\\d+(?:\\.\\d+)*/linuxmint-[a-zA-Z0-9._-]+\\.iso")
                    ? Optional.of(relative) : Optional.empty();
        } catch (IllegalArgumentException _) {
            return Optional.empty();
        }
    }

    @Override
    public Optional<Checksum> fetchChecksum(IsoFile iso) throws IOException {
        return ChecksumLookup.fetch(iso.getUrl(), "sha256sum.txt", iso.getName());
    }

    /** Compares "22.3/" style version dirs numerically: 22 < 22.1 < 22.3 < 27. */
    static final Comparator<String> VERSION_ORDER = (a, b) -> {
        String[] x = a.replace("/", "").split("\\.");
        String[] y = b.replace("/", "").split("\\.");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int c = Integer.compare(i < x.length ? Integer.parseInt(x[i]) : 0,
                                    i < y.length ? Integer.parseInt(y[i]) : 0);
            if (c != 0) return c;
        }
        return 0;
    };

    @Override
    public List<IsoFile> fetchAvailableIsos() throws IOException {
        IOException last = null;
        for (String mirror : MIRRORS) {
            try {
                List<IsoFile> isos = fetchFrom(mirror);
                if (!isos.isEmpty()) return isos;
            } catch (IOException e) {
                last = e;
            }
        }
        if (last != null) throw last;
        return List.of();
    }

    private List<IsoFile> fetchFrom(String baseUrl) throws IOException {
        Document root = Jsoup.connect(baseUrl).timeout(TIMEOUT_MS).get();
        List<String> versions = latestFirst(root.select("a[href~=^[0-9]+(\\.[0-9]+)*/$]")
                .eachAttr("href"));

        for (String version : versions) {
            String versionUrl = baseUrl + version;
            Document page = Jsoup.connect(versionUrl).timeout(TIMEOUT_MS).get();
            List<IsoFile> isos = new ArrayList<>();
            Set<String> seen = new LinkedHashSet<>();
            for (Element link : page.select("a[href$=.iso]")) {
                String href = link.attr("href");
                if (!seen.add(href)) continue;
                String name = href.substring(href.lastIndexOf('/') + 1);
                if (name.isBlank()) continue;
                String url = href.startsWith("http") ? href : versionUrl + href;
                isos.add(new IsoFile(name, url, ApacheDirParser.sizeFromRow(link), null, null));
            }
            if (!isos.isEmpty()) return isos;
        }
        return List.of();
    }

    /** Distinct version dirs sorted newest first. */
    static List<String> latestFirst(List<String> versionDirs) {
        List<String> sorted = new ArrayList<>(new LinkedHashSet<>(versionDirs));
        sorted.sort(VERSION_ORDER.reversed());
        return sorted;
    }
}
