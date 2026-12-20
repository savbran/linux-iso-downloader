---
name: add-distro
description: Add support for a new Linux distribution (mirror scraper + Distro enum entry) to the Linux ISO Downloader. Use when the user asks to add a distro or new ISO editions.
---

Add a new Linux distribution to the ISO downloader. If the user didn't say which editions/ISOs
to list, ask before implementing; find the official mirror on the distro's website.

## Steps

1. Add a new entry to `src/main/java/com/linuxiso/model/Distro.java`:
   - Keep entries in alphabetical order (the list in the UI follows the enum order)
   - Display name (shown in the UI list)
   - Base URL of the distro's ISO mirror (must be a publicly accessible directory listing);
     the service reads it as `private static final String BASE_URL = Distro.X.getBaseUrl();`
   - Check first that the mirror answers within 10 s and supports Range requests:
     `curl -m 10 -sI -r 0-0 <iso-url>` → `206 Partial Content` (otherwise downloads are single-threaded)

2. Create `src/main/java/com/linuxiso/service/impl/<DistroName>Service.java`:
   - Implement `DistroService`
   - Use Jsoup to parse the mirror's HTML directory listing
   - Pattern reference:
     - Single Apache listing → `DebianService` (but note: Debian uses HEAD requests for size;
       for standard Apache auto-index prefer `ApacheDirParser.sizeFromRow(link)`)
     - Two-level version subdirs → `LinuxMintService` or `ZorinOSService`
     - Recursive date/name subdirs → `CachyOSService`
     - Redirector to nearby mirror + fixed edition subdirs → `FedoraService`
   - If a listing returns a "not a bot" page or nothing, set an explicit `userAgent(...)`
   - Use `ApacheDirParser.sizeFromRow(link)` to extract file size from Apache/nginx listings
     (handles table, `<pre>`, `&nbsp;`, SI units `3.2G` and IEC units `2.8 GiB`)
   - If the mirror page has no size info in the HTML, fire **parallel HEAD requests**
     using virtual threads with a hard timeout:
     ```java
     try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
         var futures = entries.stream().collect(Collectors.toMap(
             Entry::url, e -> pool.submit(() -> headContentLength(e.url()))));
         pool.shutdown(); // must call before f.get() loop to avoid blocking on close()
         for (Entry e : entries) {
             long size = -1;
             try { size = futures.get(e.url()).get(10, TimeUnit.SECONDS); }
             catch (Exception ex) { futures.get(e.url()).cancel(true); }
             isos.add(new IsoFile(e.name(), e.url(), size, null, null));
         }
     }
     ```
     See `DebianService` as reference implementation.
   - Return `List<IsoFile>` with name, url, and size
   - If the distro publishes checksums, implement `fetchChecksum(IsoFile)` using
     `ChecksumLookup` where possible. Fetch manifests/sidecars only after download, never
     while listing ISOs; an unavailable checksum should return `Optional.empty()`.

3. Register the new service in `MainController.initialize()`:
   ```java
   services.put(Distro.<NEW_ENTRY>, new <DistroName>Service());
   ```

4. Add an offline unit test if the scraping logic is non-trivial (e.g. version sorting:
   see `LinuxMintServiceTest` / `FedoraServiceTest`). Verify against the live mirror with a
   temporary test that prints `fetchAvailableIsos()`, then delete it.

5. Update the **Distros:** lines in `README.md` and `.github/copilot-instructions.md`, the Architecture section of
   `.github/copilot-instructions.md` (`Distro.java` count + service description) and add a mirror note to
   `.github/skills/fix-scraper/SKILL.md`.

6. Run `python build.py test` and `python build.py package`.
