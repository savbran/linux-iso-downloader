# Linux ISO Downloader — Agent Instructions

Single source of AI context for this repo. It lives here because Copilot Chat in JetBrains IDEs,
Visual Studio and Eclipse only reads `.github/copilot-instructions.md`; the root `AGENTS.md`
(read by Copilot CLI/cloud agent, Codex, Cursor, Gemini CLI, …) just points to this file.
Reusable task procedures are Agent Skills in `.github/skills/` — see [Skills](#skills).

## Project overview

**Linux ISO Downloader** — a JavaFX 25 desktop application.
The user picks a Linux distro → sees available ISOs fetched live from
the distro's mirror → selects one → downloads it using multithreaded
HTTP Range requests with cancel/resume support. Up to 3 ISOs download in parallel
(further requests are queued); progress is persisted so downloads resume after a restart.

**Distros:** CachyOS · Debian (Live) · Fedora (Workstation, KDE) · Linux Mint · Ubuntu Desktop LTS · ZorinOS

**Stack:** Java 25 · JavaFX 25.0.5.1 · Maven · Jsoup 1.24 (mirror scraping) · JUnit 6 · Mockito 5

**Repository:** public on GitHub (`savbran/linux-iso-downloader`). Never commit credentials,
tokens, personal/corporate paths or usernames (use `%USERPROFILE%` / `$HOME` in examples).
`.idea/`, `.vscode/`, `target/`, `__pycache__/` are git-ignored.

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

Write commands as `python build.py …` (docs/README convention; `python3`/`./build.py` also work
on Linux), `py build.py …` on Windows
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
To force one: `$env:JAVA_HOME = "$env:USERPROFILE\tools\java\jdk\jdk-25"` (PowerShell) or
`export JAVA_HOME="$USERPROFILE/tools/java/jdk/jdk-25"` (Git Bash) — don't mix syntaxes.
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
App.java                        Entry point; loads main.fxml, sets the window/taskbar icon
                                (resources/com/linuxiso/icon.png = copy of src/main/packaging/icon.png;
                                jpackage --icon only applies to the launcher file)
ui/MainController.java          Single FXML controller for the whole UI (incl. parallel download scheduling)
ui/DownloadJob.java             One downloads-list entry: Distro, IsoFile, destination, resume flag, JavaFX
                                properties (state QUEUED/RUNNING/VERIFYING/COMPLETED/FAILED/CANCELLED,
                                progress, message)
ui/DownloadQueue.java           Keeps stable list positions and a separate FIFO queue for pending jobs.
resources/com/linuxiso/main.fxml  BorderPane: left = distro list, center = ISO table
                                + Download button, bottom = downloads list + fixed status bar

model/
  Distro.java                   Enum of 6 supported distros (CACHYOS, DEBIAN, FEDORA, LINUX_MINT, UBUNTU, ZORIN_OS)
                                Each carries displayName (shown in the UI list, enum order) + baseUrl;
                                services read it as BASE_URL = Distro.X.getBaseUrl()
  IsoFile.java                  Value object: name, url, sizeBytes (-1 = unknown; may be rounded, e.g. Mint "3G"),
                                checksum + checksumAlgorithm (optional pre-fetched checksum)
  Checksum.java                 Expected digest algorithm and value

service/
  DistroService.java            Interface: List<IsoFile> fetchAvailableIsos(), lazy
                                Optional<Checksum> fetchChecksum(IsoFile)
  impl/
    DebianService.java          Apache auto-index at https://cdimage.debian.org/debian-cd/current-live/amd64/iso-hybrid/
                                Tries ApacheDirParser.sizeFromRow() first (zero extra requests if sizes are in HTML).
                                Falls back to parallel HEAD requests (one virtual thread per ISO, 10 s timeout each)
                                for any ISO whose size could not be read from HTML.
                                Uses pool.shutdown() before f.get() loop to avoid try-with-resources blocking.
    CachyOSService.java         Recursive: scans all date-named subdirs (e.g. 260308/, 260426/) under
                                https://mirror.cachyos.org/ISO/desktop/ — table listing with IEC sizes ("2.8 GiB").
    FedoraService.java          Via official redirector https://download.fedoraproject.org/pub/fedora/linux/releases/
                                (redirects to a nearby mirror; resolve links with absUrl()). Newest release dir
                                (sorted numerically) with ISOs; lists only <ver>/{Workstation,KDE}/x86_64/iso/.
                                Sends explicit USER_AGENT: dl.fedoraproject.org shows an Anubis bot challenge
                                to browser-like UAs (Jsoup default) → empty listing. After a Fedora download
                                is requested, fetches HTTPS mirrors for that ISO via Fedora MirrorManager.
    MirrorBenchmark.java        Measures bounded HTTP Range samples in parallel and ranks
                                Fedora and Linux Mint mirrors before the download dialog.
    LinuxMintService.java       Two-level: official mirror https://pub.linuxmint.io/stable/ (nginx, gzip,
                                rounded sizes "3G"); falls back to mirror.dogado.de, then mirrors.kernel.org
                                (kernel.org/edge.kernel.org time out since 2026-12). Version dirs ("22.3/", "27/")
                                are sorted numerically (listing order is NOT reliable: "22/" can follow "22.3/");
                                lists the newest version that already contains ISOs (new dirs may be empty).
                                At download time, reads official release/edition pages and extracts HTTPS
                                mirror links for the exact version and ISO.
    UbuntuService.java          Two-level: scans version dirs "YY.04/" (even year >= 24) under
                                https://releases.ubuntu.com/ — enters each "<ver>" subdir directly;
                                collects only desktop-amd64 .iso files via selector
                                "tr a[href*=desktop-amd64][href$=.iso]" (scoped to <tr> to skip
                                the descriptive link outside the table that lacks a size <td>);
                                deduplication via LinkedHashSet; size via ApacheDirParser.sizeFromRow().
                                Only canonical dirs (24.04/, 26.04/) visited, not point-release dirs
                                (24.04.1/, …) to avoid duplicates.
    ZorinOSService.java         Two-level: scans all version dirs (15/, 16/, …) at mirror.23m.com/zorinos/isos/
                                (display name "ZorinOS Core")
    ApacheDirParser.java        Shared utility for parsing file sizes from Apache/nginx directory listings.
                                Handles: table <td> cells, <pre>/nginx text nodes, &nbsp; (U+00A0), IEC units ("GiB").
    ChecksumLookup.java         Lazy checksum manifest/sidecar retrieval and GNU/BSD filename matching.
                                Sidecars may be served as application/octet-stream (e.g. CachyOS).

