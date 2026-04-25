---
mode: agent
description: Add download history tracking (completed downloads log)
---

Implement a persistent download history so the user can see previously downloaded ISOs.

## Requirements

1. Create `src/main/java/com/linuxiso/model/DownloadRecord.java`:
   - Fields: `isoName`, `distro`, `url`, `destinationPath`, `downloadedAt` (ISO-8601 string), `sizeBytes`

2. Create `src/main/java/com/linuxiso/service/HistoryService.java`:
   - Persist records as JSON in `~/.config/linux-iso-downloader/history.json`
   - Methods: `void save(DownloadRecord)`, `List<DownloadRecord> loadAll()`
   - Use only the JDK (no external JSON lib): serialize/deserialize manually or with `javax.json` / records + reflection

3. Call `HistoryService.save()` from `MainController` on successful download completion.

4. Add a "History" tab or side panel in `main.fxml` showing past downloads in a `TableView<DownloadRecord>`.

## Notes
- Config dir: use `System.getProperty("user.home") + "/.config/linux-iso-downloader/"`
- Create the directory if it doesn't exist
