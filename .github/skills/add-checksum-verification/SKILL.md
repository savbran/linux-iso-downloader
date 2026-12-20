---
name: add-checksum-verification
description: Implement SHA256/SHA512 checksum verification of downloaded ISOs in the Linux ISO Downloader. Use when the user asks to verify ISO integrity or add checksums.
---

After a download finishes, verify the ISO file integrity using the checksum provided by the distro.

## Requirements

1. `IsoFile` already has `checksum` and `checksumAlgorithm` (always `null` today). Don't slow down the
   ISO list with extra requests: resolve the expected checksum **lazily, after the download**, e.g. a
   `default Optional<Checksum> fetchChecksum(IsoFile iso)` in `DistroService` (default: empty).
2. Implement it per distro. Sources (all SHA256, verified live 2026-12; re-check with `curl` if one 404s):
   - Debian, Ubuntu: `SHA256SUMS` in the ISO directory
   - Fedora: `Fedora-<Edition>-<ver>-<rel>-x86_64-CHECKSUM` in the `iso/` directory
     (BSD style `SHA256 (file) = hash`, PGP-signed wrapper lines around it)
   - Linux Mint: `sha256sum.txt` in the version directory
   - CachyOS: `<iso>.sha256` next to the ISO (also `.sha1`, `.sig`)
   - ZorinOS: `SHA256SUMS.txt` in the version directory
   - No checksum found → report "checksum non disponibile", not an error
   Parse both GNU (`hash  *file` / `hash  file`) and BSD formats; match by file name.
3. Create `src/main/java/com/linuxiso/download/ChecksumVerifier.java`:
   - Accept a `Path` (downloaded file) and expected checksum string + algorithm
   - Compute digest using `java.security.MessageDigest`
   - Return `boolean` or throw `ChecksumMismatchException`
4. Call `ChecksumVerifier` from `MainController.startDownload(DownloadJob)` when the download
   `Task` succeeds — on a **virtual thread**, never on the JavaFX thread (hashing a 3+ GB ISO takes time).
   Several downloads can finish at the same time: keep the verifier stateless.
5. Report progress/pass/fail in the job's row (`DownloadJob.messageProperty()`, e.g.
   "🔍 Verifica checksum…", "✅ Completato · SHA256 OK", "❌ Checksum errato"), not in the global
   `statusLabel` (that one shows the selected ISO). Consider a `VERIFYING` state in `DownloadJob.State`
   and call `startQueuedJobs()` as soon as the download itself has finished (verification
   must not occupy a download slot). `java.security` is in `java.base`: no `module-info` change.

## Notes
- Supported algorithms: SHA256 (preferred), SHA512, MD5 (last resort)
- Use streaming reads when hashing (e.g. `DigestInputStream`, 1 MB buffer) — ISOs are 2–6 GB
- Checksum mismatch → keep the file (user decides), show ❌ in the row; don't delete automatically

## Finish

- Add focused offline unit tests, run `python build.py test` and `python build.py package`.
- Update `.github/copilot-instructions.md` (Architecture, UI behaviour) and `README.md` if user-visible.
