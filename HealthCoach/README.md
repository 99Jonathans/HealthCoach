# Health Coach (Android)

Kotlin + Jetpack Compose + Room (v9) + WorkManager + Health Connect + Glance widget + CameraX/ML Kit + any OpenAI-compatible LLM (default: Gemini).

## Run
1. Android Studio Ladybug (2024.2) or newer -> File > Open -> `HealthCoach/`, wait for Gradle sync (JDK 17 = bundled JBR).
2. Copy `local.properties.example` to `local.properties` and fill in the keys. `AI_API_KEY` is the only required one.
   Optional: `AI_BASE_URL` (OpenAI-compatible endpoint), `AI_MODEL`. Never commit `local.properties`.
3. Phone: Developer options > USB debugging, plug in, press Run.
4. First start: onboarding explains the app, connects Health Connect, shows AI key status and collects profile/goals.

CLI build: `./gradlew :app:assembleDebug` (Windows: `gradlew.bat :app:assembleDebug`).
Unit tests: `./gradlew :app:test` (Windows: `gradlew.bat :app:test`). Tests use JUnit 4 + Robolectric and run on the JVM.

## Language
All app UI text lives in Android string resources. `values/` is English, `values-de/` is German.
The app follows the system language; there is no in-app language switch. AI-generated replies and
AI prompts stay in English.

## Tabs
Today | Nutrition | Training | Health | Coach (General, Dietitian, Trainer, Sleep Coach)

## Features
- **Today**: calm summary with links to detail tabs, AI briefing (saved to reports), weekly + monthly reports, calorie ring, today's workout, last night's sleep, quick stats.
- **Nutrition**: search (recent, My foods, Open Food Facts per 100 g), barcode scanner with portion dialog, meal photo (camera or gallery) via AI vision, voice logging, manual food editor (incl. optional fiber, sugar and sodium), copy previous day, copy meal, water goals (+250/+500 ml, undo, custom goal), intermittent fasting timer (start/end, 14:10 / 16:8 / 18:6 goals, live timer, recent fasts), fiber/sugar/sodium secondary totals, favorites, recipes, meal templates, swipe-to-delete with undo, "Saved · add water?" chip.
- **Training**: LiftOff share target (text/JSON/CSV), watched folder auto-import (SAF + WorkManager), CSV import with added/updated/skipped counts, manual workout log (edit/delete with undo, optional RPE), routines started with one tap, rest timer with live countdown notification and Skip action, "Last time", progressive-overload hint, PR badges, best session volume, weekly volume/minutes chart, source labels.
- **Health**: readiness, sleep score breakdown, 7-night sleep debt + consistency interpretations, sleep stages donut, steps/heart-rate/active energy, 7/14/30/90 day ranges (weekly averages for 30/90 days), weight/body-fat trends and manual weight entry, goal weight with progress bar, trend insight (sleep vs training).
- **Coach**: multiple threads per persona (new, switch, search, rename, delete), message actions (edit, delete, copy, regenerate), photo messages with vision, voice input, Short/Detailed toggle per persona, SSE streaming with Stop, multiline input, compact memory for long threads. AI actions: food add/edit/delete, targets, water logging, workout logging with plain-language confirmation. Reports and briefings never write to the database.
- **Ecosystem**: JSON backup/restore including chats, routines and settings; CSV export for food and workouts; recipe JSON export/import; Health Connect export (NutritionRecord / HydrationRecord); home-screen widget (calorie ring, protein, water +250 ml, Log food action); Quick Settings tile "Log Water"; meal/water reminders with active hours; app shortcuts (Log food, Ask Coach).
- **Settings**: read-only Diagnostics card (Health Connect status, last sync and error, AI key configured yes/no, widget placed, tile, notification permission, watched folder and last import), HyperOS battery optimization and autostart guidance.

## LiftOff
LiftOff has no public API and no Health Connect support. Use one of:
1. Share a text/JSON/CSV export to Health Coach (share sheet).
2. Choose a watched folder in Settings (e.g. Downloads/LiftOff); new CSV/JSON/TXT files are imported about every 15 minutes.
3. Import a CSV file in Settings.
Strava sync is not enabled in this build.

