# Health Coach (Android)

Kotlin + Jetpack Compose + Room (v12) + WorkManager + AlarmManager + Health Connect + Glance widget + CameraX/ML Kit + any OpenAI-compatible LLM (default: Gemini).

Version 1.3 (versionCode 4).

## Run
1. Android Studio Ladybug (2024.2) or newer -> File > Open -> `HealthCoach/`, wait for Gradle sync (JDK 17 = bundled JBR).
2. Copy `local.properties.example` to `local.properties` and fill in the keys. `AI_API_KEY` is the only required one.
   Optional: `AI_BASE_URL` (OpenAI-compatible endpoint), `AI_MODEL`. Never commit `local.properties`.
3. Phone: Developer options > USB debugging, plug in, press Run.

Release build: `gradle :app:assembleRelease` (unsigned). For a signed release APK set the environment variables `HC_KEYSTORE`, `HC_KEYSTORE_PASSWORD`, `HC_KEY_ALIAS` and `HC_KEY_PASSWORD` before building – never commit the keystore. Privacy notes: `PRIVACY.md`.
4. First start: onboarding explains the app, connects Health Connect, shows AI key status and collects profile/goals.

The AI key can also be entered in the app: Settings -> AI connection (key, base URL, model, "Test connection"). It is stored encrypted on the phone, never written to backups, and blank fields fall back to the build defaults from `local.properties`.

CLI build (with Gradle 8.9 and JDK 17): `gradle :app:assembleDebug`.
Unit tests: `gradle :app:test`. Tests use JUnit 4 + Robolectric and run on the JVM.
CI: `.github/workflows/android.yml` runs `:app:test` and `:app:assembleDebug` on GitHub.

## Language
All app UI text lives in Android string resources. `values/` is English, `values-de/` is German.
The app follows the system language; there is no in-app language switch. AI-generated replies and
AI prompts stay in English.

## Tabs
Today | Nutrition | Training | Health | Coach (General, Dietitian, Trainer, Sleep Coach)

