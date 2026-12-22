package com.linuxiso.ui;

import com.linuxiso.download.DownloadChunk;
import com.linuxiso.download.DownloadProgressFile;
import com.linuxiso.download.MultiThreadedDownloader;
import com.linuxiso.download.ChecksumVerifier;
import com.linuxiso.model.Checksum;
import com.linuxiso.model.Distro;
import com.linuxiso.model.IsoFile;
import com.linuxiso.service.DistroService;
import com.linuxiso.service.impl.*;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.concurrent.Task;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.image.ImageView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Rectangle;
import javafx.stage.DirectoryChooser;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.prefs.Preferences;

public class MainController {

    // ── FXML fields ──────────────────────────────────────────────────────────
    @FXML private ListView<Distro>             distroListView;
    @FXML private TableView<IsoFile>           isoTableView;
    @FXML private TableColumn<IsoFile, String> nameColumn;
    @FXML private TableColumn<IsoFile, String> sizeColumn;
    @FXML private ProgressBar                  downloadProgress;
    @FXML private Circle                       statusIndicator;
    @FXML private Label                        statusLabel;
    @FXML private Label                        mirrorStatusLabel;
    @FXML private Button                       downloadButton;
    @FXML private HBox                         downloadsSection;
    @FXML private Label                        downloadsSummaryLabel;
    @FXML private ListView<DownloadJob>        downloadsListView;
    @FXML private StackPane                   titleBanner;
    @FXML private ImageView                   titleBackground;

    // ── Services & prefs ─────────────────────────────────────────────────────
    private final Map<Distro, DistroService> services = new EnumMap<>(Distro.class);
    private final FedoraService fedoraService = new FedoraService();
    private final LinuxMintService linuxMintService = new LinuxMintService();
    private final Preferences prefs = Preferences.userNodeForPackage(MainController.class);
    private static final String PREF_LAST_DIR = "lastDownloadDir";
    private boolean choosingMirror;

    // ── Parallel downloads ───────────────────────────────────────────────────
    /** Maximum number of ISOs downloaded at the same time; further requests wait in the queue. */
    static final int MAX_PARALLEL_DOWNLOADS = 3;
    /** HTTP connections per ISO: MAX_PARALLEL_DOWNLOADS × this = max connections overall. */
    static final int THREADS_PER_DOWNLOAD   = 4;

    /** Display order and FIFO queue, used only on the FX thread. */
    private final DownloadQueue downloadQueue = new DownloadQueue();
    private final ObservableList<DownloadJob> jobs = downloadQueue.jobs();

    // ─────────────────────────────────────────────────────────────────────────

