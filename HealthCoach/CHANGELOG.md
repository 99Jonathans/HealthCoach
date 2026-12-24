# Changelog

## Unreleased — Quick commands, legacy tag lock-down, duplicate-tag guard

### Coach commands & AI tags
- **Report quick commands:** "weekly review" / "weekly report" (German: "Wochenrückblick", "Wochenrueckblick", "Wochenbericht", "Wochenreport") and "monthly review" / "monthly report" ("Monatsrückblick", "Monatsrueckblick", "Monatsbericht", "Monatsreport") now call the real report generators (`generateReport`) and store the report as `weekly`/`monthly` instead of sending a chat prompt. Commands ignore case, repeated spaces and trailing `?`/`!`/`.`; a full sentence ("weekly review please") still goes to the coach.
- **New local quick commands:** "undo" ("undo last", "Rückgängig", "rueckgaengig") reverses the newest undoable AI action; "fast start" ("fasten starten", "fasten beginnen", "start fast") starts intermittent fasting; "fast end" ("fasten beenden", "fasten enden", "end fast") ends the active fast. All run offline with no AI call; starting a fast twice or ending one when no fast is active now shows a short hint instead of doing nothing silently.
- **Legacy `<food>` locked down:** `Coach.applyActions` no longer resolves or writes `<food>` tags (no lookup, no write, no queue). The tag text is stripped from the reply and a new localized hint `data_coach_legacy_food_ignored` ("Food in the old format was not saved. Please send the message again." / DE) is added. New food must use `<item>` or `<dish>`.
- **Duplicate tag guard:** `dedupeActionTags(raw)` removes exact duplicate tags (same tag name + same JSON content, key order and whitespace normalized) before any action runs. A repeated `<water>` or `<item>` tag runs once; tags with different content all run (two identical `<water>{"ml":250}</water>` plus one `<water>{"ml":500}</water>` log 750 ml).
- **Aliases & labels:** `<item>`/`<dish>` ingredients and `AiActions.estimateFromTag` accept `proteins`, `carbohydrates`/`carbohydrate` and `fats` next to the existing macro keys; an unnamed AI dish falls back to the localized `dish_label` instead of "Dish"; `FoodLookup.fromHistory` and `FoodLookup.estimateCandidate` now require an explicit localized source label (no hardcoded "Verlauf"/"Estimate" defaults; `resolve()` passes `lookup_source_history`/`lookup_source_estimate`). A `<dish>` without usable ingredients keeps all top-level dish fields (including `kcal`, macro aliases and per-100 g values) when it falls back to a single product lookup.

### Tests & docs
- 455 unit tests per variant (Debug + Release), 68 classes, 0 failures/skipped. New: `MainViewModelQuickCommandTest` (5 — weekly review and "Monatsbericht" store sanitized reports via the `Coach.httpCall` seam, "undo" removes the newest AI food action, "fast start"/"fasten ende" toggle the active fast, free text still goes to the coach). Extended: `QuickCommandTest` (5 — report/undo/fasting routes and aliases, punctuation, German water/weight), `CoachTagsTest` (41 — `<food>` lock-down test + 5 duplicate-tag tests; the lookup/confirmation tests now use `<item>`).
- README, PROJECT_STATE and this changelog updated; no database, backup schema or UI layout changed.
- Not verifiable in the build VM: real AI replies that still emit the old `<food>` tag, and on-device keyboard/chat input for the new commands.

## Unreleased — Monthly report prompt (30 days + previous period)

