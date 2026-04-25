---
mode: agent
description: Implement checksum verification after download completes
---

After a download finishes, verify the ISO file integrity using the checksum provided by the distro.

## Requirements

1. Extend `IsoFile` if needed to carry the checksum URL (e.g., a `.sha256` or `SHA256SUMS` file alongside the ISO).
2. In each `DistroService` implementation, attempt to resolve and store the checksum value/URL when building `IsoFile` objects.
3. Create `src/main/java/com/linuxiso/download/ChecksumVerifier.java`:
   - Accept a `Path` (downloaded file) and expected checksum string + algorithm
   - Compute digest using `java.security.MessageDigest`
   - Return `boolean` or throw `ChecksumMismatchException`
4. Call `ChecksumVerifier` from `MainController` after the download `Task` succeeds.
5. Report pass/fail in the `statusLabel`.

## Notes
- Supported algorithms: SHA256 (preferred), SHA512, MD5 (last resort)
- Use streaming reads when hashing — ISOs are large files