    @FXML
    public void initialize() {
        configureTitleBanner();
        services.put(Distro.CACHYOS,    new CachyOSService());
        services.put(Distro.DEBIAN,     new DebianService());
        services.put(Distro.FEDORA,     fedoraService);
        services.put(Distro.LINUX_MINT, linuxMintService);
        services.put(Distro.UBUNTU,     new UbuntuService());
        services.put(Distro.ZORIN_OS,   new ZorinOSService());

        distroListView.setItems(FXCollections.observableArrayList(Distro.values()));
        distroListView.getSelectionModel().selectedItemProperty()
                .addListener((obs, old, selected) -> {
                    if (selected != null) loadIsos(selected);
                });

        nameColumn.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getName()));
        sizeColumn.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getFormattedSize()));

        isoTableView.getSelectionModel().selectedItemProperty()
                .addListener((obs, old, sel) -> {
                    downloadButton.setDisable(sel == null || choosingMirror);
                    refreshProgressForSelection(sel);
                });

        isoTableView.setOnMouseClicked(event -> {
            if (event.getClickCount() == 2
                    && isoTableView.getSelectionModel().getSelectedItem() != null) {
                onDownloadClicked();
            }
        });

        // Right-click context menu: "Remove file"
        ContextMenu contextMenu = new ContextMenu();
        MenuItem removeItem = new MenuItem("🗑  Remove file");
        removeItem.setOnAction(e -> onRemoveSelectedIso());
        contextMenu.getItems().add(removeItem);

        isoTableView.setOnContextMenuRequested(event -> {
            IsoFile sel = isoTableView.getSelectionModel().getSelectedItem();
            if (sel == null) { contextMenu.hide(); return; }
            String lastDir = prefs.get(PREF_LAST_DIR, null);
            if (lastDir == null) { contextMenu.hide(); return; }
            Path isoPath = Path.of(lastDir).resolve(sel.getName());
            if (Files.exists(isoPath) && findActiveJob(isoPath).isEmpty()) {
                contextMenu.show(isoTableView, event.getScreenX(), event.getScreenY());
            } else {
                contextMenu.hide();
            }
            event.consume();
        });

        downloadsListView.setItems(jobs);
        downloadsListView.setCellFactory(lv -> new DownloadJobCell());
        mirrorStatusLabel.visibleProperty().bind(mirrorStatusLabel.textProperty().isNotEmpty());
        mirrorStatusLabel.managedProperty().bind(mirrorStatusLabel.visibleProperty());
        updateDownloadsUI();
    }

    private void configureTitleBanner() {
        double aspectRatio = titleBackground.getImage().getWidth() / titleBackground.getImage().getHeight();
        titleBackground.fitWidthProperty().bind(Bindings.max(
                titleBanner.widthProperty(), titleBanner.heightProperty().multiply(aspectRatio)));
        titleBackground.layoutXProperty().bind(
                titleBanner.widthProperty().subtract(titleBackground.fitWidthProperty()).divide(2));
        titleBackground.layoutYProperty().bind(titleBanner.heightProperty()
                .subtract(titleBackground.fitWidthProperty().divide(aspectRatio)).divide(2));
        Rectangle clip = new Rectangle();
        clip.widthProperty().bind(titleBanner.widthProperty());
        clip.heightProperty().bind(titleBanner.heightProperty());
        titleBanner.setClip(clip);
    }

    // ── Progress refresh (bottom status bar = selected ISO) ──────────────────

    private void refreshProgressForSelection(IsoFile iso) {
        if (iso == null) {
            downloadProgress.setProgress(0);
            statusLabel.setText("");
            setStatusLight(null);
            return;
        }
        String lastDir = prefs.get(PREF_LAST_DIR, null);
        if (lastDir == null) {
            statusLabel.setText("Select a download folder to see the status.");
            setStatusLight(null);
            return;
        }

        Path candidate = Path.of(lastDir).resolve(iso.getName());
        Optional<DownloadJob> active = findActiveJob(candidate);
        if (active.isPresent()) {
            DownloadJob job = active.get();
            downloadProgress.setProgress(Math.max(0, job.progressProperty().get()));
            setStatusLight(null);
            statusLabel.setText(switch (job.getState()) {
                case RUNNING -> "⬇  Download in progress — see the downloads list.";
                case VERIFYING -> "🔍  Verifying checksum — see the downloads list.";
                default -> "⏳  Queued — see the downloads list.";
            });
            return;
        }

        DownloadProgressFile.load(candidate).ifPresentOrElse(state -> {
            boolean sameIso = sameIso(distroListView.getSelectionModel().getSelectedItem(),
                    state.url(), iso.getUrl());
            if (!sameIso) {
                downloadProgress.setProgress(0);
                statusLabel.setText("");
                setStatusLight(null);
                return;
            }
            long already = computeAlreadyDownloaded(state.completedChunks(), state.totalBytes());
            double pct   = (double) already / state.totalBytes();
            downloadProgress.setProgress(pct);
            setStatusLight(Color.GOLD);
            statusLabel.setText("Partially downloaded: " + formatBytes(already)
                    + " / " + formatBytes(state.totalBytes())
                    + " (" + String.format("%.1f", pct * 100) + "%)");
        }, () -> {
            if (Files.exists(candidate) && !Files.exists(DownloadProgressFile.progressPath(candidate))) {
                try {
                    long actualSize = Files.size(candidate);
                    downloadProgress.setProgress(1.0);
                    setStatusLight(Color.LIMEGREEN);
                    statusLabel.setText("File already exists: " + candidate.getFileName()
                            + "  (" + formatBytes(actualSize) + ")");
                } catch (Exception e) {
                    downloadProgress.setProgress(1.0);
                    setStatusLight(Color.RED);
                    statusLabel.setText("Error reading file: " + candidate.getFileName());
                }
            } else {
                downloadProgress.setProgress(0);
                statusLabel.setText("");
                setStatusLight(null);
            }
        });
    }

    private void refreshSelectionIfShowing(Path destination) {
        IsoFile sel = isoTableView.getSelectionModel().getSelectedItem();
        if (sel != null && sel.getName().equals(destination.getFileName().toString())) {
            refreshProgressForSelection(sel);
        }
    }

    // ── ISO list loading ──────────────────────────────────────────────────────

    private void loadIsos(Distro distro) {
        statusLabel.setText("Fetching ISO list for " + distro.getDisplayName() + "…");
        setStatusLight(null);
        isoTableView.setItems(FXCollections.emptyObservableList());
        downloadButton.setDisable(true);

        Task<List<IsoFile>> task = new Task<>() {
            @Override protected List<IsoFile> call() throws Exception {
                return services.get(distro).fetchAvailableIsos();
            }
        };
        task.setOnSucceeded(e -> {
            isoTableView.setItems(FXCollections.observableArrayList(task.getValue()));
            statusLabel.setText("Found " + task.getValue().size() + " ISO(s) for " + distro.getDisplayName());
        });
        task.setOnFailed(e -> statusLabel.setText("Failed to fetch ISOs: " + task.getException().getMessage()));
        Thread.ofVirtual().start(task);
    }

    // ── Download entry point ──────────────────────────────────────────────────

    @FXML
    private void onDownloadClicked() {
        if (choosingMirror) return;
        IsoFile selected = isoTableView.getSelectionModel().getSelectedItem();
        Distro distro = distroListView.getSelectionModel().getSelectedItem();
        if (selected == null || distro == null) return;

        DirectoryChooser chooser = new DirectoryChooser();
        chooser.setTitle("Select download folder");
        String lastDir = prefs.get(PREF_LAST_DIR, null);
        if (lastDir != null) {
            File lastDirFile = new File(lastDir);
            if (lastDirFile.isDirectory()) chooser.setInitialDirectory(lastDirFile);
        }
        File dir = chooser.showDialog(downloadButton.getScene().getWindow());
        if (dir == null) return;
        prefs.put(PREF_LAST_DIR, dir.getAbsolutePath());

        Path destination = dir.toPath().resolve(selected.getName());

        // Two writers on the same file would corrupt it.
        if (findActiveJob(destination).isPresent()) {
            setStatusLight(Color.GOLD);
            statusLabel.setText("⚠  " + selected.getName() + " is already downloading or queued.");
            return;
        }

        if (distro == Distro.FEDORA || distro == Distro.LINUX_MINT) {
            chooseMirror(selected, distro, destination);
        } else {
            prepareDownload(selected, distro, destination);
        }
    }

    private record MirrorChoice(String url, String label) {
        @Override public String toString() { return label; }
    }

    private static boolean sameIso(Distro distro, String first, String second) {
        if (first.equals(second)) return true;
        if (distro == Distro.FEDORA) return FedoraService.sameReleaseIso(first, second);
        if (distro == Distro.LINUX_MINT) return LinuxMintService.sameReleaseIso(first, second);
        return false;
    }

    private void chooseMirror(IsoFile selected, Distro distro, Path destination) {
        choosingMirror = true;
        downloadButton.setDisable(true);
        mirrorStatusLabel.setText("Finding and measuring " + distro.getDisplayName() + " mirrors…");

        Optional<String> partialUrl = DownloadProgressFile.load(destination)
                .map(DownloadProgressFile.ProgressState::url)
                .filter(url -> sameIso(distro, selected.getUrl(), url));
        String savedUrl = partialUrl.orElse(selected.getUrl());
        Task<List<MirrorBenchmark.Result>> task = new Task<>() {
            @Override protected List<MirrorBenchmark.Result> call() throws Exception {
                List<String> urls = new ArrayList<>(distro == Distro.FEDORA
                        ? fedoraService.fetchMirrors(selected) : linuxMintService.fetchMirrors(selected));
                if (distro == Distro.LINUX_MINT) Collections.shuffle(urls);
                urls.remove(savedUrl);
                urls.addFirst(savedUrl);
                return MirrorBenchmark.rank(urls);
            }
        };
        task.setOnSucceeded(e -> {
            List<MirrorBenchmark.Result> results = task.getValue();
            boolean measured = results.stream().anyMatch(MirrorBenchmark.Result::measured);
            List<MirrorChoice> choices = results.stream()
                    .map(result -> new MirrorChoice(result.url(), URI.create(result.url()).getHost()
                            + (result.measured()
                            ? String.format(Locale.ROOT, " (%.2f MB/s)", result.bytesPerSecond() / 1_000_000)
                            : " (speed unavailable)")
                            + (partialUrl.filter(result.url()::equals).isPresent()
                            ? " (resume available)" : "")))
                    .toList();
            MirrorChoice initial = measured ? choices.getFirst()
                    : choices.stream().filter(c -> c.url().equals(savedUrl)).findFirst().orElseThrow();
            ChoiceDialog<MirrorChoice> dialog = new ChoiceDialog<>(initial, choices);
            dialog.initOwner(downloadButton.getScene().getWindow());
            dialog.setTitle(distro.getDisplayName() + " mirrors");
            dialog.setHeaderText("Choose a mirror for " + selected.getName());
            dialog.setContentText((measured ? "Speed estimated from a short sample."
                    : "Unable to measure mirror speeds.")
                    + "\nChanging mirrors requires restarting the download:");
            mirrorStatusLabel.setText("Selecting a " + distro.getDisplayName() + " mirror…");
            Optional<MirrorChoice> choice;
            try {
                choice = dialog.showAndWait();
            } finally {
                finishMirrorLookup(selected);
            }
            choice.ifPresent(mirror ->
                    prepareDownload(withMirror(selected, mirror.url()), distro, destination));
        });
        task.setOnFailed(e -> {
            Alert alert = new Alert(Alert.AlertType.CONFIRMATION);
            alert.initOwner(downloadButton.getScene().getWindow());
            alert.setTitle(distro.getDisplayName() + " mirrors");
            alert.setHeaderText("Unable to retrieve the mirror list.");
            alert.setContentText(task.getException().getMessage());
            ButtonType previous = new ButtonType("Use previous mirror");
            ButtonType current = new ButtonType("Use current mirror");
            if (partialUrl.isPresent() && !savedUrl.equals(selected.getUrl())) {
                alert.getButtonTypes().setAll(previous, current, ButtonType.CANCEL);
            } else {
                alert.getButtonTypes().setAll(current, ButtonType.CANCEL);
            }
            mirrorStatusLabel.setText("Selecting a " + distro.getDisplayName() + " mirror…");
            ButtonType choice;
            try {
                choice = alert.showAndWait().orElse(ButtonType.CANCEL);
            } finally {
                finishMirrorLookup(selected);
            }
            if (choice == previous) {
                prepareDownload(withMirror(selected, savedUrl), distro, destination);
            } else if (choice == current) {
                prepareDownload(selected, distro, destination);
            }
        });
        Thread.ofVirtual().start(task);
    }

    private static IsoFile withMirror(IsoFile iso, String url) {
        return new IsoFile(iso.getName(), url, iso.getSizeBytes(),
                iso.getChecksum(), iso.getChecksumAlgorithm());
    }

    private void finishMirrorLookup(IsoFile selected) {
        choosingMirror = false;
        mirrorStatusLabel.setText("");
        downloadButton.setDisable(isoTableView.getSelectionModel().getSelectedItem() == null);
        if (isoTableView.getSelectionModel().getSelectedItem() == selected) {
            refreshProgressForSelection(selected);
        }
    }

    private void prepareDownload(IsoFile selected, Distro distro, Path destination) {
        if (findActiveJob(destination).isPresent()) {
            setStatusLight(Color.GOLD);
            statusLabel.setText("⚠  " + selected.getName() + " is already downloading or queued.");
            return;
        }

        boolean resume = false;
        Optional<DownloadProgressFile.ProgressState> existing = DownloadProgressFile.load(destination);
        if (existing.isPresent() && existing.get().url().equals(selected.getUrl())) {
            DownloadProgressFile.ProgressState state = existing.get();
            long alreadyBytes = computeAlreadyDownloaded(state.completedChunks(), state.totalBytes());

            Alert alert = new Alert(Alert.AlertType.CONFIRMATION);
            alert.setTitle("Resume available");
            alert.setHeaderText("Partial download found for: " + selected.getName());
            alert.setContentText("Downloaded: " + formatBytes(alreadyBytes)
                    + " of " + formatBytes(state.totalBytes())
                    + ".\n\nResume or start over?");
            ButtonType resumeBtn = new ButtonType("▶  Resume");
            ButtonType freshBtn  = new ButtonType("⬇  Restart");
            alert.getButtonTypes().setAll(resumeBtn, freshBtn, ButtonType.CANCEL);
            Optional<ButtonType> choice = alert.showAndWait();
            if (choice.isEmpty() || choice.get() == ButtonType.CANCEL) return;
            if (choice.get() == resumeBtn) resume = true;
            else DownloadProgressFile.delete(destination);

        } else if (Files.exists(destination)) {
            try {
                long actualSize = Files.size(destination);
                Alert alert = new Alert(Alert.AlertType.CONFIRMATION);
                alert.setTitle("File already exists");
                alert.setHeaderText(selected.getName() + " already exists (" + formatBytes(actualSize) + ")");
                alert.setContentText("Overwrite it and download it again?");
                ButtonType overwriteBtn = new ButtonType("⬇  Download again");
                alert.getButtonTypes().setAll(overwriteBtn, ButtonType.CANCEL);
                Optional<ButtonType> choice = alert.showAndWait();
                if (choice.isEmpty() || choice.get() == ButtonType.CANCEL) return;
            } catch (Exception ignored) {}
        }

        // The dialogs may have taken a while: re-check in case of a concurrent request.
        if (findActiveJob(destination).isPresent()) return;

        enqueue(new DownloadJob(distro, selected, destination, resume));
    }

    // ── Job scheduling ────────────────────────────────────────────────────────

    private void enqueue(DownloadJob job) {
        downloadQueue.add(job);
        onEnqueued(job);
    }

    private void onEnqueued(DownloadJob job) {
        startQueuedJobs();
        if (job.getState() == DownloadJob.State.QUEUED) {
            statusLabel.setText("⏳  Added to queue: " + job.iso().getName()
                    + "  (max " + MAX_PARALLEL_DOWNLOADS + " concurrent downloads)");
        }
        refreshSelectionIfShowing(job.destination());
    }

    /** Starts queued jobs (FIFO) until {@link #MAX_PARALLEL_DOWNLOADS} are running. */
    private void startQueuedJobs() {
        long running = jobs.stream().filter(j -> j.getState() == DownloadJob.State.RUNNING).count();
        while (running < MAX_PARALLEL_DOWNLOADS) {
            DownloadJob job = downloadQueue.poll();
            if (job == null) break;
            startDownload(job);
            running++;
        }
        updateDownloadsUI();
    }

    private void startDownload(DownloadJob job) {
        String url  = job.iso().getUrl();
        Path   dest = job.destination();

        // Resume state is read now, not at enqueue time: it may have changed while queued.
        Set<Integer> skipChunks = Set.of();
        long resumeTotalBytes = -1;
        if (job.resume()) {
            Optional<DownloadProgressFile.ProgressState> state = DownloadProgressFile.load(dest)
                    .filter(s -> s.url().equals(url));
            if (state.isPresent()) {
                skipChunks = state.get().completedChunks();
                resumeTotalBytes = state.get().totalBytes();
            }
        }

        MultiThreadedDownloader downloader = new MultiThreadedDownloader(THREADS_PER_DOWNLOAD);
        job.downloader = downloader;
        job.setState(DownloadJob.State.RUNNING);
        job.progressProperty().set(-1);
        job.messageProperty().set(skipChunks.isEmpty() ? "Starting…" : "Resuming…");

        Runnable saveProgress = () -> {
            // Chunks of the same job complete on different worker threads.
            synchronized (job) {
                try {
                    DownloadProgressFile.save(dest, url,
                            downloader.getLastContentLength(),
                            THREADS_PER_DOWNLOAD,
                            new HashSet<>(downloader.getCompletedChunkIndices()));
                } catch (IOException e) {
                    throw new UncheckedIOException("Unable to save download progress", e);
                }
            }
        };
        downloader.setOnDownloadStarted(saveProgress);
        downloader.setOnChunkCompleted(saveProgress);

        final Set<Integer> finalSkip = skipChunks;
        final long finalResumeTotal = resumeTotalBytes;
        Task<Void> task = new Task<>() {
            @Override protected Void call() throws Exception {
                downloader.download(url, dest, (bytes, total) -> publishProgress(job, bytes, total),
                        finalSkip, finalResumeTotal);
                return null;
            }
        };

        task.setOnSucceeded(e -> {
            DownloadProgressFile.delete(dest);
            job.setState(DownloadJob.State.VERIFYING);
            job.progressProperty().set(1.0);
            job.messageProperty().set("🔍  Verifying checksum…");
            onJobFinished(job);
            verifyDownload(job, services.get(job.distro()));
        });

        task.setOnFailed(e -> {
            Throwable ex = task.getException();
            if (job.cancelRequested || downloader.isCancelled()) {
                job.setState(DownloadJob.State.CANCELLED);
                job.messageProperty().set("⏸  Paused");
            } else {
                job.setState(DownloadJob.State.FAILED);
                job.messageProperty().set("❌  " + ex.getMessage());
            }
            if (job.progressProperty().get() < 0) job.progressProperty().set(0);
            onJobFinished(job);
        });

        // A cancel may have arrived between scheduling and now.
        if (job.cancelRequested) downloader.cancel();
        Thread.ofVirtual().start(task);
    }

    private void verifyDownload(DownloadJob job, DistroService service) {
        Thread.ofVirtual().start(() -> {
            try {
                Optional<Checksum> checksum = Optional.ofNullable(job.iso().getChecksum())
                        .map(value -> new Checksum(job.iso().getChecksumAlgorithm(), value));
                if (checksum.isEmpty()) checksum = service.fetchChecksum(job.iso());
                if (checksum.isEmpty()) {
                    finishVerification(job, DownloadJob.State.COMPLETED, "⚠  Checksum unavailable");
                    return;
                }

                Checksum expected = checksum.get();
                if (ChecksumVerifier.verify(job.destination(), expected.value(), expected.algorithm())) {
                    finishVerification(job, DownloadJob.State.COMPLETED,
                            "✅  Completed · " + expected.algorithm() + " OK");
                } else {
                    finishVerification(job, DownloadJob.State.FAILED,
                            "❌  Checksum mismatch · " + expected.algorithm());
                }
            } catch (Exception e) {
                String detail = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                finishVerification(job, DownloadJob.State.FAILED, "❌  Checksum verification error: " + detail);
            }
        });
    }

    private void finishVerification(DownloadJob job, DownloadJob.State state, String message) {
        Platform.runLater(() -> {
            job.setState(state);
            job.messageProperty().set(message);
            updateDownloadsUI();
            refreshSelectionIfShowing(job.destination());
        });
    }

    /**
     * Called from worker threads for every buffer written. Only the latest value is kept and at most
     * one UI update is pending per job, so N parallel downloads can't flood the FX thread.
     */
    private void publishProgress(DownloadJob job, long bytes, long total) {
        job.latestBytes.set(bytes);
        job.latestTotal.set(total);
        if (job.uiUpdatePending.compareAndSet(false, true)) {
            Platform.runLater(() -> {
                job.uiUpdatePending.set(false);
                if (job.getState() != DownloadJob.State.RUNNING || job.cancelRequested) return;
                long b = job.latestBytes.get();
                long t = job.latestTotal.get();
                double bytesPerSecond = job.updateTransferRate(b, System.nanoTime());
                String speed = bytesPerSecond >= 0
                        ? String.format(" · %.2f MB/s", bytesPerSecond / 1_000_000.0)
                        : "";
                job.messageProperty().set(formatBytes(b) + (t > 0 ? " / " + formatBytes(t) : "") + speed);
                if (t > 0) job.progressProperty().set((double) b / t);
            });
        }
    }

    private void onJobFinished(DownloadJob job) {
        startQueuedJobs();
        refreshSelectionIfShowing(job.destination());
    }

    // ── Per-job actions (buttons in the downloads list) ──────────────────────

    private void cancelJob(DownloadJob job) {
        job.cancelRequested = true;
        if (job.getState() == DownloadJob.State.QUEUED) {
            downloadQueue.remove(job);
            updateDownloadsUI();
            refreshSelectionIfShowing(job.destination());
        } else if (job.downloader != null) {
            job.messageProperty().set("Pausing…");
            job.downloader.cancel();
        }
    }

    private void retryJob(DownloadJob job) {
        if (findActiveJob(job.destination()).isPresent()) return;
        onEnqueued(downloadQueue.retry(job));
    }

    private void removeJob(DownloadJob job) {
        if (job.isActive()) return;
        downloadQueue.remove(job);
        updateDownloadsUI();
    }

    @FXML
    private void onClearQueueClicked() {
        downloadQueue.clearQueued();
        updateDownloadsUI();
        statusLabel.setText("Queue cleared.");
    }

    @FXML
    private void onClearFinishedClicked() {
        downloadQueue.clearFinished();
        updateDownloadsUI();
    }

    /** Cancels every running download; called when the window is closed. */
    public void shutdown() {
        for (DownloadJob job : jobs) {
            job.cancelRequested = true;
            if (job.downloader != null) job.downloader.cancel();
        }
    }

    private Optional<DownloadJob> findActiveJob(Path destination) {
        Path normalized = destination.toAbsolutePath().normalize();
        return jobs.stream()
                .filter(DownloadJob::isActive)
                .filter(j -> j.destination().toAbsolutePath().normalize().equals(normalized))
                .findFirst();
    }

    private void updateDownloadsUI() {
        long running = jobs.stream().filter(j -> j.getState() == DownloadJob.State.RUNNING).count();
        long queued  = jobs.stream().filter(j -> j.getState() == DownloadJob.State.QUEUED).count();
        long verifying = jobs.stream().filter(j -> j.getState() == DownloadJob.State.VERIFYING).count();
        downloadsSummaryLabel.setText("📥  Downloads: " + running + " running, " + verifying
                + " verifying, " + queued + " queued"
                + "  (max " + MAX_PARALLEL_DOWNLOADS + " concurrent)");
        boolean visible = !jobs.isEmpty();
        downloadsSection.setVisible(visible);
        downloadsSection.setManaged(visible);
        downloadsListView.setVisible(visible);
        downloadsListView.setManaged(visible);
    }

    /** Row of the downloads list: name, progress bar, status text and action buttons. */
    private final class DownloadJobCell extends ListCell<DownloadJob> {
        private static final String BAR_DEFAULT_COLOR   = "#FF7E00";
        private static final String BAR_COMPLETED_COLOR = "#2e9e44"; // green
        private final Label       name     = new Label();
        private final ProgressBar bar      = new ProgressBar();
        private final Label       message  = new Label();
        private final Button      cancel   = new Button("⏹");
        private final Button      retry    = new Button("↻");
        private final Button      remove   = new Button("✖");
        private final HBox        root;
        private final javafx.beans.value.ChangeListener<DownloadJob.State> stateListener =
                (obs, o, n) -> { if (getItem() != null) updateButtons(getItem()); };
        private DownloadJob observed;

        DownloadJobCell() {
            bar.setMaxWidth(Double.MAX_VALUE);
            message.setMinWidth(220);
            cancel.setTooltip(new Tooltip("Cancel"));
            retry.setTooltip(new Tooltip("Resume"));
            remove.setTooltip(new Tooltip("Remove from list"));
            VBox left = new VBox(2, name, bar);
            HBox.setHgrow(left, Priority.ALWAYS);
            root = new HBox(8, left, message, cancel, retry, remove);
            root.setAlignment(Pos.CENTER_LEFT);
        }

        @Override
        protected void updateItem(DownloadJob job, boolean empty) {
            super.updateItem(job, empty);
            bar.progressProperty().unbind();
            message.textProperty().unbind();
            if (observed != null) observed.stateProperty().removeListener(stateListener);
            observed = null;
            if (empty || job == null) {
                setGraphic(null);
                return;
            }
            name.setText(job.iso().getName());
            bar.progressProperty().bind(job.progressProperty());
            message.textProperty().bind(job.messageProperty());
            cancel.setOnAction(e -> cancelJob(job));
            retry.setOnAction(e -> retryJob(job));
            remove.setOnAction(e -> removeJob(job));
            updateButtons(job);
            observed = job;
            job.stateProperty().addListener(stateListener);
            setGraphic(root);
        }

        private void updateButtons(DownloadJob job) {
            boolean active   = job.isActive();
            boolean running  = job.getState() == DownloadJob.State.RUNNING;
            boolean canRetry = job.getState() == DownloadJob.State.CANCELLED
                    || job.getState() == DownloadJob.State.FAILED;
            cancel.setText(running ? "⏸" : "⏹");
            cancel.getTooltip().setText(running ? "Pause" : "Cancel");
            cancel.setAccessibleText(running ? "Pause" : "Cancel");
            show(cancel, job.getState() == DownloadJob.State.QUEUED
                    || running);
            show(retry, canRetry);
            show(remove, !active);
            String barColor = job.getState() == DownloadJob.State.COMPLETED
                    ? BAR_COMPLETED_COLOR : BAR_DEFAULT_COLOR;
            bar.setStyle("-fx-accent: " + barColor + ";");
        }

        private static void show(Button b, boolean visible) {
            b.setVisible(visible);
            b.setManaged(visible);
        }
    }

    // ── Remove file ───────────────────────────────────────────────────────────

    private void onRemoveSelectedIso() {
        IsoFile sel = isoTableView.getSelectionModel().getSelectedItem();
        if (sel == null) return;
        String lastDir = prefs.get(PREF_LAST_DIR, null);
        if (lastDir == null) return;

        Path isoPath = Path.of(lastDir).resolve(sel.getName());
        if (findActiveJob(isoPath).isPresent()) return;
        try {
            Files.deleteIfExists(DownloadProgressFile.progressPath(isoPath));
            Files.deleteIfExists(isoPath);
        } catch (Exception e) {
            statusLabel.setText("Error removing file: " + e.getMessage());
            setStatusLight(Color.RED);
            return;
        }
        downloadProgress.setProgress(0);
        statusLabel.setText("");
        setStatusLight(null);
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private static long computeAlreadyDownloaded(Set<Integer> completed, long totalBytes) {
        return MultiThreadedDownloader.splitIntoChunks(totalBytes).stream()
                .filter(c -> completed.contains(c.getIndex()))
                .mapToLong(DownloadChunk::getSize)
                .sum();
    }

    private void setStatusLight(Color color) {
        if (color == null) {
            statusIndicator.setVisible(false);
            statusIndicator.setManaged(false);
        } else {
            statusIndicator.setFill(color);
            statusIndicator.setVisible(true);
            statusIndicator.setManaged(true);
        }
    }

    private static String formatBytes(long bytes) {
        if (bytes < 1024L * 1024L)           return (bytes / 1024) + " KB";
        if (bytes < 1024L * 1024L * 1024L)   return String.format("%.3f MB", bytes / (1024.0 * 1024.0));
        return String.format("%.3f GB", bytes / (1024.0 * 1024.0 * 1024.0));
    }
}
