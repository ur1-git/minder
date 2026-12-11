# Minder

A native Android alarm app built with Kotlin and Jetpack Compose. Supports Android 9 (API 28) and later.

## Using the app

- Tap **+** to create an alarm five minutes from now. Swipe vertically or tap a neighboring card to focus it. Cards keep a fixed height. **Missed**, **Ringing** and **Upcoming** separators mark sections; headings are never snap targets.
- Drag the hour/minute wheels, or tap them for the native time picker. Wheel gestures stay isolated from card navigation and snap directly to a whole value on release. Hours cycle 1–24 (24 means midnight) and minutes 00–59 independently.
- Tap a name and type directly in its two-line field. Text wraps and scrolls within the field; **Enter/Done** saves and closes the keyboard. Leaving the field also saves, including opening settings, navigating cards or leaving the app. Unfocused names show two lines with an ellipsis. Names support up to 500 characters; line breaks are replaced with spaces because Enter saves.
- **Swipe left to delete.** The snackbar offers **Undo**, restoring the same alarm and schedule. Undoing an expired alarm does not restart expired ringing. TalkBack also exposes a Delete alarm action. There is no × button.
- **Swipe right for alarm settings**, or tap the schedule summary or repeat icon. The overlay uses Save/Cancel and does not resize cards. The repeat icon has distinct enabled/disabled appearances.
- In alarm settings, choose **Once**, **Weekly**, **Monthly** or **Yearly**. Once uses a calendar date; Weekly selects weekdays; Monthly selects numbered days; Yearly selects one or more month/day pairs. Tap a selected day again to remove it. Recurring schedules need at least one selected day. **Months without a chosen day are skipped. February 29 rings only in leap years.**
- The card summarizes the schedule and shows its next occurrence. Recurring dates are calculated from the selected days and alarm time; they have no competing editable one-off date. Editing a repeat time finds the next matching occurrence. Saving an unchanged schedule preserves an active snooze.
- The top-right **Settings** controls snooze duration (5/10/15/30 minutes), vibration and Android notification settings. Sound uses the system alarm tone and alarm volume.
- Ringing alarms offer **Snooze**, **Dismiss**, and **Miss** on the full screen and notification. Snoozing keeps the original repeat time. Dismissing a one-time alarm deletes it. **Miss** stops the alarm immediately and keeps a one-time alarm in the Missed section. Unanswered alarms stop after five minutes and get the same treatment as **Miss**. Recurring alarms advance to their next occurrence after **Dismiss**, **Miss**, or a timeout. Tap a ringing card's summary to reopen its screen.

See [interaction stability](docs/interaction-stability.md) for gesture ownership rules and verification.

## Alarm reliability

Each alarm uses Android `AlarmManager.setAlarmClock()` with a stable, unique, immutable broadcast PendingIntent. Editing replaces its scheduled occurrence; deleting cancels it. The receiver checks the stored timestamp and state to reject stale or duplicate deliveries. Regular alarm time is a **local wall-clock date and time**, and is re-evaluated when the timezone or device clock changes. Java time resolves a nonexistent daylight-saving time forward and chooses the earlier offset for an ambiguous time.

Snoozes store an absolute deadline so elapsed minutes remain correct across timezone/DST changes. Repeat type, selected calendar days and their original wall time persist separately from a snoozed occurrence. Older one-time and weekly records retain their existing behavior when loaded.

Records are committed to device-protected preferences before scheduling. A direct-boot-aware receiver restores future alarms on locked boot (before first unlock), normal boot, app replacement, clock/timezone changes, and exact-alarm access being granted. One-time alarms that elapsed while the phone was off are marked missed; recurring alarms advance to their next selected day. Android cannot ring an alarm while the device is powered off. Interrupted one-time ringing becomes missed at locked boot; recurring alarms advance; the subsequent unlock broadcast does not interrupt an alarm that started after boot.

A foreground media-playback service owns alarm-stream audio, vibration, audio focus, and a bounded partial wake lock. Overlapping alarms have independent notifications and expiration times; dismissing one leaves the others ringing. A separate system expiration alarm and a service timer enforce the five-minute timeout. Service process recreation reloads ringing records from storage. Reopening the app also restarts interrupted ringing that has not expired. Ringing foreground notifications explicitly request immediate display rather than system deferral. The `AlarmDelivery` log tag records service start/stop and audio playback/fallback errors without logging alarm names.

