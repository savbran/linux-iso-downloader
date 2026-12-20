#!/usr/bin/env python3
"""Cross-platform build script for Linux ISO Downloader (Python 3.8+, stdlib only).

Usage:
    python build.py run                  # mvn javafx:run
    python build.py test [--test NAME]   # run all tests / a single test class
    python build.py build [--no-clean]   # native app-image for the current OS (jpackage)
    python build.py package [--no-clean] # app-image + portable archive (.tar.gz / .zip)
    python build.py all                  # Windows only: .exe + Linux build via WSL 2

On Linux/macOS you can also run ./build.py <command>; on Windows use `py build.py <command>`.

Environment overrides:
    JAVA_HOME      JDK to use (must be >= 25); auto-detected if unset/invalid
    WSL_DISTRO     WSL distro for `all` (default: Ubuntu)
    JAVA_HOME_WSL  JDK path inside WSL for `all` (default: auto-detected there)
"""
from __future__ import annotations

import argparse
import glob
import os
import platform
import re
import shutil
import subprocess
import sys
import tarfile
from pathlib import Path
from typing import NoReturn

MIN_JAVA = 25
APP_NAME = "Linux ISO Downloader"
ROOT = Path(__file__).resolve().parent
SETTINGS = ROOT / ".mvn" / "settings.xml"
INSTALLER = ROOT / "target" / "installer"

SYSTEM = platform.system()  # "Linux" | "Windows" | "Darwin"
IS_WINDOWS = SYSTEM == "Windows"
EXE = ".exe" if IS_WINDOWS else ""


def info(msg: str) -> None:
    print(f"▶  {msg}", flush=True)


def fail(msg: str) -> NoReturn:
    print(f"✖  {msg}", file=sys.stderr)
    sys.exit(1)


# ── JDK / Maven detection ────────────────────────────────────────────────────

def jdk_major(home: Path) -> int | None:
    """Major version of the JDK at `home`, or None if it is not a full JDK."""
    if not (home / "bin" / f"javac{EXE}").is_file():
        return None
    release = home / "release"
    if release.is_file():
        m = re.search(r'JAVA_VERSION="(\d+)', release.read_text(errors="ignore"))
        if m:
            return int(m.group(1))
    try:
        out = subprocess.run([str(home / "bin" / f"java{EXE}"), "-version"],
                             capture_output=True, text=True).stderr
        m = re.search(r'version "(\d+)', out)
        return int(m.group(1)) if m else None
    except OSError:
        return None


def jdk_candidates() -> list[Path]:
    if SYSTEM == "Linux":
        patterns = ["/usr/lib/jvm/default", "/usr/lib/jvm/*", "/usr/java/*", "/opt/*jdk*"]
    elif SYSTEM == "Darwin":
        patterns = ["/Library/Java/JavaVirtualMachines/*/Contents/Home"]
    else:
        pf = os.environ.get("ProgramFiles", r"C:\Program Files")
        patterns = [rf"{pf}\{vendor}\*" for vendor in
                    ("Java", "Eclipse Adoptium", "Microsoft", "Zulu", "Amazon Corretto", "BellSoft")]
        patterns.append(str(Path.home() / "tools" / "java" / "jdk" / "*"))
    found = [Path(p) for pat in patterns for p in sorted(glob.glob(pat), reverse=True)]
    javac = shutil.which("javac")
    if javac:
        found.append(Path(javac).resolve().parent.parent)
    return found


def find_jdk() -> Path:
    env = os.environ.get("JAVA_HOME")
    if env:
        ver = jdk_major(Path(env))
        if ver is not None and ver >= MIN_JAVA:
            return Path(env)
        print(f"⚠  JAVA_HOME={env} is not a JDK >= {MIN_JAVA} (found: {ver}); searching...")
    for home in jdk_candidates():
        ver = jdk_major(home)
        if ver is not None and ver >= MIN_JAVA:
            return home.resolve()
    fail(f"No JDK >= {MIN_JAVA} found. Install one and/or set JAVA_HOME.\n"
         "   CachyOS/Arch:  sudo pacman -S jdk-openjdk maven\n"
         "   Debian/Ubuntu: sudo apt install openjdk-25-jdk maven\n"
         "   Windows/macOS: install Temurin 25 (https://adoptium.net) + Maven")


def find_maven() -> str:
    mvn = shutil.which("mvn")  # resolves mvn.cmd on Windows via PATHEXT
    if not mvn:
        fail("Maven not found on PATH (CachyOS: sudo pacman -S maven).")
    return mvn


def maven(*goals: str) -> None:
    java_home = find_jdk()
    env = dict(os.environ, JAVA_HOME=str(java_home))
    env["PATH"] = str(java_home / "bin") + os.pathsep + env.get("PATH", "")
    cmd = [find_maven(), "-s", str(SETTINGS), *goals]
    print(f"   JAVA_HOME: {java_home}")
    print(f"   $ {' '.join(cmd)}", flush=True)
    rc = subprocess.run(cmd, cwd=ROOT, env=env).returncode
    if rc:
        sys.exit(rc)


