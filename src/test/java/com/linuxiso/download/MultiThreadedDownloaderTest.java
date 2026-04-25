package com.linuxiso.download;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class MultiThreadedDownloaderTest {

    private final MultiThreadedDownloader downloader = new MultiThreadedDownloader(4);

    @Test
    void splitIntoChunks_producesCorrectBoundaries() throws Exception {
        // Access via reflection since splitIntoChunks is private
        var method = MultiThreadedDownloader.class
                .getDeclaredMethod("splitIntoChunks", long.class, int.class);
        method.setAccessible(true);

        @SuppressWarnings("unchecked")
        List<DownloadChunk> chunks = (List<DownloadChunk>) method.invoke(downloader, 100L, 4);

        assertEquals(4, chunks.size());
        assertEquals(0,  chunks.get(0).getStartByte());
        assertEquals(24, chunks.get(0).getEndByte());
        assertEquals(25, chunks.get(1).getStartByte());
        assertEquals(99, chunks.get(3).getEndByte(), "Last chunk must reach end of file");
    }

    @Test
    void chunkSize_isConsistent() throws Exception {
        var method = MultiThreadedDownloader.class
                .getDeclaredMethod("splitIntoChunks", long.class, int.class);
        method.setAccessible(true);

        @SuppressWarnings("unchecked")
        List<DownloadChunk> chunks = (List<DownloadChunk>) method.invoke(downloader, 1000L, 4);

        long totalCovered = chunks.stream().mapToLong(DownloadChunk::getSize).sum();
        assertEquals(1000L, totalCovered, "Chunks must cover the entire file exactly");
    }
}