## Features
- **Today**: calm summary with links to detail tabs, AI briefing (saved to reports), weekly + monthly reports, offline "This week" recap (logged days, avg kcal/sleep, training, protein and water goal hits), calorie ring, today's workout, last night's sleep, quick stats. Reports dialog can be filtered by kind (daily/weekly/monthly) and sorted newest/oldest first; each open report can be copied or shared as text.
- **Nutrition**: dishes (meal → dish → ingredients: the AI logs composed meals as a dish with ingredients and looks every ingredient up; users can build dishes the same way with lookup, quick-add and full editing; tap any entry for a detail card with all macros, per-100 g values, scale chips and meal change; dishes show expandable ingredients and "Log again"), interactive charts (tap or drag to read values, dashed goal line, tappable sleep-stage donut and legend toggles), search (recent, My foods, Open Food Facts per 100 g incl. sugar and sodium), barcode scanner with portion dialog, meal photo (camera or gallery) via AI vision, voice logging, manual food editor (incl. optional fiber, sugar and sodium), copy previous day, copy meal, water goals (+250/+500 ml, undo, custom goal, own amount 1-2000 ml), intermittent fasting timer (start/end, 12:12 / 14:10 / 16:8 / 18:6 / 20:4 goals plus a custom goal 10:00-23:00, live timer, notification when the goal is reached, recent fasts with show-all toggle, 30-day stats: average, longest, goal hits), planned meals (badge "Planned", not counted until "Eaten" is tapped; AI can log planned food), food editor rescales all values when grams change, portion dialog with per-100 g correction and editable saved portions, "Another suggestion" cycling for fit/evening ideas, saved recipe book with full text and ½/1/2 portion logging, fiber/sugar/sodium secondary totals, favorites (star/unstar in My foods, save a recent food as favorite from search), recipes, meal templates (keep sugar/sodium), swipe-to-delete with undo, "Saved · add water?" chip, offline nutrition statistics (7/14/30 days: kcal bar chart, averages, protein goal hits, highest/lowest day, top meal, best logging streak).
- **Training**: LiftOff share target (text/JSON/CSV), watched folder auto-import (SAF + WorkManager), CSV import with added/updated/skipped counts, manual workout log (edit/delete with undo, optional RPE), routines started with one tap, live workout mode (start empty or from a routine, sets with weight x reps, done toggle starts the rest timer, rest length 60/90/120/180 s, elapsed timer, exercise suggestions from history, saves name/duration/description), rest timer with live countdown notification, Skip action and a ringing/vibrating "Rest finished" notification, "Last time", progressive-overload hint, PR badges, best session volume, weekly volume/minutes chart, source labels, source filter + sort (newest, oldest, longest, calories, name), this-week goal progress (custom goal), all-time summary (sessions, time, energy, distance, this month, weekly streak, most frequent workout).
- **Health**: readiness, sleep score breakdown, 7-night sleep debt + consistency interpretations, sleep stages donut, steps/heart-rate/active energy, 7/14/30/90 day ranges (weekly averages for 30/90 days), weight/body-fat trends and manual weight entry, goal weight with progress bar, weight trend per week with estimated goal date, trend insight (sleep vs training), BMI and healthy weight range when height is set. Today's eaten vs. burned balance, readiness disclaimer, muscle mass when present, and a target calculator (Mifflin-St Jeor BMR/TDEE, 5 activity levels, lose/maintain/gain, applies kcal/protein/carbs/fat targets and height). Custom step goal, sleep goal and workout goal per week in Settings.
- **Coach**: multiple threads per persona (new, switch, search, rename, delete), message actions (edit, delete, copy, regenerate), photo messages with vision, voice input, Short/Detailed toggle per persona, SSE streaming with Stop, multiline input, compact memory for long threads, share chat thread as text. AI actions: food add/edit/delete (incl. planned food), targets, water logging, workout logging with plain-language confirmation. Reports and briefings never write to the database.
- **Ecosystem**: JSON backup/restore including chats (with photo paths), routines, recipes text and all settings (zero values included, so disabled reminders stay off); restore as "Merge" or "Replace everything" (replace deletes current data first, keeps the local AI key, never restores an AI key from a file); daily automatic backup into Android/data/com.example.healthcoach/files/backups (keeps the newest 7 files); CSV export for food and workouts; recipe JSON export/import; Health Connect export (NutritionRecord incl. sugar and sodium / HydrationRecord); home-screen widget (calorie ring, protein, water +250 ml, Log food action, planned kcal line); Quick Settings tile "Log Water"; meal/water/evening/planned-meal/training reminders (evening check has "Log snack" and "Later 30 min" actions, planned-meal reminder opens Nutrition, training reminder opens Training on chosen weekdays); app shortcuts (Log food, Ask Coach, Log water, Scan label).
- **Settings**: AI connection card (in-app key/base URL/model, test connection, reset to build defaults), Help & about card (FAQ, version, privacy, open-source note, "Show introduction again"), personal goals card (step goal, sleep goal, height for BMI, workouts per week), reminder card (times, water interval/hours, planned-meal reminder, training reminder with weekday chips), backup card (JSON export/import, auto backup switch and "Backup now", CSV/recipe export/import), "Delete all data" with confirmation, read-only Diagnostics card (Health Connect status, last sync and error, AI key configured yes/no, widget placed, tile, notification permission, watched folder and last import), HyperOS battery optimization and autostart guidance. All goal settings are included in the JSON backup.

## LiftOff
LiftOff has no public API and no Health Connect support. Use one of:
1. Share a text/JSON/CSV export to Health Coach (share sheet).
2. Choose a watched folder in Settings (e.g. Downloads/LiftOff); new CSV/JSON/TXT files are imported about every 15 minutes.
3. Import a CSV file in Settings.
Strava sync is not enabled in this build.

## Database
Room version 10. Migrations 2->3, 3->4, 4->5, 5->6, 6->7, 7->8, 8->9 and 9->10 keep all existing data
(5->6 moves old chat messages into an "Earlier chat" thread per persona; 6->7 adds report kind and workout routines; 7->8 adds optional food sugar and sodium with default 0; 8->9 adds intermittent fasting sessions; 9->10 adds food grams/planned and saved portions).

## Real-device test checklist (Poco F8 Ultra / HyperOS)

Do these checks on the phone after installing the latest debug build:

