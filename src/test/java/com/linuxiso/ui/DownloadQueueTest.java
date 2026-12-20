package com.linuxiso.ui;

import com.linuxiso.model.Distro;
import com.linuxiso.model.IsoFile;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DownloadQueueTest {
    @Test
    void retryKeepsDisplayPositionButJoinsEndOfFifoQueue() {
        DownloadQueue queue = new DownloadQueue();
        DownloadJob first = job("first");
        DownloadJob second = job("second");
        DownloadJob third = job("third");
        queue.add(first);
        queue.add(second);
        queue.add(third);

        assertSame(first, queue.poll());
        first.setState(DownloadJob.State.RUNNING);
        first.setState(DownloadJob.State.CANCELLED);
        assertEquals(List.of(first, second, third), queue.jobs());
        DownloadJob resumed = queue.retry(first);

        assertEquals(List.of(resumed, second, third), queue.jobs());
        assertTrue(resumed.resume());
        assertSame(second, queue.poll());
        assertSame(third, queue.poll());
        assertSame(resumed, queue.poll());
        assertNull(queue.poll());
    }

    @Test
    void removingAndClearingQueuedJobsAlsoClearsTheirPendingEntries() {
        DownloadQueue queue = new DownloadQueue();
        DownloadJob first = job("first");
        DownloadJob second = job("second");
        DownloadJob third = job("third");
        queue.add(first);
        queue.add(second);
        queue.add(third);
        queue.remove(second);
        assertSame(first, queue.poll());
        first.setState(DownloadJob.State.RUNNING);
        queue.clearQueued();
        assertEquals(List.of(first), queue.jobs());
        assertNull(queue.poll());
    }

    private static DownloadJob job(String name) {
        return new DownloadJob(Distro.DEBIAN,
                new IsoFile(name + ".iso", "https://example.com/" + name + ".iso", -1, null, null),
                Path.of(name + ".iso"), false);
    }
}
