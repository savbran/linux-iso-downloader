package com.linuxiso.model;

/**
 * Expected checksum for a downloadable file.
 */
public record Checksum(String algorithm, String value) {
}