download/
  DownloadChunk.java            Byte-range value object (index, startByte, endByte)
  MultiThreadedDownloader.java  HEAD → 50 MB chunk split → parallel download with RandomAccessFile
                                Validates HTTP status, Content-Range and response byte counts.
                                Supports cancel() and resume via skipChunks. Fires onDownloadStarted and
                                onChunkCompleted callbacks to persist progress.
                                Single-use: cancel() before/while download() runs → InterruptedException;
                                isCancelled() tells cancel apart from network errors.
  DownloadProgressFile.java     Reads/writes <file>.ldprogress alongside partial ISOs for persistent resume.
                                Format: Java .properties (url, totalBytes, threadCount, completedChunks).
  ChecksumVerifier.java         Streams a downloaded ISO through MessageDigest and compares the expected digest.
```

### UI behaviour

- **Bottom status bar** (`downloadProgress` + `statusLabel` + `statusIndicator`)
  stays below the downloads list and shows the state of the **selected ISO** on
  disk. `mirrorStatusLabel` independently shows mirror lookup/selection while
  active; per-download progress lives in the downloads list.
- Main window is 900×680 (`App.java`); application and JavaFX control text is
  English. `App.init()` sets the default locale to English while retaining the
  system format locale for numbers. The native folder chooser may use the OS
  language. Keep new UI messages in English.
- The title banner uses the animated `snow-overlay-16x9-night.gif` resource,
  cropped to fill its width while preserving its aspect ratio.
- **Status indicator** (`Circle` next to `statusLabel`):
    - 🟢 `LIMEGREEN` — full file already on disk
    - 🟡 `GOLD`      — partial file (.ldprogress) found on disk, or duplicate download request
    - 🔴 `RED`       — file read/remove error
    - hidden — no file on disk; ISO currently downloading/queued; on distro change
- **Download button** is right-aligned below the ISO table. Double-clicking an ISO row also triggers
  `onDownloadClicked()`.
- **Fedora and Linux Mint mirror choice**: after choosing the destination, the app
  fetches official mirror links and measures short Range samples off the FX thread.
  At most eight samples run at once, with a 20-second overall measurement limit;
  Mint candidates are shuffled to avoid bias from the geographic listing order.
  Unmeasured mirrors remain available. The fastest measured mirror is selected
  by default; the speeds are estimates.
  The previous mirror remains available for resuming a partial download;
  changing mirrors requires restarting it. If measurement fails for all mirrors,
  the previous mirror is selected. If the list cannot be loaded, the user can
  explicitly choose the current or previous partial-download mirror, or cancel.
- **Right-click** on a row whose ISO is on disk (and not downloading) shows **"🗑 Remove file"**,
  which deletes the ISO and its `.ldprogress`, then resets the status bar.
- **Parallel downloads**: up to `MAX_PARALLEL_DOWNLOADS` (3) ISOs download at the same time, each
  with `THREADS_PER_DOWNLOAD` (4) HTTP connections → max 12 connections. Further requests wait
  as `QUEUED` and start FIFO as soon as a slot frees up (success, error or cancel).
    - The downloads section (summary label + `ListView<DownloadJob>`) appears when the list is
      not empty. Each row: name, progress bar, downloaded/total bytes and speed in MB/s,
      status text, buttons ⏹ Cancel (queued), ⏸ Pause (running),
      ↻ Resume (paused/failed → re-queued with resume), ✖ Remove from list (finished).
      Pausing or resuming keeps the entry in place; retries join the end of the FIFO queue.
    - After transfer, the job enters `VERIFYING`; its row shows verification status and result.
      Verification runs on a virtual thread and releases the download slot immediately. A missing
      checksum is reported as "Checksum unavailable"; a mismatch or verification error marks
      the job FAILED and leaves the ISO on disk. The destination remains active during verification.
    - Row progress bar colour (`-fx-accent`, set in `DownloadJobCell.updateButtons`): orange
      `#FF7E00` in every state except COMPLETED, which is green `#2e9e44`.
      Indeterminate (-1) while the job connects.
    - **"🗑 Clear queue"** removes queued jobs; **"🧹 Remove finished"** removes finished ones.
    - The same destination file can't be queued/downloaded twice (`findActiveJob`).
    - Closing the window cancels running downloads (`App` → `MainController.shutdown()`);
      `.ldprogress` is kept so they can be resumed later.

