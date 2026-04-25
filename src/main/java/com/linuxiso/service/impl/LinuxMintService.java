package com.linuxiso.service.impl;

import com.linuxiso.model.IsoFile;
import com.linuxiso.model.Distro;
import com.linuxiso.service.DistroService;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Fetches Linux Mint ISOs from the kernel.org mirror.
 * The listing has version sub-directories; this implementation
 * picks the latest version folder and lists ISOs within it.
 */
public class LinuxMintService implements DistroService {

    private static final String BASE_URL = Distro.LINUX_MINT.getBaseUrl();

    @Override
    public List<IsoFile> fetchAvailableIsos() throws IOException {
        // Step 1: find the latest version directory
        Document root = Jsoup.connect(BASE_URL).timeout(10_000).get();
        Elements versionLinks = root.select("a[href~=^[0-9]+]");
        if (versionLinks.isEmpty()) return List.of();

        String latestVersion = versionLinks.last().attr("href");
        String versionUrl = BASE_URL + latestVersion;

        // Step 2: list ISOs inside the version directory
        Document versionPage = Jsoup.connect(versionUrl).timeout(10_000).get();
        List<IsoFile> isos = new ArrayList<>();

        for (Element link : versionPage.select("a[href$=.iso]")) {
            String href = link.attr("href");
            String name = link.text();
            String url  = href.startsWith("http") ? href : versionUrl + href;
            isos.add(new IsoFile(name, url, -1, null, null));
        }
        return isos;
    }
}
