#!/usr/bin/env bash
# ─────────────────────────────────────────────────────────────────────────────
# build-all.sh — Build Windows .exe + Linux app-image in one shot
#
# Requires (on the Windows host):
#   - Git Bash / MINGW64
#   - JDK 21 (Windows)
#   - Maven (Windows)
#   - WSL 2 with Ubuntu (or Debian) distro + openjdk-21-jdk + maven installed
#
# Run from the project root:
#   chmod +x build-all.sh
#   ./build-all.sh
#
# Output:
#   target/installer/windows/Linux ISO Downloader/Linux ISO Downloader.exe
#   target/installer/linux/Linux ISO Downloader/bin/Linux ISO Downloader
#   target/installer/linux-iso-downloader-linux-x64.tar.gz
# ─────────────────────────────────────────────────────────────────────────────

set -e

JAVA_HOME_WIN="C:/Users/hb2savbranca/tools/java/jdk/jdk21.0.11_10"
JAVA_HOME_WSL="/usr/lib/jvm/java-21-openjdk-amd64"
WSL_DISTRO="Ubuntu"

# Resolve project root (Git Bash → Windows path → WSL path)
WIN_ROOT="$(pwd -W)"
WSL_ROOT="$(wsl -d "$WSL_DISTRO" -- wslpath -u "$WIN_ROOT")"

echo "╔══════════════════════════════════════════════════╗"
echo "║   Linux ISO Downloader — Full Build              ║"
echo "╚══════════════════════════════════════════════════╝"
echo ""
echo "Project root (Windows): $WIN_ROOT"
echo "Project root (WSL):     $WSL_ROOT"
echo ""

# ── Step 1: Compile & package JAR (Windows Maven) ────────────────────────────
echo "▶  Step 1/4 — Compile & package JAR..."
export JAVA_HOME="$JAVA_HOME_WIN"
mvn -s ".mvn/settings.xml" clean package -q
echo "   ✅  JAR + deps ready in target/"
echo ""

# ── Step 2: Windows app-image ─────────────────────────────────────────────────
echo "▶  Step 2/4 — Windows app-image (jpackage)..."
mvn -s ".mvn/settings.xml" jpackage:jpackage -q
echo "   ✅  target/installer/windows/Linux ISO Downloader/Linux ISO Downloader.exe"
echo ""

# ── Step 3: Linux app-image (via WSL) ────────────────────────────────────────
echo "▶  Step 3/4 — Linux app-image (WSL jpackage)..."
wsl -d "$WSL_DISTRO" -- bash -c "
  set -e
  export JAVA_HOME='$JAVA_HOME_WSL'
  cd '$WSL_ROOT'
  mvn -s '.mvn/settings.xml' jpackage:jpackage -q
"
echo "   ✅  target/installer/linux/Linux ISO Downloader/bin/Linux ISO Downloader"
echo ""

# ── Step 4: Package Linux tar.gz ─────────────────────────────────────────────
echo "▶  Step 4/4 — Packaging Linux tar.gz..."
wsl -d "$WSL_DISTRO" -- bash -c "
  set -e
  cd '$WSL_ROOT/target/installer/linux'
  tar -czf '../linux-iso-downloader-linux-x64.tar.gz' 'Linux ISO Downloader'
"
echo "   ✅  target/installer/linux-iso-downloader-linux-x64.tar.gz"
echo ""

echo "╔══════════════════════════════════════════════════╗"
echo "║   BUILD COMPLETE                                 ║"
echo "╚══════════════════════════════════════════════════╝"
echo ""
echo "  Windows .exe :"
echo "    target/installer/windows/Linux ISO Downloader/Linux ISO Downloader.exe"
echo ""
echo "  Linux binary  :"
echo "    target/installer/linux-iso-downloader-linux-x64.tar.gz"
echo "    (extract + run: 'Linux ISO Downloader/bin/Linux ISO Downloader')"

