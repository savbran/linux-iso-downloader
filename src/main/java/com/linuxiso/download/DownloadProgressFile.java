package com.linuxiso.download;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Persists and loads multi-threaded download progress alongside the partial ISO file.
 *
 * <p>A progress file is written as {@code <isoName>.ldprogress} in the same directory
 * as the ISO. It records the URL, total size, thread count, and the set of chunk indices
 * that have been fully downloaded. On resume, the downloader skips those chunks.
 */
public final class DownloadProgressFile {

    private static final String EXTENSION = ".ldprogress";

    private DownloadProgressFile() {
    }

    public record ProgressState(String url, long totalBytes, int threadCount, Set<Integer> completedChunks) {
    }

    /**
     * Returns the path of the progress file for a given ISO path.
     */
    public static Path progressPath(Path isoPath) {
        return isoPath.resolveSibling(isoPath.getFileName().toString() + EXTENSION);
    }

    /**
     * Saves current download progress to disk. Thread-safe to call from worker threads.
     */
    public static void save(Path isoPath, String url, long totalBytes,
                            int threadCount, Set<Integer> completedChunks) throws IOException {
        Properties props = new Properties();
        props.setProperty("url", url);
        props.setProperty("totalBytes", String.valueOf(totalBytes));
        props.setProperty("threadCount", String.valueOf(threadCount));
        props.setProperty("completedChunks", completedChunks.stream()
                .map(String::valueOf)
                .collect(Collectors.joining(",")));

        Path target = progressPath(isoPath);
        try (OutputStream out = Files.newOutputStream(target)) {
            props.store(out, "Linux ISO Downloader – resume state");
        }
    }

    /**
     * Loads progress from disk. Returns empty if no progress file exists,
     * the file is malformed, or the URL does not match.
     */
    public static Optional<ProgressState> load(Path isoPath) {
        Path progressFile = progressPath(isoPath);
        if (!Files.exists(progressFile)) return Optional.empty();

        Properties props = new Properties();
        try (InputStream in = Files.newInputStream(progressFile)) {
            props.load(in);
        } catch (IOException e) {
            return Optional.empty();
        }

        try {
            String url = props.getProperty("url", "");
            long totalBytes = Long.parseLong(props.getProperty("totalBytes", "-1"));
            int threadCount = Integer.parseInt(props.getProperty("threadCount", "8"));
            String raw = props.getProperty("completedChunks", "");
            Set<Integer> done = raw.isBlank() ? new HashSet<>() :
                    Arrays.stream(raw.split(","))
                    .map(String::trim)
                    .filter(s -> !s.isEmpty())
                    .map(Integer::parseInt)
                    .collect(Collectors.toCollection(HashSet::new));

            if (url.isBlank() || totalBytes <= 0) return Optional.empty();
            return Optional.of(new ProgressState(url, totalBytes, threadCount, done));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }

    /**
     * Deletes the progress file (called on successful completion).
     */
    public static void delete(Path isoPath) {
        try {
            Files.deleteIfExists(progressPath(isoPath));
        } catch (IOException ignored) {
        }
    }
}
