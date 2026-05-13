# Copilot Instructions

## Project overview

**Linux ISO Downloader** — a JavaFX 21 desktop application.
The user picks a Linux distro → sees available ISOs fetched live from
the distro's mirror → selects one → downloads it using multithreaded
HTTP Range requests with cancel/resume support.

**Stack:** Java 21 · JavaFX 21 · Maven · Jsoup (mirror scraping) · JUnit 5

## Build & run

> Uses a local `settings.xml` to bypass the corporate Nexus — always pass `-s ".mvn\settings.xml"`.

```bash
mvn -s ".mvn\settings.xml" javafx:run                               # run the app
mvn -s ".mvn\settings.xml" compile                                  # compile only
mvn -s ".mvn\settings.xml" test                                     # run all tests
mvn -s ".mvn\settings.xml" test -Dtest=MultiThreadedDownloaderTest  # single test class
mvn -s ".mvn\settings.xml" package                                  # build a JAR
mvn -s ".mvn\settings.xml" clean package jpackage:jpackage          # build Windows .exe only
./build-all.sh                                                       # build Windows .exe + Linux binary (requires WSL 2 + Ubuntu)
```

Set `JAVA_HOME` before running if not already set:

```bash
# Bash / Git Bash
export JAVA_HOME="C:/Users/hb2savbranca/tools/java/jdk/jdk21.0.11_10"
```

```powershell
# PowerShell
$env:JAVA_HOME = "C:\Users\hb2savbranca\tools\java\jdk\jdk21.0.11_10"
```

> ⚠️ Do NOT mix syntaxes: `$env:...` is PowerShell-only and will fail in Git Bash.

### Build outputs

| Command                                     | Output                                                                          |
|---------------------------------------------|---------------------------------------------------------------------------------|
| `clean package jpackage:jpackage` (Windows) | `target/installer/windows/Linux ISO Downloader/Linux ISO Downloader.exe`        |
| `./build-all.sh`                            | Windows .exe (above) + `target/installer/linux-iso-downloader-linux-x64.tar.gz` |

`build-all.sh` workflow (Git Bash on Windows, requires WSL 2 Ubuntu with `openjdk-21-jdk` + `maven`):

1. `mvn clean package` — compile JAR + deps (Windows Maven)
2. Windows `jpackage:jpackage` — produces `.exe` in `target/installer/windows/`
3. WSL `jpackage:jpackage` — produces Linux app-image in `target/installer/linux/`
4. WSL `tar -czf` — packages Linux app-image as `linux-iso-downloader-linux-x64.tar.gz`

Maven OS profiles auto-select the icon format and output dir:

- Windows profile → `icon.ico`, dest = `target/installer/windows`
- Linux profile → `icon.png`, dest = `target/installer/linux`

## Architecture

