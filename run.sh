#!/usr/bin/env bash
# ─────────────────────────────────────────────────────────────────────────────
# Linux ISO Downloader — quick launcher for Linux (tested on CachyOS / Arch)
#
# Requirements:
#   sudo pacman -S jdk21-openjdk maven          # CachyOS / Arch
#   sudo apt  install openjdk-21-jdk maven      # Debian / Ubuntu
#
# Usage:
#   chmod +x run.sh
#   ./run.sh                   # run the app via Maven
#   ./run.sh build             # build a Linux app-image in target/installer/
# ─────────────────────────────────────────────────────────────────────────────

set -e

# Auto-detect JAVA_HOME if not already set
if [ -z "$JAVA_HOME" ]; then
    for candidate in \
        /usr/lib/jvm/java-21-openjdk \
        /usr/lib/jvm/java-21-openjdk-amd64 \
        /usr/lib/jvm/temurin-21 \
        /usr/java/jdk-21; do
        if [ -d "$candidate" ]; then
            export JAVA_HOME="$candidate"
            break
        fi
    done
fi

if [ -z "$JAVA_HOME" ]; then
    echo "⚠  JAVA_HOME not set. Install JDK 21 and set JAVA_HOME, or add it to PATH."
    echo "   CachyOS/Arch:  sudo pacman -S jdk21-openjdk"
    echo "   Debian/Ubuntu: sudo apt install openjdk-21-jdk"
    exit 1
fi

echo "Using JAVA_HOME: $JAVA_HOME"

MVN_OPTS='-s ".mvn/settings.xml"'

if [ "${1}" = "build" ]; then
    echo "Building Linux app-image..."
    mvn -s ".mvn/settings.xml" clean package jpackage:jpackage
    echo ""
    echo "✅  App-image created at: target/installer/Linux ISO Downloader/"
    echo "    Run it with: './target/installer/Linux ISO Downloader/bin/Linux ISO Downloader'"
elif [ "${1}" = "package" ]; then
    echo "Building Linux app-image + portable tar.gz..."
    mvn -s ".mvn/settings.xml" clean package jpackage:jpackage
    cd target/installer
    tar -czf linux-iso-downloader-linux-x64.tar.gz "Linux ISO Downloader"
    cd - > /dev/null
    echo ""
    echo "✅  Portable archive: target/installer/linux-iso-downloader-linux-x64.tar.gz"
    echo "    Copy to CachyOS, extract and run:"
    echo "    tar -xzf linux-iso-downloader-linux-x64.tar.gz"
    echo "    'Linux ISO Downloader/bin/Linux ISO Downloader'"
else
    echo "Starting Linux ISO Downloader..."
    mvn -s ".mvn/settings.xml" javafx:run
fi


