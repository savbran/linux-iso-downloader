# Linux ISO Downloader

JavaFX 25 desktop app to browse and download Linux ISOs from official mirrors,
with multithreaded HTTP Range requests and cancel/resume support.

**Distros:** CachyOS · Debian (Live) · Linux Mint · Ubuntu Desktop LTS · ZorinOS

---

## Requirements

- Java JDK 25+ · Maven 3.x (JavaFX 25 is pulled by Maven) · Python 3.8+ (build script)
- Maven always runs with `-s .mvn/settings.xml` (handled by `build.py`): it bypasses your
  usual Maven repo and uses Maven Central for JavaFX and jpackage dependencies.

### Install the toolchain

```bash
sudo pacman -S --needed jdk-openjdk maven python   # Arch / CachyOS
sudo apt install openjdk-25-jdk maven python3      # Debian / Ubuntu
```

Windows: install JDK 25 (e.g. [Temurin](https://adoptium.net)), Maven and Python 3, all on `PATH`.

## Build & run — `build.py` (Linux, Windows, macOS)

One script for every OS. It detects the OS, finds a JDK >= 25 (or uses `JAVA_HOME`) and Maven.
Use `./build.py` or `python3 build.py` on Linux, and `py build.py` on Windows (PowerShell, cmd or Git Bash).

```bash
python build.py run                       # start the app from source
python build.py test                      # run all tests
python build.py test --test MultiThreadedDownloaderTest
python build.py build                     # native executable for the current OS
python build.py package                   # executable + portable archive
python build.py all                       # Windows: .exe + Linux build via WSL 2
python build.py --help
```

`--no-clean` skips `mvn clean` for `build`, `package` and `all`.

### Outputs

| OS      | Executable                                                                 | Archive (`package`)                                      |
|---------|----------------------------------------------------------------------------|----------------------------------------------------------|
| Linux   | `target/installer/linux/Linux ISO Downloader/bin/Linux ISO Downloader`     | `target/installer/linux-iso-downloader-linux-x64.tar.gz` |
| Windows | `target/installer/windows/Linux ISO Downloader/Linux ISO Downloader.exe`   | `target/installer/linux-iso-downloader-windows-x64.zip`  |

The app-image bundles its own Java runtime: copy the whole `Linux ISO Downloader` folder
(or the archive) to another PC, and it runs without Java installed.

```bash
# Linux: run the portable build on another PC
tar -xzf linux-iso-downloader-linux-x64.tar.gz
"Linux ISO Downloader/bin/Linux ISO Downloader"
```

### Notes

- `jpackage` only builds for the **host OS**: the Windows `.exe` must be built on Windows.
  `build.py all` on Windows also builds the Linux version inside WSL 2. That needs Ubuntu with
  `openjdk-25-jdk`, `maven` and `python3`; override with `WSL_DISTRO` / `JAVA_HOME_WSL`.
  On Linux, `all` is the same as `package`.
- Any `mvn clean …` (also from the IDE Maven panel) **deletes `target/installer`**, and
  `mvn package` alone builds only the JAR.
- Don't run two builds at once (e.g. terminal + IDE): jlink fails with `Duplicate entry`.
- Force a specific JDK with `JAVA_HOME`, e.g. `export JAVA_HOME=/usr/lib/jvm/java-25-openjdk`
  (Linux) or `$env:JAVA_HOME = "C:\path\to\jdk-25"` (PowerShell).

## Architecture & conventions

See [`docs/copilot-instructions.md`](docs/copilot-instructions.md).
