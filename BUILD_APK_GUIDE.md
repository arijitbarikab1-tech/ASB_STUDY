# Attempt to Score Boost — Android APK Build Guide

This package is pre-configured with Gradle 8.7, Android Gradle Plugin 8.5.2, Kotlin 1.9.24, JDK 17, and all required Android resources so it builds cleanly on **GitHub Actions** or **Android Studio** without manual fixes.

## Option 1: Build `.apk` Directly on GitHub (Recommended — No Android Studio Needed)
1. Unzip this file on your laptop.
2. Create a new repository on **GitHub** and upload all extracted files and folders (make sure the `.github` folder is included; using GitHub Desktop or `git push` preserves `.github` automatically).
3. Open the **Actions** tab in your GitHub repository.
4. Click **Build ASB Study Tracker APK** -> **Run workflow**.
5. Wait ~3 minutes, open the finished run, and download **`ASB-Study-Tracker-APK`** (`app-debug.apk`) under **Artifacts**.
6. Transfer `app-debug.apk` to your Android phone and install it.

## Option 2: Build Locally in Android Studio
1. Unzip this folder and open it in **Android Studio**.
2. Android Studio reads `gradle/wrapper/gradle-wrapper.properties` (Gradle 8.7) and syncs automatically.
3. Click **Build -> Build Bundle(s) / APK(s) -> Build APK(s)**.
4. Find your APK at `app/build/outputs/apk/debug/app-debug.apk`.
