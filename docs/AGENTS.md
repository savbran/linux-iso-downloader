# Linux ISO Downloader — Agent Instructions

## Project context

This is a Java 25 + JavaFX 25 desktop application that allows users to select
a Linux distribution, browse available ISO files fetched live from public mirrors
and show them in a table. Each ISO entry includes details like name and size.
When the user selects an ISO to download, the app starts a multithreaded
download using HTTP Range requests to fetch the file in parallel chunks.
The app supports canceling and resuming downloads, and it persists download
progress to disk so that users can resume after closing the app.

See `docs/copilot-instructions.md` for full architecture, build commands,
and coding conventions.

**Build/run/test through `build.py`** (cross-platform, Python 3.8+ stdlib):
`python build.py {run|test|build|package|all}`. It detects the OS, finds a JDK >= 25 and
Maven, and passes `.mvn/settings.xml`. Install the toolchain per OS as described in
`docs/copilot-instructions.md` → *Build & run* (CachyOS: `pacman -S jdk-openjdk maven python`).

**JDK 25+ is required** (`pom.xml` / `.mvn/maven.config` set `release=25`).

## Available prompt skills

Use these in Copilot Chat by typing `#` and selecting the prompt:

| Prompt file                           | When to use                              |
|---------------------------------------|------------------------------------------|
| `add-distro.prompt.md`                | Add support for a new Linux distribution |
| `fix-scraper.prompt.md`               | Fix a broken ISO listing scraper         |
| `add-checksum-verification.prompt.md` | Implement post-download integrity check  |
| `add-download-history.prompt.md`      | Persist a log of completed downloads     |

## How to evolve this project with agents

1. Pick the relevant prompt from `docs/prompts/` in Copilot Chat

2. Fill in the `<!-- Replace -->` placeholders at the bottom of the prompt

3. Let the agent implement; review the diff before committing

4. After significant changes, ask Copilot to update
   `docs/copilot-instructions.md` to reflect the new architecture
