# GYAMA — Native Android Application (Version 2.1.0)

**Founder:** KALPESH PATIL  
**Official Repository:** `https://github.com/kalpeshpatil4694/Gyama-ai-studio-` (Branch: `main`)  
**Stack:** Kotlin · Jetpack Compose · Material 3 · Room v2 (Non-Destructive Migration) · Navigation Compose · DataStore · WorkManager · EncryptedSharedPreferences  
**Policy:** Strict Zero-Cost · Zero Billing · Fail-Closed Encrypted Key Storage · Marathi (Default) & English

---

## मराठी मार्गदर्शन (अधिकृत GitHub व मोफत APK)

अधिकृत रिपॉझिटरी **`kalpeshpatil4694/Gyama-ai-studio-`** (ब्रांच: `main`) मध्ये **GitHub Actions (मोफत)** आधीपासून कॉन्फिगर केलेले आहे:

1. `https://github.com/kalpeshpatil4694/Gyama-ai-studio-` वर **Actions** टॅब उघडा.
2. **Build GYAMA Android APK** वर्कफ्लो (`.github/workflows/build-android-apk.yml`) `testDebugUnitTest`, `lintDebug`, आणि `assembleDebug` आपोआप चालवतो.
3. हिरवी खूण (Green Checkmark) आल्यावर **Artifacts** मधून **`GYAMA-v2.1.0-debug-apk`** डाउनलोड करा.
4. `app-debug.apk` तुमच्या Android फोनवर घ्या आणि **Install** करा.

---

## English Build & Verification Guide (Local Android Studio / CLI)

1. Install free **Android Studio** (Ladybug or newer) with JDK 17.
2. Open the `android/` directory from `kalpeshpatil4694/Gyama-ai-studio-`.
3. Run unit tests (includes Security, Zero-Cost Policy, SSRF/DNS checks, and Robolectric Room v1 -> v2 migration tests):
   ```bash
   ./gradlew testDebugUnitTest
   ```
4. Run Android Lint:
   ```bash
   ./gradlew lintDebug
   ```
5. Build Debug APK:
   ```bash
   ./gradlew assembleDebug
   ```
6. Installable APK output:
   `app/build/outputs/apk/debug/app-debug.apk`

---

## Hardened Architecture Overview (v2.1.0)

- `core/security/`:
  - `SecurePrefs` — fail-closed `EncryptedSharedPreferences` wrapper (zero plaintext fallback; automatically cleans up legacy `gyama_private_prefs`).
  - `ApiKeyManager` — encrypted-only secret storage, UI masking, and secret redaction across errors/logs.
  - `backup_rules.xml` & `data_extraction_rules.xml` — exclude both `gyama_secure_prefs.xml` and legacy `gyama_private_prefs.xml` from Android Cloud Backup and Device Transfer.
- `core/ai/`:
  - `FreeCostPolicyValidator` — enforces strict zero-cost policy (`isFreeVerified == true`, OpenRouter `:free` validation, blocks paid & unknown-cost models).
  - `ProviderSecurityValidator` & `ProviderAdapters` — HTTPS-only, port-443 enforcement, DNS-resolution SSRF protection, redirect rejection, bounded 1 MiB response reads, timeouts, and non-billable connection checks separated from explicit verified-free inference checks.
  - `AiRoutingEngine` — zero-cost multi-model and multi-provider fallback with accurate capability enforcement.
- `data/local/` & `data/repository/`:
  - Room v2 with non-destructive `MIGRATION_1_2` preserving all v1 Projects, Tasks, Notifications, and Deliverables.
  - Targeted status updates to prevent stale project overwrites and duplicate `DONE` notifications.
- `core/export/`:
  - `BackupJsonBuilder` (`PROJECTS_AND_TASKS_ONLY`, v2.1.0, zero API keys) & `MarkdownSpecBuilder` (Android 10+ MediaStore Downloads/GYAMA + FileProvider fallback).
- Note: The optional Web Control Center (`src/`) stores data independently in browser `localStorage` and does **not** automatically sync with the Native Android app.
