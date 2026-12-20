package com.linuxiso.service.impl;

import com.linuxiso.model.Distro;
import com.linuxiso.model.Checksum;
import com.linuxiso.model.IsoFile;
import com.linuxiso.service.DistroService;
import org.jsoup.HttpStatusException;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Fetches Fedora ISOs via the official redirector (download.fedoraproject.org), which
 * redirects to a nearby mirror. Layout: {@code releases/<ver>/<Edition>/x86_64/iso/*.iso}.
 * Lists the Workstation (GNOME) and KDE editions of the newest release that already contains ISOs.
 *
 * <p>The master dl.fedoraproject.org is behind an Anubis bot challenge for browser-like
 * User-Agents (Jsoup's default), so we use the redirector and an explicit, honest UA.
 * Links are resolved with {@code absUrl()} against the final (post-redirect) mirror URL.
 */
public class FedoraService implements DistroService {

    private static final String BASE_URL = Distro.FEDORA.getBaseUrl();
    private static final String MIRROR_LIST_URL = "https://mirrors.fedoraproject.org/mirrorlist?path=";
    private static final int TIMEOUT_MS = 10_000;
    static final String USER_AGENT = "linux-iso-downloader (+https://github.com/savbran/linux-iso-downloader)";

    /** Edition directories to list, in display order. */
    static final List<String> EDITIONS = List.of("Workstation", "KDE");

    /**
     * Finds HTTPS mirrors for this specific ISO without adding requests to ISO listing.
     */
    public List<String> fetchMirrors(IsoFile iso) throws IOException {
        String body = Jsoup.connect(mirrorListUrl(iso.getUrl()))
                .userAgent(USER_AGENT).timeout(TIMEOUT_MS).execute().body();
        return parseMirrorList(body, iso.getUrl());
    }

    static String mirrorListUrl(String isoUrl) throws IOException {
        String path = releasePath(isoUrl)
                .orElseThrow(() -> new IOException("Invalid Fedora ISO URL: " + isoUrl));
        String query = URLEncoder.encode("pub/fedora/linux" + path, StandardCharsets.UTF_8)
                .replace("%2F", "/");
        return MIRROR_LIST_URL + query;
    }

    static List<String> parseMirrorList(String body, String originalUrl) {
        Set<String> mirrors = new LinkedHashSet<>();
        mirrors.add(originalUrl);
        for (String line : body.split("\\R")) {
            String candidate = line.trim();
            try {
                URI uri = URI.create(candidate);
                if ("https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null
                        && uri.getUserInfo() == null && uri.getRawQuery() == null
                        && uri.getRawFragment() == null && sameReleaseIso(originalUrl, candidate)) {
                    mirrors.add(candidate);
                }
            } catch (IllegalArgumentException _) {
                // MirrorManager includes comments and may return malformed entries.
            }
        }
        return List.copyOf(mirrors);
    }

    public static boolean sameReleaseIso(String first, String second) {
        if (first.equals(second)) return true;
        Optional<String> firstPath = releasePath(first);
        return firstPath.isPresent() && firstPath.equals(releasePath(second));
    }

    private static Optional<String> releasePath(String url) {
        try {
            URI uri = URI.create(url);
            String path = uri.getPath();
            if (uri.getHost() == null || path == null) return Optional.empty();
            int start = path.indexOf("/releases/");
            if (start < 0) return Optional.empty();
            String relative = path.substring(start);
            return relative.matches("/releases/\\d+/(?:Workstation|KDE)/x86_64/iso/[^/]+\\.iso")
                    ? Optional.of(relative) : Optional.empty();
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    @Override
    public Optional<Checksum> fetchChecksum(IsoFile iso) throws IOException {
        String isoName = URI.create(iso.getUrl()).getPath();
        isoName = isoName.substring(isoName.lastIndexOf('/') + 1);
        if (!isoName.endsWith(".iso")) return Optional.empty();
        String checksumFile = isoName.substring(0, isoName.length() - ".iso".length()) + "-CHECKSUM";
        return ChecksumLookup.fetch(iso.getUrl(), checksumFile, isoName);
    }

    @Override
    public List<IsoFile> fetchAvailableIsos() throws IOException {
        Document root = get(BASE_URL);
        String base = root.location().endsWith("/") ? root.location() : root.location() + "/";
        for (String version : latestFirst(root.select("a[href~=^[0-9]+/$]").eachAttr("href"))) {
            List<IsoFile> isos = new ArrayList<>();
            for (String edition : EDITIONS) {
                isos.addAll(listIsos(base + version + edition + "/x86_64/iso/"));
            }
            if (!isos.isEmpty()) return isos;
        }
        return List.of();
    }

    private static List<IsoFile> listIsos(String dirUrl) throws IOException {
        Document page;
        try {
            page = get(dirUrl);
        } catch (HttpStatusException e) {
            if (e.getStatusCode() == 404) return List.of(); // edition missing in this release
            throw e;
        }
        List<IsoFile> isos = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (Element link : page.select("a[href$=.iso]")) {
            String href = link.attr("href");
            if (!seen.add(href)) continue;
            String name = href.substring(href.lastIndexOf('/') + 1);
            if (name.isBlank()) continue;
            String url = link.absUrl("href");
            isos.add(new IsoFile(name, url, ApacheDirParser.sizeFromRow(link), null, null));
        }
        return isos;
    }

    private static Document get(String url) throws IOException {
        return Jsoup.connect(url).userAgent(USER_AGENT).timeout(TIMEOUT_MS).get();
    }

    /** Distinct release dirs ("45/") sorted newest first (listing order is lexical: "7/" after "45/"). */
    static List<String> latestFirst(List<String> releaseDirs) {
        List<String> sorted = new ArrayList<>(new LinkedHashSet<>(releaseDirs));
        sorted.sort(Comparator.comparingInt((String d) -> Integer.parseInt(d.replace("/", ""))).reversed());
        return sorted;
    }
}
