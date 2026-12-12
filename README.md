# Calendar Whiteboard

A lightweight Android calendar-and-diary built as one continuous, pannable and zoomable calendar workspace.

## Project status

The product requirements are recorded in [PROJECT_SPEC.md](PROJECT_SPEC.md). The first implementation milestone is the calendar foundation: month-grid layout, date-cell geometry, pan/zoom, and date selection.

## Development approach

- Android app, initially targeting the user's Android 13 tablet.
- Keep rendering and storage lightweight.
- Build and test through GitHub Actions so development does not require a desktop computer.
- Do not treat unconfirmed ideas in the specification as requirements.

## Build

The repository will include a GitHub Actions workflow to build a debug APK on hosted runners. Once the first build succeeds, the APK will be available as a workflow artifact for download and installation on an Android device.

## Design references

The initial hand-drawn date-cell layout and color/shape inspiration were shared in the project conversation. Their key details are transcribed in PROJECT_SPEC.md. Image files can be added to this repository later.
