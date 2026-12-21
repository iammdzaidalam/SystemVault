# SystemVault

An Android app that backs up personal data (contacts, SMS, call logs, calendar events, installed-apps list) into a single encrypted archive. It can restore that data on the same or another device. On rooted devices it can also take raw images of the `boot` and `system` partitions. Archives are stored on the device and can optionally be uploaded to a server you run yourself.

Kotlin, Jetpack Compose (Material 3), Hilt, Room, DataStore, WorkManager, OkHttp, kotlinx.serialization. Min SDK 24, target SDK 36.

## What it does

| Area | Behaviour |
|------|-----------|
| Device info | Model, Android version, API level, privilege level (stock / ADB enabled / rooted). |
| Backup | Reads the selected data types through their content providers and writes them as JSON. It adds a manifest, zips everything and encrypts it with a passphrase. The SHA-256 of the archive is recorded in Room. |
| Partition imaging (root) | Streams `dd` of the whole block device through `su` into the archive. The image size is checked against `blockdev --getsize64`. Images are backed up only; the app never flashes them. |
| Restore | Verifies the checksum, decrypts the archive and extracts only the JSON files. Selected types are inserted and records that already exist are skipped. Nothing is deleted. |
| Remote | Optional multipart upload to, list from, and download from a user-configured HTTPS endpoint, authenticated with an `X-API-Key` header. |
| Scheduled backup | A WorkManager periodic job (daily or weekly). It runs only while charging and on an unmetered network, with at most 3 attempts per period. |
| Logs | Every operation is logged to Room with a session id. Logs can be filtered and exported as JSON through the share sheet. |

## Build and test

Requirements: JDK 17+ and the Android SDK (platform 36). Android Studio will set both up. On the command line, create `local.properties` with `sdk.dir=/path/to/sdk`.

```bash
./gradlew assembleDebug          # app/build/outputs/apk/debug/app-debug.apk
./gradlew testDebugUnitTest      # JVM unit tests
./gradlew connectedDebugAndroidTest   # needs a device/emulator
```

The unit tests run on the JVM without Robolectric. They cover:

- `CryptoManagerTest`: encrypt/decrypt round trips across chunk boundaries, wrong passphrase, tampered ciphertext and header, truncation at a chunk boundary, decrypting the legacy v1 format, the PBKDF2 passphrase verifier and the legacy SHA-256 migration.
- `ArchiveUtilsTest`: Zip Slip rejection (including the sibling-prefix case), directory handling, entry filtering, SHA-256 vectors.
- `PartitionManagerTest`: shell quoting, partition-name validation, A/B and dynamic-partition path candidates.
- `ContactDuplicateQueryTest`: placeholders and selection args only, and no empty `IN ()`.
- `ServerUrlTest`: https by default, cleartext rejected outside debug, invalid URLs.

## Architecture

```
com.safebackup.app/
├── core/
│   ├── archive/       ArchiveUtils: SHA-256, Zip Slip-safe unzip
│   ├── crypto/        CryptoManager: chunked AES-256-GCM archives, PBKDF2
│   ├── device/        DeviceInfoProvider, RootDetector, SafetyGuard
│   ├── di/            Hilt modules (Room, repositories, DataStore)
│   ├── logging/       AppLogger (Room-backed audit log)
│   ├── partition/     PartitionManager (su + dd imaging)
│   └── storage/       AppPreferences (DataStore + EncryptedSharedPreferences)
├── data/
│   ├── contentprovider/  Readers/writers for contacts, SMS, call log, calendar, apps
│   ├── db/               Room entities and DAOs
│   ├── remote/           RemoteSyncService (OkHttp)
│   └── repository/
├── feature/            backup, restore, deviceinfo, logs, settings
│                       (Screen + ViewModel + domain orchestrator per feature)
├── sms/                Default-SMS-role helper and the components that role requires
└── ui/                 Navigation, theme
```

The UI layer is Compose screens backed by `@HiltViewModel`s that expose a single `StateFlow<UiState>`. All backup and restore work happens in `BackupOrchestrator` and `RestoreOrchestrator`, which are suspend functions on `Dispatchers.IO`. They report progress through a callback that the ViewModel writes into its state.

## Security notes

