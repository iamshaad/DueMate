# DueMate — Never Miss What Matters.

A local-first Android app that captures deadlines from pasted text, links or the Share menu, extracts the
important dates (English, Bangla and mixed), and keeps reminding you until you tap **I've Done It**.

Kotlin · Jetpack Compose · Material 3 · MVVM · Room · DataStore · WorkManager · AlarmManager · Navigation Compose

> **Build status (read this first).** No APK has been built yet. The core logic (date extraction, link handling,
> reminder planning) passes 93 JVM tests. The screens and other Android code have been reviewed by reading them,
> but **never compiled or run**, because the workspace used has no Android SDK. The first build may show errors.

---

## Get an APK without Android Studio (GitHub)

1. Create a free account on github.com, then **New repository** (private is fine).
2. **Add file → Upload files**, and drag in everything *inside* this `DueMate` folder. Commit.
3. Check that `.github/workflows/build-apk.yml` appears in the file list. Hidden folders are sometimes skipped:
   if it is missing, use **Add file → Create new file**, type that exact path as the name and paste the contents.
4. Open the **Actions** tab, choose **Build DueMate APK** and wait (press **Run workflow** if nothing started).
5. Green: open the run and download **DueMate-debug-apk** (a zip holding the APK). Copy it to your phone and install,
   allowing installs from unknown sources when asked.
6. Red: open the failed step and copy the lines starting with `e:` or `error:` so they can be fixed.

## Build the debug APK on a computer

Requirements: Android Studio Ladybug (2024.2) or newer, JDK 17+ (the bundled JBR works), Android SDK Platform 35.

```bash
# Android Studio: File ▸ Open ▸ select this folder ▸ wait for Gradle sync ▸ Run ▶
# or from a terminal (needs ANDROID_HOME set, or a local.properties with sdk.dir=...):
./gradlew assembleDebug
# → app/build/outputs/apk/debug/app-debug.apk
```

Run the tests:

```bash
./gradlew testDebugUnitTest            # JVM: extraction, reminder planning/coordination, backup
./gradlew connectedDebugAndroidTest    # device/emulator: Room persistence, Done/Snooze buttons, boot restore
```

Package: `com.duemate.app` · minSdk 26 (Android 8) · targetSdk 35.

## What it does

| Area | Behaviour |
|---|---|
| Capture | Paste text, paste a public link, **Share → DueMate** (`ACTION_SEND`, `SEND_MULTIPLE`) or select text → "DueMate" (`PROCESS_TEXT`). |
| Extraction | Rule-based, offline. Finds every date, classifies each as application / registration / submission / payment deadline, event, interview, meeting, result date, or unknown, with a confidence and a plain-language reason. Event dates are never promoted to deadlines. |
| Review screen | Nothing is saved silently. Uncertain dates (inferred year, ambiguous `03/04/2027`, low confidence) are highlighted and need a tick-box confirmation. Date-only deadlines default to 11:59 PM and say so. No deadline found → you enter one. |
| Reminders | Daily at 9:00 → day-before 9:00/14:00/20:00 → deadline-day 9:00/14:00/18:00 + repeats + one before the cutoff → optional bounded overdue nudges (≤14 days). All times editable. Never after the deadline, never closer than 10 min apart. |
| Notification buttons | **Apply Now** (opens link), **Done** (completes + cancels alarms), **Snooze** (configurable), tap = open details. Swiping a notification away does *not* complete the task. |
| Alarm-style | Per task or by default: alarm sound + long vibration on a high-importance channel for day-before/final-day reminders; exact alarms when permitted. |
| Completion | "I've Done It" → confirm → moves to Completed, cancels reminders, keeps data. **Restore** undoes it. |
| Dashboard | Summary tiles, Urgent / Upcoming / Overdue / Completed sections, red/orange/green status colours, search, filters (status, deadline, category), sort. |
| Data | Room database; survives restart, reboot and process death. JSON export/import (Settings ▸ Backup). No account, no cloud. |

## Architecture

```
app/src/main/java/com/duemate/app/
├── data/         Room entity/DAO, DataStore settings, encrypted key store, backup
├── extraction/   DateParser → DeadlineExtractor (+TextHeuristics), UrlFetcher, optional AiProvider
├── reminders/    ReminderPlanner (pure) · ReminderCoordinator (alarm lifecycle) · AlarmManager backend,
│                 notifications, receivers, WorkManager safety net
└── ui/           Compose screens, view models, theme
```

