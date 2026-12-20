package com.linuxiso.download;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class DownloadHttpTest {
    private static final byte[] DATA = "0123456789".getBytes(StandardCharsets.US_ASCII);

    @TempDir
    Path directory;

    @Test
    void acceptsMatchingRangeAndReportsProgress() throws Exception {
        try (TestServer server = new TestServer(Mode.VALID, DATA.length)) {
            Path file = directory.resolve("valid.iso");
            AtomicLong received = new AtomicLong();
            MultiThreadedDownloader downloader = new MultiThreadedDownloader(2);
            downloader.download(server.url(), file, (bytes, total) -> {
                assertEquals(DATA.length, total);
                received.set(bytes);
            });
            assertArrayEquals(DATA, Files.readAllBytes(file));
            assertEquals(DATA.length, received.get());
            assertEquals(Set.of(0), downloader.getCompletedChunkIndices());
        }
    }

    @Test
    void rejectsWrongStatusRangeAndBodyLengths() throws Exception {
        for (Mode mode : new Mode[]{Mode.IGNORED_RANGE, Mode.WRONG_RANGE, Mode.SHORT, Mode.LONG}) {
            try (TestServer server = new TestServer(mode, DATA.length)) {
                MultiThreadedDownloader downloader = new MultiThreadedDownloader(2);
                AtomicLong started = new AtomicLong();
                downloader.setOnDownloadStarted(started::incrementAndGet);
                IOException error = assertThrows(IOException.class,
                        () -> downloader.download(server.url(), directory.resolve(mode + ".iso"), null), mode.name());
                assertTrue(error.getMessage().contains("Chunk download failed"), error.getMessage());
                assertEquals(1, started.get());
                assertTrue(downloader.getCompletedChunkIndices().isEmpty());
            }
        }
    }

    @Test
    void singleThreadFallbackReportsProgressAndRejectsHttpErrors() throws Exception {
        try (TestServer server = new TestServer(Mode.NO_RANGE, DATA.length)) {
            AtomicLong received = new AtomicLong();
            Path file = directory.resolve("single.iso");
            new MultiThreadedDownloader(2).download(server.url(), file,
                    (bytes, total) -> received.set(bytes));
            assertArrayEquals(DATA, Files.readAllBytes(file));
            assertEquals(DATA.length, received.get());
        }
        try (TestServer server = new TestServer(Mode.SINGLE_ERROR, DATA.length)) {
            assertThrows(IOException.class, () -> new MultiThreadedDownloader(2)
                    .download(server.url(), directory.resolve("error.iso"), null));
        }
    }

    @Test
    void resumeRejectsDifferentRemoteSizeOrMissingPartialFile() throws Exception {
        long total = MultiThreadedDownloader.CHUNK_SIZE_BYTES + DATA.length;
        try (TestServer server = new TestServer(Mode.VALID, total)) {
            Path file = directory.resolve("partial.iso");
            try (RandomAccessFile partial = new RandomAccessFile(file.toFile(), "rw")) {
                partial.setLength(total);
                partial.writeByte(42);
            }
            assertThrows(IOException.class, () -> new MultiThreadedDownloader(2)
                    .download(server.url(), file, null, Set.of(0), total - 1));
            assertThrows(IOException.class, () -> new MultiThreadedDownloader(2)
                    .download(server.url(), directory.resolve("missing.iso"), null, Set.of(0), total));

            AtomicLong received = new AtomicLong();
            new MultiThreadedDownloader(2).download(server.url(), file,
                    (bytes, ignored) -> received.set(bytes), Set.of(0), total);
            assertEquals(total, received.get());
            try (RandomAccessFile partial = new RandomAccessFile(file.toFile(), "r")) {
                assertEquals(42, partial.readUnsignedByte());
                partial.seek(MultiThreadedDownloader.CHUNK_SIZE_BYTES);
                byte[] tail = new byte[DATA.length];
                partial.readFully(tail);
                assertArrayEquals(DATA, tail);
            }
        }
        try (TestServer server = new TestServer(Mode.NO_RANGE, total)) {
            Path file = directory.resolve("partial.iso");
            assertThrows(IOException.class, () -> new MultiThreadedDownloader(2)
                    .download(server.url(), file, null, Set.of(0), total));
            assertEquals(total, Files.size(file));
        }
    }

    @Test
    void cancelStopsBlockedDownload() throws Exception {
        for (Mode mode : new Mode[]{Mode.STALL, Mode.STALL_SINGLE}) {
            try (TestServer server = new TestServer(mode, DATA.length)) {
                MultiThreadedDownloader downloader = new MultiThreadedDownloader(2);
                AtomicReference<Throwable> result = new AtomicReference<>();
                Thread worker = Thread.ofVirtual().start(() -> {
                    try {
                        downloader.download(server.url(), directory.resolve(mode + ".iso"), null);
                    } catch (Exception e) {
                        result.set(e);
                    }
                });
                assertTrue(server.streamStarted.await(5, TimeUnit.SECONDS));
                assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
                    downloader.cancel();
                    worker.join();
                });
                assertInstanceOf(InterruptedException.class, result.get());
            }
        }
    }

    private enum Mode {
        VALID, IGNORED_RANGE, WRONG_RANGE, SHORT, LONG, NO_RANGE, SINGLE_ERROR, STALL, STALL_SINGLE
    }

    private static final class TestServer implements AutoCloseable {
        private final ServerSocket server;
        private final Thread acceptThread;
        private final Mode mode;
        private final long total;
        private final CountDownLatch streamStarted = new CountDownLatch(1);
        private final CountDownLatch releaseStream = new CountDownLatch(1);

        TestServer(Mode mode, long total) throws IOException {
            this.mode = mode;
            this.total = total;
            server = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
            acceptThread = Thread.ofVirtual().start(() -> {
                while (!server.isClosed()) {
                    try {
                        Socket socket = server.accept();
                        Thread.ofVirtual().start(() -> respond(socket));
                    } catch (IOException e) {
                        if (!server.isClosed()) throw new IllegalStateException(e);
                    }
                }
            });
        }

        String url() {
            return "http://localhost:" + server.getLocalPort() + "/test.iso";
        }

        private void respond(Socket socket) {
            try (socket;
                 var reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII));
                 OutputStream out = socket.getOutputStream()) {
                String request = reader.readLine();
                if (request == null) return;
                String range = "";
                for (String line; (line = reader.readLine()) != null && !line.isEmpty();) {
                    if (line.regionMatches(true, 0, "Range:", 0, 6)) range = line.substring(6).trim();
                }
                if (request.startsWith("HEAD ")) {
                    String acceptRanges = mode == Mode.NO_RANGE || mode == Mode.SINGLE_ERROR
                            || mode == Mode.STALL_SINGLE
                            ? "" : "Accept-Ranges: bytes\r\n";
                    write(out, "HTTP/1.1 200 OK\r\nContent-Length: " + total + "\r\n"
                            + acceptRanges + "Connection: close\r\n\r\n");
                    return;
                }
                if (mode == Mode.SINGLE_ERROR) {
                    write(out, "HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n");
                    return;
                }
                if (mode == Mode.STALL_SINGLE) {
                    write(out, "HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\nConnection: close\r\n\r\n");
                    out.flush();
                    streamStarted.countDown();
                    releaseStream.await();
                    return;
                }
                if (mode == Mode.IGNORED_RANGE || mode == Mode.NO_RANGE) {
                    write(out, "HTTP/1.1 200 OK\r\nContent-Length: " + DATA.length
                            + "\r\nConnection: close\r\n\r\n");
                    out.write(DATA);
                    return;
                }
                String expectedRange = "bytes=" + (total - DATA.length) + "-" + (total - 1);
                if (!expectedRange.equals(range)) throw new IOException("Unexpected range: " + range);
                String contentRange = mode == Mode.WRONG_RANGE
                        ? "bytes 1-" + DATA.length + "/" + total
                        : "bytes " + (total - DATA.length) + "-" + (total - 1) + "/" + total;
                write(out, "HTTP/1.1 206 Partial Content\r\nContent-Range: " + contentRange
                        + "\r\nTransfer-Encoding: chunked\r\nConnection: close\r\n\r\n");
                if (mode == Mode.STALL) {
                    out.flush();
                    streamStarted.countDown();
                    releaseStream.await();
                    return;
                }
                int length = mode == Mode.SHORT ? DATA.length - 1 : DATA.length;
                write(out, Integer.toHexString(mode == Mode.LONG ? length + 1 : length) + "\r\n");
                out.write(DATA, 0, length);
                if (mode == Mode.LONG) out.write('x');
                write(out, "\r\n0\r\n\r\n");
            } catch (IOException e) {
                // The client may close a rejected response before the body is sent.
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }

        private static void write(OutputStream out, String text) throws IOException {
            out.write(text.getBytes(StandardCharsets.US_ASCII));
        }

        @Override
        public void close() throws Exception {
            releaseStream.countDown();
            server.close();
            acceptThread.join();
        }
    }
}
