# Linux ISO Downloader

A JavaFX 21 desktop application to browse and download Linux ISO images
from official mirrors using multithreaded HTTP Range requests with cancel/resume support.

**Supported distros:** CachyOS · Debian (Live) · Linux Mint · Ubuntu Desktop LTS · ZorinOS

---

## Requirements

- Java JDK 21
- Maven 3.x

---

## Build

> The project uses a local `settings.xml` to bypass the corporate Nexus proxy —
> always pass `-s ".mvn/settings.xml"` to Maven.

### Set JAVA_HOME (if not already set)

**Bash / Git Bash:**

```bash
export JAVA_HOME="C:/Users/hb2savbranca/tools/java/jdk/jdk21.0.11_10"
```

**PowerShell:**

```powershell
$env:JAVA_HOME = "C:\Users\hb2savbranca\tools\java\jdk\jdk21.0.11_10"
```

### Common commands

| Goal                     | Command                                                              |
|--------------------------|----------------------------------------------------------------------|
| Run the app              | `mvn -s ".mvn/settings.xml" javafx:run`                              |
| Compile only             | `mvn -s ".mvn/settings.xml" compile`                                 |
| Run all tests            | `mvn -s ".mvn/settings.xml" test`                                    |
| Run a single test        | `mvn -s ".mvn/settings.xml" test -Dtest=MultiThreadedDownloaderTest` |
| Build JAR                | `mvn -s ".mvn/settings.xml" package`                                 |
| **Build .exe app-image** | `mvn -s ".mvn/settings.xml" clean package jpackage:jpackage`         |
| **Build Windows + Linux**| `./build-all.sh`                                                     |

### Output

After a successful build, the self-contained Windows executable is at:

```
target\installer\windows\Linux ISO Downloader\Linux ISO Downloader.exe
```

To build **both Windows and Linux** in one command (requires WSL 2 + Ubuntu):

```bash
chmod +x build-all.sh
./build-all.sh
```

Output:
```
target/installer/windows/Linux ISO Downloader/Linux ISO Downloader.exe
target/installer/linux-iso-downloader-linux-x64.tar.gz
```

The app-images bundle their own JRE — no Java installation required on the target machine.

---

## Running on Linux (CachyOS / Arch)

### Option A — Portable binary (no Java needed)

A pre-built Linux x64 app-image (bundles its own JRE) is available at:

```
target/installer/linux-iso-downloader-linux-x64.tar.gz
```

Copy it to CachyOS and run:

```bash
tar -xzf linux-iso-downloader-linux-x64.tar.gz
"Linux ISO Downloader/bin/Linux ISO Downloader"
```

No Java installation needed — the JRE is bundled inside.

### Option B — Build from source on Linux

#### 1. Install dependencies

```bash
# CachyOS / Arch
sudo pacman -S jdk21-openjdk maven

# Debian / Ubuntu
sudo apt install openjdk-21-jdk maven
```

#### 2. Run directly

```bash
chmod +x run.sh
./run.sh
```

#### 3. Build a portable tar.gz (on Linux)

```bash
./run.sh package
# → target/installer/linux-iso-downloader-linux-x64.tar.gz
```

> The build auto-detects the OS: `.ico` icon on Windows, `.png` on Linux (via Maven profiles).

---

## Architecture

See [`docs/agents/copilot-instructions.md`](docs/agents/copilot-instructions.md) for the full
architecture, data flow, and coding conventions.

