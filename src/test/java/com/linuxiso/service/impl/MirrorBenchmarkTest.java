package com.linuxiso.service.impl;

import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class MirrorBenchmarkTest {
    @Test
    void ranksMeasuredTransfersAndRejectsInvalidOrTruncatedRanges() throws Exception {
        try (SampleServer server = new SampleServer()) {
            String slow = server.url("slow");
            String fast = server.url("fast");
            String ignoredRange = server.url("ignored");
            String wrongRange = server.url("wrong");
            String truncated = server.url("truncated");

            List<MirrorBenchmark.Result> results = MirrorBenchmark.rank(
                    List.of(slow, ignoredRange, wrongRange, truncated, fast));

            assertEquals(fast, results.get(0).url());
            assertEquals(slow, results.get(1).url());
            assertTrue(results.get(1).measured());
            assertTrue(results.subList(2, 5).stream().noneMatch(MirrorBenchmark.Result::measured));
            assertTrue(server.validRequests.get());
        }
    }

    private static final class SampleServer implements AutoCloseable {
        private final ServerSocket server = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
        private final AtomicBoolean validRequests = new AtomicBoolean(true);
        private final Thread listener = Thread.ofVirtual().start(() -> {
            while (!server.isClosed()) {
                try {
                    Socket socket = server.accept();
                    Thread.ofVirtual().start(() -> respond(socket));
                } catch (IOException e) {
                    if (!server.isClosed()) throw new IllegalStateException(e);
                }
            }
        });

        SampleServer() throws IOException {}

        String url(String path) {
            return "http://localhost:" + server.getLocalPort() + "/" + path;
        }

        private void respond(Socket socket) {
            try (socket;
                 var reader = new BufferedReader(new InputStreamReader(socket.getInputStream(),
                         StandardCharsets.US_ASCII));
                 OutputStream out = socket.getOutputStream()) {
                String request = reader.readLine();
                boolean range = false;
                for (String line; (line = reader.readLine()) != null && !line.isEmpty();) {
                    if (line.equalsIgnoreCase("Range: bytes=0-262143")) range = true;
                }
                if (!range) validRequests.set(false);
                if (request.contains("/ignored ")) {
                    write(out, "HTTP/1.1 200 OK\r\nContent-Length: 0\r\nConnection: close\r\n\r\n");
                    return;
                }
                String contentRange = request.contains("/wrong ")
                        ? "bytes 1-262144/999999" : "bytes 0-262143/999999";
                int size = request.contains("/truncated ") ? 100 : 262144;
                write(out, "HTTP/1.1 206 Partial Content\r\nContent-Range: " + contentRange
                        + "\r\nContent-Length: " + size + "\r\nConnection: close\r\n\r\n");
                if (request.contains("/slow ")) Thread.sleep(300);
                out.write(new byte[size]);
            } catch (IOException _) {
                // The client closes rejected responses.
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }

        private static void write(OutputStream out, String text) throws IOException {
            out.write(text.getBytes(StandardCharsets.US_ASCII));
        }

        @Override public void close() throws Exception {
            server.close();
            listener.join();
        }
    }
}