```
App.java                        Entry point; loads main.fxml
ui/MainController.java          Single FXML controller for the whole UI
resources/com/linuxiso/main.fxml  BorderPane: left = distro list, center = ISO table, bottom = progress + buttons + queue

model/
  Distro.java                   Enum of 5 supported distros (CACHYOS, DEBIAN, LINUX_MINT, UBUNTU, ZORIN_OS)
                                Each carries displayName + baseUrl for mirror scraping
  IsoFile.java                  Value object: name, url, sizeBytes, checksum

service/
  DistroService.java            Interface: List<IsoFile> fetchAvailableIsos()
  impl/
    DebianService.java          Apache auto-index at https://cdimage.debian.org/debian-cd/current-live/amd64/iso-hybrid/
                                Tries ApacheDirParser.sizeFromRow() first (zero extra requests if sizes are in HTML).
                                Falls back to parallel HEAD requests (one virtual thread per ISO, 10 s timeout each)
                                for any ISO whose size could not be read from HTML.
                                Uses pool.shutdown() before f.get() loop to avoid try-with-resources blocking.
    CachyOSService.java         Recursive: scans all date-named subdirs (e.g. 260308/, 260426/) under
                                https://mirror.cachyos.org/ISO/desktop/ — table listing with IEC sizes ("2.8 GiB").
    LinuxMintService.java       Two-level: first finds latest version dir, then lists ISOs
    UbuntuService.java          Two-level: scans version dirs "YY.04/" (even year >= 24) under
                                https://releases.ubuntu.com/ — enters each "<ver>" subdir directly;
                                collects only desktop-amd64 .iso files via selector
                                "tr a[href*=desktop-amd64][href$=.iso]" (scoped to <tr> to skip
                                the descriptive link outside the table that lacks a size <td>);
                                deduplication via LinkedHashSet; size via ApacheDirParser.sizeFromRow().
                                Only canonical dirs (24.04/, 26.04/) visited, not point-release dirs
                                (24.04.1/, …) to avoid duplicates.
    ZorinOSService.java         Two-level: scans all version dirs (15/, 16/, …) at mirror.23m.com/zorinos/isos/
    ApacheDirParser.java        Shared utility for parsing file sizes from Apache/nginx directory listings.
                                Handles: table <td> cells, <pre>/nginx text nodes, &nbsp; (U+00A0), IEC units ("GiB").

download/
  DownloadChunk.java            Byte-range value object (index, startByte, endByte)
  MultiThreadedDownloader.java  HEAD → 50 MB chunk split → parallel download with RandomAccessFile
                                Supports cancel() and resume via skipChunks. Fires onChunkCompleted callback.
  DownloadProgressFile.java     Reads/writes <file>.ldprogress alongside partial ISOs for persistent resume.
                                Format: Java .properties (url, totalBytes, threadCount, completedChunks).
```

### UI behaviour

- **Status indicator** (`Circle` next to `statusLabel`): colour-coded download/file state:
    - 🟢 `LIMEGREEN` — download completed successfully, or full file already on disk
    - 🟡 `GOLD`      — download cancelled by user, or partial file (.ldprogress) found on disk
    - 🔴 `RED`       — download interrupted by server/network error, or file read error
    - hidden — no file on disk; during active download; on distro change
- **Double-click** on a table row triggers `onDownloadClicked()` (same as the Download button).
- **Right-click** on a row whose ISO is on disk shows a context menu with **"🗑 Rimuovi file"**,
  which deletes the ISO and its `.ldprogress`, then resets the status bar.
- **Download queue**: if a download is already running when the user clicks Download (or
  double-clicks), the new request is appended to an `ArrayDeque<DownloadQueueItem>`.
    - The queue section (`HBox` + `ListView`) appears automatically in the bottom panel
      when ≥ 1 item is waiting; hidden when empty.
    - On **success** or **server/network error**: next item in queue starts automatically.
    - On **user cancel**: queue is paused (not auto-started); items remain visible.
    - **"🗑 Svuota coda"** button clears all pending items.
    - `DownloadQueueItem` is a private `record(IsoFile iso, Path destination, Set<Integer> skipChunks)`
      inside `MainController`.

### Data flow

1. User selects `Distro` → `MainController` calls
   `DistroService.fetchAvailableIsos()` on a virtual thread (`Thread.ofVirtual()`)

2. Result populates the `TableView<IsoFile>`

3. User selects an ISO → `MainController` checks `<lastDir>/<isoName>.ldprogress` via
   `DownloadProgressFile.load()` and updates the progress bar, status label **and status
   indicator Circle** immediately (🟢 full file, 🟡 partial, hidden if absent).

4. User clicks Download (or **double-clicks** the row) → `DirectoryChooser` (defaults to last used dir, saved in
   `java.util.prefs.Preferences`):
    - If `.ldprogress` found for the URL → dialog: Resume / Restart
    - If ISO file exists without `.ldprogress` → dialog: Overwrite / Cancel
    - Otherwise → fresh download
    - **If another download is already running** → item is queued (see queue behaviour above)

5. `MultiThreadedDownloader.download(url, path, BiConsumer<Long,Long>, skipChunks)` runs on a virtual thread.
   After each completed chunk, `onChunkCompleted` callback saves updated `.ldprogress` to disk.

