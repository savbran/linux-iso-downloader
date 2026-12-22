package com.linuxiso.ui;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.parser.Parser;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class MainLayoutTest {
    @Test
    void titleBannerContainsImageResourceAndReadableTitle() throws Exception {
        Document fxml;
        try (InputStream input = getClass().getResourceAsStream("/com/linuxiso/main.fxml")) {
            assertNotNull(input);
            fxml = Jsoup.parse(input, StandardCharsets.UTF_8.name(), "", Parser.xmlParser());
        }
        Element banner = fxml.getElementsByAttributeValue("fx:id", "titleBanner").first();
        assertNotNull(banner);
        Element image = banner.selectFirst("Image[url]");
        assertNotNull(image);
        String imageUrl = image.attr("url");
        assertTrue(imageUrl.startsWith("@"));
        try (InputStream input = getClass().getResourceAsStream("/com/linuxiso/" + imageUrl.substring(1))) {
            assertNotNull(input);
            assertEquals("GIF89a", new String(input.readNBytes(6), StandardCharsets.US_ASCII));
        }
        Element title = banner.selectFirst("Label[text]");
        assertNotNull(title);
        assertEquals("Linux ISO Downloader", title.attr("text"));
        assertTrue(title.attr("style").contains("-fx-text-fill: white"));
        Element credit = title.nextElementSibling();
        assertNotNull(credit);
        assertEquals("by savbran (2026)", credit.attr("text"));
        assertTrue(credit.attr("style").contains("-fx-text-fill: #ff4d4d"));
    }

    @Test
    void statusBarRemainsBelowDownloadsAndContainsMirrorStatus() throws Exception {
        Document fxml;
        try (InputStream input = getClass().getResourceAsStream("/com/linuxiso/main.fxml")) {
            assertNotNull(input);
            fxml = Jsoup.parse(input, StandardCharsets.UTF_8.name(), "", Parser.xmlParser());
        }
        Element statusBar = fxml.getElementsByAttributeValue("fx:id", "statusBar").first();
        Element downloads = fxml.getElementsByAttributeValue("fx:id", "downloadsListView").first();
        assertNotNull(statusBar);
        assertNotNull(downloads);
        assertEquals(downloads.parent(), statusBar.parent());
        assertTrue(downloads.elementSiblingIndex() < statusBar.elementSiblingIndex());
        assertEquals(statusBar, statusBar.parent().children().last());
        for (String id : new String[]{"downloadProgress", "statusIndicator", "statusLabel", "mirrorStatusLabel"}) {
            assertNotNull(statusBar.getElementsByAttributeValue("fx:id", id).first(), id);
        }
    }
}
