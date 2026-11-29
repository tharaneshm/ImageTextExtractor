# Image Text Extractor

An Android app that receives images through Android Share and extracts text on-device using Google ML Kit Text Recognition.

## Features

- Share an image from Gallery, Photos, Files, or another app.
- Automatically run OCR when the app opens with a shared image.
- Preview the shared image.
- Display extracted text in a selectable text area.
- Copy all extracted text with one tap.
- Select all extracted text.
- On-device OCR; no API key or account required.

## Build APK

Every push to `main` and every manual workflow run triggers GitHub Actions.

1. Open the repository's **Actions** tab.
2. Select **Build Android APK**.
3. Open the latest successful run.
4. Download the `ImageTextExtractor-debug-apk` artifact.
5. Extract the ZIP to get `app-debug.apk` and install it on Android.

## Tech stack

- Kotlin
- Android SDK
- Google ML Kit Text Recognition
- GitHub Actions
