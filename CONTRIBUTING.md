# Contributing to DocuFlow PDF

Thanks for your interest in improving DocuFlow PDF! Contributions of all sizes are welcome: bug reports, fixes, features, translations, docs and tests.

## Ground rules

DocuFlow PDF is, and will stay, **ad-free and tracker-free**. Pull requests that add advertising, analytics, tracking or telemetry SDKs will not be accepted. Features that need the network should be optional and clearly explained to the user.

## Getting started

1. Fork the repository and create a branch from `main`:
   ```bash
   git checkout -b fix/viewer-zoom
   ```
2. Set up the Android SDK (platform 35, build-tools 35.0.0) and JDK 17.
3. Create `local.properties` with `sdk.dir=/path/to/android-sdk`.
4. Build: `./gradlew assembleDebug`

## Making changes

- Write code in **Kotlin** with **Jetpack Compose**, following the existing style.
- Keep heavy work (PDF processing, file I/O) off the main thread with coroutines (`Dispatchers.IO`).
- User-facing text goes through the `t(en, tr)` helper so the app stays translated. If you don't speak Turkish, add the English text and mention it in your PR; someone can fill in the translation.
- Add or update tests in `app/src/androidTest` when you change PDF or Office logic.
- Run the tests on an emulator or device before opening a PR:
  ```bash
  ./gradlew connectedDebugAndroidTest
  ```

## Pull requests

- Keep each PR focused on one change.
- Describe what changed and why. Add screenshots for UI changes.
- Link the related issue, if there is one.

## Reporting bugs

Open an issue with:
- Your device and Android version
- Steps to reproduce
- What you expected and what happened
- A sample file, if the problem is file-specific and the file isn't private

## License

By contributing, you agree that your contributions are licensed under the [MIT License](LICENSE).
