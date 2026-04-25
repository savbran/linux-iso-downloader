package com.linuxiso.service.impl;

import com.linuxiso.model.IsoFile;
import com.linuxiso.model.Distro;
import com.linuxiso.service.DistroService;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Fetches ISO listings from the official Debian CD image server.
 * Parses the Apache directory listing at {@link Distro#DEBIAN#getBaseUrl()}.
 */
public class DebianService implements DistroService {

    private static final String BASE_URL = Distro.DEBIAN.getBaseUrl();

    @Override
    public List<IsoFile> fetchAvailableIsos() throws IOException {
        Document doc = Jsoup.connect(BASE_URL).timeout(10_000).get();
        List<IsoFile> isos = new ArrayList<>();

        for (Element link : doc.select("a[href$=.iso]")) {
            String href = link.attr("href");
            String name = link.text();
            String url  = href.startsWith("http") ? href : BASE_URL + href;
            isos.add(new IsoFile(name, url, -1, null, null));
        }
        return isos;
    }
}
