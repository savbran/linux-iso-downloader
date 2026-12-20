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

- Linux Mint uses the official `https://pub.linuxmint.io/stable/` (current ISO mirror list:
  the "Download mirrors" table on the latest edition page linked from https://linuxmint.com/download.php).
  `LinuxMintService.MIRRORS` holds fallbacks tried in order on IOException or empty result;
  versions are sorted with `VERSION_ORDER` (numeric), never by listing order.

- Fedora uses the redirector `https://download.fedoraproject.org/pub/fedora/linux/releases/`
  (lands on a nearby mirror → use `root.location()` / `absUrl()`), editions `Workstation` and `KDE`
  under `<ver>/<Edition>/x86_64/iso/`. If the listing is empty, check for a bot-challenge page
  (Anubis: title "Making sure you're not a bot!") and keep the explicit `USER_AGENT`.

- ZorinOS uses `https://mirror.23m.com/zorinos/isos/` — two-level Apache directory
  listing (version dirs like `15/`, `16/`); scan all version subdirs for `.iso` files

- Ubuntu uses `https://releases.ubuntu.com/` — two-level listing;
  scan only canonical `YY.04/` dirs with even year >= 24 (e.g. `24.04/`, `26.04/`);
  use selector `tr a[href*=desktop-amd64][href$=.iso]` (scoped to `<tr>` — the page
  also has a descriptive link outside the table with the same href but no size `<td>`);
  dedup with `LinkedHashSet`; avoid point-release dirs (`24.04.1/`, `24.04.4/`)

- CachyOS uses `https://mirror.cachyos.org/ISO/desktop/` — recursive scanning of
  **date-named subdirs** (e.g. `260308/`, `260426/`); each subdir is a table-based
  listing with IEC sizes (`"2.8 GiB"`). `ApacheDirParser` handles IEC format automatically.
  New date folders are picked up automatically without code changes.

- Debian uses `https://cdimage.debian.org/debian-cd/current-live/amd64/iso-hybrid/`
  — Apache auto-index. `DebianService` tries `ApacheDirParser.sizeFromRow(link)` first;
  only fires **parallel HEAD requests** (virtual threads, 10 s timeout per ISO) for entries
  whose size was not found in the HTML. Pattern: collect futures → `pool.shutdown()` →
  `f.get(10, TimeUnit.SECONDS)` loop (never block forever).
  If sizes are still `-1`, check that HEAD requests succeed (HTTPS cert / redirect issue).

- `ApacheDirParser` (shared utility in `service/impl/`) handles size extraction for
  Apache table (`<tr>/<td>`), `<pre>`/nginx inline text, `&nbsp;` (U+00A0) padding,
  SI units (`3.2G`) and IEC units (`2.8 GiB`).

## Distro to fix

<!-- Replace -->
- Distro: 
- Current baseUrl: 
- Observed problem: 