### AI reports
- **Monthly report prompt:** `Coach.monthlyReport()` asks for the last 30 days and now names the 60-day data window and the comparison explicitly: the report uses the `CURRENT PERIOD (last 30 days)` and compares every trend and change with the `PREVIOUS PERIOD (the 30 days before)` from `PERIOD COMPARISON`. The request already sent 60 days of daily metrics, workouts, food totals and water plus 90 days of body data (`dataDays = 60, bodyDays = 90`); the prompt now states that window ("last 60 days (body data up to 90 days)") and tells the model to use that comparison instead of a vague "previous period". Sections, 3 numbered goals, the missing-data rule and the no-action-tags rule are unchanged; no string resources changed.
- **Tests:** new `CoachReportPromptTest` (3) captures the real HTTP request of `monthlyReport()` and `weeklyReport()` via the `Coach.httpCall` seam. Monthly: `max_tokens 2200`, 60-day system prompt, daily rows for days 0, 29 and 59 present and day 60 absent, body day 80 kept and day 95 dropped, `PERIOD COMPARISON` with real 30-vs-30 numbers (sleep 7h00 vs. 8h00, 1 workout 40 vs. 50 min, avg kcal 300 vs. 320, avg water 2000 vs. 1500 ml), no data older than 60 days (workouts/food/water days 62–65, body day 95), summary rows for older food/workouts, read-only system prompt, 30-day user prompt with the current/previous-period reference and no "14 days", sanitized answer. Weekly stays at 14 days / 7-vs-7 (`max_tokens 1400`). The 30-day half boundaries (days 29/30/59/60) count in the right period.
- 442 unit tests per variant (Debug + Release), 67 classes, 0 failures/skipped. README and PROJECT_STATE updated; the stale open monthly-report item (#3) and question (g) are closed.

## Unreleased — CSV import for food & workouts, share text, UX polish

### CSV import (food and workouts)
- **Food CSV import:** new `FoodCsvImporter` reads Cronometer "Export Daily Nutrition" (`Date, Group, Energy (kcal), Net Carbs (g), Carbs (g), Fiber (g), Sugars (g), Fat (g), Protein (g), Sodium (mg), Completed`), the app's own food CSV export and tables from other food apps (English/German headers, comma/semicolon/tab, header row within the first 15 lines, sodium in g converted to mg, decimal commas). Cronometer meal rows become one entry per meal ("Cronometer · Breakfast"); "Total" rows are skipped so nothing is counted twice; `Carbs (g)` wins over `Net Carbs (g)`; repeated entries get an occurrence suffix. Stable IDs from date + meal + name make re-importing update the same rows (`HealthDao.upsertFoods`, `Repo.saveFoods`). "Gesättigte Fettsäuren" is not used as total fat, "Added Sugars" is not used as total sugar and "Menge (g)" is imported as grams. Numbers with thousands separators ("1,234", "1,234.5", "1.234,5") are parsed correctly while decimal commas ("12,5", "0,125") stay decimals.
- **Cronometer `servings.csv` without nutrients:** recognised as a food table and answered with a hint to export "Daily Nutrition"; nothing is written and it never falls through to the workout parser.
- **One CSV import path (`CsvImport`):** both Settings buttons accept both kinds; the header row decides food vs. workout, so a workout CSV is never written as food and a food CSV never becomes workouts. Workout headers (duration, workout, exercise, reps, repetitions, sets, routine, program) are rejected by the food parser.
- **Excel encodings (`CsvText`):** UTF-8 (with/without BOM), UTF-16 LE/BE (BOM or NUL-byte pattern) and a Windows-1252 fallback are decoded for both Settings pickers, shared files and the watched folder; files are size-limited (8 MB pickers, 4 MB shares).
- **Share text fallback:** plain text is imported only when it contains recognised exercise sets ("Bench Press: 80x8"); an ISO or German date line ("2026-12-15", "15.12.2026") picks the workout date, the first non-date/non-set line becomes the name (else the default workout name). Free text without sets returns "no workouts found" and writes nothing; JSON without workout objects no longer falls back to plain text. A name line with a date/time ("Push day 15.12.2026 18:30") keeps "Push day"; shared CSV files with a short preamble line before the header are detected too. Shared file URIs are decoded with `CsvText` too.
- **Settings:** CSV card titled "CSV IMPORT" with a second button "Import Food (CSV)"; both notes explain that both buttons detect the format automatically.
- **Accessibility & widget:** `Sparkline`, `Donut`, `StackedBar` and `StackedMacroChart` take content descriptions and use them for sleep stages, the macro chart and vitals cells; the home-screen widget follows the system light/dark theme via `values`/`values-night` colors.

### Tests & docs
- 439 unit tests per variant (Debug + Release), 66 classes, 0 failures/skipped. New: `FoodCsvImporterTest` (13), `SharedImportTest` (13), `CsvTextTest` (5), `CsvImportTest` (5); extended: `CsvImporterTest` (8).
- README (CSV import & share text section, real-device checklist item 7b), PROJECT_STATE and this changelog updated. Device-only checks (widget light/dark rendering, TalkBack, real Cronometer/LiftOff exports) are not runnable in the build VM.

## Unreleased — Upgrade pass 3 (schema validation, smoke tests, confirmation gate, set editor)

### Reliability & safety
- **Room schema validation for every migration:** `MigrationSchemaTest` builds raw SQLite databases at each start version v2–v15 (v2 base DDL + earlier migration SQL), seeds data, opens them with Room v16 and all 14 migrations, and lets Room validate the final schema (tables, columns, defaults, indices) against the entities. 14 tests cover v2→v16 through v15→v16; data preservation, the v6 chat-thread move, `body.source`, `workout.hcId` and the `workout_set` table are asserted too.
- **Encrypted app-private local auto backups:** local daily backups now live in `filesDir/backups` (legacy external-folder JSON files are encrypted during migration), are always encrypted (backup password or random device-bound key `auto_backup_key` in Tokens, never exported), and replace the old file atomically via `Files.move` (the old backup stays if the move fails; SAF also verifies size). Restoring a local auto backup works without entering a password. New `data_backup_write_failed` message.
- **Confirmation gate for destructive AI actions:** `Coach.applyActions` holds back `<delete_food>`, `<delete_workout>`, delete favorite/template/routine/planned meal, shopping `clear_done` and fasting `end` unless `confirmSensitive = true`. Held actions are returned via `onSensitive`, queued in `PendingAiActionStore` (max 20), and shown in `PendingAiActionsDialog`; confirm executes with action log, dismiss drops them. Queues clear on send/photo/voice/restore/wipe.
- **Date/time edge cases:** a `MainActivity` minute ticker calls `MainViewModel.refreshToday()` on resume/pause so Today rolls over at midnight while a user-chosen past day stays selected; a stale briefing is hidden and the plan week follows the new week unless the user picked another week. `HealthDao.lastWater` orders by `ts DESC, id DESC`, so past-day water undo removes the newest entry. Restore resolves the local auto-backup key automatically (also retries with `AutoBackup.localKey` after `BackupWrongPassword`).

### Features & UX
- **Structured set editor:** manual workout and routine dialogs now use `SetEditor` (exercise + sets in kg × reps, add/remove, known-exercise chips); notes stay separate and descriptions are generated via `WorkoutSets.exercisesToDescription` (sanitizes `:`/`;` in names). Routine free-text notes stay in a notes field and are saved back, so legacy routines without sets do not lose text.
- **Accessibility/localization cleanup:** `Ring`, `LineChart` and `BarChart` accept optional content descriptions (used on key dashboard, health and training charts/rings); planned/favorite checkbox rows use `toggleable(Role.Checkbox)`; the saved-portion delete icon has a larger touch target. New EN/DE `a11y_*` strings and `StringParityTest` enforcing key parity across all 18 string files (1,443 strings + 20 plurals per language).

### Tests & docs
- 402 unit tests per variant (Debug + Release), 62 classes, 0 failures/skipped. New: `MigrationSchemaTest` (14), `StringParityTest` (1), `MainViewModelWiringTest` (6); extended: `AutoBackupTest` (8), `CoachV2Test` (15), `CoachTagsTest` (`confirmSensitive`), `WorkoutSetsTest` (8). Reviewed with fresh eyes before commit: fixed routine free-text loss, truly atomic local backup replacement, encryption of migrated legacy JSON backups, stale briefing/plan-week rollover, and tab test selectors; added regression tests for each.
- On-device smoke tests expanded to 5 tests in 4 classes: `MainActivitySmokeTest` (first-run onboarding + onboarded tabs), `PendingFoodCardTest` (pending-food card confirm saves the item), `LiveWorkoutSaveTest` (live workout saves the workout and structured set), plus `HealthDaoSmokeTest`. `:app:assembleDebugAndroidTest` is green; instrumented tests were not executed here (no emulator/device).
- README, PROJECT_STATE and this changelog updated; the optional split of `MainViewModel.kt`/`Coach.kt` into extension files without behavior change followed in a separate change (402 tests per variant remain green).

## Unreleased — Upgrade pass 2 (structured sets, self-healing, app review)

### Reliability & background
- **Self-healing reminders:** `Reminders.fire` arms the next exact alarm before any notification work runs, so the chain continues without permission or with empty data; `reschedule`/receivers never crash; a new 6-hour `ReminderHealthWorker` re-arms missing alarms, and `ensureArmed` is testable.
- **Health Connect gaps:** sleep keeps only one origin per night (the one with the most asleep minutes); duplicate Health Connect sessions within ±5 minutes with the same type or title are skipped; body rows deleted in Health Connect are removed after a successful read of that metric (only `source = health_connect`, only inside the sync window); `body.source` added (DB v16).
- **Background food queue notification:** queued AI food items post a notification (`pending_food` channel, plural text EN/DE) that opens the Nutrition tab; the notification is cancelled when the queue is confirmed, dismissed or cleared.
- **CI:** `.github/workflows/android.yml` now cancels superseded runs and has an `instrumented` job that boots an API 34 emulator and runs `connectedDebugAndroidTest` (not runnable in the build VM).

### Features & accuracy
- **Structured workout sets (DB v16):** new `workout_set` table with index on `workoutId` (`MIGRATION_15_16`). Live workouts, manual/CSV/shared/AI workouts, edits, deletes, undo and restore keep the table in sync; legacy rows are backfilled once from their description and after restore. Stats, PRs, volume, exercise history, autocomplete, the Training tab and Today's workout card read the structured rows with the text description as fallback. Backup schema 16 exports/restores `workoutSets` and derives them when restoring older backups.
- **Past-day statistics:** Nutrition stats dialog (30-day window ending on the selected day), usual-food suggestions, water totals and the training-day protein bonus all follow the selected day; daily/streak flows refresh at midnight.
- **AI cost limits:** per-type `max_tokens` (chat 500/1200/2200 by style, estimates 600–4000, briefing 220, weekly 1400, monthly 2200, label 350, recipe 700, test 16) and per-call timeouts (45 s quick, 90 s chat, 180 s reports) through a tagged OkHttp client cache; 60-day food prompts list items only for the last 14 days and keep daily totals for older days.
- **Review fixes across the app:** adaptive target suggestions pause for 14 days after applying or postponing (`adapt_until`); voice input uses the app language; handled intents are consumed so rotation does not re-import shares or reopen plans; fasting goals with minutes show `14:30` in the card and notification; workout screens tolerate invalid dates; backup restore skips rows with invalid dates/ids instead of crashing; widget protein target uses the shared clamped target reader.

### Tests & docs
- 374 unit tests per variant (Debug + Release), 59 classes, 0 failures/skipped. New: `WorkoutSetsTest` (6), `WorkoutSetsRepoTest` (4), `PendingFoodNotifyTest` (2), `TargetsReadTest` (1); extended: `RemindersTest` (self-healing), `HealthSyncMergeTest` (sleep origin, session dedupe, stale body), `MigrationTest` (v16), `BackupTest` (sets, old backups, invalid dates, `energy_goal`/`auto_backup_keep`), `CoachPhase1Test` (60-day prompt compression), `FastingStatsTest` (`fastGoalText`).
- `:app:assembleDebugAndroidTest` green; instrumentation tests and the new CI emulator job were not executed here (no emulator/device in the VM).
- README, PROJECT_STATE and this changelog updated (Room v16, backup schema 16, features, tests).

## Unreleased — Hardening & upgrade pass (after 1.5)

### Reliability & safety
- **Every AI food save needs confirmation:** `Coach.applyActions` no longer writes food directly when no confirmation callback is attached. Looked-up items go into a durable queue (`PendingFoodStore`, encrypted tokens, max. 50) and a localized note asks for confirmation; `MainViewModel` reloads the queue on start/resume, persists edits, and clears it on confirm, dismiss, restore and wipe. Photo, voice and chat input share the same card; nothing is saved before the user confirms.
- **AI workouts:** `<workout>` without a date now belongs to the viewed day (`defaultDate`, same rule as food; water/weight stay today). Deterministic SHA-256 workout ids plus a stronger duplicate check (same day, similar name and same duration/description or start within ±15 min) prevent duplicate rows from repeated tags. Prompt lines updated.
- **Health Connect workouts:** DB v15 adds `workout.hcId` (`MIGRATION_14_15`, schema `15.json`, backup schema 15 with `hcId`). Exported manual workouts store their Health Connect record id; editing replaces the record (insert first, delete old after), deleting removes it, undo restores without the link, and the legacy export marker stays cleaned. Sync removes stale Health Connect workouts in the synced range that were deleted in Health Connect; manual/CSV/LiftOff rows are untouched.
- **AI retry/backoff & faster lookups:** Non-streaming AI calls retry HTTP 429/5xx up to 3 attempts with 800/1600 ms backoff or `Retry-After` (capped at 8 s). Streamed calls fall back to the retrying request on 429/5xx or non-SSE endpoints unless auth failed, a timeout occurred or text was already shown. Food lookups for a reply (items, dish ingredients, legacy `<food>`) run in parallel with at most 4 at once and keep their order; dish total weight scaling happens afterwards.
- **Proactive notifications:** New hourly WorkManager job (`proactive_suggestions`) sends at most one gentle notification per run for a suggestion not yet shown today; each suggestion type at most once per day (`proactive_notified` marker, resets on the next day). Hydration notifications offer a one-tap "Log +N ml" action; tapping opens Today. Scheduling happens on app start, boot, autopilot changes, restore and wipe; autopilot off cancels the job. Unset autopilot now correctly means "suggest" (1) in the app, settings, backup export and VM (previously it could behave as off); the Autopilot card asks for notification permission when enabled.
- **Photo & storage cleanup:** Chat cleanup now also removes unreferenced `filesDir/chat_files` and `cacheDir/photos` temporary files older than 24 h (in addition to unreferenced chat images immediately) and runs on app start/resume. Label photos are deleted after reading; saved frame names are unique. Remaining hardcoded labels are localized (FoodLookup history/estimate labels and fallback name, `FileUtil` shortening suffix, recipe page fetch error, CSV/shared-import default workout name).

### Tests & docs
- 352 unit tests per variant (Debug + Release), 55 classes, 0 failures/skipped. New: `CoachRetryTest` (12), `AiActionsV2Test` (4), `PendingFoodStoreTest` (3), `ProactiveNotifyTest` (8), `MainViewModelPendingTest` (5); extended: `CoachTagsTest` (35), `DataSafetyTest` (9), `MigrationTest`, `BackupTest` (19), `HealthSyncMergeTest` (5).
- Instrumented smoke tests added under `app/src/androidTest/` (in-memory Room round-trip, Compose activity launch); `:app:assembleDebugAndroidTest` builds green. They were not executed here because no emulator/device is available.
- README, PROJECT_STATE and this changelog refreshed (Room v15, backup schema 15, features, risks, test counts).

### Known limitations (upgrade pass)
- Proactive notifications use WorkManager (hourly, inexact) and require notification permission; without permission or with autopilot off nothing is sent.
- Health Connect workout update/delete requires an available SDK and `WRITE_EXERCISE`; without it only the local row changes.
- AI food items queued from a background job wait until the next app start; they are not shown as a system notification.
- Instrumented smoke tests were compiled but not run in this environment.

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
- Proactive suggestions are local heuristics; they do not push background notifications on their own. (Background notifications were added in the upgrade pass above.)
- Auto-apply of simple AI adds after 3 s is not implemented; quick actions are one-tap (water) and all AI mutations stay confirmed/undoable via the action log.
- In-app per-app language override is not built; the app follows the system language and links to Android 13+ per-app settings.
- Medication reminders, HR-zone/1RM/plate calculators, micronutrient tracking and sleep regularity charts are not added in this release.
- Health Connect cannot be exercised in JVM tests; real-device verification is required.
