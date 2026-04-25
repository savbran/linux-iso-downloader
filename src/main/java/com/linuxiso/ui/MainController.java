package com.linuxiso.ui;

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
import javafx.stage.DirectoryChooser;

import java.io.File;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

public class MainController {

    @FXML private ListView<Distro>   distroListView;
    @FXML private TableView<IsoFile> isoTableView;
    @FXML private TableColumn<IsoFile, String> nameColumn;
    @FXML private TableColumn<IsoFile, String> sizeColumn;
    @FXML private ProgressBar downloadProgress;
    @FXML private Label      statusLabel;
    @FXML private Button     downloadButton;

    private final Map<Distro, DistroService> services = new EnumMap<>(Distro.class);

    @FXML
    public void initialize() {
        services.put(Distro.CACHYOS,     new CachyOSService());
        services.put(Distro.DEBIAN,      new DebianService());
        services.put(Distro.LINUX_MINT,  new LinuxMintService());
        services.put(Distro.ZORIN_OS,    new ZorinOSService());

        distroListView.setItems(FXCollections.observableArrayList(Distro.values()));
        distroListView.getSelectionModel().selectedItemProperty()
                .addListener((obs, old, selected) -> {
                    if (selected != null) loadIsos(selected);
                });

        nameColumn.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getName()));
        sizeColumn.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getFormattedSize()));

        isoTableView.getSelectionModel().selectedItemProperty()
                .addListener((obs, old, sel) -> downloadButton.setDisable(sel == null));
    }

    private void loadIsos(Distro distro) {
        statusLabel.setText("Fetching ISO list for " + distro.getDisplayName() + "…");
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
        File dir = chooser.showDialog(downloadButton.getScene().getWindow());
        if (dir == null) return;

        Path destination = dir.toPath().resolve(selected.getName());
        downloadButton.setDisable(true);
        downloadProgress.setProgress(0);
        statusLabel.setText("Starting download…");

        Task<Void> task = new Task<>() {
            @Override
            protected Void call() throws Exception {
                MultiThreadedDownloader downloader = new MultiThreadedDownloader();
                downloader.download(selected.getUrl(), destination, bytesReceived ->
                    // Progress reporting requires content-length; update when known
                    Platform.runLater(() -> statusLabel.setText("Downloaded: " + bytesReceived + " bytes"))
                );
                return null;
            }
        };

        task.setOnSucceeded(e -> {
            statusLabel.setText("Download complete: " + destination);
            downloadProgress.setProgress(1.0);
            downloadButton.setDisable(false);
        });

        task.setOnFailed(e -> {
            statusLabel.setText("Download failed: " + task.getException().getMessage());
            downloadButton.setDisable(false);
        });

        Thread.ofVirtual().start(task);
    }
}