1. **Onboarding**: first start shows onboarding. Connect Health Connect ("Allow all" -> "Allow"), set a water goal, tap "Start using Health Coach". Today tab opens without a crash. Check the HyperOS note at the bottom of onboarding.
2. **Permissions**: Android settings -> Apps -> Health Coach -> Permissions: Health Connect data types granted, Notifications allowed, Camera allowed when you first scan/photo.
3. **Battery optimization / Autostart (HyperOS)**: Settings in the app shows the yellow warning card if battery optimization is still active. Tap "Disable Battery Optimization for Background Sync", then "Also enable Autostart: open app settings" and enable Autostart. The card should disappear after returning. Dashboard banner should also go away.
4. **Widget placement and Log food**: long-press the home screen -> Widgets -> Health Coach -> place the widget. Check kcal, protein and water update. Tap "Log food" -> the app opens the Nutrition tab with the meal photo chooser ("Take photo" / "Choose from gallery" / "Cancel"). Tap "+250 ml" on the widget -> water increases.
5. **Quick Settings tile**: edit the Quick Settings panel, add "Log Water", tap it -> toast shows +250 ml and the tile subtitle updates.
6. **LiftOff share**: in LiftOff share a workout export (text, JSON or CSV) to Health Coach. The Training tab shows the new workout with source LiftOff/CSV. Re-share the same file -> no duplicate.
7. **Watched folder**: Settings -> LiftOff Integration -> "Choose watched folder" -> select `Download/LiftOff`. Confirm the system dialog and allow access. UI shows "Watched folder is set". Drop a new CSV/JSON/TXT file in that folder, wait about 15 minutes (or reconnect the phone once) and check that the workout appears and Diagnostics shows "Last folder import".
8. **Chat tags with real AI**: open Coach -> Dietitian. Send "I drank 250 ml water" -> reply says water logged, water card increases by 250 ml. Send "I did push day: bench press 80x8, 80x8, 60 min" -> workout appears in Training. Send "Plan chicken and rice for tomorrow's lunch" -> entry appears as planned and does not count today; tap "Eaten" -> it counts. Then check the Today weekly report/briefing: it must never change food, water or targets.
8b. **AI settings in the app**: Settings -> AI connection -> enter a valid key (or keep build default) -> "Test connection" shows the AI reply. Reset to build defaults works. Export a backup -> the key must not be inside the JSON file.
8c. **Live workout**: Training -> play icon or "Live" on a routine -> mark a set done -> rest notification starts -> Finish saves the workout with set description and shows in history. Discard asks before closing.
9. **Backup/restore**: Settings -> Backup now (JSON) -> save to Downloads. Change a target, then Restore from backup and pick the file. Targets, food, water, workouts, chats, routines and settings come back. Food entries with sugar/sodium keep those values.
10. **Rest timer notification**: Training -> start 60s rest. A notification with countdown and "Skip" appears. Lock the phone -> countdown continues. Tap "Skip" -> notification disappears and the in-app timer resets. Let a timer finish -> a high-priority "Rest finished" notification rings/vibrates; the snackbar/haptic also fires (even on another tab) while the app is running.
11. **Fasting notification**: Nutrition -> allow notifications -> start a fast (or temporarily test with a short goal). When the goal is reached, "Fasting goal reached" appears and opens Nutrition. End the fast -> the notification disappears.
12. **Language**: set the phone language to German (Settings -> System -> Languages) and reopen the app. All screens, widget, tile, notifications and shortcuts should show German; AI replies stay as generated.
13. **Dark mode / light system theme**: switch system theme to light and dark; the app stays dark, status-bar icons must stay readable, and there must be no extra blank strip under the status bar.
14. **Reminders**: enable water reminders, reopen the app several times -> the scheduled time must stay on the interval grid (e.g. every 2 h from the start time). Tapping a reminder opens the Nutrition tab. Test an overnight window (e.g. 22:00 to 06:00). Enable the planned-meal reminder with a planned entry for today -> notification opens Nutrition. Enable the training reminder for today's weekday -> notification opens Training. Evening check notification shows "Log snack" (logs snack, entry appears) and "Later (30 min)" (notification returns after 30 min).
15. **Shortcuts**: long-press the app icon -> "Log water" logs 250 ml immediately; "Scan label" opens Nutrition with the label photo sheet.
16. **Backup, auto backup and wipe**: Settings -> Backup -> enable "Daily automatic backup" and tap "Backup now" -> last backup time updates and a file appears in Android/data/com.example.healthcoach/files/backups (newest 7 kept). Export JSON, add extra data, restore it with "Replace everything" -> extra data is gone and the local AI key is still set. "Delete all data" -> confirmation -> all tabs empty, onboarding shows again.

