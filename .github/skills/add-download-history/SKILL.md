---
name: add-download-history
description: Add a persistent history of completed downloads (with a History view) to the Linux ISO Downloader. Use when the user asks for a download log or history.
---

Implement a persistent download history so the user can see previously downloaded ISOs.

## Requirements

1. Create `src/main/java/com/linuxiso/model/DownloadRecord.java`:
   - A `record` with: `isoName`, `distro`, `url`, `destinationPath`, `downloadedAt` (ISO-8601 string), `sizeBytes`
   - `sizeBytes` = `Files.size(destination)` (`IsoFile.sizeBytes` may be `-1` or rounded)

2. Create `src/main/java/com/linuxiso/service/HistoryService.java`:
   - Persist records as JSON in `~/.config/linux-iso-downloader/history.json`
   - Methods: `void save(DownloadRecord)`, `List<DownloadRecord> loadAll()`
   - Use only the JDK (no new dependency; `javax.json` is NOT part of the JDK): a small hand-written
     JSON writer/reader for this flat record is enough (escape `\` and `"` in strings).
     Unreadable file → log and start with an empty history, never crash the UI.

3. Integrate `HistoryService.save()` with job completion in `MainController`. `DownloadJob`
   already holds the `Distro`, `IsoFile` and destination. Transfer success enters `VERIFYING`
   before the final result: choose and document whether unverified downloads belong in history,
   and do not record checksum mismatches as successful downloads. Up to 3 downloads run in
   parallel: make `save()` synchronized and write the file atomically (temp file +
   `Files.move(..., ATOMIC_MOVE)`); do the file I/O off the FX thread.

4. Add a "Cronologia" view in `main.fxml` (e.g. wrap the center in a `TabPane`: "ISO disponibili" /
   "Cronologia") with a `TableView<DownloadRecord>` (name, distro, date, size, folder), newest first.
   Load it on a virtual thread at startup; prepend new records on the FX thread.

## Notes
- Config dir: `%APPDATA%\linux-iso-downloader\` on Windows, else
  `$XDG_CONFIG_HOME/linux-iso-downloader/` (default `~/.config/linux-iso-downloader/`)
- Create the directory if it doesn't exist

## Finish

- Add focused offline unit tests, run `python build.py test` and `python build.py package`.
- Update `.github/copilot-instructions.md` (Architecture, UI behaviour) and `README.md` if user-visible.
