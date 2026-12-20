package com.linuxiso.service.impl;

import org.junit.jupiter.api.Test;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LinuxMintServiceTest {

    @Test
    void latestFirst_sortsVersionDirsNumericallyNotByListingOrder() {
        // Listing order as served by ftp.fau.de: "22/" after "22.3/", "27/" last
        List<String> listing = List.of("19.3/", "21.3/", "22.1/", "22.2/", "22.3/", "22/", "27/", "27/");

        assertEquals(List.of("27/", "22.3/", "22.2/", "22.1/", "22/", "21.3/", "19.3/"),
                LinuxMintService.latestFirst(listing));
    }

    @Test
    void editionPagesFollowVersionAcrossRowspans() {
        Document index = Jsoup.parse("""
                <table><tr><td rowspan="2">27</td><td>Adrien</td>
                <td><a href="edition.php?id=1">Cinnamon</a></td></tr>
                <tr><td><a href="edition.php?id=2">MATE</a></td></tr>
                <tr><td rowspan="1">22.3</td>
                <td><a href="edition.php?id=3">Cinnamon</a></td></tr></table>
                """, "https://linuxmint.com/download_all.php");

        assertEquals(List.of("https://linuxmint.com/edition.php?id=1",
                "https://linuxmint.com/edition.php?id=2"),
                LinuxMintService.editionPages(index, "27"));
        assertEquals(List.of("https://linuxmint.com/edition.php?id=3"),
                LinuxMintService.editionPages(index, "22.3"));
        assertTrue(LinuxMintService.editionPages(index, "22").isEmpty());
    }

    @Test
    void officialPageKeepsOnlyHttpsMirrorsOfTheExactIso() {
        String path = "/stable/27/linuxmint-27-cinnamon-64bit.iso";
        String original = "https://pub.example" + path;
        String alternative = "https://second.example/mint/iso" + path;
        Document page = Jsoup.parse("""
                <a href="%s">mirror</a><a href="%s">duplicate</a>
                <a href="http://third.example%s">insecure</a>
                <a href="https://user@unsafe.example%s">credentials</a>
                <a href="https://other.example%s?query=1">query</a>
                <a href="https://other.example/stable/27/linuxmint-27-mate-64bit.iso">edition</a>
                <a href="https://other.example/stable/22.3/linuxmint-27-cinnamon-64bit.iso">version</a>
                """.formatted(alternative, alternative, path, path, path), "https://linuxmint.com/");

        assertEquals(List.of(alternative), LinuxMintService.parseMirrors(page, original));
        assertTrue(LinuxMintService.sameReleaseIso(original, alternative));
        assertFalse(LinuxMintService.sameReleaseIso(original, alternative.replace("/27/", "/22.3/")));
        assertFalse(LinuxMintService.sameReleaseIso(original, alternative.replace("cinnamon", "mate")));
    }
}