## Version 1.3 highlights
- **Meal → dish → ingredients:** new `dish` table and `dishId` on food entries (DB v12, backup schema 11). The AI emits `<dish>` tags with 2–6 ingredients for composed meals (also for meal photos); the confirmation card groups the ingredients under the dish, shows per-100 g values and lets you remove single ingredients before saving. Dishes are stored as one dish row plus normal food rows, so all totals, statistics, charts, Health Connect export and backups keep working.
- **Build dishes yourself:** new dish builder (FAB sheet, meal menu, empty state) with ingredient lookup (online, history, remembered products), quick-add from favorites/recent foods, manual ingredients, automatic rescaling when the grams change, and full editing. Diary shows dishes with expandable ingredients; dish detail has calorie share bars, "Mark as eaten", "Log again", edit and delete. Copying meals, copying the previous day and meal templates keep dishes together.
- **Food detail & interactive charts:** tap a diary entry for a detail card (all macros, per-100 g values, portion scale chips, meal, planned toggle, edit/delete). Line, bar and stacked charts now scrub on tap and drag with haptics; bar charts show a dashed goal line; the sleep donut selects stages on tap (ring, center text and legend stay in sync); macro legend entries toggle series on and off.

## Version 1.2 highlights
- **Design:** "Ink & Jade" system with serif display headings, champagne-gold accents and full system light/dark mode (every screen, navigation bar and status bar follow the phone theme).
- **Weekly plan & shopping list:** full-screen Mon–Sun plan (open from Today, Nutrition or the "Weekly plan" app shortcut) with recipe/food picker, ½/1/2 portion logging, "Fill the week" from saved recipes, "Eaten" moves a planned meal into the diary, and a checkable shopping list built from recipe ingredients (add by hand, share as text, remove done items).
- **AI food items instead of guessed calories:** the coach emits `<dish>` (composed meals with ingredients) and `<item>` tags (name, brand, store, grams) and the app looks each product up in confirmed products, the user's own history, Open Food Facts and Swiss retailer/web pages (Coop, Migros, Denner, …) before showing a confirmation card with portion field, source badge and "Other product". The AI estimate is only the last fallback and is labelled as such. Confirmed products are remembered for the next lookup.
- **Exact reminders:** meal, water, planned-meal, workout, evening-check, rest-timer and fasting notifications now use exact AlarmManager alarms (with a settings warning + button when the system does not allow exact alarms). All reminders have "Snooze 10 min" and "Skip today"; alarms are restored after reboot/update/time change.
- **Backup that survives a phone change:** choose a backup folder (e.g. a Google Drive folder via Android's picker); manual and daily automatic backups write an `.hcb` ZIP including chat photos, optionally encrypted with a backup password (PBKDF2 + AES-256-GCM). Restore accepts old JSON backups, encrypted files and `.hcb` archives; an old or missing backup triggers a hint on the Today tab.
- **Weekly review:** offline card on the Today tab with six metrics of the last 7 days and up to three one-tap actions (plan the week, plan protein meals, plan a workout, check bedtime, check water goal, review targets).
- **Health Connect:** HRV, oxygen saturation, respiratory rate and resting heart rate are read as optional metrics and shown on the Health tab; manual workouts can be written back to Health Connect (opt-in).
- **Other:** AI key helper button in onboarding (also recognises the in-app key) and settings, app shortcut "Log food" opens the add-food sheet immediately, new "Weekly plan" shortcut, new-launch privacy notes, release build configuration and CI release build.

## Known limitations / out of scope
- There is no in-app language switch; the app follows the system language.
- Real AI calls, real LiftOff exports, Health Connect data (watch/scale) and HyperOS background behavior cannot be verified in JVM tests or an emulator without those accounts/devices.
- Strava sync, Wear OS companion, wake-up alarm and cloud sync are out of scope.
- Health Connect export now also tries to write sugar and sodium; whether the Health Connect version on the phone accepts them can only be checked on a real device.
- The theme follows the system light/dark mode (no manual switch inside the app), units are metric only, the week starts on Monday, and the app language follows the system (no in-app switch).
- Reminders, rest timer and fasting goal use exact alarms. On Android 12+ the user must allow "Alarms & reminders" for exact timing; without it the system may delay alarms slightly. HyperOS can still delay notifications in deep Doze when battery optimization/autostart are not allowed. The rest-done haptic/snackbar only fires while the app process is running; the notification is the fallback.
- Plain JSON backups (old format or provider without `.hcb` support) do not include photo files. `.hcb` ZIP backups include chat photos and restore them on a new phone.
- The web product lookup parses public product pages and DuckDuckGo results; it degrades gracefully to Open Food Facts, history or the labelled AI estimate when a site blocks requests. Values from web pages should be checked once against the packaging.
- Release builds stay unsigned unless the signing environment variables are set; the app ID is still `com.example.healthcoach`.
- No cloud sync of our own and no Strava/Wear OS companion (see above).
