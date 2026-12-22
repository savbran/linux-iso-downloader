package com.linuxiso.service.impl;

import com.linuxiso.model.Checksum;
import org.jsoup.HttpStatusException;
import org.jsoup.Jsoup;

import java.io.IOException;
import java.net.URI;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class ChecksumLookup {

    private static final Pattern BSD = Pattern.compile(
            "(?i)^(SHA256|SHA512|MD5)\\s*\\((.+)\\)\\s*=\\s*([a-f0-9]+)$");
    private static final Pattern GNU = Pattern.compile("^([a-fA-F0-9]{32}|[a-fA-F0-9]{64}|[a-fA-F0-9]{128})\\s+[* ]?(.+?)\\s*$");
    private static final Pattern HASH_ONLY = Pattern.compile("^(?:[a-fA-F0-9]{32}|[a-fA-F0-9]{64}|[a-fA-F0-9]{128})$");

    private ChecksumLookup() {}

    static Optional<Checksum> fetch(String isoUrl, String checksumFile, String isoName) throws IOException {
        String checksumUrl = URI.create(isoUrl).resolve(checksumFile).toString();
        String body;
        try {
            body = Jsoup.connect(checksumUrl).userAgent(FedoraService.USER_AGENT).timeout(10_000).execute().body();
        } catch (HttpStatusException e) {
            if (e.getStatusCode() == 404) return Optional.empty();
            throw e;
        }
        return parse(body, isoName, false);
    }

    static Optional<Checksum> fetchSidecar(String isoUrl, String isoName, String suffix) throws IOException {
        String sidecar = isoName + suffix;
        String checksumUrl = URI.create(isoUrl).resolve(sidecar).toString();
        String body;
        try {
            body = Jsoup.connect(checksumUrl).userAgent(FedoraService.USER_AGENT)
                    .timeout(10_000).ignoreContentType(true).execute().body();
        } catch (HttpStatusException e) {
            if (e.getStatusCode() == 404) return Optional.empty();
            throw e;
        }
        return parse(body, isoName, true);
    }

    static Optional<Checksum> parse(String text, String isoName, boolean allowHashOnly) {
        for (String line : text.split("\\R")) {
            String candidate = line.trim();
            Matcher bsd = BSD.matcher(candidate);
            if (bsd.matches() && sameFile(bsd.group(2), isoName)) {
                return Optional.of(new Checksum(bsd.group(1).toUpperCase(Locale.ROOT), bsd.group(3)));
            }
            Matcher gnu = GNU.matcher(candidate);
            if (gnu.matches() && sameFile(gnu.group(2), isoName)) {
                return Optional.of(new Checksum(algorithmForLength(gnu.group(1).length()), gnu.group(1)));
            }
            if (allowHashOnly && HASH_ONLY.matcher(candidate).matches()) {
                return Optional.of(new Checksum(algorithmForLength(candidate.length()), candidate));
            }
        }
        return Optional.empty();
    }

    private static boolean sameFile(String listedName, String isoName) {
        String normalized = listedName.stripLeading().replace('\\', '/');
        int slash = normalized.lastIndexOf('/');
        return (slash < 0 ? normalized : normalized.substring(slash + 1)).equals(isoName);
    }

    private static String algorithmForLength(int hashLength) {
        return switch (hashLength) {
            case 32 -> "MD5";
            case 64 -> "SHA256";
            case 128 -> "SHA512";
            default -> "";
        };
    }
}
