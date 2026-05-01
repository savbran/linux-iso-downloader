package com.linuxiso.ui;

import com.linuxiso.download.DownloadChunk;
import com.linuxiso.download.DownloadProgressFile;
import com.linuxiso.download.MultiThreadedDownloader;
import com.linuxiso.model.Distro;
import com.linuxiso.model.IsoFile;
import com.linuxiso.service.DistroService;
import com.linuxiso.service.impl.*;
import javafx.application.Platform;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.concurrent.Task;
import javafx.fxml.FXML;
import javafx.scene.control.*;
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

    @FXML private ListView<Distro>             distroListView;
    @FXML private TableView<IsoFile>           isoTableView;
    @FXML private TableColumn<IsoFile, String> nameColumn;
    @FXML private TableColumn<IsoFile, String> sizeColumn;
    @FXML private ProgressBar                  downloadProgress;
    @FXML private Circle                       statusIndicator;
    @FXML private Label                        statusLabel;
    @FXML private Button                       downloadButton;
    @FXML private Button                       cancelButton;

    private final Map<Distro, DistroService> services = new EnumMap<>(Distro.class);
    private final Preferences prefs = Preferences.userNodeForPackage(MainController.class);
    private static final String PREF_LAST_DIR = "lastDownloadDir";

    private MultiThreadedDownloader currentDownloader;
    private Path currentDownloadPath;

    @FXML
    public void initialize() {
        services.put(Distro.CACHYOS,    new CachyOSService());
        services.put(Distro.DEBIAN,     new DebianService());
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

        // Right-click context menu: show "Rimuovi" only if the ISO file is on disk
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
            if (Files.exists(isoPath)) {
                contextMenu.show(isoTableView, event.getScreenX(), event.getScreenY());
            } else {
                contextMenu.hide();
            }
            event.consume();
        });
    }

    /** Updates progress bar, status label and status indicator for the selected ISO. */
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
        DownloadProgressFile.load(candidate).ifPresentOrElse(state -> {
            if (!state.url().equals(iso.getUrl())) {
                downloadProgress.setProgress(0);
                statusLabel.setText("");
                setStatusLight(null);
                return;
            }
            // Partial download — yellow indicator
            long already = computeAlreadyDownloaded(state.completedChunks(), state.totalBytes(), state.threadCount());
            double pct   = (double) already / state.totalBytes();
            downloadProgress.setProgress(pct);
            setStatusLight(Color.GOLD);
            statusLabel.setText("Parzialmente scaricato: " + formatBytes(already)
                    + " / " + formatBytes(state.totalBytes())
                    + " (" + String.format("%.1f", pct * 100) + "%)");
        }, () -> {
            // No progress file — check if the full file exists on disk
            Path isoPath = Path.of(lastDir).resolve(iso.getName());
            if (Files.exists(isoPath) && !Files.exists(DownloadProgressFile.progressPath(isoPath))) {
                try {
                    long actualSize = Files.size(isoPath);
                    downloadProgress.setProgress(1.0);
                    setStatusLight(Color.LIMEGREEN);
                    statusLabel.setText("File già presente: " + isoPath.getFileName()
                            + "  (" + formatBytes(actualSize) + ")");
                } catch (Exception e) {
                    downloadProgress.setProgress(1.0);
                    setStatusLight(Color.RED);
                    statusLabel.setText("Errore lettura file: " + isoPath.getFileName());
                }
            } else {
                downloadProgress.setProgress(0);
                statusLabel.setText("");
                setStatusLight(null);
            }
        });
    }

    private void loadIsos(Distro distro) {
        statusLabel.setText("Fetching ISO list for " + distro.getDisplayName() + "…");
        setStatusLight(null);
        isoTableView.setItems(FXCollections.emptyObservableList());
        downloadButton.setDisable(true);

        Task<List<IsoFile>> task = new Task<>() {
            @Override
            protected List<IsoFile> call() throws Exception {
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
        Set<Integer> skipChunks = Set.of();

        // Check disk for a partial download of this exact ISO
        Optional<DownloadProgressFile.ProgressState> existing = DownloadProgressFile.load(destination);
        if (existing.isPresent() && existing.get().url().equals(selected.getUrl())) {
            DownloadProgressFile.ProgressState state = existing.get();
            long alreadyBytes = computeAlreadyDownloaded(state.completedChunks(), state.totalBytes(), state.threadCount());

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

            if (choice.get() == resumeBtn) {
                skipChunks = state.completedChunks();
            } else {
                DownloadProgressFile.delete(destination);
            }
        } else if (Files.exists(destination)) {
            // Full file already on disk (no .ldprogress) — ask before overwriting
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

        currentDownloadPath = destination;
        currentDownloader   = new MultiThreadedDownloader();

        // Save progress to disk each time a chunk completes
        final Path    finalDest      = destination;
        final String  finalUrl       = selected.getUrl();
        currentDownloader.setOnChunkCompleted(() -> {
            try {
                DownloadProgressFile.save(finalDest, finalUrl,
                        currentDownloader.getLastContentLength(),
                        MultiThreadedDownloader.DEFAULT_THREAD_COUNT,
                        new HashSet<>(currentDownloader.getCompletedChunkIndices()));
            } catch (Exception ignored) {}
        });

        downloadButton.setDisable(true);
        downloadButton.setText("⬇  Download selected ISO");
        downloadProgress.setProgress(0);
        statusLabel.setText("Starting download…");
        setStatusLight(null);
        cancelButton.setVisible(true);
        cancelButton.setManaged(true);

        final Set<Integer> finalSkipChunks = skipChunks;

        Task<Void> task = new Task<>() {
            @Override
            protected Void call() throws Exception {
                currentDownloader.download(finalUrl, finalDest,
                        (bytesReceived, totalBytes) -> Platform.runLater(() -> {
                            statusLabel.setText("Downloaded: " + formatBytes(bytesReceived)
                                    + (totalBytes > 0 ? " / " + formatBytes(totalBytes) : ""));
                            if (totalBytes > 0)
                                downloadProgress.setProgress((double) bytesReceived / totalBytes);
                        }),
                        finalSkipChunks);
                return null;
            }
        };

        task.setOnSucceeded(e -> {
            DownloadProgressFile.delete(finalDest);
            statusLabel.setText("Download complete: " + finalDest);
            downloadProgress.setProgress(1.0);
            setStatusLight(Color.LIMEGREEN);
            downloadButton.setDisable(false);
            cancelButton.setVisible(false);
            cancelButton.setManaged(false);
            refreshProgressForSelection(isoTableView.getSelectionModel().getSelectedItem());
        });

        task.setOnFailed(e -> {
            Throwable ex = task.getException();
            boolean wasCancelled = ex instanceof InterruptedException
                    && ex.getMessage() != null
                    && ex.getMessage().toLowerCase().contains("cancelled");

            cancelButton.setVisible(false);
            cancelButton.setManaged(false);
            downloadButton.setDisable(false);

            if (wasCancelled) {
                setStatusLight(Color.GOLD);
                statusLabel.setText("Download annullato. Riseleziona la stessa ISO per riprendere.");
            } else {
                setStatusLight(Color.RED);
                statusLabel.setText("Download interrotto: " + ex.getMessage());
            }
        });

        Thread.ofVirtual().start(task);
    }

    /** Deletes the selected ISO file (and its .ldprogress if present) from disk, then resets the UI. */
    private void onRemoveSelectedIso() {
        IsoFile sel = isoTableView.getSelectionModel().getSelectedItem();
        if (sel == null) return;
        String lastDir = prefs.get(PREF_LAST_DIR, null);
        if (lastDir == null) return;

        Path isoPath = Path.of(lastDir).resolve(sel.getName());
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

    @FXML
    private void onCancelClicked() {
        if (currentDownloader != null) {
            currentDownloader.cancel();
        }
        cancelButton.setVisible(false);
        cancelButton.setManaged(false);
        downloadButton.setDisable(false);
        setStatusLight(Color.GOLD);
        statusLabel.setText("Download annullato. Riseleziona la stessa ISO per riprendere.");
    }

    /** Computes already-downloaded bytes from completed chunk indices. */
    private static long computeAlreadyDownloaded(Set<Integer> completed, long totalBytes, int threadCount) {
        return MultiThreadedDownloader.splitIntoChunks(totalBytes).stream()
                .filter(c -> completed.contains(c.getIndex()))
                .mapToLong(DownloadChunk::getSize)
                .sum();
    }

    /** Shows a green (success), red (error) or hides the status indicator light. */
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
