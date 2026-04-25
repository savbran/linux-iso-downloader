---
mode: agent
description: Add support for a new Linux distribution to the downloader
---

Add a new Linux distribution to the ISO downloader.

## Steps

1. Add a new entry to `src/main/java/com/linuxiso/model/Distro.java`:
   - Display name
   - Base URL of the distro's ISO mirror (must be a publicly accessible directory listing)

2. Create `src/main/java/com/linuxiso/service/impl/<DistroName>Service.java`:
   - Implement `DistroService`
   - Use Jsoup to parse the mirror's HTML directory listing
   - Follow the same pattern as `DebianService` (single-level) or `LinuxMintService` (two-level, version sub-dirs)
   - Return `List<IsoFile>` with name, url, and size if available

3. Register the new service in `MainController.initialize()`:
   ```java
   services.put(Distro.<NEW_ENTRY>, new <DistroName>Service());
   ```

4. Add a unit test if the scraping logic is non-trivial.

## New distro to add
<!-- Replace with the distro details -->
- Name: 
- Mirror URL: 
