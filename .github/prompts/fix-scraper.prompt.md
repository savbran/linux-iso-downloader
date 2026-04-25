---
mode: agent
description: Fix or update a distro's ISO scraper when the mirror layout changes
---

The ISO scraper for a Linux distribution is broken or returning no results.

## Diagnosis checklist

1. Open the distro's `baseUrl` (defined in `Distro.java`) in a browser and inspect the HTML structure.
2. Check what CSS selector is currently used in the service's `fetchAvailableIsos()`.
3. Identify what changed (e.g., new sub-directory level, different link pattern, CDN redirect).

## Fix

- Update the Jsoup selector in `src/main/java/com/linuxiso/service/impl/<DistroName>Service.java`
- If the mirror URL itself changed, update `Distro.java` enum entry
- All `DistroService` implementations use `Jsoup.connect(url).timeout(10_000).get()` — keep this consistent
- If ZorinOS is the problem: it has no standard directory listing; consider hardcoding a release manifest or scraping `https://zorinos.com/download/` differently

## Distro to fix
<!-- Replace -->
- Distro: 
- Current baseUrl: 
- Observed problem: 
