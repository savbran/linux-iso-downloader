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

3. Register the new service in `MainController.initialize()`:
   ```java
   services.put(Distro.<NEW_ENTRY>, new <DistroName>Service());
   ```

4. Add a unit test if the scraping logic is non-trivial.

## New distro to add
<!-- Replace with the distro details -->
- Name: 
- Mirror URL: 
