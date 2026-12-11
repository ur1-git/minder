# Alarm interaction stability

## Changes made on 2026-10-30

- A wheel owns every touch that starts inside its bounds until release or cancellation. Movement is consumed in Compose's initial pointer pass, before the ancestor card's delete recognizer or list's scroll recognizer handles it. No global scroll-lock boolean can become stranded.
- Wheel input is keyed by alarm identity and row geometry. Focus/enabled changes do not restart an in-progress gesture. Enabled state is checked when a gesture starts.
- A drag previews local values and persists once on release. Release snaps directly to a whole row; there is no settling coroutine or animation offset to survive cancellation. A `finally` block clears preview state on cancellation, disposal and interruption. Cancellation does not save a partial value.
- Programmatic carousel travel does not replace the logical focused alarm with intermediate visible cards. Stable alarm IDs remain the anchors when sorting, adding or deleting.
- Beginning another horizontal delete gesture cancels the previous return animation. The explicit delete button remains available.
- Names use a bounded two-line inline editor with Done/Enter and focus-loss saving. Unfocused previews use two lines and ellipsis. Drafts are saved before navigation or opening settings; persistence does not run on every keystroke.
- Per-alarm schedules use a scrollable Save/Cancel dialog opened by tapping the schedule/repeat icon or swiping right. Swiping left deletes with Undo. Cards retain a fixed height; section headings are separate list items excluded from snapping and focus.

Pointer-pass behavior follows [Android's Compose gesture documentation](https://developer.android.com/develop/ui/compose/touch-input/pointer-input/understand-gestures).

## Rules for future changes

Keep drag ownership inside the component that received the down event. Never change recognizer keys as a side effect of scrolling, keyboard focus or selection. Never reorder persisted alarms on each drag event. Presentation offsets must have a single owner and a cancellation path. Use alarm IDs, not list indices, for edits and navigation.

The carousel still contains custom snapping and placement animations. Regression coverage is necessary but cannot promise that every device/input combination will behave identically. If navigation continues to fail in hands-on use, the next simplification is a standard `LazyColumn` of non-editable summary cards with an explicit Edit button. All time/date/name/repeat editing would happen in a fixed dialog or screen using Android time/date pickers. Every card would be equally selectable; there would be no focused-card input gate, wheel/list arbitration or custom snap physics. Keep the existing store/editor/scheduler and replace only the presentation. This is the preferred fallback over adding more locks to the carousel.

## Regression checks

Exercise partial and multi-row wheel drags, rapid repeated drags, cancellation and subsequent recovery, date/minute/hour isolation, sorting across neighboring alarms, long-distance add navigation, deletion of the focused last card, label Save/Cancel, repeat persistence, expired/boot-restored repeat scheduling, snooze without changing the recurring wall time, stale notification actions, and the actual full-screen Snooze button. Preserve existing phone alarms and remove only fixtures created by the tests.

## Verification on Pixel 9a

2026-10-30: 38 device tests passed; the final delivery/snooze scheduling change also passed all 12 delivery and ringing-screen tests on the installed build. All 21 JVM tests passed; lint reported 0 errors and 18 warnings. Main and Settings portrait layouts were visually inspected. All three original future alarms retained their original fields and all temporary test records were removed. The fourth backup record was already due during development; its ringing screen opened and closed before instrumentation began, so it was not restored over that dismissal. Physical reboot, landscape and subjective gesture feel remain manual checks.

## Schedule update

Once, Weekly, Monthly and Yearly share one schedule selector. A recurring selection has no independent editable next date: its summary displays the calculated next occurrence. Each annual selection is a real month/day pair, allowing February 29 without inventing a year. Recurrence searches real dates, skipping missing month days and non-leap February 29; the search also covers the eight-year leap-day gap across a non-leap century. Existing one-time and weekly records migrate when read. Undo reconciles elapsed alarm state before rescheduling and preserves the original ID and selections.

Card snapping/navigation identifies alarm items explicitly, not every list item or a fixed item stride. Section separators cannot become focused cards. This allows headers without changing alarm card heights. Names commit on Done, hardware Enter, focus loss and disposal, and app pause clears focus.

Schedule update verification: 28 JVM tests and 44 Pixel 9a device tests passed, with 0 lint errors and 18 warnings. Coverage includes fixed card height across section boundaries, heading exclusion from snapping, long inline names saved by Done and blur, right-swipe settings, Undo restoring identity/name/schedule, yearly multi-selection and cancel, monthly missing dates, leap-year/century gaps, migration of legacy records and delivery/audio. The phone's four original records retained their original fields and all test records were removed. Portrait cards and actual inline keyboard activation/Enter dismissal were visually checked. USB-awake was restored to its original off setting. Physical reboot and landscape remain manual acceptance checks.
