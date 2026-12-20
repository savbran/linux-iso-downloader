package com.linuxiso.ui;

import com.linuxiso.download.MultiThreadedDownloader;
import com.linuxiso.model.Distro;
import com.linuxiso.model.IsoFile;
import javafx.beans.property.DoubleProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;

import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * One entry of the downloads list: an ISO being (or waiting to be) downloaded to a destination.
 * Properties must only be modified on the JavaFX Application Thread.
 */
final class DownloadJob {

    enum State { QUEUED, RUNNING, VERIFYING, COMPLETED, FAILED, CANCELLED }

    private final Distro distro;
    private final IsoFile iso;
    private final Path    destination;
    private final boolean resume;

    private final ObjectProperty<State> state    = new SimpleObjectProperty<>(State.QUEUED);
    private final DoubleProperty        progress = new SimpleDoubleProperty(0);
    private final StringProperty        message  = new SimpleStringProperty("Queued");

    /** Set when the job starts; used for cancellation. */
    volatile MultiThreadedDownloader downloader;
    /** Set by the user before or during the download. */
    volatile boolean cancelRequested;

    // Progress throttling: worker threads publish the latest values; the FX thread consumes them.
    final AtomicLong    latestBytes   = new AtomicLong();
    final AtomicLong    latestTotal   = new AtomicLong(-1);
    final AtomicBoolean uiUpdatePending = new AtomicBoolean();
    private long rateSampleNanos;
    private long rateSampleBytes;
    private double bytesPerSecond = -1;

    DownloadJob(Distro distro, IsoFile iso, Path destination, boolean resume) {
        this.distro      = distro;
        this.iso         = iso;
        this.destination = destination;
        this.resume      = resume;
    }

    Distro  distro()      { return distro; }
    IsoFile iso()         { return iso; }
    Path    destination() { return destination; }
    boolean resume()      { return resume; }

    State getState()                       { return state.get(); }
    void  setState(State s)                { state.set(s); }
    ObjectProperty<State> stateProperty()  { return state; }

    DoubleProperty progressProperty() { return progress; }
    StringProperty messageProperty()  { return message; }

    double updateTransferRate(long bytes, long nowNanos) {
        if (rateSampleNanos == 0) {
            rateSampleNanos = nowNanos;
            rateSampleBytes = bytes;
        } else if (nowNanos - rateSampleNanos >= 1_000_000_000L) {
            bytesPerSecond = (bytes - rateSampleBytes) * 1_000_000_000.0
                    / (nowNanos - rateSampleNanos);
            rateSampleNanos = nowNanos;
            rateSampleBytes = bytes;
        }
        return bytesPerSecond;
    }

    boolean isActive() {
        State s = state.get();
        return s == State.QUEUED || s == State.RUNNING || s == State.VERIFYING;
    }
}
