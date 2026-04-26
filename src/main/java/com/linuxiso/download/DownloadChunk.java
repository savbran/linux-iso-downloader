package com.linuxiso.download;

/**
 * Represents a single byte-range chunk of a multi-threaded download.
 */
public class DownloadChunk {

    private final int index;
    private final long startByte;
    private final long endByte;

    public DownloadChunk(int index, long startByte, long endByte) {
        this.index = index;
        this.startByte = startByte;
        this.endByte = endByte;
    }

    public int getIndex() {
        return index;
    }

    public long getStartByte() {
        return startByte;
    }

    public long getEndByte() {
        return endByte;
    }

    public long getSize() {
        return endByte - startByte + 1;
    }
}