**How reminders stay reliable.** Each open task has at most *one* pending "next reminder" alarm (plus one optional
snooze alarm). When it fires, the notification is shown and the next one is computed from `ReminderPlanner`. Every
change — new task, edited deadline, settings change, completion, deletion — is just "recompute this task's alarm".
`rescheduleAll()` runs on app start, after reboot, app update, time/time-zone change, exact-alarm permission change,
and every ~12 h via WorkManager as a safety net (WorkManager is deferrable, so it is *not* the delivery mechanism).

## Permissions

| Permission | Why | If denied |
|---|---|---|
| `POST_NOTIFICATIONS` (Android 13+) | Show reminders. Requested from a banner that explains why. | Tasks are saved but nothing can alert you; the dashboard keeps showing the banner. |
| `SCHEDULE_EXACT_ALARM` | Optional. Lets day-before, final-day and alarm-style reminders fire at the exact minute. Granted by the user in system settings (not granted by default on Android 14+). | Falls back to `setAndAllowWhileIdle`: still delivered, but Android may delay it by minutes. |
| `RECEIVE_BOOT_COMPLETED` | Re-create alarms after a restart. | Alarms are re-created the next time you open the app. |
| `INTERNET` | Fetch a public page when you paste a link. | Everything else works offline. |

No foreground service, no full-screen-intent, no accounts.

## Optional AI extraction

Off by default; the app is fully functional without it and ships with **no API key**.

1. Settings ▸ Optional AI extraction ▸ enable.
2. Enter an OpenAI-compatible HTTPS base URL (e.g. `https://api.openai.com/v1`), a model name, and your own API key.
   The key is stored with `EncryptedSharedPreferences` (Android Keystore) and is never part of the source or backups.
3. On the capture screen, tick **Improve with AI** for that capture only. The screen shows which host will receive the text.
   The AI result is merged into the local one and still goes through the review screen.

## Social-media links

DueMate fetches links anonymously, with no cookies and no login. If Facebook, Instagram, LinkedIn etc. require
sign-in (usually they do), it says so, **keeps the link as the source URL**, and asks you to paste the caption.
It does not try to get around login walls. The fastest workflow is: copy caption → open DueMate, or Share → DueMate.

## Test results

| Suite | Result |
|---|---|
| JVM unit tests: extraction (English, Bangla, mixed, deadline-vs-event, URLs, multiple/ambiguous/missing-year dates, ranges), planner (daily, day-before, deadline-day, overdue, no reminders after deadline), coordinator (snooze, complete → cancel, edit deadline → reschedule, reboot/time-zone restore, full reminder chain), notification wording | **93 / 93 pass** (compiled with Kotlin 2.0.21 and run on the JVM against fakes for storage and AlarmManager) |
| Backup round-trip (`BackupTest`) | Not rerun in the latest pass (no `org.json` library available) |
| Instrumented: persistence after reopening the DB, Done button, Snooze button, boot receiver | Written, **not run** — needs a device/emulator |
| Compose UI, manifest, resources, Room/KSP code generation, Gradle build | **Not compiled** |

## Known limitations

- **Never built.** See the note at the top.
- **Alarm-style is a loud notification**, not a full-screen alarm that rings until you stop it.
- **Reminder times are set globally** in Settings; a single task cannot have its own custom time.
- **A delayed reminder can be skipped** if Android holds it back and DueMate re-plans (on app open or the 12-hour check) before it is delivered.
- **Reminder delivery is best-effort.** Android battery savers (especially Xiaomi/Oppo/Vivo/Samsung/Huawei) can delay or
  suppress alarms. DueMate re-arms alarms regularly and links to battery settings, but cannot guarantee delivery on every device.
- **Inexact fallback.** Without the exact-alarm permission, reminders can be minutes late.
- **Saved after today's reminder time.** If you save at 10:00 and the daily time is 9:00, the first reminder is tomorrow.
- **Rule-based extraction is heuristic.** It handles common formats but not every phrasing (relative dates like "next Friday", Bangla words for numbers, dates inside images). That is why uncertain dates must be confirmed.
- **Day/month order.** `03/04/2027` is read day-first (Bangladesh convention) and flagged for confirmation.
- Bangla digit and month names are supported; Bangla weekday names and ordinal words are not.
- Link capture cannot read JavaScript-rendered pages or posts behind a login.
- Notification text is English only; the UI is English only.
- Debug APK only; release signing is not configured.
