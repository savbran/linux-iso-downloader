# Linux ISO Downloader

JavaFX 21 desktop app to browse and download Linux ISOs from official mirrors,
with multithreaded HTTP Range requests and cancel/resume support.

**Distros:** CachyOS · Debian (Live) · Linux Mint · Ubuntu Desktop LTS · ZorinOS

---

## Requirements

- Java JDK 21 · Maven 3.x
- Always pass `-s ".mvn/settings.xml"` to Maven. Used to bypass your current mvn
  repo and use the one defined in this project which includes necessary
  dependencies for JavaFX and jpackage.

## Quick start

```bash
# run
mvn -s ".mvn/settings.xml" javafx:run

# test
mvn -s ".mvn/settings.xml" test

# build Windows .exe
mvn -s ".mvn/settings.xml" clean package jpackage:jpackage
# → target/installer/windows/Linux ISO Downloader/Linux ISO Downloader.exe

# build Windows + Linux (requires WSL 2 + Ubuntu)
./build-all.sh
# → target/installer/linux-iso-downloader-linux-x64.tar.gz
```

## Run on Linux

```bash
# portable binary (no Java needed)
tar -xzf linux-iso-downloader-linux-x64.tar.gz
"Linux ISO Downloader/bin/Linux ISO Downloader"

# build from source
sudo pacman -S jdk21-openjdk maven   # Arch/CachyOS
# sudo apt install openjdk-21-jdk maven  # Debian/Ubuntu
./run.sh
```

## Architecture & conventions

See [`docs/copilot-instructions.md`](docs/copilot-instructions.md).
