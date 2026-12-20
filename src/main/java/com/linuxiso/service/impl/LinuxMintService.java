package com.linuxiso.service.impl;

import com.linuxiso.model.Distro;
import com.linuxiso.model.Checksum;
import com.linuxiso.model.IsoFile;
import com.linuxiso.service.DistroService;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

import java.io.IOException;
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
