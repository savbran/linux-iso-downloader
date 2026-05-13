# Linux ISO Downloader — Agent Instructions

## Project context

This is a Java 21 + JavaFX 21 desktop application that allows users to select
a Linux distribution, browse available ISO files fetched live from public mirrors
and show them in a table. Each ISO entry includes details like name and size.
When the user selects an ISO to download, the app starts a multithreaded
download using HTTP Range requests to fetch the file in parallel chunks.
The app supports canceling and resuming downloads, and it persists download
progress to disk so that users can resume after closing the app.

See `docs/agents/copilot-instructions.md` for full architecture, build commands,
and coding conventions.

## Available prompt skills

Use these in Copilot Chat by typing `#` and selecting the prompt:

| Prompt file                           | When to use                              |
|---------------------------------------|------------------------------------------|
| `add-distro.prompt.md`                | Add support for a new Linux distribution |
| `fix-scraper.prompt.md`               | Fix a broken ISO listing scraper         |
| `add-checksum-verification.prompt.md` | Implement post-download integrity check  |
| `add-download-history.prompt.md`      | Persist a log of completed downloads     |

## How to evolve this project with agents

1. Pick the relevant prompt from `docs/agents/prompts/` in Copilot Chat

2. Fill in the `<!-- Replace -->` placeholders at the bottom of the prompt

3. Let the agent implement; review the diff before committing

4. After significant changes, ask Copilot to update
   `docs/agents/copilot-instructions.md` to reflect the new architecture
