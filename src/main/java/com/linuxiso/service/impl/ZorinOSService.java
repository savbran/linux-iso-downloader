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
 * Fetches ZorinOS Core ISOs.
 * TODO: ZorinOS does not expose a standard directory listing;
 *       implement scraping of https://zorinos.com/download/ or
 *       replace with a hardcoded release manifest if the site structure changes.
 */
public class ZorinOSService implements DistroService {

    private static final String BASE_URL = Distro.ZORIN_OS.getBaseUrl();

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
