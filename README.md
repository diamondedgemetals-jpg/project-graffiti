# Project Graffiti

Android app (Kotlin + Jetpack Compose) for designing graffiti tags and street art.
Package: `com.aistudio.graffiti.qpmkrz` · Firebase project: `project-graffiti-c3b6d`

## Local setup
1. `local.properties` → `sdk.dir=C:\\Users\\<you>\\AppData\\Local\\Android\\Sdk`
2. `.env` → `GEMINI_API_KEY=<your key>` (see `.env.example`; git-ignored)
3. `keystore.properties` + `project-graffiti-upload.jks` in the project root for release signing
   (git-ignored). Keys: `storeFile`, `storePassword`, `keyAlias`, `keyPassword`.
   Env vars `KEYSTORE_PATH`, `STORE_PASSWORD`, `KEY_PASSWORD` override the file.

## Commands (PowerShell, from this folder)
```powershell
.\gradlew.bat testDebugUnitTest          # unit tests
.\gradlew.bat assembleDebug              # debug APK
.\gradlew.bat bundleRelease assembleRelease   # signed Play AAB + APK
```
Outputs: `app\build\outputs\bundle\release\app-release.aab`, `app\build\outputs\apk\release\app-release.apk`

## Release checklist
- Bump `versionCode` in `app/build.gradle.kts` above the last Play upload (current: 10934 / 3.18.9).
- Upload key SHA-1 `D8:D3:37:01:0F:2F:07:46:3F:B9:42:7E:A7:9C:34:E9:1C:1A:82:86` (registered in Firebase).
- Terms of Service URL (in-app + Play listing): https://project-graffiti-c3b6d.web.app/terms.html
- Privacy Policy URL (in-app + Play listing): https://project-graffiti-c3b6d.web.app/privacy.html
- Account / Data Deletion URL (Play Data Safety): https://project-graffiti-c3b6d.web.app/privacy.html#deletion
- Authorized Ads Sellers (`app-ads.txt`): https://project-graffiti-c3b6d.web.app/app-ads.txt
- Deploy hosted legal & ads files: `firebase deploy --only hosting --project project-graffiti-c3b6d`
- App Check (release) uses Play Integrity: register the app under Firebase → App Check before enforcing.
