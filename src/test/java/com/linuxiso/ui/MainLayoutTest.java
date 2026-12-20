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
