---
name: add-checksum-verification
description: Maintain or extend checksum verification of downloaded ISOs in the Linux ISO Downloader. Use when the user asks to verify ISO integrity or add checksum support.
---

Checksum verification is already implemented. Inspect the existing code before extending it;
do not add a second verification path.

## Requirements

1. `IsoFile` can hold a checksum and algorithm. Otherwise `DistroService.fetchChecksum(IsoFile)`
   resolves it **lazily after the download** (default: empty). Do not add checksum requests to ISO listing.
2. Distro services use `ChecksumLookup` to fetch and parse manifests/sidecars. Current sources
   (all SHA256; re-check with `curl` if one 404s):
   - Debian, Ubuntu: `SHA256SUMS` in the ISO directory
   - Fedora: `Fedora-<Edition>-<ver>-<rel>-x86_64-CHECKSUM` in the `iso/` directory
     (BSD style `SHA256 (file) = hash`, PGP-signed wrapper lines around it)
   - Linux Mint: `sha256sum.txt` in the version directory
   - CachyOS: `<iso>.sha256` next to the ISO (also `.sha1`, `.sig`); its text
     sidecar may be served as `application/octet-stream`
   - ZorinOS: `SHA256SUMS.txt` in the version directory
   - No checksum found → report "Checksum unavailable", not an error
   Parse both GNU (`hash  *file` / `hash  file`) and BSD formats; match by file name.
3. `ChecksumVerifier.verify(Path, expected, algorithm)` streams the file through a stateless
   `MessageDigest` and returns whether the digest matches.
4. On transfer success, `MainController` moves the job to `VERIFYING`, releases the download slot,
   then resolves and verifies the checksum on a **virtual thread**, never the JavaFX thread.
   The destination remains active to prevent another job from writing to it.
5. Show verification status and result in `DownloadJob.messageProperty()`, not the global
   `statusLabel`. Missing checksums are not errors; a mismatch or lookup/verification error
   marks the job failed and keeps the ISO. `java.security` is in `java.base`.

## Notes
- Supported algorithms: SHA256 (preferred), SHA512, MD5 (last resort)
- Use streaming reads when hashing (e.g. `DigestInputStream`, 1 MB buffer) — ISOs are 2–6 GB
- Checksum mismatch → keep the file (user decides), show ❌ in the row; don't delete automatically
- The app does not verify signatures on checksum manifests; a matching hash alone does not authenticate an ISO.

## Finish

- Add focused offline unit tests, run `python build.py test` and `python build.py package`.
- Update `.github/copilot-instructions.md` (Architecture, UI behaviour) and `README.md` if user-visible.
