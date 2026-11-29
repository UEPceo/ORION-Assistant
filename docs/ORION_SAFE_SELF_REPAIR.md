# ORION Safe Self-Repair

## Current implementation

The Settings screen exposes **Autorreparación segura**. The action requires a validated Internet connection, runs the existing read-only self-diagnostic registry, and may perform one automatic repair:

- When the app data partition has less than 300 MiB available, clear disposable files under the app-private `cacheDir`.
- Report missing/incomplete models and ungranted permissions without attempting to replace models or grant permissions.
- Report before/after free storage and the amount of cache removed.

The repair runner does not access conversation storage, Room/SQLCipher databases, Android Keystore entries, model directories, partial model downloads, user-selected media, or external storage. It does not change settings, app code, model weights, runtime backend selection, or Android permissions.

## Security boundary

Internet connectivity is currently a prerequisite gate, not permission to execute remote instructions. This initial implementation does not fetch or execute remote patches, scripts, APKs, model replacements, or arbitrary repair commands. No remote repair catalogue is enabled because the repository does not yet define a pinned service endpoint and a trusted signing-key distribution/rotation process.

The diagnostic log and report remain on-device. They are not uploaded by the self-repair action.

## Repair policy

| Finding | Current behavior |
| --- | --- |
| Low free storage | Clear only app-private cache after explicit user action |
| Missing/incomplete ASR, LLM or TTS model | Report; preserve existing/partial files; require dedicated verified installer flow |
| Missing Android permission | Report; user must grant through Android |
| Database/encryption/key issue | No automatic mutation; preserve original data and key material |
| JNI/ABI/runtime failure | Report; no library replacement or code execution |
| Network/provider timeout | Report; no blind retries of non-idempotent operations |
| Unknown/heuristic diagnosis | Report as unconfirmed; no repair |

## Requirements before enabling online repair recipes

1. A fixed HTTPS endpoint controlled by the ORION project.
2. A signed, versioned catalogue with a pinned public key and documented key rotation/revocation.
3. Strict schema validation, allowlisted repair identifiers and minimum/maximum supported app versions.
4. No shell, scripting, reflection-based arbitrary method invocation, or downloaded executable payloads.
5. Every recipe declares affected paths, data classification, preconditions, required free space, expected result and rollback strategy.
6. Verify artifact hashes and signatures before staging; stage to a temporary location; atomically activate only after validation.
7. Require explicit confirmation for any change outside disposable cache, including model downloads/replacements, database migrations, permissions, credentials, or user content.
8. Keep an append-only local audit record with recipe ID, catalogue version, before/after state and verification result. Do not upload diagnostic logs by default.
9. Fail closed when offline, signature-invalid, version-incompatible, interrupted, or unable to restore the previous state.

The next safe increment is a signed metadata-only catalogue and additional read-only diagnosis. It must not enable remote code execution.
