# Changelog

## 1.5 (versionCode 6) — Daily health companion update

### Data safety & correctness (Phase 1)
- Room v14 with indices on all hot query columns, schema export (`app/schemas/.../14.json`) and incremental, non-destructive migrations from v2 on (`fallbackToDestructiveMigrationFrom(1)` only). Legacy `dedupeWorkouts` removed.
- Monthly/weekly reports use correct data windows (monthly 60 days + 90-day body, weekly/briefing 14 days) and include a current-vs-previous period comparison block.
- AI actions: workouts dedupe within ±15 min and similar name (also against Health Connect/CSV/LiftOff); water/weight default to today; legacy `<food>` goes through the lookup/confirmation pipeline; all tags stripped from chat and from unfinished ends; reports/briefings can never write data.
- Backup schema 14: exports/restores `hcId` for food and water, drops dangling JSON chat image paths (archive `.hcb` restores photos), keeps device-local settings on replace-restore, rejects newer schemas, configurable auto-backup retention (1–30, default 7) with local auto-backup restore list. Empty backup passwords get a clear error.
- Chat photos cleanup removes only unreferenced files; Health Connect export inserts the new record before deleting the old one and prunes exported IDs (last 500).
- Streaming/non-streaming HTTP timeouts separated; friendly error texts expanded; localized widget "+250 ml", thread title, fallbacks and cold-start note; dead Strava/Withings config and `WATER_GOAL` removed.

### Robustness & existing features (Phase 2)
- Open Food Facts: in-memory cache (5 min, barcode + search), 429/5xx retry with `Retry-After` (capped) or backoff, clear User-Agent, mocked-HTTP tests.
- Barcode scanner: manual barcode entry fallback.
- Web product lookup can be disabled in Settings; cached products can be viewed, deleted or cleared in Settings.
- Recipe URL import parses schema.org `Recipe` JSON-LD (including `@graph`, arrays, `HowToStep`/`HowToSection`) before falling back to HTML text.
- Weight dialog supports optional muscle mass; Health Connect weight/fat sync keeps manually entered muscle mass at the same timestamp.
- Sleep/training insight uses the user's sleep goal instead of a fixed 7 h threshold.

### Co-pilot evolution (Phase 3)
- Chat vs Co-pilot mode toggle in the Coach tab. Chat mode answers only and never executes or writes action tags.
- New action tags: `<set_goals>`, `<favorite>`, `<template>`, `<routine>`, `<meal_plan>`, `<shopping>`, `<reminder>`, `<fasting>`, `<measurement>` — alongside existing food/dish/water/workout/weight/targets tags — with validation, duplicate protection and multi-step/batch plans in one reply.
- Audit log of AI-executed actions (last 30) and "Undo last" for food add/edit/delete, water, workouts, weight, targets, goals, favorites, templates, routines, meal plan, shopping list, reminders, fasting and measurements. Settings card shows the history and undo.
- Proactive suggestions on Today (local heuristics, no API call, works offline): readiness check before a planned workout, hydration gap with one-tap +ml, remaining macro gap, sleep debt, Sunday evening weekly-review offer. Autopilot mode setting: Off / Suggest / Quick actions.
- Long-term coach memory ("What the coach knows about me") stored locally, editable in Settings and included in coach prompts + backups. Prompt now includes goals, meal plan (3 days), open shopping list, fasting state and memory.
- Quick commands handled locally in the chat field: "250 ml water", "water 300", "+500ml", "weight 82.5", "82,5 kg"; free text, "bench 80x8", "plan tomorrow", "weekly review" route to the coach.

### Features & polish (Phase 4)
- Settings diagnostics expanded: database schema version, encrypted vs plain settings store warning, exact-alarm status with fix button.
- App language shortcut to the Android 13+ per-app language screen.
- Version 1.5 (versionCode 6).

### Preserved
- Four personas, threads, edit/delete/copy/regenerate, photo/file/voice input, streaming with Stop, answer styles, DE/EN localization, offline features, Health Connect, Glance widget, tile, shortcuts, reminders, rest timer, `.hcb`/JSON backups.

### Known limitations
- No AI provider tool/function calling yet: action tags remain the structured protocol.
- Proactive suggestions are local heuristics; they do not push background notifications on their own.
- Auto-apply of simple AI adds after 3 s is not implemented; quick actions are one-tap (water) and all AI mutations stay confirmed/undoable via the action log.
- In-app per-app language override is not built; the app follows the system language and links to Android 13+ per-app settings.
- Medication reminders, HR-zone/1RM/plate calculators, micronutrient tracking and sleep regularity charts are not added in this release.
- Health Connect cannot be exercised in JVM tests; real-device verification is required.
