package com.linuxiso.download;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;

/**
 * Streams a file through a message digest and compares it with an expected checksum.
 */
public final class ChecksumVerifier {

    private static final int BUFFER_SIZE = 1024 * 1024;

    private ChecksumVerifier() {}

    public static boolean verify(Path file, String expectedChecksum, String algorithm)
            throws IOException, NoSuchAlgorithmException {
        String javaAlgorithm = switch (algorithm.replace("-", "").toUpperCase(Locale.ROOT)) {
            case "SHA256" -> "SHA-256";
            case "SHA512" -> "SHA-512";
            case "MD5" -> "MD5";
            default -> throw new IllegalArgumentException("Unsupported checksum algorithm: " + algorithm);
        };
        byte[] expected = HexFormat.of().parseHex(expectedChecksum.trim());
        MessageDigest digest = MessageDigest.getInstance(javaAlgorithm);
        if (expected.length != digest.getDigestLength()) {
            throw new IllegalArgumentException("Invalid " + algorithm + " checksum length");
        }

        try (InputStream input = new DigestInputStream(Files.newInputStream(file), digest)) {
            byte[] buffer = new byte[BUFFER_SIZE];
            while (input.read(buffer) != -1) {
                // Consume the stream to update the digest.
            }
        }
        return MessageDigest.isEqual(expected, digest.digest());
    }
}
