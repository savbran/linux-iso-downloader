package com.linuxiso.service.impl;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/** Measures a small range of each ISO without writing it to disk. */
public final class MirrorBenchmark {
    private static final String USER_AGENT =
            "linux-iso-downloader (+https://github.com/savbran/linux-iso-downloader)";
    private static final int SAMPLE_BYTES = 256 * 1024;
    private static final long SAMPLE_NANOS = TimeUnit.SECONDS.toNanos(4);
    private static final int MAX_CONNECTIONS = 8;

    private MirrorBenchmark() {}

    public record Result(String url, double bytesPerSecond) {
        public boolean measured() {
            return bytesPerSecond > 0;
        }
    }

    public static List<Result> rank(List<String> urls) throws InterruptedException {
        var executor = Executors.newFixedThreadPool(MAX_CONNECTIONS, Thread.ofVirtual().factory());
        try {
            List<Callable<Result>> probes = urls.stream()
                    .<Callable<Result>>map(url -> () -> measure(url)).toList();
            List<Future<Result>> futures = executor.invokeAll(probes, 20, TimeUnit.SECONDS);
            List<Result> results = new ArrayList<>();
            for (int i = 0; i < futures.size(); i++) {
                try {
                    results.add(futures.get(i).get());
                } catch (CancellationException _) {
                    results.add(new Result(urls.get(i), 0));
                } catch (ExecutionException e) {
                    throw new IllegalStateException("Mirror speed test failed", e.getCause());
                }
            }
            results.sort(Comparator.comparingDouble(Result::bytesPerSecond).reversed());
            return results;
        } finally {
            executor.shutdownNow();
        }
    }

    private static Result measure(String url) {
        long start = System.nanoTime();
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) URI.create(url).toURL().openConnection();
            connection.setConnectTimeout(2500);
            connection.setReadTimeout(1000);
            connection.setRequestProperty("User-Agent", USER_AGENT);
            connection.setRequestProperty("Accept-Encoding", "identity");
            connection.setRequestProperty("Range", "bytes=0-" + (SAMPLE_BYTES - 1));
            if (connection.getResponseCode() != HttpURLConnection.HTTP_PARTIAL
                    || !validRange(connection.getHeaderField("Content-Range"))) {
                return new Result(url, 0);
            }
            long bytes = 0;
            boolean ended = false;
            try (InputStream input = connection.getInputStream()) {
                byte[] buffer = new byte[8192];
                while (bytes < SAMPLE_BYTES && System.nanoTime() - start < SAMPLE_NANOS
                        && !Thread.currentThread().isInterrupted()) {
                    int count = input.read(buffer, 0, (int) Math.min(buffer.length, SAMPLE_BYTES - bytes));
                    if (count < 0) {
                        ended = true;
                        break;
                    }
                    bytes += count;
                }
            }
            if (bytes == 0 || ended || Thread.currentThread().isInterrupted()) return new Result(url, 0);
            return new Result(url, bytes * 1_000_000_000.0 / (System.nanoTime() - start));
        } catch (IOException | IllegalArgumentException _) {
            return new Result(url, 0);
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private static boolean validRange(String header) {
        if (header == null) return false;
        String prefix = "bytes 0-" + (SAMPLE_BYTES - 1) + "/";
        if (!header.startsWith(prefix)) return false;
        try {
            return Long.parseLong(header.substring(prefix.length())) >= SAMPLE_BYTES;
        } catch (NumberFormatException _) {
            return false;
        }
    }
}
