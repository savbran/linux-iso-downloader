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
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.concurrent.Task;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.stage.DirectoryChooser;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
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
    @FXML private Button                       downloadButton;
    @FXML private HBox                         downloadsSection;
    @FXML private Label                        downloadsSummaryLabel;
    @FXML private ListView<DownloadJob>        downloadsListView;

    // ── Services & prefs ─────────────────────────────────────────────────────
    private final Map<Distro, DistroService> services = new EnumMap<>(Distro.class);
    private final Preferences prefs = Preferences.userNodeForPackage(MainController.class);
    private static final String PREF_LAST_DIR = "lastDownloadDir";

    // ── Parallel downloads ───────────────────────────────────────────────────
    /** Maximum number of ISOs downloaded at the same time; further requests wait in the queue. */
    static final int MAX_PARALLEL_DOWNLOADS = 3;
    /** HTTP connections per ISO: MAX_PARALLEL_DOWNLOADS × this = max connections overall. */
    static final int THREADS_PER_DOWNLOAD   = 4;

    /** All jobs in insertion order (queued, running and finished). FX thread only. */
    private final ObservableList<DownloadJob> jobs = FXCollections.observableArrayList();

    // ─────────────────────────────────────────────────────────────────────────

    @FXML
    public void initialize() {
        services.put(Distro.CACHYOS,    new CachyOSService());
        services.put(Distro.DEBIAN,     new DebianService());
        services.put(Distro.FEDORA,     new FedoraService());
        services.put(Distro.LINUX_MINT, new LinuxMintService());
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
                    downloadButton.setDisable(sel == null);
                    refreshProgressForSelection(sel);
                });

        isoTableView.setOnMouseClicked(event -> {
            if (event.getClickCount() == 2
                    && isoTableView.getSelectionModel().getSelectedItem() != null) {
                onDownloadClicked();
            }
        });

        // Right-click context menu: "Rimuovi file"
        ContextMenu contextMenu = new ContextMenu();
        MenuItem removeItem = new MenuItem("🗑  Rimuovi file");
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
        updateDownloadsUI();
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
            statusLabel.setText("Seleziona una cartella di download per vedere lo stato.");
            setStatusLight(null);
            return;
        }

        Path candidate = Path.of(lastDir).resolve(iso.getName());
        Optional<DownloadJob> active = findActiveJob(candidate);
        if (active.isPresent()) {
            DownloadJob job = active.get();
            downloadProgress.setProgress(Math.max(0, job.progressProperty().get()));
            setStatusLight(null);
            statusLabel.setText(job.getState() == DownloadJob.State.RUNNING
                    || job.getState() == DownloadJob.State.VERIFYING
                    ? "⬇  Download in corso — vedi l'elenco Download."
                    : "⏳  In coda — vedi l'elenco Download.");
            return;
        }

        DownloadProgressFile.load(candidate).ifPresentOrElse(state -> {
            if (!state.url().equals(iso.getUrl())) {
                downloadProgress.setProgress(0);
                statusLabel.setText("");
                setStatusLight(null);
                return;
            }
            long already = computeAlreadyDownloaded(state.completedChunks(), state.totalBytes());
            double pct   = (double) already / state.totalBytes();
            downloadProgress.setProgress(pct);
            setStatusLight(Color.GOLD);
            statusLabel.setText("Parzialmente scaricato: " + formatBytes(already)
                    + " / " + formatBytes(state.totalBytes())
                    + " (" + String.format("%.1f", pct * 100) + "%)");
        }, () -> {
            if (Files.exists(candidate) && !Files.exists(DownloadProgressFile.progressPath(candidate))) {
                try {
                    long actualSize = Files.size(candidate);
                    downloadProgress.setProgress(1.0);
                    setStatusLight(Color.LIMEGREEN);
                    statusLabel.setText("File già presente: " + candidate.getFileName()
                            + "  (" + formatBytes(actualSize) + ")");
                } catch (Exception e) {
                    downloadProgress.setProgress(1.0);
                    setStatusLight(Color.RED);
                    statusLabel.setText("Errore lettura file: " + candidate.getFileName());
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
        IsoFile selected = isoTableView.getSelectionModel().getSelectedItem();
        if (selected == null) return;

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
            statusLabel.setText("⚠  " + selected.getName() + " è già in download o in coda.");
            return;
        }

        boolean resume = false;
        Optional<DownloadProgressFile.ProgressState> existing = DownloadProgressFile.load(destination);
        if (existing.isPresent() && existing.get().url().equals(selected.getUrl())) {
            DownloadProgressFile.ProgressState state = existing.get();
            long alreadyBytes = computeAlreadyDownloaded(state.completedChunks(), state.totalBytes());

            Alert alert = new Alert(Alert.AlertType.CONFIRMATION);
            alert.setTitle("Ripresa disponibile");
            alert.setHeaderText("Trovato file parziale per: " + selected.getName());
            alert.setContentText("Già scaricati: " + formatBytes(alreadyBytes)
                    + " su " + formatBytes(state.totalBytes())
                    + ".\n\nRiprendere o ricominciare da capo?");
            ButtonType resumeBtn = new ButtonType("▶  Riprendi");
            ButtonType freshBtn  = new ButtonType("⬇  Ricomincia");
            alert.getButtonTypes().setAll(resumeBtn, freshBtn, ButtonType.CANCEL);
            Optional<ButtonType> choice = alert.showAndWait();
            if (choice.isEmpty() || choice.get() == ButtonType.CANCEL) return;
            if (choice.get() == resumeBtn) resume = true;
            else DownloadProgressFile.delete(destination);

        } else if (Files.exists(destination)) {
            try {
                long actualSize = Files.size(destination);
                Alert alert = new Alert(Alert.AlertType.CONFIRMATION);
                alert.setTitle("File già presente");
                alert.setHeaderText(selected.getName() + " esiste già (" + formatBytes(actualSize) + ")");
                alert.setContentText("Vuoi sovrascriverlo e riscaricarlo da capo?");
                ButtonType overwriteBtn = new ButtonType("⬇  Riscarica");
                alert.getButtonTypes().setAll(overwriteBtn, ButtonType.CANCEL);
                Optional<ButtonType> choice = alert.showAndWait();
                if (choice.isEmpty() || choice.get() == ButtonType.CANCEL) return;
            } catch (Exception ignored) {}
        }

        // The dialogs may have taken a while: re-check in case of a concurrent request.
        if (findActiveJob(destination).isPresent()) return;

        Distro selectedDistro = distroListView.getSelectionModel().getSelectedItem();
        enqueue(new DownloadJob(selectedDistro, selected, destination, resume));
    }

    // ── Job scheduling ────────────────────────────────────────────────────────

    private void enqueue(DownloadJob job) {
        jobs.add(job);
        startQueuedJobs();
        if (job.getState() == DownloadJob.State.QUEUED) {
            statusLabel.setText("⏳  Aggiunto in coda: " + job.iso().getName()
                    + "  (max " + MAX_PARALLEL_DOWNLOADS + " download contemporanei)");
        }
        refreshSelectionIfShowing(job.destination());
    }

    /** Starts queued jobs (FIFO) until {@link #MAX_PARALLEL_DOWNLOADS} are running. */
    private void startQueuedJobs() {
        long running = jobs.stream().filter(j -> j.getState() == DownloadJob.State.RUNNING).count();
        for (DownloadJob job : List.copyOf(jobs)) {
            if (running >= MAX_PARALLEL_DOWNLOADS) break;
            if (job.getState() == DownloadJob.State.QUEUED) {
                startDownload(job);
                running++;
            }
        }
        updateDownloadsUI();
    }

    private void startDownload(DownloadJob job) {
        String url  = job.iso().getUrl();
        Path   dest = job.destination();

        // Resume state is read now, not at enqueue time: it may have changed while queued.
        Set<Integer> skipChunks = Set.of();
        if (job.resume()) {
            skipChunks = DownloadProgressFile.load(dest)
                    .filter(s -> s.url().equals(url))
                    .map(DownloadProgressFile.ProgressState::completedChunks)
                    .orElse(Set.of());
        }

        MultiThreadedDownloader downloader = new MultiThreadedDownloader(THREADS_PER_DOWNLOAD);
        job.downloader = downloader;
        job.setState(DownloadJob.State.RUNNING);
        job.progressProperty().set(-1);
        job.messageProperty().set(skipChunks.isEmpty() ? "Avvio…" : "Ripresa…");

        downloader.setOnChunkCompleted(() -> {
            // Chunks of the same job complete on different worker threads.
            synchronized (job) {
                try {
                    DownloadProgressFile.save(dest, url,
                            downloader.getLastContentLength(),
                            THREADS_PER_DOWNLOAD,
                            new HashSet<>(downloader.getCompletedChunkIndices()));
                } catch (Exception ignored) {}
            }
        });

        final Set<Integer> finalSkip = skipChunks;
        Task<Void> task = new Task<>() {
            @Override protected Void call() throws Exception {
                downloader.download(url, dest, (bytes, total) -> publishProgress(job, bytes, total), finalSkip);
                return null;
            }
        };

        task.setOnSucceeded(e -> {
            DownloadProgressFile.delete(dest);
            job.setState(DownloadJob.State.VERIFYING);
            job.progressProperty().set(1.0);
            job.messageProperty().set("🔍  Verifica checksum…");
            onJobFinished(job);
            verifyDownload(job, services.get(job.distro()));
        });

        task.setOnFailed(e -> {
            Throwable ex = task.getException();
            if (job.cancelRequested || downloader.isCancelled()) {
                job.setState(DownloadJob.State.CANCELLED);
                job.messageProperty().set("⏸  Annullato (riprendibile)");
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
                    finishVerification(job, DownloadJob.State.COMPLETED, "⚠  Checksum non disponibile");
                    return;
                }

                Checksum expected = checksum.get();
                if (ChecksumVerifier.verify(job.destination(), expected.value(), expected.algorithm())) {
                    finishVerification(job, DownloadJob.State.COMPLETED,
                            "✅  Completato · " + expected.algorithm() + " OK");
                } else {
                    finishVerification(job, DownloadJob.State.FAILED,
                            "❌  Checksum errato · " + expected.algorithm());
                }
            } catch (Exception e) {
                String detail = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                finishVerification(job, DownloadJob.State.FAILED, "❌  Errore verifica checksum: " + detail);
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
                if (job.getState() != DownloadJob.State.RUNNING) return;
                long b = job.latestBytes.get();
                long t = job.latestTotal.get();
                job.messageProperty().set(formatBytes(b) + (t > 0 ? " / " + formatBytes(t) : ""));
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
            jobs.remove(job);
            updateDownloadsUI();
            refreshSelectionIfShowing(job.destination());
        } else if (job.downloader != null) {
            job.messageProperty().set("Annullamento…");
            job.downloader.cancel();
        }
    }

    private void retryJob(DownloadJob job) {
        if (findActiveJob(job.destination()).isPresent()) return;
        jobs.remove(job);
        enqueue(new DownloadJob(job.distro(), job.iso(), job.destination(), true));
    }

    private void removeJob(DownloadJob job) {
        if (job.isActive()) return;
        jobs.remove(job);
        updateDownloadsUI();
    }

    @FXML
    private void onClearQueueClicked() {
        jobs.removeIf(j -> j.getState() == DownloadJob.State.QUEUED);
        updateDownloadsUI();
        statusLabel.setText("Coda svuotata.");
    }

    @FXML
    private void onClearFinishedClicked() {
        jobs.removeIf(j -> !j.isActive());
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
        downloadsSummaryLabel.setText("📥  Download: " + running + " in corso, " + verifying
                + " in verifica, " + queued + " in coda"
                + "  (max " + MAX_PARALLEL_DOWNLOADS + " contemporanei)");
        boolean visible = !jobs.isEmpty();
        downloadsSection.setVisible(visible);
        downloadsSection.setManaged(visible);
        downloadsListView.setVisible(visible);
        downloadsListView.setManaged(visible);
    }

    /** Row of the downloads list: name, progress bar, status text and action buttons. */
    private final class DownloadJobCell extends ListCell<DownloadJob> {
        private static final String BAR_RUNNING_COLOR   = "#b0306a"; // purple red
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
            cancel.setTooltip(new Tooltip("Annulla"));
            retry.setTooltip(new Tooltip("Riprendi"));
            remove.setTooltip(new Tooltip("Rimuovi dall'elenco"));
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
            boolean canRetry = job.getState() == DownloadJob.State.CANCELLED
                    || job.getState() == DownloadJob.State.FAILED;
            show(cancel, job.getState() == DownloadJob.State.QUEUED
                    || job.getState() == DownloadJob.State.RUNNING);
            show(retry, canRetry);
            show(remove, !active);
            bar.setStyle(switch (job.getState()) {
                case RUNNING, VERIFYING -> "-fx-accent: " + BAR_RUNNING_COLOR + ";";
                case COMPLETED -> "-fx-accent: " + BAR_COMPLETED_COLOR + ";";
                default        -> "";
            });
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
            statusLabel.setText("Errore durante la rimozione: " + e.getMessage());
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
