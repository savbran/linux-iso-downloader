package com.linuxiso.service.impl;

import com.linuxiso.model.Checksum;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class ChecksumLookupTest {

    private static final String SHA256 = "a".repeat(64);

    @Test
    void parseMatchesGnuFilenameAndInfersAlgorithm() {
        Optional<Checksum> checksum = ChecksumLookup.parse(
                SHA256 + "  *linux.iso\n" + SHA256 + "  other.iso\n", "linux.iso", false);

        assertEquals(Optional.of(new Checksum("SHA256", SHA256)), checksum);
    }

    @Test
    void parseSupportsBsdAndIgnoresSignedWrapperLines() {
        Optional<Checksum> checksum = ChecksumLookup.parse(
                "-----BEGIN PGP SIGNED MESSAGE-----\n"
                        + "Hash: SHA256\n\n"
                        + "SHA256 (Fedora-KDE.iso) = " + SHA256 + "\n"
                        + "-----BEGIN PGP SIGNATURE-----\n",
                "Fedora-KDE.iso", false);

        assertEquals(Optional.of(new Checksum("SHA256", SHA256)), checksum);
    }

    @Test
    void parseRequiresMatchingNameExceptForSidecars() {
        assertTrue(ChecksumLookup.parse(SHA256 + "  another.iso\n", "linux.iso", false).isEmpty());
        assertEquals(Optional.of(new Checksum("SHA256", SHA256)),
                ChecksumLookup.parse(SHA256, "linux.iso", true));
    }

    @Test
    void fetchSidecarAcceptsChecksumServedAsOctetStream() throws Exception {
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            server.setSoTimeout(5_000);
            FutureTask<String> response = new FutureTask<>(() -> {
                try (Socket client = server.accept()) {
                    client.setSoTimeout(5_000);
                    BufferedReader reader = new BufferedReader(
                            new InputStreamReader(client.getInputStream(), StandardCharsets.US_ASCII));
                    String request = reader.readLine();
                    while (!reader.readLine().isEmpty()) {
                        // Consume request headers before responding.
                    }
                    byte[] body = (SHA256 + "  linux.iso\n").getBytes(StandardCharsets.US_ASCII);
                    String headers = "HTTP/1.1 200 OK\r\nContent-Type: application/octet-stream\r\n"
                            + "Content-Length: " + body.length + "\r\nConnection: close\r\n\r\n";
                    client.getOutputStream().write(headers.getBytes(StandardCharsets.US_ASCII));
                    client.getOutputStream().write(body);
                    return request;
                }
            });
            Thread.ofVirtual().start(response);

            String isoUrl = "http://127.0.0.1:" + server.getLocalPort() + "/linux.iso";
            assertEquals(Optional.of(new Checksum("SHA256", SHA256)),
                    ChecksumLookup.fetchSidecar(isoUrl, "linux.iso", ".sha256"));
            assertEquals("GET /linux.iso.sha256 HTTP/1.1", response.get(5, TimeUnit.SECONDS));
        }
    }
}
