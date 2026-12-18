# Health Coach (Android)

Kotlin + Jetpack Compose + Room (v7) + WorkManager + Health Connect + Glance widget + CameraX/ML Kit + any OpenAI-compatible LLM (default: Gemini).

## Run
1. Android Studio Ladybug (2024.2) or newer -> File > Open -> `HealthCoach/`, wait for Gradle sync (JDK 17 = bundled JBR).
2. Copy `local.properties.example` to `local.properties` and fill in the keys. `AI_API_KEY` is the only required one.
   Optional: `AI_BASE_URL` (OpenAI-compatible endpoint), `AI_MODEL`. Never commit `local.properties`.
3. Phone: Developer options > USB debugging, plug in, press Run.
4. First start: onboarding explains the app, connects Health Connect, shows AI key status and collects profile/goals.

CLI build: `./gradlew :app:assembleDebug` (Windows: `gradlew.bat :app:assembleDebug`).

## Tabs
Today | Nutrition | Training | Health | Coach (General, Dietitian, Trainer, Sleep Coach)

## Features
- **Today**: calm summary with links to detail tabs, AI briefing (saved to reports), weekly + monthly reports, calorie ring, today's workout, last night's sleep, quick stats.
- **Nutrition**: search (recent, My foods, Open Food Facts per 100 g), barcode scanner with portion dialog, meal photo (camera or gallery) via AI vision, voice logging, manual food editor, copy previous day, copy meal, water goals (+250/+500 ml, undo, custom goal), fiber, favorites, recipes, meal templates, swipe-to-delete with undo, "Saved · add water?" chip.
- **Training**: LiftOff share target (text/JSON/CSV), watched folder auto-import (SAF + WorkManager), CSV import with added/updated/skipped counts, manual workout log (edit/delete with undo, optional RPE), routines started with one tap, rest timer, "Last time", progressive-overload hint, PR badges, best session volume, weekly volume/minutes chart, source labels.
- **Health**: readiness, sleep score breakdown, 7-night sleep debt + consistency interpretations, sleep stages donut, steps/heart-rate/active energy, 7/14/30/90 day ranges (weekly averages for 30/90 days), weight/body-fat trends and manual weight entry, trend insight (sleep vs training).
- **Coach**: multiple threads per persona (new, switch, search, rename, delete), message actions (edit, delete, copy, regenerate), photo messages with vision, voice input, Short/Detailed toggle per persona, SSE streaming with Stop, multiline input, compact memory for long threads. AI actions: food add/edit/delete, targets, water logging, workout logging with plain-language confirmation. Reports never write to the database.
- **Ecosystem**: JSON backup/restore including chats, routines and settings; CSV export for food and workouts; recipe JSON export/import; Health Connect export (NutritionRecord / HydrationRecord); home-screen widget (calorie ring, protein, water +250 ml, Log food action); Quick Settings tile "Log Water"; meal/water reminders with active hours; app shortcuts (Log food, Ask Coach).

## LiftOff
LiftOff has no public API and no Health Connect support. Use one of:
1. Share a text/JSON/CSV export to Health Coach (share sheet).
2. Choose a watched folder in Settings (e.g. Downloads/LiftOff); new CSV/JSON/TXT files are imported about every 15 minutes.
3. Import a CSV file in Settings.
Strava sync is not enabled in this build.

## Database
Room version 7. Migrations 2->3, 3->4, 4->5, 5->6 and 6->7 keep all existing data
(5->6 moves old chat messages into an "Earlier chat" thread per persona; 6->7 adds report kind and workout routines).

## Known limitations
- UI copy is English; only app name and shortcut labels have German resources (`values-de`).
- Units are metric only. Strava sync, Wear OS companion, sugar/sodium fields and wake-up alarm are not implemented.
- Device/emulator UI flows are not exercised by automated tests; the project has no unit or instrumentation tests.
