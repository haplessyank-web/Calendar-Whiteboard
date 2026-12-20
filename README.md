# Virtual Calendar Diary

An offline Android calendar and diary built as one continuous, pannable and zoomable workspace.

## Project status

The bitmap-rendering version is the primary product and the active path toward version 1.0. The earlier pre-bitmap implementation is obsolete and retained only in Git history for reference; it is not the release baseline.

The app is in final development and device-testing. It is not yet version 1.0 and no public release has been made.

## Development

- Android application; currently tested on an Android 13 Lenovo tablet.
- Designed to work offline.
- Source changes are developed on the active development branch and promoted to main when ready.
- GitHub Actions builds the debug APK. Workflow artifacts are for development/testing and expire automatically.

## Release policy

A public APK release will be created only after the project owner explicitly confirms that version 1.0 is finished. Until then, builds remain development artifacts and the repository remains private.

## Build

The Android project uses Gradle. Run gradle assembleDebug from the repository root, or use the GitHub Actions workflow to build and retrieve the debug APK.