### README architecture diagram

`readme-assets/data-flow.svg` is the diagram source; `readme-assets/data-flow.jpg`
is its rendered image embedded in `README.md`. Keep both files: after editing
the SVG, regenerate the JPEG with:

```bash
rsvg-convert -b white readme-assets/data-flow.svg |
  magick png:- -quality 95 readme-assets/data-flow.jpg
```

The diagram summarizes the JavaFX UI, `MainController` / `DownloadQueue`,
`DistroService` and mirror/checksum services, download and verification,
external mirrors, and local ISO / resume-state persistence. Preserve the
high-level layout, component icons in each box's upper-right corner, and
short direct connectors. Keep arrow labels clear of connector lines and
component text; background network work runs off the JavaFX UI thread.

### Data flow

1. User selects `Distro` → `MainController` calls
   `DistroService.fetchAvailableIsos()` on a virtual thread (`Thread.ofVirtual()`)

2. Result populates the `TableView<IsoFile>`

3. User selects an ISO → `MainController` checks `<lastDir>/<isoName>.ldprogress` via
   `DownloadProgressFile.load()` and updates the progress bar, status label **and status
   indicator Circle** immediately (🟢 full file, 🟡 partial, hidden if absent).

4. User clicks Download (or **double-clicks** the row) → `DirectoryChooser` (defaults to last used dir, saved in
   `java.util.prefs.Preferences`):
    - For Fedora and Linux Mint, choose a mirror; the fastest measured is selected.
      A partial can only be resumed with its original mirror.
    - If `.ldprogress` found for the URL → dialog: Resume / Restart
    - If ISO file exists without `.ldprogress` → dialog: Overwrite / Cancel
    - Otherwise → fresh download
    - If that file is already downloading/queued → refused (GOLD warning)
    - A `DownloadJob` is added; it starts now if < 3 are running, otherwise it waits in the queue.
      The resume chunks are read from `.ldprogress` **when the job starts**, not when it is queued.

