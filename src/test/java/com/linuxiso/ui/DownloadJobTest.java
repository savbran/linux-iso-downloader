package com.linuxiso.ui;

import com.linuxiso.model.Distro;
import com.linuxiso.model.IsoFile;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DownloadJobTest {
    @Test
    void transferRateExcludesPreviouslyDownloadedBytes() {
        DownloadJob job = new DownloadJob(Distro.FEDORA,
                new IsoFile("test.iso", "https://example.com/test.iso", -1, null, null),
                Path.of("test.iso"), true);

        assertEquals(-1, job.updateTransferRate(3_000_000_000L, 1_000_000_000L));
        assertEquals(-1, job.updateTransferRate(3_000_500_000L, 1_500_000_000L));
        assertEquals(1_000_000, job.updateTransferRate(3_001_000_000L, 2_000_000_000L));
        assertEquals(1_000_000, job.updateTransferRate(3_003_000_000L, 4_000_000_000L));
    }
}
