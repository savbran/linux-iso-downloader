package com.linuxiso.model;

/**
 * Represents a downloadable ISO file discovered from a distribution mirror.
 */
public class IsoFile {

    private final String name;
    private final String url;
    private final long sizeBytes;   // -1 if unknown
    private final String checksum;  // may be null
    private final String checksumAlgorithm; // e.g. "SHA256", may be null

    public IsoFile(String name, String url, long sizeBytes,
                   String checksum, String checksumAlgorithm) {
        this.name = name;
        this.url = url;
        this.sizeBytes = sizeBytes;
        this.checksum = checksum;
        this.checksumAlgorithm = checksumAlgorithm;
    }

    public String getName() {
        return name;
    }

    public String getUrl() {
        return url;
    }

    public long getSizeBytes() {
        return sizeBytes;
    }

    public String getChecksum() {
        return checksum;
    }

    public String getChecksumAlgorithm() {
        return checksumAlgorithm;
    }

    /**
     * Human-readable size, e.g. "1.400 GB".
     */
    public String getFormattedSize() {
        if (sizeBytes < 0) return "Unknown";
        if (sizeBytes >= 1_073_741_824L)
            return String.format("%.3f GB", sizeBytes / 1_073_741_824.0);
        if (sizeBytes >= 1_048_576L)
            return String.format("%.3f MB", sizeBytes / 1_048_576.0);
        return String.format("%d KB", sizeBytes / 1024);
    }

    @Override
    public String toString() {
        return name;
    }
}
