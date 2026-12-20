package com.linuxiso.service.impl;

import com.linuxiso.model.IsoFile;
import com.linuxiso.model.Distro;
import com.linuxiso.model.Checksum;
import com.linuxiso.service.DistroService;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Fetches ZorinOS ISOs from the Apache directory listing at mirror.23m.com.
 * The base URL contains version sub-directories (e.g. 15/, 16/);
 * this implementation scans all of them for .iso files.
 */
public class ZorinOSService implements DistroService {

    private static final String BASE_URL = Distro.ZORIN_OS.getBaseUrl();

    @Override
    public Optional<Checksum> fetchChecksum(IsoFile iso) throws IOException {
        return ChecksumLookup.fetch(iso.getUrl(), "SHA256SUMS.txt", iso.getName());
    }

    @Override
    public List<IsoFile> fetchAvailableIsos() throws IOException {
        Document root = Jsoup.connect(BASE_URL).timeout(10_000).get();
        List<IsoFile> isos = new ArrayList<>();

        for (Element versionLink : root.select("a[href~=^[0-9]]")) {
            String versionHref = versionLink.attr("href");
            String versionUrl = versionHref.startsWith("http") ? versionHref : BASE_URL + versionHref;

            Document versionPage = Jsoup.connect(versionUrl).timeout(10_000).get();
            for (Element link : versionPage.select("a[href$=.iso]")) {
                String href = link.attr("href");
                String name = href.contains("/") ? href.substring(href.lastIndexOf('/') + 1) : href;
                if (name.isBlank()) continue;
                String url  = href.startsWith("http") ? href : versionUrl + href;
                long size   = ApacheDirParser.sizeFromRow(link);
                isos.add(new IsoFile(name, url, size, null, null));
            }
        }
        return isos;
    }
}
