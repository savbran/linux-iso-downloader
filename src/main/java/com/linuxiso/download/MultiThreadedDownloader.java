package com.linuxiso.download;

import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.*;
import java.util.function.BiConsumer;

/**
 * Downloads a file using multiple concurrent HTTP Range requests for maximum throughput.
 *
 * <p>Strategy:
 * <ol>
 *   <li>HEAD request to get content-length and confirm Range support.</li>
 *   <li>Split the file into fixed-size chunks.</li>
 *   <li>Each thread downloads its chunk via {@code Range: bytes=start-end}.</li>
 *   <li>All threads write directly to the target file via {@link RandomAccessFile}
 *       (no reassembly step needed).</li>
 * </ol>
 *
 * <p>If the server does not support Range requests, falls back to a single-threaded download.
 * Supports cancellation and resume via {@link #cancel()}, {@link #getLastChunks()}, and
 * {@link #getCompletedChunkIndices()}.
 */
public class MultiThreadedDownloader {

    public static final int DEFAULT_THREAD_COUNT = 8;
    public static final long CHUNK_SIZE_BYTES = 50L * 1024 * 1024; // 50 MB

    private final HttpClient httpClient;
    private final int threadCount;

    private volatile boolean cancelled = false;
    private volatile boolean stopping = false;
    private volatile long lastContentLength = -1;
    private volatile ExecutorService executor;
    private final Set<InputStream> activeStreams = ConcurrentHashMap.newKeySet();
    private List<DownloadChunk> lastChunks = List.of();
    private final Set<Integer> completedChunkIndices = ConcurrentHashMap.newKeySet();
    private Runnable onDownloadStarted;
    private Runnable onChunkCompleted;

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
     * Returns the content-length from the last download, or -1 if not yet known.
     */
    public long getLastContentLength() {
        return lastContentLength;
    }

    /**
     * Sets a callback invoked (on a worker thread) each time a chunk completes.
     */
    public void setOnChunkCompleted(Runnable onChunkCompleted) {
        this.onChunkCompleted = onChunkCompleted;
    }

    /**
     * Sets a callback invoked after the destination has been prepared for writing.
     */
    public void setOnDownloadStarted(Runnable onDownloadStarted) {
        this.onDownloadStarted = onDownloadStarted;
    }

    /**
     * Cancels the download (also if called before {@code download()} starts). The download call
     * throws {@link InterruptedException}. A cancelled instance stays cancelled: create a new one to retry.
     */
    public void cancel() {
        cancelled = true;
        if (executor != null) {
            executor.shutdownNow();
        }
        closeActiveStreams();
    }

    /**
     * Returns {@code true} once {@link #cancel()} has been called.
     */
    public boolean isCancelled() {
        return cancelled;
    }

    /**
     * Returns an unmodifiable view of the chunks used in the last download.
     */
    public List<DownloadChunk> getLastChunks() {
        return Collections.unmodifiableList(lastChunks);
    }

    /**
     * Returns an unmodifiable view of chunk indices that completed successfully.
     */
    public Set<Integer> getCompletedChunkIndices() {
        return Collections.unmodifiableSet(completedChunkIndices);
    }

    /**
     * Downloads {@code url} to {@code destination}, starting fresh.
     *
     * @param url         direct download URL of the ISO
     * @param destination local path where the file will be saved
     * @param onProgress  callback receiving {@code (bytesReceived, totalBytes)} (may be null)
     */
    public void download(String url, Path destination,
                         BiConsumer<Long, Long> onProgress) throws IOException, InterruptedException {
        download(url, destination, onProgress, Set.of());
    }

    /**
     * Downloads {@code url} to {@code destination}, skipping already-completed chunks for resume.
     *
     * @param url         direct download URL of the ISO
     * @param destination local path where the file will be saved (may already exist partially)
     * @param onProgress  callback receiving {@code (bytesReceived, totalBytes)} (may be null)
     * @param skipChunks  indices of chunks already fully downloaded (skip on resume)
     */
    public void download(String url, Path destination,
                         BiConsumer<Long, Long> onProgress,
                         Set<Integer> skipChunks) throws IOException, InterruptedException {
        download(url, destination, onProgress, skipChunks, -1);
    }