6. Progress updates dispatched to JavaFX thread via `Platform.runLater()`.
   Format: `< 1 MB → "X KB"`, `< 1 GB → "X.XXX MB"`, `≥ 1 GB → "X.XXX GB"`.

7. On success: `.ldprogress` deleted. On cancel: `.ldprogress` kept for future resume.

## Key conventions

- **All network I/O on virtual threads** (`Thread.ofVirtual().start(task)`),
  never on the JavaFX Application Thread.

- **`DistroService` is the extension point** — add a new distro by: (1) adding
  an entry to `Distro` enum, (2) implementing `DistroService`,
  (3) registering it in `MainController.initialize()`.

- **Chunk size is fixed at 50 MB** (`MultiThreadedDownloader.CHUNK_SIZE_BYTES`).
  8 threads download concurrently (`DEFAULT_THREAD_COUNT`). This gives fine-grained
  resume: at most 50 MB is re-downloaded after an interruption.

- **Multithreaded download** uses `RandomAccessFile.seek()` + `synchronized(raf)`
  to write chunks directly at their file offset, avoiding any reassembly step.
  Falls back to single-thread if server doesn't send `accept-ranges: bytes`.

- **Cancel/Resume**: `MultiThreadedDownloader.cancel()` sets a volatile flag and
  shuts down the executor. `DownloadProgressFile` persists completed chunk indices
  to disk so resume works across app restarts.

- **`splitIntoChunks(long totalBytes)` is public static** — used by both the
  downloader and `MainController.computeAlreadyDownloaded()` to avoid duplicated logic.

- **Last download directory** is persisted via `java.util.prefs.Preferences`
  (key `lastDownloadDir`) so `DirectoryChooser` reopens in the right place.

- **No DI framework** — services are instantiated directly in `MainController`.
  Keep this simple unless the project grows significantly.

- **Download queue** is managed entirely in `MainController` via `ArrayDeque<DownloadQueueItem>`
  and an `ObservableList<String>` bound to the queue `ListView`. The `isDownloading` boolean
  flag (JavaFX thread only) gates whether `startDownload()` is called immediately or the item
  is offered to the queue. `processNextInQueue()` is called on success and on non-cancelled
  failure; never on user cancel.

- **`startDownload(IsoFile, Path, Set<Integer>)`** is the extracted core download method —
  sets `isDownloading = true`, wires up the `Task<Void>`, and resets it to `false` in both
  `setOnSucceeded` and `setOnFailed`.

- **Status indicator** is a `javafx.scene.shape.Circle` (radius 7) placed left of `statusLabel`
  in an `HBox`. Managed via `setStatusLight(Color)` in `MainController` — always call this
  together with `statusLabel.setText()` to keep them in sync. Never leave a stale colour
  from a previous operation.

- **ISO name is always derived from the href** (last path segment), not from `link.text()`,
  which can be anything (`"GNOME"`, `"KDE"`, empty string, …) depending on the mirror page.

- **Deduplication**: Apache listings have two `<a href=".iso">` per file (icon + text).
  Use a `LinkedHashSet<String> seen` on the href to avoid duplicate entries in the table.

- **FXML lives at** `src/main/resources/com/linuxiso/main.fxml` — same package
  path as `App.java` so `App.class.getResource("main.fxml")` resolves correctly.

- Java module: `module-info.java` is at `src/main/java/module-info.java`;
  `com.linuxiso.ui` must stay `open` for FXML reflection.
  Required modules include `java.prefs` and `jdk.crypto.ec` (needed for ECDSA mirrors).

- **jpackage** produces a self-contained `app-image` under `target/installer/`.
  Windows build → `target/installer/windows/`, Linux build → `target/installer/linux/`.
  `jdk.crypto.ec` and `jdk.crypto.cryptoki` are explicitly added via `<addModules>`
  in `pom.xml` to support HTTPS mirrors using ECDSA certificates (e.g. Let's Encrypt E8).
  Maven OS profiles (`windows` / `linux`) auto-select the correct icon format (`.ico` / `.png`)
  and output directory. `build-all.sh` orchestrates both builds via WSL in one command.
