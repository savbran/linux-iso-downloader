package com.linuxiso.service.impl;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FedoraServiceTest {

    @Test
    void latestFirst_sortsReleaseDirsNumericallyNotLexically() {
        // dl.fedoraproject.org lists "7/", "8/", "9/" after "45/"
        List<String> listing = List.of("10/", "44/", "45/", "7/", "9/");

        assertEquals(List.of("45/", "44/", "10/", "9/", "7/"), FedoraService.latestFirst(listing));
    }

    @Test
    void mirrorListKeepsOnlyHttpsUrlsForTheSameIso() {
        String path = "/releases/45/KDE/x86_64/iso/Fedora-KDE-Desktop-Live-45-1.4.x86_64.iso";
        String original = "https://first.example/fedora/linux" + path;
        String alternative = "https://second.example/fedora" + path;
        String listing = "# mirror list\n" + alternative + "\n" + alternative + "\n"
                + "http://third.example/fedora" + path + "\n"
                + "https://fourth.example/fedora" + path.replace("/KDE/", "/Workstation/") + "\n"
                + "https://user@unsafe.example/fedora" + path + "\n";

        assertEquals(List.of(original, alternative), FedoraService.parseMirrorList(listing, original));
    }

    @Test
    void resumeIdentityMatchesReleaseAndEditionAcrossMirrors() {
        String original = "https://first.example/fedora/releases/45/KDE/x86_64/iso/example.iso";
        String mirror = "https://second.example/linux/releases/45/KDE/x86_64/iso/example.iso";

        assertTrue(FedoraService.sameReleaseIso(original, mirror));
        assertFalse(FedoraService.sameReleaseIso(original, mirror.replace("/45/", "/44/")));
        assertFalse(FedoraService.sameReleaseIso(original, mirror.replace("/KDE/", "/Workstation/")));
    }

    @Test
    void mirrorManagerQueryPreservesPathSeparators() throws IOException {
        String iso = "https://mirror.example/fedora/releases/45/KDE/x86_64/iso/example.iso";
        assertEquals("https://mirrors.fedoraproject.org/mirrorlist?path="
                + "pub/fedora/linux/releases/45/KDE/x86_64/iso/example.iso",
                FedoraService.mirrorListUrl(iso));
    }
}