5. `MultiThreadedDownloader.download(url, path, progress, skipChunks, resumeTotalBytes)` runs on
   a virtual thread. `onDownloadStarted` saves initial `.ldprogress`, then `onChunkCompleted`
   updates it after each validated chunk.

6. Progress updates are throttled per job (latest value in `AtomicLong`s + one pending
   `Platform.runLater()` at a time) so parallel downloads don't flood the JavaFX thread.
   Format: `< 1 MB → "X KB"`, `< 1 GB → "X.XXX MB"`, `≥ 1 GB → "X.XXX GB"`.
   Transfer speed is sampled per job at one-second intervals and shown in decimal MB/s.

7. On download success: `.ldprogress` deleted and the download slot released. Checksum retrieval
   and streaming verification then run on a virtual thread; the row reports pass, mismatch, or
   unavailable. On cancel/download error: `.ldprogress` kept for future resume.

## Key conventions

- **All network I/O on virtual threads** (`Thread.ofVirtual().start(task)`),
  never on the JavaFX Application Thread.

- **`DistroService` is the extension point** — add a new distro by: (1) adding
  an entry to `Distro` enum, (2) implementing `DistroService`,
  (3) registering it in `MainController.initialize()`.

- **Chunk size is fixed at 50 MB** (`MultiThreadedDownloader.CHUNK_SIZE_BYTES`).
  The UI uses 4 threads per ISO (`MainController.THREADS_PER_DOWNLOAD`; the downloader's
  `DEFAULT_THREAD_COUNT` is 8). Chunk indices don't depend on the thread count. This gives fine-grained
  resume: at most 50 MB is re-downloaded after an interruption.

- **Multithreaded download** uses `RandomAccessFile.seek()` + `synchronized(raf)`
  to write chunks directly at their file offset, avoiding any reassembly step.
  Each chunk requires HTTP 206, the exact `Content-Range`, and the expected body size.
  Falls back to single-thread if the server doesn't send `accept-ranges: bytes`;
  a partial download with completed chunks must instead be restarted.

- **Cancel/Resume**: `MultiThreadedDownloader.cancel()` sets a volatile flag and
  shuts down the executor and closes active streams. `DownloadProgressFile` persists
  completed chunk indices; before resuming, the remote size, local file length and
  chunk indices are checked against the saved state.

- **`splitIntoChunks(long totalBytes)` is public static** — used by both the
  downloader and `MainController.computeAlreadyDownloaded()` to avoid duplicated logic.

- **Last download directory** is persisted via `java.util.prefs.Preferences`
  (key `lastDownloadDir`) so `DirectoryChooser` reopens in the right place.

- **No DI framework** — services are instantiated directly in `MainController`.
  Keep this simple unless the project grows significantly.

- **Download scheduling** lives in `MainController`: `DownloadQueue` maintains the
  `ObservableList<DownloadJob> jobs` for display and a separate FIFO of pending jobs
  (JavaFX thread only). `enqueue()` → `startQueuedJobs()` starts
  QUEUED jobs until `MAX_PARALLEL_DOWNLOADS` are RUNNING; a VERIFYING job does not occupy a slot.
  `onJobFinished()` calls it when transfer ends.
  `startDownload(DownloadJob)` creates a new `MultiThreadedDownloader` per job (never reuse one),
  saves `.ldprogress` under `synchronized (job)` and detects cancel via `isCancelled()`,
  not via the exception message.

