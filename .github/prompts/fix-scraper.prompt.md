---
mode: agent
description: Fix or update a distro's ISO scraper when the mirror layout changes
---

The ISO scraper for a Linux distribution is broken or returning no results.

## Diagnosis checklist

1. Open the distro's `baseUrl` (defined in `Distro.java`) in a browser and
  inspect the HTML structure.

2. Check what CSS selector is currently used in the service's `fetchAvailableIsos()`.

3. Identify what changed (e.g., new subdirectory level, different link pattern,
  CDN redirect).

## Fix

- Update the Jsoup selector in `src/main/java/com/linuxiso/service/impl/<DistroName>Service.java`

- If the mirror URL itself changed, update `Distro.java` enum entry

- All `DistroService` implementations use
  `Jsoup.connect(url).timeout(10_000).get()` — keep this consistent

- ZorinOS uses `https://mirror.23m.com/zorinos/isos/` — two-level Apache directory
  listing (version dirs like `15/`, `16/`); scan all version subdirs for `.iso` files

- CachyOS uses `https://mirror.cachyos.org/ISO/desktop/` — recursive scanning of
  **date-named subdirs** (e.g. `260308/`, `260426/`); each subdir is a table-based
  listing with IEC sizes (`"2.8 GiB"`). `ApacheDirParser` handles IEC format automatically.
  New date folders are picked up automatically without code changes.

- Debian uses `https://cdimage.debian.org/debian-cd/current-live/amd64/iso-hybrid/`
  — **custom HTML page** (NOT an Apache auto-index), `<ul><li>` structure with no
  size column. `DebianService` does one **HEAD request per ISO** to read
  `Content-Length`. If size is always `-1`, check that the HEAD request succeeds
  (server redirect / HTTPS cert issue).

- `ApacheDirParser` (shared utility in `service/impl/`) handles size extraction for
  Apache table (`<tr>/<td>`), `<pre>`/nginx inline text, `&nbsp;` (U+00A0) padding,
  SI units (`3.2G`) and IEC units (`2.8 GiB`).

## Distro to fix

<!-- Replace -->
- Distro: 
- Current baseUrl: 
- Observed problem: 
