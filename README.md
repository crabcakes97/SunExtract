# SunExtract

Offline Allwinner PhoenixSuit / LiveSuit firmware extractor for Android 9+. Select a local IMAGEWTY image, choose entries, and export to `Download/SunExtract/`. SunExtract streams large files, joins split entries, reports checksums, and can expand embedded Android sparse images. It does not use USB, root, or flash anything.

**Status:** The author reports that extraction works. No root or temporary root is required for this app.

If a Downloads item fails with `FileNotFoundException`, verify the download completed and pick a fresh local copy from Documents instead of reusing a stale picker entry. This is a file-access problem, not proof of a bad firmware header.

Format references: awimage, imagewty-tool, and AOSP sparse images.

## Build an APK

Run **Actions → Build APK → Run workflow**. Open the completed run and download the **sunextract-test-apk** artifact.

To build locally on Linux, install JDK 21, Android SDK Platform 34, Build Tools 34.0.0, Python 3, and the Kotlin 2.2.21 compiler. Set `ANDROID_HOME` (or `ANDROID_SDK_ROOT`) and `KOTLINC_HOME`, then run `bash build-apk.sh`. The script runs the JVM tests and writes `build/SunExtract-test.apk`.

These APKs use a fresh test signing key and won't update an installed copy signed with a different key. Release signing keys are not in this repo. The build does not exercise physical USB or write to a device.

Made by [crabcakes97](https://github.com/crabcakes97).
