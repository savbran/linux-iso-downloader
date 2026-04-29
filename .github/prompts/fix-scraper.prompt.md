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

- CachyOS uses `https://mirror.cachyos.org/ISO/desktop/` — recursive Apache
  directory listing; first collect `a[href$=.iso]` at each level, then recurse
  into `a[href$=/]` subdirs (skip `../` and absolute links)

- Debian uses `https://cdimage.debian.org/debian-cd/current-live/amd64/iso-hybrid/`
  — single-level Apache directory listing of **Debian Live** ISOs (`.iso` files);
  select `a[href$=.iso]` directly, no subdirectory traversal needed

## Distro to fix

<!-- Replace -->
- Distro: 
- Current baseUrl: 
- Observed problem: 