Android 13+ uses `USE_EXACT_ALARM`, appropriate to this app’s core alarm-clock function. Android 12/12L requests special exact-alarm access. The app shows actionable permission cards for notifications and full-screen access. A denied exact-alarm grant leaves alarms stored and explicitly warns that access is needed to activate them. The app does not silently substitute inexact scheduling.

Full-screen presentation follows Android’s rules: a locked/sleeping device can show the ringing activity; an unlocked device may show a heads-up notification instead. Sound respects the system alarm volume and Do Not Disturb policy. Force-stopping an app prevents Android from delivering its alarms until it is opened again; on reopen the app reconciles saved alarms. Manufacturer-specific restrictions still need device testing.

Alarm records are excluded from cloud backup and device transfer so a restored device does not unexpectedly replay old alarms.

## Code map and debugging

This remains a small, single-screen app; no database, dependency-injection framework, or navigation framework is needed.

- `MainActivity.kt` hosts the theme and screen.
- `ui/alarms/AlarmScreen.kt` owns permission prompts and lifecycle observation.
- `AlarmEditor.kt` is the screen state holder and the single entry point for create, edit, rename, delete and undo. It rereads the latest stored alarm before changing it, and rejects time/name edits on a ringing alarm.
- `AlarmCarousel.kt` owns a centered LazyColumn with a short-drag snap behavior and animated item placement, keyed by alarm ID rather than list position. Section headings are separate items excluded from focus and snapping. Card transforms read scroll position only during drawing to avoid recomposing each card every frame. `AlarmCard.kt` owns the compact card layout and swipe deletion. `AlarmScheduleDialog.kt` owns schedule drafts and Save/Cancel. `NumberWheel.kt` owns local wheel gestures and commits once on release. `AlarmHaptics.kt` centralizes feedback strengths.
- `alarm/` retains persistence, scheduling, receiver, ringing service and ringing activity responsibilities.

For debugging, filter Logcat by `AlarmEditor` for create/time-edit/delete events (alarm ID, time and state; names are excluded). Filter by `AlarmDelivery` for service/audio diagnostics. Use `adb shell dumpsys alarm` to inspect Android's scheduled alarms. Carousel and wheel test tags use the same alarm IDs, so focus and gesture failures can be traced to a specific card.

## Build and verification

Use the included Gradle wrapper and a Java 25 runtime (the existing Android Studio runtime works):

