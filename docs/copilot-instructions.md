# Copilot Instructions

## Project overview

**Linux ISO Downloader** — a JavaFX 25 desktop application.
The user picks a Linux distro → sees available ISOs fetched live from
the distro's mirror → selects one → downloads it using multithreaded
HTTP Range requests with cancel/resume support.

**Stack:** Java 25 · JavaFX 25.0.5.1 · Maven · Jsoup 1.24 (mirror scraping) · JUnit 6 · Mockito 5

## Build & run

> Uses a local `.mvn/settings.xml` (mirror = Maven Central) to bypass the corporate Nexus —
> always pass `-s` with it. `.mvn/maven.config` forces `-Dmaven.compiler.release=25`
> (same as `maven.compiler.release` in `pom.xml`), so **JDK 25+ is mandatory**; older JDKs fail to compile.

### `build.py` — single cross-platform entry point

All builds go through **`build.py`** (Python 3.8+, stdlib only — no pip install needed).
It detects the OS (`platform.system()`), finds a JDK >= 25 (valid `JAVA_HOME`, else OS-specific
search paths, else `javac` on `PATH`), finds `mvn` on `PATH` (`mvn.cmd` on Windows) and always
passes `-s .mvn/settings.xml`. **Agents: prefer `build.py` over raw `mvn` commands.**

```bash
python build.py run                       # mvn javafx:run
python build.py test                      # all tests
python build.py test --test MultiThreadedDownloaderTest
python build.py build   [--no-clean]      # clean package jpackage:jpackage → app-image for this OS
python build.py package [--no-clean]      # build + portable archive (.tar.gz Linux/macOS, .zip Windows)
python build.py all                       # Windows: .exe/.zip + Linux via WSL 2; elsewhere = package
```

Launch it as `./build.py …` or `python3 build.py …` on Linux, `py build.py …` on Windows
(PowerShell, cmd or Git Bash — no syntax differences).

Env overrides: `JAVA_HOME` (JDK >= 25), `WSL_DISTRO` (default `Ubuntu`), `JAVA_HOME_WSL`.

> ⚠️ `jpackage` only targets the host OS: the Windows `.exe` can't be built on Linux.
> Don't run two builds at the same time (e.g. terminal + IDE): both write to `target/installer`
> and jlink fails with `Duplicate entry` / `FileAlreadyExistsException`.
> Any `mvn clean` (also from the IDE) deletes `target/installer`.

### Toolchain per OS

Detect where you are (`python -c "import platform; print(platform.system())"`, or
`uname -s` / `/etc/os-release`):

| Environment                       | Install                                                   |
|-----------------------------------|-----------------------------------------------------------|
| **Linux — CachyOS / Arch**        | `sudo pacman -S --needed jdk-openjdk maven python`        |
| **Linux — Debian / Ubuntu / WSL** | `sudo apt install openjdk-25-jdk maven python3` (Ubuntu 25.10+/Debian 13+, else Temurin 25) |
| **Windows**                       | Temurin/Oracle JDK 25 + Maven + Python 3 (`py` launcher), all on `PATH` |

**CachyOS (current dev machine)** — verified 2026-12: OpenJDK 25.0.5 (`jdk25-openjdk`, system
default via `archlinux-java`), Maven 3.10.2 (`/usr/bin/mvn`). No `JAVA_HOME` needed.

```bash
archlinux-java status                        # installed JDKs / current default
sudo archlinux-java set java-25-openjdk      # switch default JDK if several are installed
```

**Windows (work machine)** — needs **JDK 25** (the old `jdk21.0.11_10` no longer compiles).
`build.py` also searches `%USERPROFILE%\tools\java\jdk\*` and `%ProgramFiles%\{Java,Eclipse Adoptium,Microsoft,Zulu,…}\*`.
To force one: `$env:JAVA_HOME = "C:\Users\hb2savbranca\tools\java\jdk\jdk-25"` (PowerShell) or
`export JAVA_HOME="C:/Users/hb2savbranca/tools/java/jdk/jdk-25"` (Git Bash) — don't mix syntaxes.
`python build.py all` additionally requires WSL 2 + Ubuntu with `openjdk-25-jdk`, `maven`, `python3`.

Raw Maven equivalents (only the settings path separator changes on Windows: `".mvn\settings.xml"`):

```bash
mvn -s .mvn/settings.xml javafx:run
mvn -s .mvn/settings.xml test -Dtest=MultiThreadedDownloaderTest
mvn -s .mvn/settings.xml clean package jpackage:jpackage
```

### Build outputs

| Command (host)                 | Output                                                                          |
|--------------------------------|---------------------------------------------------------------------------------|
| `build` (Windows)              | `target/installer/windows/Linux ISO Downloader/Linux ISO Downloader.exe`        |
| `package` (Windows)            | above + `target/installer/linux-iso-downloader-windows-x64.zip`                 |
| `build` (Linux)                | `target/installer/linux/Linux ISO Downloader/bin/Linux ISO Downloader`          |
| `package` (Linux)              | above + `target/installer/linux-iso-downloader-linux-x64.tar.gz`                |
| `all` (Windows)                | Windows `package` + Linux `package` (built inside WSL)                          |

`all` workflow on Windows:

1. `clean package jpackage:jpackage` (Windows JDK) → `.exe` app-image + `.zip`
2. `wsl -d $WSL_DISTRO -- python3 build.py package --no-compile` → reuses the JAR in `target/`,
   runs only `jpackage:jpackage` with the Linux JDK and creates the `.tar.gz` inside WSL
   (so the launcher keeps its executable bit)

Maven OS profiles auto-select the icon format and output dir:

- Windows profile → `icon.ico`, dest = `target/installer/windows`
- Linux (unix family) profile → `icon.png`, dest = `target/installer/linux`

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
  and output directory. `build.py all` orchestrates both builds via WSL in one command.