# ── Packaging helpers ────────────────────────────────────────────────────────

def os_dir() -> str:
    # Must match <jpackage.dest> in the pom.xml OS profiles (unix family → linux).
    return "windows" if IS_WINDOWS else "linux"


def app_image() -> Path:
    base = INSTALLER / os_dir()
    for name in (APP_NAME, f"{APP_NAME}.app"):
        if (base / name).exists():
            return base / name
    fail(f"App-image not found in {base}")


def launcher(image: Path) -> Path:
    if IS_WINDOWS:
        return image / f"{APP_NAME}.exe"
    if SYSTEM == "Darwin":
        return image / "Contents" / "MacOS" / APP_NAME
    return image / "bin" / APP_NAME


def make_archive(image: Path) -> Path:
    arch = "arm64" if platform.machine().lower() in ("arm64", "aarch64") else "x64"
    tag = {"Windows": "windows", "Darwin": "macos"}.get(SYSTEM, "linux")
    stem = INSTALLER / f"linux-iso-downloader-{tag}-{arch}"
    if IS_WINDOWS:
        out = Path(shutil.make_archive(str(stem), "zip", image.parent, image.name))
    else:  # tar keeps the executable bit of the launcher
        out = stem.with_suffix(".tar.gz")
        with tarfile.open(out, "w:gz") as tar:
            tar.add(image, arcname=image.name)
    return out


# ── Commands ─────────────────────────────────────────────────────────────────

def cmd_run(_: argparse.Namespace) -> None:
    info("Starting the app (javafx:run)...")
    maven("javafx:run")


def cmd_test(args: argparse.Namespace) -> None:
    info("Running tests...")
    maven("test", *([f"-Dtest={args.test}"] if args.test else []))


def cmd_build(args: argparse.Namespace) -> Path:
    info(f"Building the {SYSTEM} executable (jpackage)...")
    # jpackage refuses to overwrite an existing app-image (relevant with --no-clean/--no-compile)
    shutil.rmtree(INSTALLER / os_dir(), ignore_errors=True)
    if args.no_compile:
        maven("jpackage:jpackage")
    else:
        maven(*([] if args.no_clean else ["clean"]), "package", "jpackage:jpackage")
    image = app_image()
    print(f"✅  Executable: \"{launcher(image).relative_to(ROOT)}\"")
    print(f"    Folder:     {image.relative_to(ROOT)}  (bundles the Java runtime: copy it whole)")
    return image


def cmd_package(args: argparse.Namespace) -> None:
    image = cmd_build(args)
    info("Creating portable archive...")
    print(f"✅  Archive:    {make_archive(image).relative_to(ROOT)}")


def cmd_all(args: argparse.Namespace) -> None:
    if not IS_WINDOWS:
        print(f"ℹ  {SYSTEM}: jpackage only targets the host OS, the Windows .exe must be "
              "built on Windows. Building the native package only.")
        return cmd_package(args)

    distro = os.environ.get("WSL_DISTRO", "Ubuntu")
    if not shutil.which("wsl"):
        fail("WSL not found: install WSL 2 + Ubuntu (openjdk-25-jdk, maven, python3).")

    cmd_package(args)  # Windows: clean + package + .exe + .zip

    info(f"Building Linux app-image inside WSL ({distro})...")
    wsl_root = subprocess.run(["wsl", "-d", distro, "--", "wslpath", "-u", str(ROOT)],
                              capture_output=True, text=True, check=True).stdout.strip()
    java_wsl = os.environ.get("JAVA_HOME_WSL", "")
    script = (f"cd '{wsl_root}' && "
              + (f"JAVA_HOME='{java_wsl}' " if java_wsl else "")
              + "python3 build.py package --no-compile")
    rc = subprocess.run(["wsl", "-d", distro, "--", "bash", "-lc", script]).returncode
    if rc:
        sys.exit(rc)
    print("\n✅  BUILD COMPLETE — outputs in target/installer/")


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0],
                                     formatter_class=argparse.RawDescriptionHelpFormatter,
                                     epilog="\n".join(__doc__.splitlines()[2:]))
    sub = parser.add_subparsers(dest="command", required=True)

    sub.add_parser("run", help="run the app via mvn javafx:run").set_defaults(func=cmd_run)

    p = sub.add_parser("test", help="run tests")
    p.add_argument("--test", metavar="NAME", help="single test class, e.g. MultiThreadedDownloaderTest")
    p.set_defaults(func=cmd_test)

    for name, func, hlp in (("build", cmd_build, "native app-image for this OS"),
                            ("package", cmd_package, "app-image + portable archive"),
                            ("all", cmd_all, "Windows: .exe + Linux via WSL; elsewhere = package")):
        p = sub.add_parser(name, help=hlp)
        p.add_argument("--no-clean", action="store_true", help="skip `mvn clean`")
        p.add_argument("--no-compile", action="store_true", help=argparse.SUPPRESS)
        p.set_defaults(func=func)

    args = parser.parse_args()
    args.func(args)


if __name__ == "__main__":
    main()
