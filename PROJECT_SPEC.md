# Calendar Whiteboard — Project Specification

## Project purpose

A personal Android calendar and diary built around one continuous, pannable and zoomable calendar workspace. It should feel like a customizable digital calendar whiteboard: users can move through time, record diary entries, and visualize events without switching between separate monthly screens.

This document records decisions confirmed so far. Items marked **Open** are not yet settled and must not be treated as requirements.

## 1. Calendar workspace

- Present months in chronological order, left to right, then continue on the next row.
- The user chooses the first and last month; the range need not begin in January.
- The user chooses the number of months per row; default: 3.
- Month rectangles have identical dimensions and fixed positions in the grid. They are not independently draggable or resizable.
- Each month uses a conventional weekday/day grid.
- The overall calendar is a continuous 2D surface: drag to pan and pinch to zoom. Zoom should focus toward the gesture/tap; double-tap zoom is also desired.
- Tapping a date selects it without navigating away from the calendar. Editing should happen in place or in an overlay that preserves the calendar context.
- No minimap.
- Date squares must remain identical in size and must not expand to fit their contents.
- Keep the interface lightweight and minimal: simple typography, thin month borders, restrained toolbar and menus, and customizable background. Avoid heavy decoration, unnecessary panels, and elaborate animation.

## 2. Date-square layout

The hand-drawn reference supplied in the conversation establishes these zones:

1. Date number in the upper-left.
2. Holiday names appear as simple text inside the relevant day cell.
3. A vertical photo column on the left, below the date number.
4. A larger diary-entry area to the right of the photos.
5. A multi-day-event marker along the bottom edge.

The reference drawing's colors are explanatory zone labels, not a final color palette. The later decision of at most two directly visible photos takes precedence over the three photo placeholders in the sketch.

## 3. Diary entries and photos

- A date has one free-form diary entry, with normal paragraphs and line breaks rather than a forced bullet structure.
- The diary is edited in a dedicated text editor that retains the selected date context; the full text is saved locally.
- The day cell shows a compact, centered, multi-line preview that wraps naturally and truncates when space is limited. The full entry remains available when reopened.
- Photos are a critical feature and are separate from diary text.
- Show at most two photos directly in a date square. If more are attached, show a plus/count indicator.
- Up to ten photos per date.
- Selecting the photos or indicator opens a basic gallery. The gallery supports full-size viewing and previous/next/close controls. Photo deletion and reordering remain desirable management features.
- Other file attachments are deferred and are not part of the current project scope.

## 4. Multi-day events

- A multi-day event is one event record with a start date and end date, not duplicated independent entries on each day.
- Show a colored line/band along the bottom of each affected date square, visually connecting across dates and month boundaries.
- Show the event label once along the connected span rather than repeating it in every square.
- Event color is customizable; purple in the sketch was illustrative only.
- Events can overlap in dates. Give each overlapping event its own visual track, stacking tracks as needed so their lines and labels do not physically collide.
- Editing or deleting one event must not affect another.
- Dense overlaps need intelligent space allocation and should remain usable at different zoom levels, without changing the fixed date-square dimensions.

## 5. Annotation tools

- Paint-like annotation tools have been removed from the personal-project scope. No drawing, highlighting, shape, underline, strikethrough or freehand annotation system is planned.

## 6. Holidays

- Include United States and United Kingdom holidays as built-in calendar content.
- Render the holiday name directly inside the corresponding day cell as plain text, similar to the date number: black in Light mode and white in Dark mode.
- No historical-event database, historical markers, source links or complex filtering system is planned.
- User-customized holiday collections are not currently planned.

## 7. Multiple timelines

- On startup, the user can choose a timeline.
- Each timeline has its own date range, diary entries, events, photos, and settings.
- Example timeline names such as Personal Diary or Story Research are illustrative, not fixed defaults.

## 8. Export

- Export a timeline as a high-resolution PNG image.
- Maximum 24 months per exported image. Longer timelines may be split into consecutive sections of up to 24 months.
- Export should preserve the calendar layout, diary entries, events, date decorations and photos where practical.
- PNG export is a visual record, not an editable/restorable backup.

**Open:** transparent-background export option has been suggested but not confirmed.

## 9. Saving and history

- Store data locally on the Android device. Normal editing should not require an internet connection.
- Preserve autosaving and explicit save/status feedback.
- Undo and redo remain planned; a 50-step history is a possible target, not yet finalized.
- Crash recovery remains desirable.
- Dedicated backup/restore files, Word-document import/export and automatic snapshot systems are deferred. PNG exports are not substitutes for restorable backups.

## 10. Performance and platform

- Target Android, initially for the user's Lenovo Tab M10 Plus (Android 13, 3 GB RAM, limited free internal storage).
- Performance and low memory use are important.
- The design should support long timelines without creating one giant bitmap. Prefer virtualized calendar geometry and render only what is needed at the current viewport and zoom level; keep annotations and content as separate data.
- Keep assets and dependencies lightweight.
- A native Kotlin Android implementation with a custom-drawn calendar surface and local database is a candidate approach, not yet a final architecture decision.
- The user has an Android tablet but no development computer. The intended workflow is cloud-based development/building, with the user able to download and install an APK on the tablet.

## 11. Development principles

- Preserve the confirmed design rather than silently simplifying it into a conventional monthly calendar. Keep the implementation focused on the personal-use features the user has retained.
- Resolve open questions with the user before treating them as canon.
- Build in small, testable milestones. Start with the calendar surface, month arrangement, pan/zoom, and date selection before adding diary and annotation features.
- Do not claim a build or test succeeded unless the relevant cloud build/test actually ran and its result was checked.

## 12. Current open decisions

1. Exact long-entry preview behavior can be refined after tablet testing.
2. Whether transparent-background PNG export is required.
3. Exact undo-history limit and whether the user can configure it.
4. Photo storage and gallery implementation details.
5. Final Android architecture and cloud build workflow, to be validated during development.

## Design references

The user supplied a hand-drawn date-cell layout and an inspiration image for color and shape features in the conversation. Those images are not embedded in this repository yet. The written descriptions above preserve the decisions currently available; reference images can be added later without changing the project history.
