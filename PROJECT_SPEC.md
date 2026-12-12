# Calendar Whiteboard — Project Specification

## Project purpose

A personal Android calendar and diary built around one continuous, pannable and zoomable calendar workspace. It should feel like a customizable digital calendar whiteboard: users can move through time, record diary entries, research historical dates, and visualize events without switching between separate monthly screens.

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
2. Upper-right information area for holiday and historical-event indicators and non-photo file attachments.
3. A vertical photo column on the left, below the date number.
4. A larger diary-entry area to the right of the photos.
5. A multi-day-event marker along the bottom edge.

The reference drawing's colors are explanatory zone labels, not a final color palette. The later decision of at most two directly visible photos takes precedence over the three photo placeholders in the sketch.

## 3. Diary entries and attachments

- A date can contain multiple separate diary entries.
- Each entry can be edited and deleted independently.
- Entries support text, basic formatting, optional photographs, and optional basic file attachments.
- Entries are represented inside the date square. Longer text may be shortened to a preview; the full entry must remain accessible for editing without losing the calendar context.
- A configurable display/preview character limit per date may be useful. **Open:** exact display behavior and default limit.
- Photo attachments are separate from other file attachments.
- Show at most two photos directly in a date square. If more are attached, show a plus/count indicator.
- Up to ten photos per date.
- Selecting the photos or indicator opens a basic gallery. The gallery supports viewing a photo at larger/full size and standard previous/next and close controls. Photo deletion and reordering are desired management features.

## 4. Multi-day events

- A multi-day event is one event record with a start date and end date, not duplicated independent entries on each day.
- Show a colored line/band along the bottom of each affected date square, visually connecting across dates and month boundaries.
- Show the event label once along the connected span rather than repeating it in every square.
- Event color is customizable; purple in the sketch was illustrative only.
- Events can overlap in dates. Give each overlapping event its own visual track, stacking tracks as needed so their lines and labels do not physically collide.
- Editing or deleting one event must not affect another.
- Dense overlaps need intelligent space allocation and should remain usable at different zoom levels, without changing the fixed date-square dimensions.

## 5. Annotation tools

A Paint-like workflow is desired: choose a tool, then click or drag on the calendar.

Confirmed/planned tools:
- Color highlights for dates or date ranges.
- Circles and rectangles.
- Underline and strikethrough.
- Short text labels.
- Text color and size options.
- Multi-day highlights.
- Multiple independent annotations that can overlap and be edited or removed separately.

The inspiration image supplied in the conversation informs the use of soft highlights, rounded shapes, circles, underlines, and varied colors. Exact colors and shapes should be customizable rather than hard-coded.

**Open:** freehand drawing was suggested but has not been confirmed.

## 6. Holidays and historical events

- Holiday information defaults to the United States.
- Holidays and historical events are separate informational layers with independent on/off controls.
- Both layers should be customizable and switchable.
- Historical events must be tied to accurate dates. Selecting an event should reveal more information; dates and descriptions should be sourced reliably rather than guessed.
- These informational layers are distinct from user-created diary entries and annotations.

**Open:** scope of historical-event coverage (worldwide, country-specific, or both) has not yet been decided.

## 7. Multiple timelines

- On startup, the user can choose a timeline.
- Each timeline has its own date range, entries, events, annotations, attachments, and settings.
- Example timeline names such as Personal Diary or Story Research are illustrative, not fixed defaults.

## 8. Export

- Export a timeline as an image, preferably PNG.
- Maximum 24 months per exported image. Longer timelines are split into consecutive sections of up to 24 months.
- Export should preserve the calendar layout, entries, events, and annotations at high resolution.

**Open:** transparent-background export option has been suggested but not confirmed.

## 9. Saving, history, and backups

- Store data locally on the Android device. Normal editing should not require an internet connection.
- Autosave frequently, with a short delay/debounce so every keystroke does not trigger a separate write.
- Provide undo and redo. A 50-step default was proposed, but the exact limit/configurability remains open.
- Provide crash recovery where possible.
- Keep a small number of automatic safety snapshots/earlier versions.
- Provide manual backup and restore.
- Undo history and backups are separate protections; both are desired.

## 10. Performance and platform

- Target Android, initially for the user's Lenovo Tab M10 Plus (Android 13, 3 GB RAM, limited free internal storage).
- Performance and low memory use are important.
- The design should support long timelines without creating one giant bitmap. Prefer virtualized calendar geometry and render only what is needed at the current viewport and zoom level; keep annotations and content as separate data.
- Keep assets and dependencies lightweight.
- A native Kotlin Android implementation with a custom-drawn calendar surface and local database is a candidate approach, not yet a final architecture decision.
- The user has an Android tablet but no development computer. The intended workflow is cloud-based development/building, with the user able to download and install an APK on the tablet.

## 11. Development principles

- Preserve the confirmed design rather than silently simplifying it into a conventional monthly calendar.
- Resolve open questions with the user before treating them as canon.
- Build in small, testable milestones. Start with the calendar surface, month arrangement, pan/zoom, and date selection before adding diary and annotation features.
- Do not claim a build or test succeeded unless the relevant cloud build/test actually ran and its result was checked.

## 12. Current open decisions

1. Exact visual details from the final edited reference image (can be added later if/when it can be uploaded).
2. Historical-event coverage: worldwide, country-specific, or both.
3. Whether freehand drawing is included.
4. Exact long-entry preview behavior and character limit.
5. Whether transparent-background image export is required.
6. Exact undo-history limit and whether the user can configure it.
7. Final Android architecture and cloud build workflow, to be validated during the project setup.

## Design references

The user supplied a hand-drawn date-cell layout and an inspiration image for color and shape features in the conversation. Those images are not embedded in this repository yet. The written descriptions above preserve the decisions currently available; reference images can be added later without changing the project history.