    public void download(String url, Path destination,
                         BiConsumer<Long, Long> onProgress,
                         Set<Integer> skipChunks, long resumeTotalBytes) throws IOException, InterruptedException {
        completedChunkIndices.clear();
        throwIfCancelled();

        long contentLength = getContentLength(url);
        throwIfCancelled();

        if (contentLength <= 0 || !supportsRangeRequests(url)) {
            if (!skipChunks.isEmpty()) {
                throw new IOException("Server does not support resuming; restart the download");
            }
            downloadSingleThread(url, destination, contentLength, onProgress);
            return;
        }

        lastContentLength = contentLength;

        lastChunks = splitIntoChunks(contentLength);
        throwIfCancelled();
        if (!skipChunks.isEmpty()) {
            if ((resumeTotalBytes > 0 && resumeTotalBytes != contentLength)
                    || !Files.isRegularFile(destination) || Files.size(destination) != contentLength
                    || skipChunks.stream().anyMatch(i -> i < 0 || i >= lastChunks.size())) {
                throw new IOException("Resume data does not match the downloaded file; restart the download");
            }
        }
        completedChunkIndices.addAll(skipChunks);

        long alreadyDownloaded = lastChunks.stream()
                .filter(c -> skipChunks.contains(c.getIndex()))
                .mapToLong(DownloadChunk::getSize)
                .sum();

        long[] bytesWritten = {alreadyDownloaded};
        executor = Executors.newFixedThreadPool(threadCount);
        if (cancelled) executor.shutdownNow(); // cancel() raced with executor creation
        try (RandomAccessFile raf = new RandomAccessFile(destination.toFile(), "rw")) {
            try {
                raf.setLength(contentLength);
                if (onDownloadStarted != null) onDownloadStarted.run();
                CompletionService<Void> completed = new ExecutorCompletionService<>(executor);
                int submitted = 0;
                for (DownloadChunk chunk : lastChunks) {
                    if (skipChunks.contains(chunk.getIndex())) continue;
                    completed.submit(() -> {
                        throwIfStopped();
                        downloadChunk(url, chunk, raf, bytesWritten, contentLength, onProgress);
                        completedChunkIndices.add(chunk.getIndex());
                        if (onChunkCompleted != null) onChunkCompleted.run();
                        return null;
                    });
                    submitted++;
                }
                executor.shutdown();
                for (int i = 0; i < submitted;) {
                    throwIfCancelled();
                    Future<Void> future = completed.poll(200, TimeUnit.MILLISECONDS);
                    if (future == null) continue;
                    try {
                        future.get();
                    } catch (ExecutionException e) {
                        throwIfCancelled();
                        Throwable cause = e.getCause();
                        throw new IOException("Chunk download failed: " + cause.getMessage(), cause);
                    }
                    i++;
                }
            } catch (RejectedExecutionException e) {
                throwIfCancelled();
                throw new IOException("Unable to start chunk download", e);
            } finally {
                stopping = true;
                executor.shutdownNow();
                closeActiveStreams();
                awaitWorkers();
            }
        }

        throwIfCancelled();
    }

    private void throwIfCancelled() throws InterruptedException {
        if (cancelled) {
            throw new InterruptedException("Download cancelled by user");
        }
    }

    private void throwIfStopped() throws InterruptedException {
        if (cancelled || stopping) throw new InterruptedException("Download stopped");
    }

    private void closeActiveStreams() {
        for (InputStream stream : activeStreams) {
            try {
                stream.close();
            } catch (IOException e) {
                System.err.println("Unable to close download stream: " + e.getMessage());
            }
        }
    }

