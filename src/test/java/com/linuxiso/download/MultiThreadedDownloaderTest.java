package com.linuxiso.download;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class MultiThreadedDownloaderTest {

    @Test
    void splitIntoChunks_producesCorrectBoundaries() {
        // 3 chunks of 50 MB + 1 smaller remainder
        long total = MultiThreadedDownloader.CHUNK_SIZE_BYTES * 3 + 1024;
        List<DownloadChunk> chunks = MultiThreadedDownloader.splitIntoChunks(total);

        assertEquals(4, chunks.size());
        assertEquals(0, chunks.getFirst().getStartByte());
        assertEquals(MultiThreadedDownloader.CHUNK_SIZE_BYTES - 1, chunks.getFirst().getEndByte());
        assertEquals(total - 1, chunks.getLast().getEndByte(),
                "Last chunk must reach end of file");
    }

    @Test
    void chunkSize_isConsistent() {
        long total = MultiThreadedDownloader.CHUNK_SIZE_BYTES * 5 + 999;
        List<DownloadChunk> chunks = MultiThreadedDownloader.splitIntoChunks(total);

        long totalCovered = chunks.stream().mapToLong(DownloadChunk::getSize).sum();
        assertEquals(total, totalCovered, "Chunks must cover the entire file exactly");
    }

    @Test
    void cancelBeforeDownload_abortsWithoutNetworkAccess() {
        MultiThreadedDownloader downloader = new MultiThreadedDownloader(2);
        downloader.cancel();

        // Port 9 is unreachable: without the early check this would fail with an IOException instead.
        assertThrows(InterruptedException.class, () ->
                downloader.download("http://127.0.0.1:9/test.iso", Path.of("unused.iso"), null));
        assertTrue(downloader.isCancelled());
    }
}
