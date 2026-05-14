# SystemVault

Universal Android OS backup and restore solution. Backs up user data and OS partitions to local encrypted archives or a remote server, with full audit logging and safety pre-flight checks.

## Requirements Coverage

| # | Requirement | Component |
|---|-------------|-----------|
| 1 | Detect device model, Android version, partition layout | `DeviceInfoProvider`, `PartitionManager`, `DeviceInfoScreen` |
| 2 | Check for root access or required permissions | `RootDetector` (su, Magisk, ADB detection), runtime permission requests |
| 3 | Automate backup of system, boot, userdata to remote server | `BackupOrchestrator`, `RemoteSyncService`, `BackupWorker` (WorkManager) |
| 4 | Validate backup integrity and log all actions | SHA-256 checksum on every archive, `AppLogger` persists to Room DB |
| 5 | Reliable restore mechanism | `RestoreOrchestrator` with checksum verification, decryption, selective restore |
| 6 | Abort and alert on bricking risk | `SafetyGuard` pre-flight checks (battery, disk space, partition readability) |

## Architecture

```
com.safebackup.app/
├── core/
│   ├── crypto/        CryptoManager (AES-256-GCM, PBKDF2)
│   ├── device/        DeviceInfoProvider, RootDetector, SafetyGuard
│   ├── di/            Hilt modules (Database, Repository, Storage)
│   ├── logging/       AppLogger (session-based audit trail)
│   ├── partition/     PartitionManager (dd-based imaging)
│   └── storage/       AppPreferences, EncryptedSharedPreferences
├── data/
│   ├── contentprovider/  Readers/Writers for Contacts, SMS, CallLog, Calendar, Apps
│   ├── db/               Room entities and DAOs (BackupRecord, LogEntry)
│   ├── remote/           RemoteSyncService (OkHttp multipart upload/download)
│   └── repository/       BackupRepository, LogRepository
├── feature/
│   ├── backup/        BackupScreen, BackupViewModel, BackupOrchestrator, BackupWorker
│   ├── deviceinfo/    DeviceInfoScreen, DeviceInfoViewModel
│   ├── logs/          LogsScreen, LogsViewModel (filterable, exportable)
│   ├── restore/       RestoreScreen, RestoreViewModel, RestoreOrchestrator
│   └── settings/      SettingsScreen, SettingsViewModel
└── ui/                Navigation, Theme, Color
```

## Tech Stack

- **Language**: Kotlin
- **UI**: Jetpack Compose + Material 3
- **DI**: Hilt
- **Database**: Room
- **Background**: WorkManager with HiltWorker
- **Network**: OkHttp
- **Security**: AES-256-GCM encryption, PBKDF2 key derivation, EncryptedSharedPreferences
- **Serialization**: kotlinx.serialization

## Setup & Build

**Prerequisites**: Android Studio Ladybug or later, JDK 11+

```bash
# Debug build
./gradlew assembleDebug

# The APK is at: app/build/outputs/apk/debug/app-debug.apk
```

- **Min SDK**: 24 (Android 7.0)
- **Target SDK**: 36 (Android 17)

No additional setup is required. The app runs standalone without a backend server. To enable remote backup sync, configure the server URL and API key in the Settings screen.

## Privilege Levels

| Level | Detection | Capabilities |
|-------|-----------|-------------|
| **STOCK** | No su binary, no Magisk | Contacts, SMS, Call Logs, Calendar, Apps list |
| **ADB_ENABLED** | ADB debugging active | Same as STOCK (ADB alone cannot image partitions) |
| **ROOTED** | su command succeeds or Magisk found | All of STOCK + System partition + Boot partition imaging |

Partition backup options are only shown in the UI when the device is detected as ROOTED.

## Safety Mechanisms

1. **SafetyGuard pre-flight checks** run before any partition imaging:
   - Battery level >= 50% (or charging + >= 80%)
   - Sufficient free storage (>= 500MB)
   - Target partition exists and is readable
2. **SHA-256 checksum** computed on every encrypted archive and verified before restore
3. **AES-256-GCM encryption** with PBKDF2-derived keys (100,000 iterations)
4. **Checksum mismatch** during restore aborts immediately with a clear error
5. **Non-destructive restore**: existing data is preserved, only new records are inserted

## Logging & Audit

Every backup, restore, upload, and safety check is persisted to a Room database with:
- Session ID (groups related operations)
- Timestamp, operation type, data type, status
- Item counts, duration, error details, stack traces

Logs can be filtered (All / Backup / Restore / Upload / Error), exported as JSON, and shared via the system share sheet.

## Auto Backup

Scheduled backups use WorkManager with configurable intervals (Off / Daily / Weekly). Constraints:
- Requires unmetered network
- Requires device to be charging
- Uses securely stored passphrase from EncryptedSharedPreferences
