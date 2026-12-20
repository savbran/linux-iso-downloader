# Linux ISO Downloader — Agent Instructions

The full project context (build with `python build.py`, architecture, conventions, tests) is in
**[`.github/copilot-instructions.md`](.github/copilot-instructions.md)** — read it before making changes.
It lives there so that Copilot Chat in JetBrains IDEs, Visual Studio and Eclipse (which ignore
`AGENTS.md`) load it automatically too.

Reusable task procedures are Agent Skills in [`.github/skills/`](.github/skills/):
`add-distro`, `fix-scraper`, `add-checksum-verification`, `add-download-history`.

Essentials: JDK 25+, public repo (never commit credentials or personal paths), preserve CRLF line endings.
