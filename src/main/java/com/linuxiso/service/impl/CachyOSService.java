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
 * Fetches ISO listings from the CachyOS mirror.
 * Navigates all subdirectories under the base URL to find every available ISO.
 */
public class CachyOSService implements DistroService {

    private static final String BASE_URL = Distro.CACHYOS.getBaseUrl();

    @Override
    public List<IsoFile> fetchAvailableIsos() throws IOException {
        List<IsoFile> isos = new ArrayList<>();
        collectIsos(BASE_URL, isos);
        return isos;
    }

    /**
     * Recursively scans {@code dirUrl} (Apache directory listing) for .iso files
     * and subdirectories. Subdirectory links are identified as relative hrefs
     * ending with {@code /} that do not navigate upward ({@code ../}).
     */
    private void collectIsos(String dirUrl, List<IsoFile> isos) throws IOException {
        Document doc = Jsoup.connect(dirUrl).timeout(10_000).get();

        // Collect ISO files at this level
        for (Element link : doc.select("a[href$=.iso]")) {
            String href = link.attr("href");
            String name = link.text();
            String url  = href.startsWith("http") ? href : dirUrl + href;
            long size   = ApacheDirParser.sizeFromRow(link);
            isos.add(new IsoFile(name, url, size, null, null));
        }

        // Recurse into subdirectories (relative links ending with /, skip parent "../")
        for (Element link : doc.select("a[href$=/]")) {
            String href = link.attr("href");
            if (href.equals("../") || href.startsWith("http") || href.startsWith("//")) {
                continue;
            }
            String subDirUrl = dirUrl + href;
            collectIsos(subDirUrl, isos);
        }
    }
}
