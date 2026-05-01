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

### Output

After a successful build, the self-contained Windows executable is at:

```
target\installer\Linux ISO Downloader\Linux ISO Downloader.exe
```

The app-image bundles its own JRE — no Java installation required on the target machine.

---

## Architecture

See [`.github/copilot-instructions.md`](.github/copilot-instructions.md) for the full
architecture, data flow, and coding conventions.