## Database
Room version 9. Migrations 2->3, 3->4, 4->5, 5->6, 6->7, 7->8 and 8->9 keep all existing data
(5->6 moves old chat messages into an "Earlier chat" thread per persona; 6->7 adds report kind and workout routines; 7->8 adds optional food sugar and sodium with default 0; 8->9 adds intermittent fasting sessions).

## Real-device test checklist (Poco F8 Ultra / HyperOS)

Do these checks on the phone after installing the latest debug build:

1. **Onboarding**: first start shows onboarding. Connect Health Connect ("Allow all" -> "Allow"), set a water goal, tap "Start using Health Coach". Today tab opens without a crash. Check the HyperOS note at the bottom of onboarding.
2. **Permissions**: Android settings -> Apps -> Health Coach -> Permissions: Health Connect data types granted, Notifications allowed, Camera allowed when you first scan/photo.
3. **Battery optimization / Autostart (HyperOS)**: Settings in the app shows the yellow warning card if battery optimization is still active. Tap "Disable Battery Optimization for Background Sync", then "Also enable Autostart: open app settings" and enable Autostart. The card should disappear after returning. Dashboard banner should also go away.
4. **Widget placement and Log food**: long-press the home screen -> Widgets -> Health Coach -> place the widget. Check kcal, protein and water update. Tap "Log food" -> the app opens the Nutrition tab with the meal photo chooser ("Take photo" / "Choose from gallery" / "Cancel"). Tap "+250 ml" on the widget -> water increases.
5. **Quick Settings tile**: edit the Quick Settings panel, add "Log Water", tap it -> toast shows +250 ml and the tile subtitle updates.
6. **LiftOff share**: in LiftOff share a workout export (text, JSON or CSV) to Health Coach. The Training tab shows the new workout with source LiftOff/CSV. Re-share the same file -> no duplicate.
7. **Watched folder**: Settings -> LiftOff Integration -> "Choose watched folder" -> select `Download/LiftOff`. Confirm the system dialog and allow access. UI shows "Watched folder is set". Drop a new CSV/JSON/TXT file in that folder, wait about 15 minutes (or reconnect the phone once) and check that the workout appears and Diagnostics shows "Last folder import".
8. **Chat tags with real AI**: open Coach -> Dietitian. Send "I drank 250 ml water" -> reply says water logged, water card increases by 250 ml. Send "I did push day: bench press 80x8, 80x8, 60 min" -> workout appears in Training. Then check the Today weekly report/briefing: it must never change food, water or targets.
9. **Backup/restore**: Settings -> Backup now (JSON) -> save to Downloads. Change a target, then Restore from backup and pick the file. Targets, food, water, workouts, chats, routines and settings come back. Food entries with sugar/sodium keep those values.
10. **Rest timer notification**: Training -> start 60s rest. A notification with countdown and "Skip" appears. Lock the phone -> countdown continues. Tap "Skip" -> notification disappears and the in-app timer resets. Let a timer finish -> notification disappears and the rest-done snackbar/haptic fires in the app.
11. **Language**: set the phone language to German (Settings -> System -> Languages) and reopen the app. All screens, widget, tile, notifications and shortcuts should show German; AI replies stay as generated.
12. **Dark mode**: switch system theme to dark and check Today, Nutrition, Training, Health, Coach and Settings for readable text (charts, cards, dialogs).

## Known limitations / out of scope
- Units are metric only.
- There is no in-app language switch; the app follows the system language.
- Real AI calls, real LiftOff exports, Health Connect data (watch/scale) and HyperOS background behavior cannot be verified in JVM tests or an emulator without those accounts/devices.
- Strava sync, Wear OS companion, wake-up alarm and cloud sync are out of scope.
- Health Connect export still writes kcal, protein, carbs, fat and fiber; sugar and sodium are stored locally and in backups, not exported to Health Connect.
- The rest timer notification is cleared when the timer ends even if the app process was killed; the rest-done haptic/snackbar only fires while the app is running.
