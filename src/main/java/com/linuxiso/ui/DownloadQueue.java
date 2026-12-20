package com.linuxiso.ui;

import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

import java.util.ArrayDeque;
import java.util.Deque;

/** Keeps the display order independent from the FIFO order of pending downloads. */
final class DownloadQueue {
    private final ObservableList<DownloadJob> jobs = FXCollections.observableArrayList();
    private final Deque<DownloadJob> pending = new ArrayDeque<>();

    ObservableList<DownloadJob> jobs() {
        return jobs;
    }

    void add(DownloadJob job) {
        jobs.add(job);
        pending.addLast(job);
    }

    DownloadJob retry(DownloadJob job) {
        int index = jobs.indexOf(job);
        if (index < 0 || job.isActive()) throw new IllegalStateException("Cannot retry this download");
        DownloadJob retry = new DownloadJob(job.distro(), job.iso(), job.destination(), true);
        jobs.set(index, retry);
        pending.addLast(retry);
        return retry;
    }

    DownloadJob poll() {
        return pending.pollFirst();
    }

    void remove(DownloadJob job) {
        pending.remove(job);
        jobs.remove(job);
    }

    void clearQueued() {
        pending.clear();
        jobs.removeIf(job -> job.getState() == DownloadJob.State.QUEUED);
    }

    void clearFinished() {
        jobs.removeIf(job -> !job.isActive());
    }
}
