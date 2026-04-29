package com.linuxiso.service.impl;

import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Utility for extracting file sizes from Apache / nginx auto-index listings.
 *
 * Two formats are handled:
 *  - Table  : size is in a {@code <td>} of the same {@code <tr>} as the link.
 *  - Pre    : size is in the text node immediately after the {@code <a>} tag
 *             (Apache {@code <pre>} format or nginx inline listing).
 *
 * Key pitfall: Apache pads size cells with {@code &nbsp;} (U+00A0).
 * Java's {@code String.trim()} does NOT strip U+00A0, so we normalise it
 * to a regular space before any parsing.
 */
class ApacheDirParser {

    private ApacheDirParser() {}

    // Matches "3.2G", "500M", "2.8 GiB", "500 MiB"  OR  raw bytes ≥7 digits
    private static final Pattern SIZE_RE =
            Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*[KMGTkmgt]i[Bb]" + // IEC: "2.8 GiB"
                            "|(\\d+(?:\\.\\d+)?)[KMGTkmgt](?![\\w.])" + // SI:  "3.2G"
                            "|(\\d{7,})");                               // raw bytes

    /**
     * Returns the file size in bytes for the ISO pointed to by {@code link},
     * or -1 if it cannot be determined.
     */
    static long sizeFromRow(Element link) {
        // Strategy 1 — table-based listing: walk up to <tr>, scan <td> cells
        Element tr = link.closest("tr");
        if (tr != null) {
            for (Element td : tr.select("td")) {
                long s = parseApacheSize(normalize(td.text()));
                if (s >= 0) return s;
            }
            // Fallback: regex scan on full row text
            long s = findLastSizeToken(tr.text());
            if (s >= 0) return s;
        }

        // Strategy 2 — <pre>/nginx listing: size is in the next sibling text node
        Node sibling = link.nextSibling();
        while (sibling != null) {
            if (sibling instanceof TextNode textNode) {
                // Use getWholeText() to keep raw whitespace; normalize nbsp
                long s = findLastSizeToken(textNode.getWholeText());
                if (s >= 0) return s;
                break; // stop after first non-empty text node
            }
            if (sibling instanceof Element) break; // don't cross element boundary
            sibling = sibling.nextSibling();
        }

        return -1;
    }

    /**
     * Scans {@code text} from right to left for the last token that looks like
     * an Apache directory-listing size, and returns it in bytes.
     */
    private static long findLastSizeToken(String text) {
        if (text == null || text.isBlank()) return -1;
        String normalized = normalize(text);
        Matcher m = SIZE_RE.matcher(normalized);
        long last = -1;
        while (m.find()) {
            String token = m.group();
            long s = parseApacheSize(token);
            if (s > 0) last = s;
        }
        return last;
    }

    /**
     * Parses a single size token: "3.2G", "500M", "150K", "1.0T",
     * or a plain long-integer byte count.
     * Returns -1 for unrecognised input.
     */
    static long parseApacheSize(String text) {
        if (text == null) return -1;
        text = normalize(text);
        if (text.isEmpty() || text.equals("-")) return -1;
        // Normalise IEC units: "2.8 GiB" → "2.8G", "500 MiB" → "500M"
        text = text.replaceAll("(?i)\\s*([kmgt])ib$", "$1").trim();
        char unit = Character.toUpperCase(text.charAt(text.length() - 1));
        try {
            if (unit == 'K' || unit == 'M' || unit == 'G' || unit == 'T') {
                double value = Double.parseDouble(text.substring(0, text.length() - 1));
                return switch (unit) {
                    case 'K' -> (long) (value * 1_024);
                    case 'M' -> (long) (value * 1_048_576);
                    case 'G' -> (long) (value * 1_073_741_824L);
                    case 'T' -> (long) (value * 1_099_511_627_776L);
                    default  -> -1;
                };
            }
            if (text.matches("\\d+")) return Long.parseLong(text);
        } catch (NumberFormatException ignored) {}
        return -1;
    }

    /** Replaces non-breaking spaces (U+00A0) and trims normal whitespace. */
    private static String normalize(String s) {
        return s == null ? "" : s.replace('\u00a0', ' ').trim();
    }
}