    private void awaitWorkers() {
        boolean interrupted = false;
        while (!executor.isTerminated()) {
            try {
                executor.awaitTermination(1, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                interrupted = true;
            }
        }
        if (interrupted) Thread.currentThread().interrupt();
    }

    private void downloadChunk(String url, DownloadChunk chunk, RandomAccessFile raf,
                               long[] bytesWritten, long total,
                               BiConsumer<Long, Long> onProgress) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .header("Range", "bytes=" + chunk.getStartByte() + "-" + chunk.getEndByte())
                .GET()
                .build();

        HttpResponse<InputStream> response = httpClient.send(request,
                HttpResponse.BodyHandlers.ofInputStream());

        try (InputStream in = response.body()) {
            activeStreams.add(in);
            throwIfStopped();
            String expectedRange = "bytes " + chunk.getStartByte() + "-"
                    + chunk.getEndByte() + "/" + total;
            String actualRange = response.headers().firstValue("Content-Range").orElse("");
            if (response.statusCode() != 206 || !expectedRange.equalsIgnoreCase(actualRange.trim())) {
                throw new IOException("Invalid HTTP range response: status " + response.statusCode()
                        + ", Content-Range: " + actualRange);
            }
            long declaredLength = response.headers().firstValueAsLong("Content-Length").orElse(-1);
            if (declaredLength >= 0 && declaredLength != chunk.getSize()) {
                throw new IOException("Invalid HTTP range length: " + declaredLength);
            }

            byte[] buffer = new byte[64 * 1024];
            long position = chunk.getStartByte();
            long remaining = chunk.getSize();
            int read;
            while ((read = in.read(buffer)) != -1) {
                throwIfStopped();
                if (read > remaining) throw new IOException("HTTP range response exceeds requested length");
                synchronized (raf) {
                    raf.seek(position);
                    raf.write(buffer, 0, read);
                }
                position += read;
                remaining -= read;
                if (onProgress != null) {
                    synchronized (bytesWritten) {
                        bytesWritten[0] += read;
                        onProgress.accept(bytesWritten[0], total);
                    }
                }
            }
            if (remaining != 0) throw new IOException("Incomplete HTTP range response: " + remaining + " bytes missing");
        } catch (IOException e) {
            throwIfCancelled();
            throw e;
        } finally {
            activeStreams.remove(response.body());
        }
    }

    private void downloadSingleThread(String url, Path destination,
                                      long expectedLength, BiConsumer<Long, Long> onProgress)
            throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .GET()
                .build();

        HttpResponse<InputStream> response = httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream());
        try (InputStream in = response.body()) {
            activeStreams.add(in);
            throwIfCancelled();
            if (response.statusCode() != 200) {
                throw new IOException("Invalid HTTP response: status " + response.statusCode());
            }
            long declaredLength = response.headers().firstValueAsLong("Content-Length").orElse(-1);
            if (expectedLength > 0 && declaredLength >= 0 && declaredLength != expectedLength) {
                throw new IOException("HTTP content length changed during download");
            }
            long total = expectedLength > 0 ? expectedLength : declaredLength;
            lastContentLength = total;
            try (var out = Files.newOutputStream(destination)) {
                if (onDownloadStarted != null) onDownloadStarted.run();
                byte[] buffer = new byte[64 * 1024];
                long written = 0;
                int read;
                while ((read = in.read(buffer)) != -1) {
                    throwIfCancelled();
                    if (total >= 0 && read > total - written) {
                        throw new IOException("HTTP response exceeds expected length");
                    }
                    out.write(buffer, 0, read);
                    written += read;
                    if (onProgress != null) onProgress.accept(written, total);
                }
                if (total >= 0 && written != total) {
                    throw new IOException("Incomplete HTTP response: " + (total - written) + " bytes missing");
                }
            }
        } catch (IOException e) {
            throwIfCancelled();
            throw e;
        } finally {
            activeStreams.remove(response.body());
        }
        throwIfCancelled();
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

    /**
     * Splits {@code totalBytes} into fixed {@value CHUNK_SIZE_BYTES}-byte chunks. Public for resume calculation.
     */
    public static List<DownloadChunk> splitIntoChunks(long totalBytes) {
        List<DownloadChunk> chunks = new ArrayList<>();
        int index = 0;
        for (long start = 0; start < totalBytes; start += CHUNK_SIZE_BYTES) {
            long end = Math.min(start + CHUNK_SIZE_BYTES - 1, totalBytes - 1);
            chunks.add(new DownloadChunk(index++, start, end));
        }
        return chunks;
    }
}
