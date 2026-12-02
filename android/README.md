# GYAMA — Native Android Application (Version 1.0)

**Founder:** KALPESH PATIL  
**Stack:** Kotlin · Jetpack Compose · Material 3 · Room · Navigation Compose · DataStore · WorkManager  
**Policy:** 100% Free & Open-Source · Zero Billing · Local-Only Data Storage · Marathi (Default) & English

---

## मराठी मार्गदर्शन (GitHub व मोफत APK कसा मिळवायचा)

तुम्हाला कोडिंग करण्याची किंवा महागडा कॉम्प्युटर वापरण्याची गरज नाही. तुम्ही **GitHub Actions (मोफत)** वापरून थेट तुमचा Android APK बनवू शकता:

### पायरी १: GitHub वर `GYAMA-APP` Private Repository तयार करा
1. [github.com](https://github.com) वर लॉगिन करा (मोफत खाते).
2. उजव्या कोपऱ्यातील **+** वर क्लिक करून **New repository** निवडा.
3. Repository नाव `GYAMA-APP` द्या.
4. **Private** निवडा आणि **Create repository** वर क्लिक करा.

### पायरी २: GYAMA Android फाईल्स अपलोड करा
1. या प्रोजेक्टमधील संपूर्ण `android/` फोल्डरमधील फाईल्स (`settings.gradle.kts`, `build.gradle.kts`, `app/`, `.github/`, इ.) तुमच्या `GYAMA-APP` repository मध्ये अपलोड करा (वेबवरून Upload files किंवा खालील Git कमांड्स वापरून):
   ```bash
   git init
   git add .
   git commit -m "Initial commit: GYAMA Native Android v1.0"
   git branch -M main
   git remote add origin https://github.com/<तुमचे-username>/GYAMA-APP.git
   git push -u origin main
   ```

### पायरी ३: मोफत APK डाउनलोड आणि फोनवर इन्स्टॉल करा
1. GitHub वर तुमच्या `GYAMA-APP` मध्ये **Actions** टॅब उघडा.
2. **Build GYAMA Android APK (Free CI)** हे workflow आपोआप सुरू होईल (२–४ मिनिटे लागतात).
3. हिरवी खूण (Green Checkmark) आल्यावर त्यावर क्लिक करा.
4. खाली **Artifacts** मध्ये **GYAMA-v1.0-debug-apk** डाउनलोड करा.
5. डाउनलोड केलेली `.zip` उघडून `app-debug.apk` तुमच्या Android फोनवर घ्या, त्यावर टॅप करा आणि **Install** करा (गरज पडल्यास "Install unknown apps" परवानगी द्या).

---

## English Build Guide (Local Android Studio)

1. Install free **Android Studio** (Ladybug or newer) with JDK 17.
2. Open this `android/` folder in Android Studio.
3. Wait for Gradle Sync to finish (uses only free Google Maven & Maven Central dependencies).
4. Run unit tests:
   ```bash
   ./gradlew testDebugUnitTest
   ```
5. Build APK:
   ```bash
   ./gradlew assembleDebug
   ```
6. Find the installable APK at:
   `app/build/outputs/apk/debug/app-debug.apk`

---

## Architecture Overview

- `data/local/`: Room SQLite entities (`ProjectEntity`, `TaskEntity`, `NotificationEntity`, `DeliverableFileEntity`), DAOs, and `GyamaDatabase`.
- `data/repository/`: `GyamaRepository` (honest task-based progress) & `SettingsRepository` (DataStore).
- `core/security/`: `SecurePrefs` (EncryptedSharedPreferences wrapper, zero hardcoded secrets) & `InputValidator`.
- `core/localization/`: `AppStrings` — full instant Marathi (default) and English support.
- `core/export/`: `BackupExporter` — local JSON & Markdown exports without extra permissions.
- `core/future/`: Clean unimplemented interfaces for future AI providers, Model Router, Agent Orchestrator, Coding/Build/Debug engines, Free Resource Discovery, Quota Manager, and Knowledge Base (`NOT_CONNECTED` in v1.0).
- `ui/`: Single-Activity Jetpack Compose Material 3 UI with all 12 screens and Navigation Compose.
