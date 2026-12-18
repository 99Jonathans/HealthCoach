# Health Coach (Android) - final build

Kotlin + Jetpack Compose + Room (v6) + WorkManager + Health Connect + Glance widget + CameraX/ML Kit + any OpenAI-compatible LLM (default: Gemini).

## Run
1. Android Studio Ladybug (2024.2) or newer -> File > Open -> this folder, wait for Gradle sync (JDK 17 = bundled JBR).
2. Append the keys from `local.properties.example` to `local.properties` (AI_API_KEY is the only required one).
3. Phone: Developer options > USB debugging, plug in, press Run.
4. First start: Today tab > gear icon > Sources: grant Health Connect, disable battery optimization.

## Tabs
Today | Nutrition | Training | Health | Coach (context-aware: General, Dietitian, Trainer, Sleep Coach)

## Features
- Nutrition: meals, macro rings, water, swipe-to-delete + undo, quick add, copy previous day, targets, AI chat logging,
  AI photo logging, barcode scanner (Open Food Facts) with portion dialog.
- Training: weekly list, volume chart, LiftOff CSV import, manual workout log.
- Health: sleep stages donut + score, 7/14 day charts (sleep, steps), weight chart + manual weight.
- Today: briefing, weekly AI report (saved locally), calorie ring, today's workout, last night's sleep.
- Health Connect export (Settings): writes food as NutritionRecord, water as HydrationRecord.
- Home-screen widget (long-press home > Widgets > Health Coach) and Quick Settings tile "Log Water" (edit tiles to add it).
- Coach: multiple chat threads per persona (new, switch, rename, delete), message actions (edit, delete, copy,
  regenerate), photo messages with Gemini vision, Short/Detailed answer style per persona, SSE streaming with Stop,
  multiline input up to 6 lines.
- Reminders (Settings): meals at two times, water every 1-3 h inside active hours.

## Database
Room version 6. Migrations 2->3, 3->4, 4->5 and 5->6 keep all data (existing chat messages move to an \"Earlier chat\" thread per persona).