```sh
./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

Debug APK: `app/build/outputs/apk/debug/app-debug.apk`.

Unit tests cover restoration, missed-alarm deadlines, past-time classification, missed-alarm reactivation, local timezone conversion, calendar boundaries, and reboot handling. Device integration tests cover persisted records, stale delivery rejection, dismissal isolation, overdue expiration, actual scheduled delivery with sustained alarm-stream playback, and reopening the app after interrupted ringing. On a personal phone, install and invoke the tests directly so the Gradle connected-test cleanup does not uninstall the app:

```sh
./gradlew :app:assembleDebug :app:assembleDebugAndroidTest
adb install -r -t app/build/outputs/apk/debug/app-debug.apk
adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w -e class com.minder.reminders.AlarmWheelTest,com.minder.reminders.AlarmCarouselTest,com.minder.reminders.AlarmScreenTest,com.minder.reminders.AlarmLifecycleTest,com.minder.reminders.AlarmRingingScreenTest com.minder.reminders.test/androidx.test.runner.AndroidJUnitRunner
```

These tests sound short alarms. Grant notifications first. Back up important alarm records before device tests.

### Device acceptance checklist

1. Grant the permission cards. Create, rename, drag-edit and precisely set an alarm; close/reopen the app and confirm persistence. Swipe it away and confirm it never fires.
2. Set an alarm a few minutes ahead, leave the app, lock the screen and verify sound, vibration and the ringing screen. Dismiss from both the screen and notification; confirm deletion.
3. Leave an alarm unanswered for five minutes and confirm audio stops and the card says Missed. Verify Back/Home alone does not dismiss it.
4. Schedule two nearby alarms. Dismiss the first while the second rings and confirm audio continues until the second is dismissed or expires.
5. Set a future alarm, restart, and leave the device locked until the alarm fires. Then unlock while it is ringing and confirm ringing continues. Also test an alarm whose time passes while powered off.
6. Edit an alarm several times and verify only the final time fires. Change the clock/timezone and verify the intended local date/time remains correct.
7. On Android 12/12L revoke/regrant precise-alarm access; on Android 13+ deny notification access; on Android 14+ deny/regrant full-screen access. Confirm the app explains missing access and recovers on return.
8. Repeat screen-off delivery in battery saver/Doze on a physical phone, and check TalkBack actions and large-font layouts.

On 2026-10-15, the device integration tests ran on a physical Pixel 9a with Android 17. A separate background alarm was delivered through AlarmManager while the app was closed to the home screen; Android reported active foreground playback and displayed the alarm notification, and the user confirmed hearing it. The full-screen app-op was initially rejected despite notification permission. After granting full-screen access, a second probe on a securely locked, screen-off phone launched and displayed RingingActivity at the scheduled time (23:39:18 device time). Eight alarm lifecycle tests passed on the phone, including interrupted-ringing recovery and sustained audio. On 2026-10-16, all six gesture tests passed on the same Pixel: both hour wrap directions, multi-row drags, independent minute wrapping, and swipe dismissal/cancellation. The wheel layout was also visually checked on the device. The test dependencies were updated to AndroidX Test JUnit 1.3.0 and Espresso 3.7.0 for Android 17 input injection compatibility. Actual reboot-before-unlock recovery remains a manual acceptance check.


On 2026-10-16, after the focused-card UI changes, the debug build, 15 JVM tests and lint completed successfully (lint: 0 errors, 20 warnings for dependency versions, unused resources and KTX suggestions). All 22 device tests passed on the Pixel 9a: six existing wheel/swipe tests, seven carousel tests, one real-screen add/persist/rename test, and eight alarm lifecycle tests including scheduled audio delivery and interrupted-ringing recovery. Carousel checks cover nearest-card snapping, inactive-input locking, compact-wheel gesture isolation, stable focus after time reordering, deletion fallback, and automatic navigation to a newly inserted card from nearby and distant positions. The real-screen test alarm was removed after testing. Two alarms added through the app before that test run were retained. The portrait layout was visually inspected on the phone. Subjective vibration feel, large-font/landscape layouts, and reboot/locked-screen acceptance remain manual checks; the delivery implementation was not changed.


Later on 2026-10-16, card navigation was changed from paging to a compact animated list after hands-on feedback. The debug build, 15 JVM tests and lint passed (0 errors, 20 existing warnings). All 18 UI device tests passed on the Pixel 9a, including small swipes in both directions, tap-to-focus, time-wheel gesture isolation, temporary wheel neighbors, focus after sorting, long-distance add navigation, real-screen persistence and deletion with an intermediate animated position. A three-card preview is saved by the short-swipe test to the app cache as `carousel-preview.png`. The real-screen test removed its own temporary alarm after testing. This validates gesture behavior and visible transitions; subjective smoothness and release-build frame performance still need hands-on assessment. Scheduling and delivery were unchanged.

On 2026-10-30, picker gestures were changed to own input from touch-down through release/cancel and snap directly to a whole value. A device regression exposed Compose's consumed synthetic cancellation event; the wheel now rejects it and resets without committing. Label editing moved into a bounded Save/Cancel dialog. Settings, weekday repeats, and full-screen/notification snooze were added. The debug build, 21 JVM tests and lint passed (0 errors, 18 warnings). All 38 device tests passed on the Pixel 9a (Android 17), including cancellation recovery, enabled-state changes during dragging, date/minute isolation, label cancellation, settings persistence, repeat selection/persistence, repeat expiration, stale notification actions and the full-screen Snooze button. Final delivery tests were rerun after changing snooze to schedule successfully before stopping the current occurrence. Physical reboot, clock changes on the phone, landscape and subjective gesture feel remain manual acceptance checks.

The later 2026-10-30 schedule/UI update restores direct two-line name editing with Enter/Done and focus-loss saving, removes the card × and per-card status labels, adds swipe-right alarm settings and swipe-left Undo, and unifies Once/Weekly/Monthly/Yearly scheduling (including multiple annual dates). Cards retain their original fixed height; separate section headings are excluded from snapping. All 28 JVM tests and all 44 device tests passed on the Pixel 9a, including section navigation, Undo restoring the same saved record, inline saving, yearly multi-date selection, old-record migration and delivery/audio checks. Lint passed with 0 errors and 18 warnings. A first device attempt ran its carousel tests while the phone was locked; the complete unlocked rerun passed. The actual name tap was visually checked to open the keyboard immediately, and hardware Enter closed it. All four records present before this update retained their original fields after testing; no fixture records remained. The temporary USB-awake setting was restored.