- **Archive format.** Archives use AES-256-GCM with a key derived by PBKDF2-HMAC-SHA256 (100k iterations, random 16-byte salt per archive). The plaintext is split into 1 MiB chunks. Each chunk is encrypted separately with nonce = 8 random bytes + a 32-bit chunk counter. The AAD for each chunk is the header plus a last-chunk flag, so reordered, modified or truncated archives fail to decrypt. Memory use stays flat for multi-GB partition images. Archives written by the first version (one GCM message) can still be read.
- **Integrity.** GCM authenticates every chunk, so tampering is detected on decryption. The SHA-256 stored in Room (and optionally provided by the server for downloads) catches corrupted files before any decryption work is done.
- **Passphrase verifier.** The stored verifier is `pbkdf2-sha256$210000$salt$hash`, compared with `MessageDigest.isEqual`. Verifiers from older versions (unsalted SHA-256) are still accepted and are upgraded after the next successful check.
- **Stored passphrase.** Scheduled backups need the passphrase with no user present, so it is stored in `EncryptedSharedPreferences` (Android Keystore master key). If that store cannot be opened, the app does not fall back to plaintext storage; secrets are simply not saved.
- **No system backup of app data.** `allowBackup="false"` and data extraction rules exclude everything from cloud backup and device-to-device transfer.
- **Network.** A URL without a scheme becomes `https://`. `http://` is accepted only in debuggable builds; the release network security config also blocks cleartext. The API key is sent only to the configured server's host. Timeouts are set on the client.
- **Restore input.** Zip entries are resolved by canonical path, and entries that would land outside the extraction directory are rejected. Only the known JSON files are extracted. Content provider queries use selection arguments.
- **Root commands.** Every path passed to `su -c` is single-quoted. Partition names are checked against `[A-Za-z0-9_.-]`.

## SMS restore and the default SMS app

Android lets only the default SMS app write to the SMS provider. Before an SMS restore, the app explains this and asks to become the default SMS app (`RoleManager` on Android 10+, `ACTION_CHANGE_DEFAULT` before that). When the restore finishes, it asks the user to switch back. On Android 10+ an app cannot hand the role to another app, so the user is sent to the system "Default apps" screen.

To qualify for the role, the manifest declares the components Android requires (SMS_DELIVER receiver, WAP_PUSH_DELIVER receiver, respond-via-message service, SENDTO activity). These are deliberately minimal:

- incoming SMS received while SystemVault holds the role are written to the inbox, so nothing is lost;
- incoming **MMS are not downloaded** and no message notifications are shown while it holds the role;
- "respond via message" and composing messages are not supported.

If the user declines the role, SMS is skipped and the other data types are still restored. Holding SMS permissions or this role would need a policy declaration on Google Play; this app is not published there.

## Known limitations

- **Partition images are backup only.** There is no flashing or restore path for `boot`/`system`; that would need fastboot or recovery. Imaging needs free space of roughly twice the partition size, for the raw image in the cache plus the encrypted archive. SafetyGuard checks this before starting.
- **Root detection is heuristic.** It checks `su -c id`, common su paths and the Magisk directory. Partition lookup and imaging run through `su`, so they only work with a working su binary.
- **Duplicate detection is exact-match.** Contacts match on name + phone number, SMS on address + date + body, call logs on number ± 1 s, calendar on title + start time. Phone numbers stored in a different format are not treated as duplicates.
- **Restored contacts** go to the device's local (unsynced) account; restored calendar events go to a local "SystemVault Local" calendar.
- **The installed apps list is a manifest of package names and versions.** APKs and app data are not backed up. On Android 11+ only launchable apps are visible, because of package visibility rules.
- **Remote server protocol is minimal and has no server in this repo.** The app POSTs a multipart `file` to the server URL, GETs the same URL for a JSON list of `{id, timestamp, deviceModel, archiveSizeBytes, dataTypesIncluded, downloadUrl, sha256?}`, and GETs `downloadUrl` to download. A server URL of `mock` returns sample entries for UI testing; they cannot be downloaded.
- **Scheduled backups** include only the non-root data types and do not image partitions. They require an unmetered network even when upload is off.
- `androidx.security:security-crypto` is deprecated upstream. Moving to a Keystore-wrapped key with DataStore is a reasonable next step.
