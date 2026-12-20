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
    private static final int TIMEOUT_MS = 10_000;
    static final String USER_AGENT = "linux-iso-downloader (+https://github.com/savbran/linux-iso-downloader)";

    /** Edition directories to list, in display order. */
    static final List<String> EDITIONS = List.of("Workstation", "KDE");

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
