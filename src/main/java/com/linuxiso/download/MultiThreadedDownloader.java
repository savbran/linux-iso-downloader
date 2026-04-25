package com.linuxiso.download;

import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import java.util.function.LongConsumer;

/**
 * Downloads a file using multiple concurrent HTTP Range requests for maximum throughput.
 *
 * <p>Strategy:
 * <ol>
 *   <li>HEAD request to get content-length and confirm Range support.</li>
 *   <li>Split the file into {@code threadCount} equal chunks.</li>
 *   <li>Each thread downloads its chunk via {@code Range: bytes=start-end}.</li>
 *   <li>All threads write directly to the target file via {@link RandomAccessFile}
 *       (no reassembly step needed).</li>
 * </ol>
 *
 * <p>If the server does not support Range requests, falls back to a single-threaded download.
 */
public class MultiThreadedDownloader {

    public static final int DEFAULT_THREAD_COUNT = 8;

    private final HttpClient httpClient;
    private final int threadCount;

    public MultiThreadedDownloader() {
        this(DEFAULT_THREAD_COUNT);
    }

    public MultiThreadedDownloader(int threadCount) {
        this.threadCount = threadCount;
        this.httpClient = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.ALWAYS)
                .build();
    }

    /**
     * Downloads {@code url} to {@code destination}.
     *
     * @param url           direct download URL of the ISO
     * @param destination   local path where the file will be saved
     * @param onProgress    callback invoked with total bytes received so far (may be null)
     * @throws IOException  on network or I/O error
     * @throws InterruptedException if a download thread is interrupted
     */
    public void download(String url, Path destination,
                         LongConsumer onProgress) throws IOException, InterruptedException {

        long contentLength = getContentLength(url);

        if (contentLength <= 0 || !supportsRangeRequests(url)) {
            downloadSingleThread(url, destination, onProgress);
            return;
        }

        List<DownloadChunk> chunks = splitIntoChunks(contentLength, threadCount);
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        List<Future<?>> futures = new ArrayList<>();
        long[] bytesWritten = new long[1];

        try (RandomAccessFile raf = new RandomAccessFile(destination.toFile(), "rw")) {
            raf.setLength(contentLength);

            for (DownloadChunk chunk : chunks) {
                futures.add(executor.submit(() -> {
                    try {
                        downloadChunk(url, chunk, raf, bytesWritten, contentLength, onProgress);
                    } catch (IOException | InterruptedException e) {
                        throw new RuntimeException(e);
                    }
                }));
            }

            executor.shutdown();
            for (Future<?> f : futures) {
                try {
                    f.get();
                } catch (ExecutionException e) {
                    throw new IOException("Chunk download failed", e.getCause());
                }
            }
        }
    }

    private void downloadChunk(String url, DownloadChunk chunk, RandomAccessFile raf,
                                long[] bytesWritten, long total,
                                LongConsumer onProgress) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .header("Range", "bytes=" + chunk.getStartByte() + "-" + chunk.getEndByte())
                .GET()
                .build();

        HttpResponse<InputStream> response = httpClient.send(request,
                HttpResponse.BodyHandlers.ofInputStream());

        byte[] buffer = new byte[64 * 1024];
        long position = chunk.getStartByte();

        try (InputStream in = response.body()) {
            int read;
            while ((read = in.read(buffer)) != -1) {
                synchronized (raf) {
                    raf.seek(position);
                    raf.write(buffer, 0, read);
                }
                position += read;
                if (onProgress != null) {
                    synchronized (bytesWritten) {
                        bytesWritten[0] += read;
                        onProgress.accept(bytesWritten[0]);
                    }
                }
            }
        }
    }

    private void downloadSingleThread(String url, Path destination,
                                       LongConsumer onProgress) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .GET()
                .build();

        httpClient.send(request, HttpResponse.BodyHandlers.ofFile(destination));
    }

    private long getContentLength(String url) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .method("HEAD", HttpRequest.BodyPublishers.noBody())
                .build();

        HttpResponse<Void> response = httpClient.send(request, HttpResponse.BodyHandlers.discarding());
        return response.headers().firstValueAsLong("content-length").orElse(-1);
    }

    private boolean supportsRangeRequests(String url) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .method("HEAD", HttpRequest.BodyPublishers.noBody())
                .build();

        HttpResponse<Void> response = httpClient.send(request, HttpResponse.BodyHandlers.discarding());
        return response.headers().firstValue("accept-ranges")
                .map(v -> v.equalsIgnoreCase("bytes"))
                .orElse(false);
    }

    private List<DownloadChunk> splitIntoChunks(long totalBytes, int count) {
        List<DownloadChunk> chunks = new ArrayList<>();
        long chunkSize = totalBytes / count;

        for (int i = 0; i < count; i++) {
            long start = i * chunkSize;
            long end = (i == count - 1) ? totalBytes - 1 : start + chunkSize - 1;
            chunks.add(new DownloadChunk(i, start, end));
        }
        return chunks;
    }
}
