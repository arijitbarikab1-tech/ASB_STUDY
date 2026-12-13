# ASB Focus (Attempt to Score Boost) — Android Build & Galaxy Store Release Guide

This project is configured with **Gradle 8.7, AGP 8.5.2, Kotlin 1.9.24, JDK 17, Android 15 (compileSdk/targetSdk 35), 16KB page-size packaging compliance**, and automatic **Signed Release APK + AAB** builds on GitHub Actions.

## 1. Signed Release Build for Samsung Galaxy Store (Recommended)
1. Follow `GALAXY_STORE_LISTING_KIT.md` (Section 4) to generate your one-time `asb-release-key.jks` keystore and add the 4 GitHub Secrets (`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`).
2. Push all extracted files (including `.github/`, `docs/`, and `store_assets/`) to GitHub.
3. Open **Actions → Build ASB Study Tracker APK → Run workflow**.
4. Download **`ASB-Study-Tracker-Release-APK`** (`app-release.apk`) and upload it directly to Samsung Galaxy Store Seller Portal (`https://seller.samsungapps.com/`).

## 2. Quick Personal Debug Build (No Signing Secrets Needed)
If you run the GitHub Actions workflow before adding signing secrets, it automatically builds **`ASB-Study-Tracker-Debug-APK`** (`app-debug.apk`) for direct testing on your phone.

## 3. Free Privacy Policy URL
Enable **GitHub Pages** (`Settings → Pages → Branch: main → Folder: /docs`) after replacing `[Your Support Email]` in `docs/privacy-policy.html`.
