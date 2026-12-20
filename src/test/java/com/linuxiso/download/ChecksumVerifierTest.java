package com.linuxiso.download;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class ChecksumVerifierTest {

    @TempDir
    Path tempDir;

    @Test
    void verifyStreamsAndMatchesSupportedDigest() throws Exception {
        Path file = tempDir.resolve("sample.iso");
        Files.writeString(file, "abc");

        assertTrue(ChecksumVerifier.verify(file,
                "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", "SHA256"));
        assertTrue(ChecksumVerifier.verify(file,
                "ddaf35a193617abacc417349ae20413112e6fa4e89a97ea20a9eeee64b55d39a"
                        + "2192992a274fc1a836ba3c23a3feebbd454d4423643ce80e2a9ac94fa54ca49f", "SHA512"));
        assertTrue(ChecksumVerifier.verify(file, "900150983cd24fb0d6963f7d28e17f72", "MD5"));
        assertFalse(ChecksumVerifier.verify(file,
                "0000000000000000000000000000000000000000000000000000000000000000", "SHA-256"));
    }

    @Test
    void verifyRejectsUnsupportedAlgorithmAndMalformedChecksum() throws IOException {
        Path file = tempDir.resolve("sample.iso");
        Files.writeString(file, "abc");

        assertThrows(IllegalArgumentException.class,
                () -> ChecksumVerifier.verify(file, "abcd", "SHA1"));
        assertThrows(IllegalArgumentException.class,
                () -> ChecksumVerifier.verify(file, "not-a-hash", "SHA256"));
    }
}
