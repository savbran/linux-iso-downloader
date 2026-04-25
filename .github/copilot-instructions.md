# Copilot Instructions

## Project overview

**Linux ISO Downloader** — a JavaFX 21 desktop application.
The user picks a Linux distro → sees available ISOs fetched live from the distro's mirror → selects one → downloads it using multi-threaded HTTP Range requests.

**Stack:** Java 21 · JavaFX 21 · Maven · Jsoup (mirror scraping) · JUnit 5

## Build & run

> Uses a local `settings.xml` to bypass the corporate Nexus — always pass `-s ".mvn\settings.xml"`.

```bash
mvn -s ".mvn\settings.xml" javafx:run                               # run the app
mvn -s ".mvn\settings.xml" compile                                  # compile only
mvn -s ".mvn\settings.xml" test                                     # run all tests
mvn -s ".mvn\settings.xml" test -Dtest=MultiThreadedDownloaderTest  # single test class
mvn -s ".mvn\settings.xml" package                                  # build a JAR
```

Set `JAVA_HOME` before running if not already set:
```powershell
$env:JAVA_HOME = "C:\Users\hb2savbranca\tools\java\jdk\jdk21.0.11_10"
```

## Architecture

```
App.java                        Entry point; loads main.fxml
ui/MainController.java          Single FXML controller for the whole UI
resources/com/linuxiso/main.fxml  BorderPane: left = distro list, center = ISO table, bottom = progress + download button

model/
  Distro.java                   Enum of 4 supported distros (CACHYOS, DEBIAN, LINUX_MINT, ZORIN_OS)
                                Each carries displayName + baseUrl for mirror scraping
  IsoFile.java                  Value object: name, url, sizeBytes, checksum

service/
  DistroService.java            Interface: List<IsoFile> fetchAvailableIsos()
  impl/
    DebianService.java          Parses Apache directory listing with Jsoup
    CachyOSService.java         Same pattern
    LinuxMintService.java       Two-level: first finds latest version dir, then lists ISOs
    ZorinOSService.java         TODO: ZorinOS has no standard dir listing — needs custom scraping

download/
  DownloadChunk.java            Byte-range value object (index, startByte, endByte)
  MultiThreadedDownloader.java  HEAD → Range split → parallel download with RandomAccessFile
```

### Data flow

1. User selects `Distro` → `MainController` calls `DistroService.fetchAvailableIsos()` on a virtual thread (`Thread.ofVirtual()`)
2. Result populates the `TableView<IsoFile>`
3. User selects an ISO + clicks Download → `DirectoryChooser` → `MultiThreadedDownloader.download(url, path, progressCallback)` on a virtual thread
4. Progress updates are dispatched back to JavaFX thread via `Platform.runLater()`

## Key conventions

- **All network I/O on virtual threads** (`Thread.ofVirtual().start(task)`), never on the JavaFX Application Thread.
- **`DistroService` is the extension point** — add a new distro by: (1) adding an entry to `Distro` enum, (2) implementing `DistroService`, (3) registering it in `MainController.initialize()`.
- **Multi-threaded download** uses `RandomAccessFile.seek()` + `synchronized(raf)` to write chunks directly at their file offset, avoiding any reassembly step. Falls back to single-thread if server doesn't send `accept-ranges: bytes`.
- **No DI framework** — services are instantiated directly in `MainController`. Keep this simple unless the project grows significantly.
- **FXML lives at** `src/main/resources/com/linuxiso/main.fxml` — same package path as `App.java` so `App.class.getResource("main.fxml")` resolves correctly.
- Java module: `module-info.java` is at `src/main/java/module-info.java`; `com.linuxiso.ui` must stay `open` for FXML reflection.