- **Checksum verification**: after download success, use an `IsoFile` checksum if supplied; otherwise
  call `DistroService.fetchChecksum()` lazily. `ChecksumLookup` retrieves manifests/sidecars and matches
  GNU/BSD entries by filename. `ChecksumVerifier` uses a stateless streaming `MessageDigest` (SHA256,
  SHA512, or MD5). Verification status is shown in the job row; a missing checksum is not an error,
  while a mismatch or retrieval/verification error marks the job failed. The app does not authenticate
  checksum manifests or verify their PGP signatures.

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
  `requires`: `javafx.controls`, `javafx.fxml`, `java.net.http`, `java.prefs`, `org.jsoup`
  (`jdk.crypto.ec` is not required here: it's added to the runtime via jpackage `<addModules>`).
  `--enable-native-access=javafx.graphics` is passed in both javafx-maven-plugin `<options>`
  and jpackage `<javaOptions>` (silences the JDK 25 restricted-method warning).

- **jpackage** produces a self-contained `app-image` under `target/installer/`.
  Windows build → `target/installer/windows/`, Linux build → `target/installer/linux/`.
  `jdk.crypto.ec` and `jdk.crypto.cryptoki` are explicitly added via `<addModules>`
  in `pom.xml` to support HTTPS mirrors using ECDSA certificates (e.g. Let's Encrypt E8).
  Maven OS profiles (`windows` / `linux`) auto-select the correct icon format (`.ico` / `.png`)
  and output directory. `build.py all` orchestrates both builds via WSL in one command.

## Tests & verification

- Unit tests (`src/test/java`): `MultiThreadedDownloaderTest` (chunk split, cancel before start),
  `LinuxMintServiceTest` and `FedoraServiceTest` (numeric version sorting via `latestFirst`),
  `ChecksumLookupTest` (manifest parsing), `ChecksumVerifierTest` (digest comparison),
  `DownloadHttpTest` (offline HTTP range, fallback, resume and cancellation), and
  `DownloadJobTest` (transfer-rate sampling on resume).
  Run with `python build.py test`. Keep tests offline: no real mirror access in committed tests.
- To check a scraper against the live mirror, write a temporary JUnit test that calls
  `fetchAvailableIsos()` and prints the result, run it, then **delete it**.
- After UI/download changes: `python build.py package`, then launch the executable
  (never while a build is still running: the runtime image is being rewritten).

## Editing notes for agents

- In Markdown, keep text lines to at most 80 columns where practical, and
  separate list items with a blank line (including nested lists).
- Many files use **CRLF** line endings: preserve them (normalise to `\n`, edit, restore `\r\n`).
- For SonarQube findings, keep methods understandable and within the configured cognitive-complexity
  and loop-exit limits; extract cohesive helpers without changing behavior. Java 25 supports `_`
  for intentionally unused catch parameters.
- Keep `README.md`, this file and `.github/skills/*/SKILL.md` in sync with code changes.
  Put new AI context **here**, not in `AGENTS.md` (keep that one a short pointer).
- `.github/java-upgrade/` is generated by an IDE extension and git-ignored: don't edit it.
- New skill: `.github/skills/<name>/SKILL.md` with `name` (= folder name) and a `description`
  saying *when* to use it; add it to the table below.
- Run `python build.py test` (plus `python build.py package` for UI/download changes) and
  review the diff before committing.

## Skills

Agent Skills (open format: folder + `SKILL.md` with `name`/`description` front matter). Copilot
(CLI, VS Code, JetBrains → Chat ⚙️ → Customizations) discovers them in `.github/skills/` and loads
one on demand when the request matches its description:

| Skill                              | When to use                                        |
|------------------------------------|----------------------------------------------------|
| `.github/skills/add-distro/`       | Add support for a new Linux distribution           |
| `.github/skills/fix-scraper/`      | An ISO list is empty, wrong or times out           |
| `.github/skills/add-checksum-verification/` | Verify ISO integrity (SHA256) after download |
| `.github/skills/add-download-history/`      | Persistent log + view of completed downloads |
