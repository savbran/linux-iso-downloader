# Linux ISO Downloader

![Linux ISO Downloader icon](readme-assets/icon.png)

Java GUI stand-alone desktop app (JavaFX) for browsing and downloading Linux
ISOs, with parallel downloads, pause/resume and checksum verification when
available. The download list shows progress, speed and verification results;
checksums are not authenticated, and files are kept if verification fails.
The interface is in English; the system folder chooser may use the OS language.
Pausing or resuming a download does not change its position in the list.
Download progress bars stay orange until completion, when they turn green.
The status bar stays at the bottom, including during mirror selection.
For Fedora and Linux Mint, choose an official HTTPS mirror before each download.
A short speed test selects the fastest measured mirror; results can vary.
Switching mirrors for a partial download requires restarting it.

**Distros:**

1. CachyOS

2. Debian (Live)

3. Fedora (Workstation, KDE)

4. Linux Mint

5. Ubuntu Desktop LTS

6. ZorinOS

## Table of contents

2. [Build & run — `build.py`](#2-build--run--buildpy)

   - [2.1. Tools](#21-tools)

   - [2.2. Commands](#22-commands)

3. [Creating the Linux executable](#3-creating-the-linux-executable)

   - [3.1. Install the toolchain](#31-install-the-toolchain)

   - [3.2. Build](#32-build)

   - [3.3. Output](#33-output)

4. [Creating the Windows executable](#4-creating-the-windows-executable)

   - [4.1. Install the toolchain](#41-install-the-toolchain)

   - [4.2. Build](#42-build)

   - [4.3. Output](#43-output)

5. [Troubleshooting](#5-troubleshooting)

6. [Architecture & conventions](#6-architecture--conventions)

   - [6.1. Data flow](#61-data-flow)

## 2. Build & run — `build.py`

### 2.1. Tools

- Java JDK 25+ · Maven 3.x (JavaFX 25 is pulled by Maven) · Python 3.8+
  (build script)

- Maven always runs with `-s .mvn/settings.xml` (handled by `build.py`): it
  bypasses your usual Maven repo and uses Maven Central for JavaFX and jpackage
  dependencies.

### 2.2. Commands

One cross-platform script (Python stdlib only). It detects the OS, finds a
JDK >= 25 (or uses `JAVA_HOME`) and Maven.

```bash
python build.py run                       # start the app from source
python build.py test                      # run all tests
python build.py test --test MultiThreadedDownloaderTest
python build.py build                     # native executable for this OS
python build.py package                   # executable + portable archive
python build.py all                       # Windows + Linux via WSL 2
python build.py --help
```

`--no-clean` skips `mvn clean` for `build`, `package` and `all`.

> `jpackage` only builds for the **host OS**: the Linux executable is built on
> Linux (or WSL), the Windows `.exe` on Windows. The executable is not a single
> file: it lives in a `Linux ISO Downloader` folder that also bundles its own
> Java runtime. Copy the whole folder (or the archive) to another PC and it
> runs without Java installed.

## 3. Creating the Linux executable

### 3.1. Install the toolchain

```bash
sudo pacman -S --needed jdk-openjdk maven python   # Arch / CachyOS
sudo apt install openjdk-25-jdk maven python3      # Debian / Ubuntu
java -version && mvn -v                            # verify: JDK >= 25
```

To force a specific JDK: `export JAVA_HOME=/usr/lib/jvm/java-25-openjdk`.

### 3.2. Build

```bash
python build.py build       # executable only
python build.py package     # executable + portable .tar.gz
```

(`python3 build.py …` or `./build.py …` work too.)

### 3.3. Output

| File | Description |
|---|---|
| `target/installer/linux/Linux ISO Downloader/bin/Linux ISO Downloader` | ELF |
| `target/installer/linux-iso-downloader-linux-x64.tar.gz` | portable archive |

```bash
# run it
"./target/installer/linux/Linux ISO Downloader/bin/Linux ISO Downloader"

# on another Linux PC (no Java needed)
tar -xzf linux-iso-downloader-linux-x64.tar.gz
"Linux ISO Downloader/bin/Linux ISO Downloader"
```

> On Linux `python build.py all` is the same as `package`: the Windows `.exe`
> can't be built here.

## 4. Creating the Windows executable

### 4.1. Install the toolchain

- JDK 25 (e.g. [Temurin](https://adoptium.net)), Maven 3.x and Python 3
  (`py` launcher), all on `PATH`.

- `build.py` finds the JDK in
  `%ProgramFiles%\{Java,Eclipse Adoptium,Microsoft,Zulu,…}` and
  `%USERPROFILE%\tools\java\jdk\*`. To force one:

```powershell
$env:JAVA_HOME = "C:\path\to\jdk-25"        # PowerShell
```

```bash
export JAVA_HOME="C:/path/to/jdk-25"         # Git Bash
```

### 4.2. Build

Same commands in PowerShell, cmd or Git Bash:

```powershell
py build.py build       # .exe only
py build.py package     # .exe + portable .zip
py build.py all         # Windows + Linux executable and archives via WSL 2
```

`all` requires WSL 2 with Ubuntu and `openjdk-25-jdk`, `maven`, `python3`
installed inside it. Override the distro or JDK with `WSL_DISTRO` /
`JAVA_HOME_WSL`.

### 4.3. Output

| File | Description |
|---|---|
|`target\installer\windows\Linux ISO Downloader\Linux ISO Downloader.exe`|EXE|
| `target\installer\linux-iso-downloader-windows-x64.zip` | portable archive |
| `target\installer\linux\…` + `linux-iso-downloader-linux-x64.tar.gz` | `all` |

To distribute, copy the whole `Linux ISO Downloader` folder or the `.zip`
(not the `.exe` alone).

## 5. Troubleshooting

- Any `mvn clean …` (also from the IDE Maven panel) **deletes
  `target/installer`**, and `mvn package` alone builds only the JAR: use
  `build.py build`/`package` for the executable.

- Don't run two builds at once (e.g. terminal + IDE): jlink fails with
  `Duplicate entry`.

## 6. Architecture & conventions

See [`.github/copilot-instructions.md`](.github/copilot-instructions.md)
(AI/agent context) and the skills in [`.github/skills/`](.github/skills/).

### 6.1. Data flow

![Data flow](readme-assets/data-flow.svg)
