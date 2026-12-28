# PROJECT_STATE — HealthCoach (Android)

Stand: 28.12.2026. Dieses Dokument beschreibt den aktuellen Code-Zustand (Branch `feature/daily-companion-v2`; zuletzt Runde 1y „Darstellung: Akzentfarbe + Design-Stil“, siehe §1y, noch nicht committet; Runde 1x „Review-Pass: Dezimal-Tracking + Pakete 1–3“ als Commit `0fc09d2` auf diesem Branch, siehe §1x; Runde 1o „KI-Vollzugriff“ ist als Commit auf diesem Branch enthalten und gepusht; Runde 1p „QA- und Feinschliff“ und Runde 1q „Update-Schutz“ sind als Commit `a07927a` enthalten und gepusht; Runde 1r „Chat-Tastatur, KI-Beschreiben, Essenssuche“ und Runde 1s „Verlaufs-Import“ sind als Commit `b3d78b4` umgesetzt, getestet und auf diesem Branch committet/gepusht; Runde 1t „Umbau: tägliche KI-Chats, Tab-Chats, KI-Vollzugriff, aufgeräumte Screens“ und Runde 1u „Review-Pass: ruhigerer KI-Chat, exakter Tageskontext, Review-Fixes“ sind als Commit `f237510` umgesetzt, getestet und auf diesem Branch committet/gepusht) so vollständig, dass ein Reviewer ohne Codezugriff Bugs und Patches ableiten kann. Pfade sind relativ zum Android-Projektroot `HealthCoach/` (dort liegen `settings.gradle.kts`, `README.md`, `app/`); `app/src/main/...` ist jeweils gemeint, wo nichts anderes steht.

Pflege-Regel: Bei jeder Änderung am Code wird diese Datei im selben Arbeitsschritt aktualisiert (META mit Commit/Build-Status, betroffene Fachabschnitte sowie Test- und Risikoangaben).

---

## 1) META

| Feld | Wert |
|---|---|
| Branch | `feature/daily-companion-v2` |
| Letzter Code-Commit | `0fc09d2` „Add decimal tracking and implement all three review packages“ (Runde 1x, 27.12.2026, Details §1x; auf `feature/daily-companion-v2`, gepusht); Runde 1y (Darstellung) liegt im Working Tree und ist noch nicht committet, davor `952e4ea` „Pick the keystore block that keytool accepts“ (CI-Fixes für Runde 1v/1w; Details §1v Punkt 5), davor `0f6b550` „Add in-app update check and download from the GitHub release“ (Runde 1w „In-App-Update“; Details §1w), `971f6c8`/`142bb60` (Runde 1v), `f237510` „Rework AI chats and fix review findings“ (Runde 1t + 1u; Details §1t/§1u), `b3d78b4` „Import history files with AI fallback and overlap choices“ (Runde 1r + 1s), `a4f9c97`/`a07927a` (Runde 1p/1q) und `7d62ec3` (Runde 1o) |
| Working Tree | Runde 1y (Darstellung: Akzentfarbe + Design-Stil) auf `feature/daily-companion-v2` geändert, noch nicht committet; Runde 1x (Dezimal-Tracking + Review-Pakete 1–3) als `0fc09d2` committet und gepusht; davor Runde 1w als `0f6b550`, CI-Fixes als `3e6afd7`/`267ed81`/`8386688`/`952e4ea`, 1v als `142bb60`/`971f6c8`; Keystore nur in GitHub-Secret `DEBUG_KEYSTORE_BASE64`, nicht im Repo; Repo ist seit 27.12.2026 öffentlich |
| Package / Namespace | `com.example.healthcoach` |
| Application-ID | Default `com.example.healthcoach`; optional per `HC_APP_ID` (Environment oder `local.properties`) überschreibbar, Namespace bleibt `com.example.healthcoach`. Signiertes Release hier mit temporärem Keystore und `HC_APP_ID=com.example.healthcoach.check` verifiziert. |
| App-Version | `versionName "1.5"` (lokale Builds), `versionCode 6`; CI-Builds setzen `HC_VERSION_CODE = 1000 + Workflow-Laufnummer` und `HC_VERSION_NAME = 1.5.<Laufnummer>` (z. B. `1.5.1042`), `.github/workflows/apk.yml` schreibt zusätzlich `sha256` und `releaseNotes` in `version.json` |
| Room | Version 18, 20 Entities, `exportSchema = true` (Schemata `14.json` … `18.json`); **kein destruktiver Fallback**; `AppDb.MIGRATIONS` enthält `MIGRATION_1_2` … `MIGRATION_17_18` (17 Schritte), neu `MIGRATION_17_18` (Nährwertspalten in `food`/`custom_food`/`meal_plan` als REAL mit einer Nachkommastelle, `workout_set` + `rpe REAL` + `warmup INTEGER DEFAULT 0`); Schema-Validierung v2–v18 durch `MigrationSchemaTest` (inkl. `migrateFromV17`) und v1 durch `MigrationV1Test`; Backup-Schema 18 |
| minSdk / targetSdk / compileSdk | 28 / 35 / 35 |
| Kotlin / Compose / AGP / KSP / Gradle | Kotlin 2.0.21, Compose-Plugin 2.0.21, Compose BOM 2024.10.01, AGP 8.7.3, KSP 2.0.21-1.0.28, Gradle Wrapper 8.9 |
| Java | 17 (CompileOptions/JavaVersion.VERSION_17) |
| Build-Status (letzter verifizierter Lauf) | Runde 1y (28.12.2026): `:app:testDebugUnitTest` grün, **649 Tests, 96 Klassen, 0 Fehler/übersprungen** (inkl. `AppearanceTest` 4, `BackupTest` mit `theme_color`/`theme_design`, `StringParityTest` über alle 40 EN/DE-String-Dateien); `:app:assembleDebug` grün; `:app:testReleaseUnitTest` und Gerätetests in 1y nicht neu gelaufen. Davor Runde 1x (27.12.2026): `:app:testDebugUnitTest` grün, **645 Tests, 95 Klassen, 0 Fehler/übersprungen** (inkl. `ReviewPassTest` 4, `MigrationSchemaTest` mit v17→v18, `StringParityTest` über alle 39 EN/DE-String-Dateien); `:app:assembleDebug` grün; `:app:testReleaseUnitTest` und Geräte-/Instrumentationstests in 1x nicht ausgeführt (kein Emulator/Gerät in der VM). Davor Runde 1u (26.12.2026): `:app:testDebugUnitTest` und `:app:testReleaseUnitTest` grün, **626 Tests je Variante (Debug + Release), 92 Klassen, 0 Fehler/übersprungen**; `:app:assembleDebug` grün gebaut (`app-debug.apk`, ca. 114 MB); `git diff --check` sauber; `:app:assembleRelease` und Instrumentationstests wurden in 1u nicht ausgeführt (weiter 5 Tests in 4 Klassen, **nicht ausgeführt**: kein Emulator/Gerät in der VM). Runde 1v (27.12.2026): `:app:assembleDebug` mit `HC_DEBUG_KEYSTORE` (PC-Debug-Keystore, Alias `androiddebugkey`) grün, Signatur per `apksigner verify --print-certs` geprüft; ohne die Variable ebenfalls grün; kein Kotlin-Code geändert, Unit-Tests nicht neu gelaufen; GitHub-Workflow-Lauf und Geräte-Update nicht in der VM prüfbar. Runde 1w (27.12.2026): gezielt (Debug) `AppUpdateTest` 9/0, `MainViewModelUpdateTest` 5/0, `StringParityTest` 1/0 (nicht die volle Suite); `:app:assembleDebug` mit `HC_VERSION_CODE=1001` grün (`aapt2 dump badging`: `versionCode='1001' versionName='1.5'`, ca. 112 MB); `actionlint` 0 Fehler; Workflow-Lauf/Release-Assets und Handy-Installation nicht in der VM prüfbar. CI-Fixes + GitHub-Verifikation (27.12.2026): Lauf „APK fürs Handy“ #5 (`52162171177`, Commit `952e4ea`) **grün** (SDK-, Gradle-, Keystore-, Build-, Signatur- und Release-Schritt success); öffentliches Release `apk-latest` mit `HealthCoach.apk` (117.147.145 Bytes) und `version.json` `{"versionCode":1005,"versionName":"1.5","apkSize":117147145}`; `version.json` und APK ohne Login abrufbar (HTTP 200/206, ZIP-Magic `PK`). Android-CI-Build-Job für `952e4ea` (Unit-Tests, Debug- und Release-Build auf GitHub) grün; Emulator-Job beim Prüfen noch offen; Handy-Installation weiterhin offen |
| Test-Framework | JUnit 4.13.2, Robolectric 4.14.1, androidx.test:core 1.6.1, room-testing 2.6.1, coroutines-test 1.9.0; androidTest: androidx.test.ext:junit 1.2.1, runner 1.6.2, rules 1.6.1, espresso-core 3.6.1, Compose ui-test-junit4 (BOM 2024.10.01) + debug ui-test-manifest |
| Sprache | App-UI Englisch (`values/`) + Deutsch (`values-de/`), folgt Systemsprache, zusätzlich In-App-Umschalter System/Deutsch/English für alle Android-Versionen (`AppLanguage`, Token `app_lang`, Activity-Neustart); KI-Prompts fest englisch, Antwortsprache = App-Sprache (Sprachcode `de` → Deutsch, sonst Englisch), unabhängig von Nutzernachricht/Historie, Mischsprachen verboten |

---

## 1y) DARSTELLUNG: AKZENTFARBE + DESIGN-STIL (umgesetzt, getestet)

- **Tokens:** `theme_color` (`jade|ocean|violet|rose|sunset|graphite`, Default `jade`) und `theme_design` (`editorial|modern|soft`, Default `editorial`), beide in `DEVICE_STRING_KEYS` (wie `theme_mode` geräteweit, werden bei Replace-Restore nicht überschrieben). `MainViewModel.themeColor`/`themeDesign` + `saveThemeColor`/`saveThemeDesign`, Reload in `reloadFromTokens` und `refreshAiState`.
- **Theme (`ui/Theme.kt`):** `paletteFor(accentId, dark)` liefert `AppColors` (sechs Akzentpaletten je dunkel/hell auf Basis von `DarkPalette`/`LightPalette`; Flächen, Text und Warnrot bleiben gleich); `designFor(id)` liefert `ThemeDesign` (Serifen ja/nein, Radien s/m/l/xl, flacher Hintergrund). `Radius`/`CardShape` sind Getter aus dem Design-State; `AppGradient`/`CardGradient` reagieren auf `flatBackground`; `typographyFor()`/`shapesFor()` bauen Typografie und Material-Shapes je Stil. `AppTheme(darkTheme, accentId, designId)` setzt Farb- und Design-State und reicht beides an `MaterialTheme`.
- **UI:** `MainActivity` sammelt `themeColor`/`themeDesign` und übergibt sie an `AppTheme`; `SettingsScreen.AppearanceCard` zeigt Modus-Chips, 6 Farbkacheln (2×3, mit Farbpunkt aus `paletteFor`) und 3 Design-Kacheln plus Kurzbeschreibung; Texte in `strings_appearance.xml` (EN/DE), Suchbegriffe erweitert.
- **Tests:** `AppearanceTest` (4 Tests: IDs/Fallbacks, Paletten je Modus, Design-Unterschiede, ViewModel-Speichern/Laden) und `BackupTest.replaceRestoreKeepsAllDeviceLocalSettings` um `theme_color`/`theme_design` erweitert.

## 1x) REVIEW-PASS 27.12.2026 — DEZIMAL-TRACKING + PAKETE 1–3 (umgesetzt)

- **Dezimal-Tracking:** Nährwerte (kcal, Protein, Kohlenhydrate, Fett, Ballaststoffe, Zucker, Natrium) sind in `food`, `custom_food`, `meal_plan`, Rezepten, Favoriten, Shortcuts, Schätzungen, Suche, Gericht-Summen und Pro-100-g-Werten `Double` mit einer Nachkommastelle; Körperwerte bis zwei Nachkommastellen; Ziele/Gramm/Wasser bleiben `Int`. Neuer Helfer `data/NumberFmt.kt` (`round1`/`round2`, `fmt1`/`fmt2`, `pnum`, `parseDecimal`, `input1`/`input2`, `dec1`); Anzeige, CSV, Rezepttext, Vorlagen, Einkaufs-Merge und Prompts nutzen die Dezimalwerte; `%d`-Strings mit Nährwerten auf `%s` + `fmt1()` umgestellt. `MIGRATION_17_18` + Schema `18.json`, `Backup.SCHEMA = 18`.
- **Backup/Update:** `Backup.NONZERO_DEFAULTS`/`effectiveLong` exportieren echte Defaults für nie gesetzte Einstellungen; Restore atomar in Room-Transaktion, Tokens erst nach DB-Erfolg, Safety-Snapshot nach Passwortprüfung; `includeSettings=false` beim Merge aus dem UI (Häkchen für „auch Einstellungen“); Cloud-/Auto-Backup ohne Passwort mit Geräteschlüssel verschlüsselt; Passwortwechsel-Warnung; „Backup jetzt“ auf IO; `wipeAll` löscht `updates/`; Archivlimits 96 MB / 128 MB; Restore-Vorschau zeigt geänderte Einstellungen (`BackupSettingChange`); CSV-Rundlauf mit `id`-Spalte und Workout-`Sets`, Import-Verlauf (`import_history`), CSV-Spaltenzuordnung (`CsvMappingDialog`), atomarer `HistoryImport.apply`; Update mit SHA-256-/Paket-/Versionsprüfung, abbrechbarem Download, Größe/Fortschritt, WLAN-only, Skip/Banner schließen, Release Notes, Prüfung bei Rückkehr (`checkUpdateOnResume`) und CI-`versionName`/`sha256`/`releaseNotes`.
- **Nutrition:** Portionsdialog rohe Dezimalwerte; Gericht-Zutaten konsistent (Mahlzeit/Geplant/Datum); Zucker-/Natrium-Limits nur an Tagen mit Daten + Abdeckung; KI-Sheet mit Tagesdatum; Rezept-Parser dezimal + altes Format; „Woche füllen“ rotiert; strukturierter Rezept-Editor/Bearbeiten/Löschen mit Undo; Einkaufsliste tippbar/Kategorien/Undo; Wasser-Einträge bearbeiten/löschen; Fasten-Zeiten korrigieren; „Portion gegessen“-Undo; Gramm-Limit 5000; Favoriten-Dedupe; Mahlzeit-Kopie; Mahlzeit/Tag im Plan kopieren; Lebensmittel aus Tagebuch/Verlauf ins Plan-Raster; Offline-Cache für manuelle/Barcode-Produkte.
- **Coach/KI:** `MainViewModelCoach` mit Instanz-`ensureThreadLock` (Thread-Race), Edit/Regenerate mit Tag+Mahlzeit, Retry/Regenerate-Regeln, Aktionsquittung je Nachricht (`ActionRecord.messageId`, `undoAiMessage`), Thread-Gedächtnis (`threadMemory`/`forgetThreadMemory`), Anhangsbudget (`Attachments`/`ChatAttachments`), `<log_dish>` über `PendingFoodStore`/`onItems`, `<read>` für Chat-Anhänge (`attachment`), Planungsdaten >30 Tage abgelehnt, `<fasting>`-Validierung, `Http.json` mit Call-Abbruch, Stream bleibt nach `<read>`, `QuickCommand` nur exakte Plan-Befehle.
- **Training:** `WorkoutSet.rpe`/`warmup` in DB und UI (`SetEditor`, `LiveWorkout`, `rowsFor`/`exercisesFromRows`), Aufwärm-Sätze zählen nicht; `parseSets` versteht „80 kg x 8“ und „3x10“; Rest-Timer persistiert (`RestTimer.restore`), Warnung bei nicht abgehakten Sätzen, „Verwerfen“ stoppt Timer, „Fortsetzen/Neu starten“, kg/lb + Scheibenrechner; Muskelbalance korrigiert + Sollwerte/gezählte Übungen; Routine-Reihenfolge/Wochenplan (`RoutinePlanner` in Tokens `routine_order`/`routine_schedule`, Heute-Hinweis); `duplicateRoutine` „Name 2/3“; Undo stellt gespeicherte Sätze wieder her (`Repo.restoreWorkout`).
- **Health/Erinnerungen/Widget:** Slots-Skip (`rem_skip_<slot>`), gespeicherte nächste Feuerzeit, Trainings-Erinnerung nach Workout aus, proaktive Hinweise unter Pause/Ruhezeiten/Cap, Wasser-Aktion +250 ml, Fasten-Nachholen; Health Connect Teil-Berechtigungen, Quelle `hc_source`/`hc_origins`, Sleep-Times `sleep_times`, gelöschtes Körperfett/Gewicht → `null`, `ActiveCaloriesBurnedRecord`, Body-Export (`HcBodyExport`), Sync-Status `hc_sync_detail`/`hc_sync_state`, Akku-Constraint; Widget/Tile mit Wasser-Ring, Fortschritt, Readiness/Nächster Erinnerung, Fasten, Auswahl statt Kamera; `Repo.refreshWidget` aktualisiert Widget + Tile (auch nach Workouts).
- **Today/Settings/Onboarding/Berichte/Sprache:** `todayKey`/Stunde reaktiv, `rememberSaveable`, Snooze 3 Tage, Ziel-Validierung, Umlaut-Suche, Backup-Status in Diagnose, Onboarding 2.0 (`AppLanguage`-Locale-Umschalter für alle Android-Versionen, KI-Test, Ziele-Schritt), App-Sperre mit Verzögerung + „Jetzt sperren“ (kein Auto-Start der Abfrage mehr), Arzt-Zusammenfassung als Bericht (`kind = "clinician"`), feste Fakten ohne KI, Fokus-Vorschlag (`focusSuggestion`), proaktive Karten ausblendbar.
- **Neue Testdatei:** `data/ReviewPassTest.kt` (4 Tests). Neue String-Dateien (EN/DE-Parität in `StringParityTest`): `strings_backup2`, `strings_nutrition2`, `strings_coach2`, `strings_training2`, `strings_training3`, `strings_health2`, `strings_health3`, `strings_today2`, `strings_import2`, `strings_lang`.

## 1b) PHASE 1 — DATA SAFETY, CORRECTNESS, CRITICAL BUGS (umgesetzt)

- **DB v14**: `Entities.kt` mit Indizes (`food(date)`, `food(dishId)`, `dish(date)`, `water(date)`, `chat(threadId)`, `chat_thread(context)`, `workout(date)`, `workout(startTs)`, `report(weekStart,kind)`, `meal_plan(date)`, `shopping_item(done)`, `portion(foodKey)`, `product_cache(lastUsedTs)`, `measurement(date)`); `AppDb.kt` Version 14, `MIGRATION_13_14` (CREATE INDEX IF NOT EXISTS), `exportSchema = true`, Schema `app/schemas/.../14.json` (`fallbackToDestructiveMigrationFrom(1)` damals; in 1q durch `MIGRATION_1_2` ersetzt); `dedupeWorkouts()` entfernt, `Workout.source` Default `"manual"`; `HealthDao.waterById`.
- **Report-Fenster**: `Coach.buildSystemPrompt(dataDays, bodyDays)`; monatlich 60/90, wöchentlich 14, Briefing 14; Workout-Details nur letzte 3 Tage; neuer Block `PERIOD COMPARISON` (aktuelle Hälfte vs. vorherige Hälfte); Daily-Zeile mit HRV/Ruhepuls/SpO2/Atemfrequenz; Body mit Muskelmasse.
- **Action-Safety**: `<workout>` dedupliziert per `AiActions.findSimilarWorkout` (±15 min + ähnlicher Name, auch gegen HC/CSV/LiftOff); HC-Manual-Skip nutzt dieselbe Regel; `<water>`/`<weight>` ohne Datum gehen auf HEUTE (`resolveDate(..., today, today, 0)`), nicht auf den angesehenen Tag; Legacy-`<food>` läuft durch `resolveItem` (Lookup + Bestätigung, kein Direkt-Write); `stripTags` für alle 11 Tags inkl. unfertigem Tag am Ende; `sanitizeReport` entfernt zusätzlich unfertige/partielle Tags; Reports/Briefings `actions=false` (nie DB-Writes); `friendly()` erweitert (400/402/404/408/413/429/5xx, offline, Timeout, leere Antwort, Foto-/Label-/Rezeptfehler, Rate-Limit-Text) mit EN/DE-Strings; `stripTags`/`sanitizeReport`-Tests; `Http.client` (15/30/90/100 s) + `Http.streamClient` (kein callTimeout) für SSE; `Tokens.clear()` mit `commit()`.
- **Backup/Restore**: Schema 14 (ältere 12/13 lesbar, neuere abgelehnt mit `data_backup_newer`); `food.hcId`/`water.hcId` Export+Restore; JSON setzt `chat.imagePath = null`, `.hcb` stellt gemappte Fotos wieder her; Replace-Restore behält gerätelokale Keys (AI-Key/Base/Modell, Backup-Ordner/Passwort, onboarded, hc_export, watch_folder, theme, last_meal, wf_*, last_grams, hc_exported_workouts, briefing_*, thread_*, Backfill-/Sync-Flags u. a.); `energy_goal`, `auto_backup_keep` in Backup-Settings; Auto-Backup-Aufbewahrung 1–30 (Default 7) + Liste lokaler Auto-Backups in Settings; `BackupCrypto` leeres Passwort → `empty_password`.
- **Chat-Bild-Cleanup**: neuer Helfer `ChatImageCleanup.cleanup(ctx)` löscht nur unreferenzierte Dateien in `filesDir/chat_images`; Aufrufe nach Message-Delete/Edit/Regenerate/Thread-Delete/Clear/Restore.
- **Health-Connect-Export**: `HcExport` fügt neuen Record zuerst ein, löscht alten danach, speichert neue `hcId` nur bei Erfolg; `pruneExportedIds(keep = 500)`.
- **Lokalisierung**: Widget „+250 ml" → `widget_add_water`; Chat-Thread „Earlier chat" → `chat_earlier_title`; Fallback-Namen (`data_label_product`, `data_default_workout_name`); Gewichtsnotizen mit `Locale.getDefault()`; neue EN/DE-Keys in `strings_data/settings/chat`.
- **Tote Pfade**: `Reminders.WATER_GOAL`, Strava-/Withings-BuildConfig-Felder aus `app/build.gradle.kts` und `local.properties.example` entfernt; KSP-Arg `room.schemaLocation`.
- **Tests**: `CoachTagsTest` an Legacy-`<food>`-Lookup angepasst; `BackupTest`/`BackupV13Test`/`MigrationTest` aktualisiert (Schema 14, v14-Indizes, Idempotenz); neu `CoachPhase1Test` (11 Tests: 60/90-Tages-Prompt, Periodenvergleich, Wasser/Gewicht heute, Workout-Dedupe, stripTags/sanitizeReport, friendly, Reports ohne Actions) und `DataSafetyTest` (7 Tests: Chat-Image-Cleanup, HC-Prune, Auto-Backup-Retention, Archive-Limits/Pfadschutz, leeres Passwort, planned-Semantik).

---

## 1c) PHASE 2 — FUNKTIONSROBUSTHEIT (umgesetzt)

- **Open Food Facts** (`OpenFoodFacts.kt`, `Http.kt`): neuer `HttpError(code, body, retryAfterSec)`; OFF mit In-Memory-LRU-Cache (5 Min, Barcode + Suche), Retry bei 429/5xx mit `Retry-After` (auf 5 s gekappt) oder Backoff 0,7 s/1,4 s, User-Agent `HealthCoach/1.5 (Android; personal health app)`, Test-Seams (`fetcher`, `sleeper`, `nowMs`, `resetHooks()`), 404/Status≠1 werden als NONE gecacht. Tests: `OpenFoodFactsTest` (6).
- **Barcode-Scanner**: manuelle Nummerneingabe als Fallback (8–14 Ziffern) mit Validierungshinweis.
- **Web-Produktsuche**: Schalter `web_lookup` (Default an) in Settings (`WebLookupCard`); bei aus nur OFF/Verlauf/Cache/Schätzung.
- **Gemerkte Produkte**: Settings-Karte `CachedProductsCard` (Liste, einzeln löschen, alle löschen); DAO `deleteCachedProduct`, `clearCachedProducts`.
- **Rezepte**: `recipeJsonLdText(html)` parst schema.org `Recipe` aus `application/ld+json` (Einzelobjekt, Array, `@graph`, `@type`-Array, `HowToStep`/`HowToSection`, String- oder Array-Zutaten/Schritte); `RecipeWeb.fetchText` nutzt JSON-LD bevorzugt, HTML-Text als Fallback, Mindestlänge 40.
- **Gewicht/Muskelmasse**: `WeightDialog` mit optionalem Muskelmasse-Feld (5–100 kg); `MainViewModel.addWeight(kg, fatPct?, muscleKg?)`; `HealthConnectSource.syncBody` erhält vorhandene Muskelmasse (und Körperfett) beim selben Zeitstempel über `dao.bodyAt(ts)`; `dao.deleteBody(ts)` für Undo.
- **Schlafziel**: `sleepTrainingInsight(..., goodSleepMin)` nutzt das Nutzer-Schlafziel statt fixer 7 h; Aufruf in `HealthScreen` mit `sleepGoal`.
- **Planned-Semantik**: `recentFoods`/`foodDays`/`copyYesterday` schließen `planned=true` bereits aus (Tests in `DataSafetyTest`).

## 1d) PHASE 3 — CO-PILOT (umgesetzt)

- **Chat- vs Co-pilot-Modus**: `coachMode` (`copilot` Default, `chat`), Toggle in `ChatScreen`; `Coach.reply(..., actionsAllowed)` → im Chat-Modus `buildSystemPrompt(actions=false)` und `applyActions(allowActions=false)` (entfernt nur Tag-Syntax, keine DB-Writes). Token `coach_mode` in Backup-STRING_SETTINGS.
- **ActionEngine-Erweiterung in `Coach.applyActions`**: neue Tags `<set_goals>` (water 500–10000, steps 1000–50000, sleep 300–720, workouts 1–14, weight 20–400 kg→`weight_goal*10`, fast 600–1440), `<favorite>` (anlegen/löschen per id/Name, Duplikatschutz), `<template>` (Items → `encodeItems`), `<routine>`, `<meal_plan>` (servingsX100, Datum bis +30 Tage), `<shopping>` (Items, done, clear_done, Duplikatschutz offener Einträge), `<reminder>` (Schalter + HH:MM-Zeiten, `Reminders.reschedule`), `<fasting>` (start/end, aktives Fasten), `<measurement>` (waist/hip/chest/neck/arm 20–300 cm). Alle Handler validieren, clamps und schreiben lokalisierte Notizen; `stripTags` umfasst alle 20 Tags; Prompt enthält MULTI-STEP-PLANS-Hinweis + neue Tag-Doku.
- **Audit/Undo**: neues `data/ActionLog.kt` mit `ActionRecord(ts, kind, summary, payload, undoable)`, max. 30 Einträge in Tokens `ai_action_log` (manuelles JSON, kein Serialization-Plugin nötig); `ActionUndo.undoLast(ctx, tokens)` für food_added/deleted/edited, water_added, workout_added/deleted/edited, weight_added, targets, goals, reminder, favorite_added/deleted, template_added/deleted, routine_added/deleted, plan_added/deleted, shopping_added/done/cleared, measurement_added, fast_started/ended (lokalisiertes `data_undo_done`). Settings-Karte `AiActionsCard` mit Verlauf, „Letzte rückgängig", „Verlauf löschen"; `MainViewModel.undoLastAiAction()` lädt Ziele/Goals/Flows neu.
- **Proaktive Vorschläge**: neues `data/Proactive.kt` `buildProactiveSuggestions(ctx, daily, workouts, foodToday, waterToday, waterGoal, targets, hour, today, sleepGoalMin, autopilot)`: Readiness-Check bei geplantem Workout (Score <55), Trink-Lücke (10–21 Uhr, Rest ≥1/3 Ziel), Makro-Lücke (14–21 Uhr, <60 % kcal), Schlafschuld (≥180 Min), Sonntagabend-Wochenrückblick; max. 3; `autopilot=0` → leer; rein lokal. Today-Karte `Co-pilot suggestions` mit +ml-Button (`addWaterToday`) und „Coach fragen" (`askCoach` → Wechsel zu General-Thread + send). Einstellung `AutopilotCard` (Aus/Vorschlagen/Schnellaktionen, Default 1).
- **Langzeitgedächtnis & Kontext**: Token `coach_facts` (editierbar in `CoachMemoryCard`), im Prompt als `KNOWN ABOUT THE USER`; Prompt enthält jetzt auch `FASTING`, `GOALS` (inkl. Gewichtsziel), `MEAL PLAN` (heute..+3 Tage mit #id), `SHOPPING LIST` (offene Einträge). `coach_facts`, `coach_mode` in Backup-STRING_SETTINGS, `autopilot`, `web_lookup` in LONG_SETTINGS.
- **Quick Commands**: neues `data/QuickCommand.kt` (`parse(input, today)` → route water/weight/coach/empty); Wasser: „250 ml water", „water 300", „+500ml", bare 50–5000; Gewicht: „weight 82.5", „82,5 kg", „82.5"; Intents „plan tomorrow/my day", „weekly review", „monthly review" und Satz-Notation „bench 80x8" → Coach-Prompt; in `ChatScreen` vor `vm.send` lokal via `vm.runQuickCommand` (Wasser heute, Gewicht heute). Tests: `QuickCommandTest` (3).
- **Chat-Testmodus & Prompts**: Tests `CoachV2Test` (10): Chat-Modus ohne Writes, set_goals/clamps/Undo, favorite, template/routine/plan/shopping/measurement + Undo, fasting start/end + Undo, reminders + Undo, Multi-Step-Batch, Prompt-Kontext (Memory, Goals, Plan, Shopping, Fasting), Log-Limit 30/Clear. `ProactiveTest` (5).

## 1e) PHASE 4 — FEATURES & POLISH (umgesetzt)

- **Diagnostics** (`SettingsScreen.DiagnosticsCard`): Datenbank-Schema `AppDb.VERSION` (14), Warnung bei einfachem `secure_prefs_fallback` statt verschlüsseltem Store, Status exakter Alarme (`AlarmManager.canScheduleExactAlarms`, Android 12+) mit Button zu `ACTION_REQUEST_SCHEDULE_EXACT_ALARM`.
- **App-Sprache**: Button in `HelpAboutCard` (Android 13+) öffnet `android.settings.APP_LOCALE_SETTINGS` für die App; Fallback App-Details.
- **Adaptive Ziele** bleiben wie in v1.4 auf Today verdrahtet (`AdaptiveTargetCard`, `adapt_until`).
- **Version**: `versionName 1.5`, `versionCode 6`; `CHANGELOG.md` neu; README/PRIVACY aktualisiert.
- **Bewusst nicht in v1.5** (dokumentiert in CHANGELOG/README): Provider-Tool-Calling (Tags bleiben Protokoll), Hintergrund-Push für proaktive Karten, 3-s-Auto-Apply, Medikamenten-Erinnerungen, Mikronährstoff-Tracking, 1RM-/Plate-Rechner-UI, HR-Zonen, Schlaf-Regelmäßigkeits-Chart, In-App-Sprachumschalter.

## 1f) HÄRTUNG NACHZUG (Action-Log, Undo, Zukunftsdaten)

- **Action-Log-Schreibfehler**: `ActionLog.add` wirft Schreibfehler (`internal var write` als Test-Seam, `resetHooks()`); `Coach.applyActions` kapselt alle 25 Schreibzugriffe in `logAction { ... }`, merkt sich Fehler und hängt genau eine lokalisierte Warnung `data_undo_log_failed` an (Aktion bleibt gespeichert, Antwort bricht nicht ab).
- **Stale Log nach Restore/Wipe**: `Backup.restoreFromText` leert `ai_action_log` nach jedem erfolgreichen Restore (Merge und Replace; Backups enthalten das Log nicht, alte Einträge können auf überschriebene Zeilen zeigen); `wipeAll` entfernt es über `Tokens.clear()`; `MainViewModel.reloadFromTokens()` aktualisiert jetzt `aiActions`, `coachMode` und `autopilot`.
- **Undo**: `ActionLog.removeLastUndoable` entfernt genau den letzten undoable-Eintrag (neuere Info-Einträge mit `undoable=false` bleiben); `ActionUndo.undoLast` prüft Payload, Key-Whitelists (`targets`/`goals`/`reminder`) und Existenz aller Zielzeilen vor der ersten Änderung, gibt bei ungültigem/veraltetem Eintrag `data_undo_failed` zurück und behält den Eintrag (kein Teil-Undo bei Batches).
- **Zukunftsdaten**: neues `AiActions.parseDate` (Parsing ohne Clamping); `<measurement>` mit Zukunftsdatum wird mit `data_coach_future_date_not_saved` abgelehnt; `<meal_plan>` >30 Tage voraus wird mit `data_coach_date_too_far` abgelehnt statt still auf heute zu landen (+30 Tage erlaubt, ohne Datum heute); Prompt-Regel ergänzt.
- **Tests**: `CoachV2Test` +4 (Zukunftsablehnung, Log-Schreibfehler-Warnung, Non-Undoable-Skip, Undo-Validierung/Teil-Batch), `BackupTest` +1 (Restore Merge/Replace + Wipe leeren Log), neu `MainViewModelActionLogTest` (Restore/Wipe aktualisieren `aiActions`/`coachMode`).

## 1g) UPGRADE-LAUF (8 Upgrades, umgesetzt)

1. **KI-Food-Bestätigung überall**: `Coach.applyActions` speichert ohne `onItems`-Callback nie mehr direkt. Stattdessen landen die aufgelösten `FoodMatch`s in `PendingFoodStore` (verschlüsselte Tokens, Key `pending_food_items`, manuelles JSON für `FoodMatch`/`LookupQuery`/`LookupCandidate`/`Per100Estimate`, max. 50 Einträge, defektes JSON → leer) und die Antwort nennt `data_coach_items_waiting`. `MainViewModel` lädt die Warteschlange bei Start/`onResumed`, persistiert jede Bearbeitung (`pendingItemGrams/Choose/Remove`) und leert sie bei Bestätigen, Verwerfen, neuem Senden/Foto/Voice, Restore und Wipe. `logPhoto`, `voiceLog` und Chat übergeben weiterhin `onItems` → `setPending`: Karte + Warteschlange sind synchron. Nichts wird vor der Bestätigung in `food`/`dish` geschrieben.
2. **`<workout>` mit betrachtetem Tag + Idempotenz**: `resolveDate(j["date"], today, defaultDate, 0)` (gleiche Regel wie Food; Wasser/Gewicht bleiben heute). Prompt-Zeilen DATE OVERRIDE und Workout-Regel angepasst. `AiActions.workoutId(date, name, durationMin, description, bump)` = deterministische SHA-256-ID (40 Bit, Bereich ≥ 2^42, positiv); Kollisionsschleife `bump < 100`. `AiActions.findDuplicateWorkout` = gleicher Tag + ähnlicher Name + (Start ±15 min ODER gleiche Dauer >0 ODER gleiche nicht-leere Beschreibung) gegen alle Quellen; ersetzt die reine ±15-min-Prüfung im Tag (HC-Sync nutzt weiter `findSimilarWorkout`). `Repo.addWorkout/updateWorkout/deleteWorkout/restoreWorkout` im Einsatz.
3. **Echte proaktive Benachrichtigungen**: neu `notify/ProactiveNotify.kt` mit stündlichem eindeutigem WorkManager-Job `proactive_suggestions` (`ExistingPeriodicWorkPolicy.UPDATE`), `ProactiveWorker` (retry max. 2), Channel `proactive`, höchstens **eine** Benachrichtigung pro Lauf und **eine pro Vorschlagstyp und Tag** (Tokens `proactive_notified` = `yyyy-MM-dd|id1,id2`; neue Auswahl = erster noch nicht gesendeter Vorschlag), Wasser-Aktion „+N ml eintragen" via `ProactiveActionReceiver` (Manifest, loggt Wasser per `Repo.addWater`), Tap öffnet Today. Kein API-Call, keine DB-Writes außer der optionalen Wasser-Aktion. Planung in `HealthApp`, `BootReceiver`, `MainViewModel.saveAutopilot`, `restoreBackup`, `wipeAllData`; `autopilot=0` cancelt den Job. Neuer Helfer `Tokens.autopilotMode()` (unset = 1) behebt den Default-Bug (vorher 0/„aus" bei ungesetztem Token, auch in Backup/VM). `AutopilotCard` fragt bei Aktivierung die Notification-Permission an; `set_autopilot_note` EN/DE aktualisiert. Test-Seams `deliver`, `permissionCheck`, `now`, `resetHooks()`.
4. **Health-Connect-Workout-Konsistenz**: `Workout.hcId: String? = null`, Room v15 (`MIGRATION_14_15`: `ALTER TABLE workout ADD COLUMN hcId TEXT`), Schema `15.json`, `Backup.SCHEMA = 15` (Export/Restore von `workout.hcId`; ungesetztes `autopilot` wird als 1 exportiert). `HealthDao.setWorkoutHcId`, `deleteWorkouts`. `HcExport.workoutRecord` (pur), `replaceWorkout` (neuen Record zuerst einfügen, alten danach löschen, neue ID nur bei Erfolg; bei nicht mehr exportierbarem Workout alten Record löschen), `removeWorkout` (Record löschen + Legacy-Marker `hc_exported_workouts` bereinigen), `pushWorkouts` speichert `hcId` pro Zeile (Legacy-Marker verhindert Doppelexport alter Zeilen). `Repo.addWorkout`/`updateWorkout` (hält `hcId`, ersetzt HC-Record)/`deleteWorkout` (löscht HC-Record)/`restoreWorkout` (ohne `hcId`, damit Neu-Export möglich); `ActionUndo` nutzt diese Pfade, `workoutJson/From` enthalten `hcId`. `HealthConnectSource.syncExercise` entfernt nach dem Upsert veraltete HC-Workouts im Sync-Fenster (`staleHealthConnectWorkoutIds`, top-level, getestet).
5. **Instrumentation-Smoke-Tests**: `defaultConfig.testInstrumentationRunner = androidx.test.runner.AndroidJUnitRunner`, androidTest-Dependencies (ext:junit, runner, rules, espresso, Compose ui-test-junit4, debug ui-test-manifest). Neu `app/src/androidTest/java/com/example/healthcoach/HealthDaoSmokeTest.kt` (In-Memory-Room: Food/Wasser/Workout + `hcId`/`deleteWorkouts`, keine echte DB) und `MainActivitySmokeTest.kt` (Compose-Activity startet, Root vorhanden). `:app:assembleDebugAndroidTest` grün; Ausführung nur auf Gerät/Emulator möglich.
6. **KI-Retry/Backoff + parallele Food-Lookups**: `Coach.MAX_ATTEMPTS = 3`; `completion` wiederholt 429/5xx mit Backoff 800/1600 ms oder `Retry-After` (auf 8 s gekappt), andere Fehler sofort; Stream wirft `HttpError` mit `retryAfterSec` und fällt bei 429/5xx oder nicht streamfähigem Endpoint auf `completion` zurück (kein Fallback bei 401/403, Timeout oder bereits gestreamtem Text; Stop bleibt via `ensureActive`). Test-Seams `httpCall`, `retrySleeper`, `onlineCheck`, `lookupCall`, `streamOverride`, `resetHooks()`. `applyActions` sammelt Food-Aufgaben (Dish-Zutaten, Items, Legacy-`<food>`) und löst sie in `coroutineScope` mit `async` + `Semaphore(4)` + `awaitAll` parallel auf; Reihenfolge bleibt erhalten, Dish-Gesamtgewicht wird danach skaliert, Fallback auf Dish-Name bei leerer Zutatenliste bleibt. `lookupCall` ersetzt `FoodLookup.resolve` für Tests.
7. **Doku**: README (Room v15, Schema 15, neue Funktionen/Grenzen), PROJECT_STATE (1g, Meta, Tests, Risiken), CHANGELOG (Upgrade-Abschnitt).
8. **Foto-Cleanup & übrige Strings**: `ChatImageCleanup.cleanup(ctx, dao, now)` löscht weiterhin sofort unreferenzierte `filesDir/chat_images`, zusätzlich unreferenzierte `filesDir/chat_files` und `cacheDir/photos`-Temp-Dateien älter als 24 h; Aufrufe bei VM-Start/`onResumed` (zusätzlich zu Delete/Restore). `readLabel` löscht das temporäre Label-Foto im `finally`; `ImageUtil.saveJpeg` nutzt eindeutige Namen (`img_<ms>_<uuid8>.jpg`). `FoodLookup` nutzt lokalisierte History-/Estimate-Labels (`lookup_source_history/estimate`) und Fallback `data_food_fallback_name`; `FileUtil.extractText` übergibt `data_file_shortened` an `limit(text, suffix)` (Default bleibt englisch für Direktaufrufe); `RecipeWeb`-Fetch-Fehler zeigen `data_recipe_fetch_failed`; `CsvImporter`/`SharedImport` nutzen `data_default_workout_name`.

**Tests 1g:** 352 Tests je Variante (Debug + Release), 55 Klassen, 0 Fehler/übersprungen. Neu: `CoachRetryTest` (12), `AiActionsV2Test` (4), `PendingFoodStoreTest` (3), `ProactiveNotifyTest` (8), `MainViewModelPendingTest` (5); erweitert: `CoachTagsTest` (35, inkl. Queue statt Direktsave + Workout-Datum/Idempotenz), `DataSafetyTest` (9, Cleanup 24-h-Regeln), `MigrationTest` (v15-Spalte), `BackupTest` (19, `hcId` + Autopilot-Default), `HealthSyncMergeTest` (5, stale HC-Workouts). `:app:assembleDebugAndroidTest` grün, Instrumentation-Tests nicht ausgeführt (kein Gerät/Emulator).

## 1h) UPGRADE-LAUF 2 — 8 VERBESSERUNGEN + APP-REVIEW (umgesetzt)

1. **CI-Emulator-Job**: `.github/workflows/android.yml` mit `concurrency` (Abbruch veralteter Läufe pro Branch) und neuem Job `instrumented` (Ubuntu, Timeout 45 min, KVM-Beschleunigung, `reactivecircus/android-emulator-runner@v2`, API 34 `google_apis` x86_64, Pixel 6, `gradle :app:connectedDebugAndroidTest --no-daemon --console=plain`).
2. **Selbstheilende Erinnerungen**: `notify/Reminders.kt` mit `SLOT_KINDS`, `isEnabled(t, slot)`, `nextDelay(t, slot)`, `isArmed(ctx, slot)`, `ensureArmed(ctx)`; `fire` plant den nächsten Alarm VOR der Notification-Arbeit (Kette reißt nie ab, auch ohne Permission/Fehler), `reschedule` und Receiver fangen Fehler ab; neuer `ReminderHealth` + `ReminderHealthWorker` (alle 6 h, unique Work `reminder_health`) heilt fehlende Alarme nach; Abend-/Vorschlags-Erinnerungen nutzen `t.readTargets()`.
3. **Health-Connect-Lücken**: `HealthConnectSource`: `SleepSample`/`sleepByDayFromSamples` behält pro Nacht nur EINE Quelle (die mit den meisten Schlafminuten; Summe nur bei gleicher Quelle), `HcSession`/`isDuplicateHcSession` überspringt doppelte HC-Workouts (±5 min + gleicher Typ oder Titel), `staleHealthConnectBodyTs` entfernt in HC gelöschte Körperzeilen (nur `source = health_connect`, nur gelesene Metrik, nur Sync-Fenster, kein Löschen bei Lesefehler); `Body.source` (Default `manual`) + `deleteBodies`; fehlende Schlaf-/Schritt-Tage werden nicht mehr mit alten Werten überschrieben, sondern als 0 gepatcht.
4. **Statistiken für vergangene Tage**: Nutrition-Tab nutzt `dayStatsFood`/`dayStatsWater` (30-Tage-Fenster bis zum gewählten Tag); Trainings-Protein-Bonus gilt auch an vergangenen Trainingstagen (`allWorkouts.any { date == date }`); `usual`-Vorschläge beziehen sich auf den gewählten Tag; `NutritionStatsDialog(today = date)`; `daily` und `streak` folgen `todayKey` (400-Tage-Fenster, `computeStreak(days, today)`) für Mitternachts-Refresh.
5. **Notification für KI-Warteschlange**: neu `notify/PendingFoodNotify.kt` (Channel `pending_food`, ID 95, öffnet Tab 1, Plural-String EN/DE, Test-Seams `deliver`/`permissionCheck`/`resetHooks`); `Coach.applyActions` postet nach Hintergrund-Queue (`onItems = null`) die Anzahl offener Items; `MainViewModel.setPending(null)`/`loadPendingFromStore`/`clearPending` canceln sie.
6. **Strukturierte Sätze (`workout_set`)**: Room v16 mit `WorkoutSet`-Entity und `MIGRATION_15_16`; neu `data/WorkoutSets.kt` (`WorkoutExercise`, `formatSet`, `exercisesFromDescription`, `exercisesFromRows`, `rowsFor`, `exercisesFor`, `exercisesVolume`, `parsedWorkout`, `liveToExercises`, `WorkoutSetBackfill`); `Repo.addWorkout/updateWorkout/deleteWorkout/restoreWorkout/saveWorkouts` pflegen die Satz-Tabelle, `LiveWorkout` übergibt echte Sätze, CSV-/Shared-/WatchFolder-Import laufen über `Repo.saveWorkouts`; Backfill beim Start (`sets_backfill_v1`) und nach Restore; `ExerciseStats.build(workouts, setsByWorkout)` und `exerciseNamesFromHistory(..., setsByWorkout)` lesen Tabelle mit Text-Fallback; `TrainingScreen`/`Dashboard` nutzen `vm.workoutSets`; Backup exportiert/restoriert `workoutSets` (alte Backups leiten Sätze aus der Beschreibung ab); `ParsedWorkout.explicitKg` trennt explizites „total volume" von abgeleitetem Volumen.
7. **Drift/tote Pfade/Backup/Doku**: Defaults zentralisiert (`Tokens.readTargets()` inkl. Fiber/Sugar/Sodium-Ranges, `fastGoalMinutes`, `waterGoalMl`, Widget nutzt `readTargets`); Backup-Schema 16 (Roundtrip von `energy_goal`/`auto_backup_keep` getestet); Restore filtert ungültige Datums-/ID-Zeilen; Adaptive-Target-Cooldown `adapt_until` (14 Tage nach Übernahme) erstmals verdrahtet; README/CHANGELOG/PROJECT_STATE aktualisiert.
8. **KI-Kosten/Größenlimits**: `Coach` setzt `max_tokens` pro Aufruftyp (Chat 500/1200/2200 nach Stil, `refineEstimates` 600–4000, Briefing 220, Weekly 1400, Monthly 2200, Label 350, Rezept 700, Test 16); `Http.CallTimeout`-Tag + Client-Cache (5 s–600 s, read ≤120 s) mit Timeouts 45 s (schnell), 90 s (Chat), 180 s (Reports); 60-Tage-Prompt komprimiert: Food-Einzelzeilen nur für die letzten 14 Tage (Text ≤90 Zeichen), ältere Tage als Tages-Totals mit Hinweiszeile.

### App-Review-Runde (jedes Feature geprüft, konkrete Fixes)
- **Dashboard/Today**: strukturiertes Satzvolumen für heutiges Training (`parsedWorkout` + `workoutSets` statt nur Text-Parsing); nach Übernahme einer adaptiven Zielanpassung wird `adapt_until` (14 Tage) gesetzt und währenddessen kein neuer Vorschlag gezeigt.
- **Chat/MainActivity**: Spracheingabe übergibt die App-Sprache (`EXTRA_LANGUAGE`); `handleIntent` konsumiert Action/Extras, damit Rotation keinen doppelten Share-Import auslöst und Plan/Foto nicht erneut öffnet.
- **Fasten**: `fastGoalText` zeigt auch Ziele mit Minuten korrekt („14:30" statt „14 h") in Karte und Ziel-Notification; Strings EN/DE auf `%1$s` umgestellt.
- **Training**: `weekStart`/Datumsanzeige in `WorkoutCard` absturzfest bei kaputten Daten; Satz-Tabelle bleibt bei Add/Edit/Delete/Undo/Restore/Import/Backfill synchron.
- **Backup/Sicherheit**: Restore überspringt Zeilen mit ungültigem Datum/ID/leerem Namen in `daily`, `body`, `measurements`, `workouts`, `dishes`, `food`, `water`, `reports` (Test `backupRestoreSkipsRowsWithInvalidDatesInsteadOfCrashing`); `WorkoutSetBackfill.ensure(force = true)` nach Restore.
- **Widget**: Protein-Ziel über `readTargets()` (gleiche Defaults/Clamps wie App).
- **Proactive**: Schlaf-Frische-Prüfung mit klarer Operator-Präzedenz (gleiches Verhalten).
- **Tests Upgrade-Lauf 2**: 374 Tests je Variante (Debug + Release), 59 Klassen, 0 Fehler/übersprungen. Neu: `WorkoutSetsTest` (6), `WorkoutSetsRepoTest` (4), `PendingFoodNotifyTest` (2), `TargetsReadTest` (1); erweitert: `RemindersTest` (11, Selbstheilung), `HealthSyncMergeTest` (8, Schlaf-Origin/Session-Dedupe/stale Body), `MigrationTest` (v16), `BackupTest` (22: Sätze, alte Backups ohne `workoutSets`, ungültige Daten, `energy_goal`/`auto_backup_keep`), `CoachPhase1Test` (Prompt-Kompression 60 Tage), `FastingStatsTest` (4, `fastGoalText`). `:app:assembleDebugAndroidTest` grün; Instrumentation/CI-Emulator hier nicht ausgeführt.

---

## 1i) UPGRADE-LAUF 3 — SCHEMA-TESTS, INSTRUMENTATION, SICHERHEIT, EDITOR, BARRIEREFREIHEIT (umgesetzt)

1. **Room-Schema-Validierung v2→v16**: neu `test/.../data/MigrationSchemaTest.kt` mit 14 Tests `migrateFromV2` … `migrateFromV15`. Jeder Test baut per `SupportSQLiteOpenHelper` eine echte SQLite-DB der Startversion (v2-Basis-DDL + bereits vorhandene Migrations-SQL), legt Seed-Zeilen an (daily, body, workout, food, chat) und öffnet sie mit Room v16 + allen 14 Migrationen. Room prüft das Endschema gegen die Entities (Spalten, Defaults, Indizes); der Test prüft erhaltene Daten, v6-Thread-Mapping, `body.source = "manual"`, `workout.hcId = null`, leere `workout_set`-Tabelle und Schreib-/Lesezugriff darauf. Die App-Backfill-Logik (`WorkoutSetBackfill`) bleibt separat getestet; v1→v16 deckt seit 1q `MigrationV1Test` (2 Tests) ab.
2. **Instrumentation-Smoke-Tests erweitert**: `MainActivitySmokeTest` prüft Erststart (Onboarding `onb_welcome`) und onboardeten Start (alle 5 Tabs); neu `PendingFoodCardTest` (Queue in `PendingFoodStore`, Karte `items_dialog_title`, nichts vor Bestätigung gespeichert, Bestätigung speichert „Oats", Queue leer) und `LiveWorkoutSaveTest` (Training-Tab → Live-Workout → Übung „Bench Press" 80×8 → Finish → Workout + `workout_set`-Zeile in DB); dazu `HealthDaoSmokeTest` (In-Memory-DAO). `:app:assembleDebugAndroidTest` grün; Ausführung nur auf Gerät/Emulator.
3. **Bestätigungs-Gate für destruktive KI-Aktionen**: `Coach.applyActions(..., onSensitive, confirmSensitive = false)` hält `<delete_food>`, `<delete_workout>`, `<favorite>`/`<template>`/`<routine>`/`<meal_plan>` mit `delete: true`, `<shopping>` mit `clear_done: true` und `<fasting>` mit `action=end` standardmäßig zurück. Sie werden nicht ausgeführt, sondern als `PendingAiAction` (Tag + lokalisierte Zusammenfassung) an `onSensitive`/`PendingAiActionStore` (Tokens `pending_ai_actions`, max. 20) übergeben; `stripTags` entfernt sie aus dem Antworttext, Hinweis `data_coach_actions_waiting`. `MainViewModel.pendingActions` lädt beide Queues (Start/Resume); `confirmPendingActions()` führt mit `confirmSensitive = true` aus (Action-Log), `dismissPendingActions()` verwirft; geleert bei Senden/Foto/Voice/Restore/Wipe. Neu `ui/PendingAiActionsDialog.kt`, in `MainActivity` (Plan-Overlay + Root) gerendert. Tests: `CoachV2Test.destructiveActionsWaitForConfirmationAndQueueWithoutUi`, bestehende Tag-Tests mit `confirmSensitive = true`, `MainViewModelWiringTest`.
4. **Strukturierter Satz-Editor**: neu `ui/SetEditor.kt` (`SetEditorExercise`, `SetEditorSet`, `setEditorFromText`, `setEditorToText`, Composable `SetEditor`) für manuelle Workouts und Routinen in `TrainingScreen.kt`; Übungen und Sätze (kg×Wdh.) hinzufügen/entfernen, bekannte Übungen als Chips, Notizen separat (`parseWorkout(...).notes`; im Routine-Editor als eigenes Notizfeld erhalten, damit Freitext alter Routinen nicht verloren geht), Beschreibung über `WorkoutSets.exercisesToDescription` (`Name: 80x8, x10`; `:`/`;` bereinigt). Test in `WorkoutSetsTest` (inkl. Legacy-Routine-Roundtrip).
5. **Datums-/Zeitkanten**: `MainActivity` startet bei `onResume` einen `Handler`-Minutenticker (gestoppt in `onPause`), der `MainViewModel.refreshToday()` aufruft; `refreshToday(now)` setzt `todayKey` auf den neuen Tag und zieht `selectedDate` nur nach, wenn der Nutzer auf „heute" stand (ein gewählter Vergangenheitstag bleibt); ein Briefing mit altem `briefing_date` wird ausgeblendet, und `planWeekStart` rollt nur dann in die neue Woche, wenn der Nutzer auf der gerade beendeten Woche stand. `HealthDao.lastWater` sortiert `ORDER BY ts DESC, id DESC LIMIT 1`, sodass Undo am Vergangenheitstag den zuletzt hinzugefügten Eintrag entfernt. Tests in `MainViewModelWiringTest`.
6. **Auto-Backup-Härtung**: lokale Auto-Backups liegen app-privat unter `filesDir/backups`; alte JSON-Dateien aus dem externen Ordner werden per `migrateLegacy` verschlüsselt übernommen (nie im Klartext ins private Verzeichnis kopiert). Sie werden immer verschlüsselt geschrieben (Backup-Passwort oder zufälliger gerätegebundener Schlüssel `auto_backup_key` in Tokens, nicht exportiert) und ersetzen die Zieldatei atomar per `Files.move` (`ATOMIC_MOVE` mit `REPLACE_EXISTING`-Fallback; die alte Datei bleibt bei einem Fehlschlag erhalten, die Temp-Datei wird entfernt); bei SAF zusätzlich Temp-Datei, Umbenennen und Größenprüfung. `Backup.plainJson(ctx)` und `Backup.savedMessage(ctx)` sind öffentlich, `AutoBackup.localKey/isLocal/folder` ergänzt. Restore im ViewModel nutzt den lokalen Schlüssel für lokale Dateien (Retry mit `AutoBackup.localKey` bei `BackupWrongPassword`). `AutoBackupTest` (8) deckt Verschlüsselung, app-privaten Pfad, atomaren Ersatz inkl. Fehlerpfad, verschlüsselte Alt-Migration und Rotation ab; `MainViewModelWiringTest` Restore ohne Passwort.
7. **String-Parität & Wiring-Tests**: neu `StringParityTest` prüft für alle 18 `strings*.xml` in `values/` und `values-de/` identische Key-Sets (Strings + Plurals) und dass jede EN-Datei eine DE-Datei hat; neu `MainViewModelWiringTest` (4: Mitternachts-Rollover, Wasser-Undo am Vergangenheitstag, Pending-AI-Actions laden/verwerfen/bestätigen, lokaler Auto-Backup-Restore ohne Passwort).
8. **Barrierefreiheit/Lokalisierung**: `Ring`, `LineChart`, `BarChart` haben optionale `contentDescription`s (merged/clear semantics) für Readiness-/Kalorien-/Schritte-/Fasten-Ringe und Schlaf-/Schritte-/HF-/Trainingscharts (neue `a11y_*`-Strings EN/DE); geplante/Favorit-Checkboxzeilen in `FoodDetail`, `DishBuilder`, `NutritionScreen` nutzen `toggleable(role = Role.Checkbox)` statt `clickable` + doppeltem Checkbox-Handler; das Lösch-Icon gespeicherter Portionen in `PortionDialog` hat eine 24-dp-Trefferfläche. Bestehende Icon-Buttons hatten bereits Content-Descriptions.
- **Tests Upgrade-Lauf 3**: 402 Tests je Variante (Debug + Release), 62 Klassen, 0 Fehler/übersprungen. Neu: `MigrationSchemaTest` (14), `StringParityTest` (1), `MainViewModelWiringTest` (6, inkl. Briefing-/Planwochen-Rollover); erweitert: `AutoBackupTest` (8, inkl. atomarer Ersatz-Fehlerpfad und verschlüsselte Alt-Migration), `CoachV2Test` (15), `CoachTagsTest` (35, `confirmSensitive`), `WorkoutSetsTest` (8, `exercisesToDescription` und Legacy-Routine-Roundtrip). `:app:assembleDebugAndroidTest` grün (5 Tests in 4 Klassen), hier nicht ausgeführt (kein Emulator/Gerät). Die optionale niedrigprioritäre Aufteilung von `MainViewModel.kt`/`Coach.kt` wurde in 1j umgesetzt.

---

## 1j) AUFTEILUNG `MainViewModel.kt` / `Coach.kt` (ohne Verhaltensänderung)

- **`MainViewModel.kt`** (1724 → 461 Zeilen): Kern mit Klasse, Konstruktor/Flows, `init`, Ziel-/Gewicht-/Fasten-Helfern, `computeStreak`, `syncIfStale`, Restore-/Lifecycle-nahen Teilen sowie `addWeight`, `addMeasurement`, `deleteMeasurement`, `saveProfile`, `clearChat`. Die gemeinsamen Felder (`ctx`, `dao`, `tokens`, `coach`, `pendingRestore`, `sendJob`, `replyGen`) und die dateiübergreifend genutzten Helfer (`refreshAiActions`, `readTargets`, `readWeightGoal`, `readFastGoal`, `refreshToday`) sind `internal`; `hc`, `computeStreak` und `Flow.state` bleiben `private`. Ausgelagert als Extension-Funktionen `fun MainViewModel.*` im selben Package: `MainViewModelCoach.kt` (Threads, Chat/Senden/Regenerate, Foto-/Voice-Pending, Briefing/Reports, `setPending`/`confirmPendingActions`/`dismissPendingActions`), `MainViewModelFood.kt` (Tageswechsel, Food-Suche/Log/Edit/Delete, Barcode/Label/Rezept, `askCoachIdea`, `saveDish`, `voiceLog`), `MainViewModelPlan.kt` (Wochenplan, Mahlzeiten, Einkaufsliste), `MainViewModelTraining.kt` (Workouts, Vorlagen, Live-Workout-Helfer), `MainViewModelBackup.kt` (Export, Restore, Wipe, Auto-Backup).
- **`Coach.kt`** (1596 → 399 Zeilen): Kern mit Companion/Test-Seams/Timeouts, Konstruktor (`ctx` jetzt `internal`), `dao`/`tokens`/`cfg`/`appLanguage`/Tag-Regexe/`hm`/`persona`/`dateContext`/`completion`/`retryDelayMs` (`internal`), `tag`/`completeOnce`/`summarize`/`completionStream`/`storeError` bleiben `private`, `friendly`, `reply`, `ask`, `testConnection`. Ausgelagert als Extension-Funktionen `fun Coach.*` im selben Package: `CoachPrompt.kt` (`buildSystemPrompt`), `CoachActions.kt` (`refineEstimates`, `applyActions` inkl. Bestätigungs-Gate, `stripTags`), `CoachReports.kt` (`briefing`, `monthlyReport`, `weeklyReport`, `firstJsonObject`, `readLabel`, `recipeFromText`, `sanitizeReport`). Companion-Zugriffe in den Extension-Dateien sind mit `Coach.` qualifiziert (`Coach.TIMEOUT_*`, `Coach.lookupCall`).
- **Aufrufer/Imports**: UI-Dateien importieren gezielt nur die genutzten Extension-Funktionen aus `com.example.healthcoach` (keine Wildcard-Imports; `GoalsCard.kt`, `SettingsCore2.kt` und `SettingsScreen.kt` brauchen keinen Import). `MainViewModel.kt` importiert gezielt `ai.Coach`; die MainViewModel-Extension-Dateien importieren nur ihre genutzten `ai`-Symbole (`Attachments`, `applyActions`, `briefing`, `monthlyReport`, `stripTags`, `weeklyReport`, `readLabel`, `recipeFromText`), die Coach-Extension-Dateien nur `data.*` plus ihre konkreten Typen/Funktionen. Ungenutzte Imports sind entfernt; nur dateiintern genutzte Extension-Helfer (`launchReply`, `copyEntries`, `viewedDateOverride`, `pendingReadyText`, `mergeAmount`, `addShoppingFromRecipe`, `reloadFromTokens`, `firstJsonObject`) sind `private`. `PendingFoodNotifyTest.kt` importiert `com.example.healthcoach.ai.applyActions`.
- **Verifikation**: rein mechanische Verschiebung (alle 183 bzw. 42 Funktionen vorhanden, keine Logik geändert); anschließende Bereinigung (gezielte Imports statt Wildcards, ungenutzte Imports entfernt, datei-private Helfer als `private`); `:app:testDebugUnitTest :app:testReleaseUnitTest` grün mit **402 Tests je Variante, 62 Klassen, 0 Fehler/übersprungen**, `:app:assembleDebugAndroidTest` grün (Instrumentation weiterhin nicht ausgeführt, kein Emulator/Gerät).

---

## 1k) CSV-IMPORT-VERFEINERUNG & UX-RUNDE (umgesetzt)

- **Food-CSV-Import:** neu `data/FoodCsvImporter.kt` (Details in Abschnitt 11): Header-Suche in den ersten 15 Zeilen für `,`/`;`/Tab, EN/DE-Synonyme, Cronometer „Daily Nutrition“ und eigener Export, Gruppen-Zeilen → ein Eintrag `Cronometer · <Group>`, `Total`/`Totals` übersprungen, `Carbs (g)` vor `Net Carbs (g)`, Natrium `g`→mg, `Menge (g)`→grams, „Gesättigte Fettsäuren“/trans/mehrfach/einfach nicht als Fett, „Added Sugars“/`zugesetzt` nicht als Zucker, Zahlen mit Tausenderzeichen (`1,234`, `1.234,5`) korrekt, stabile IDs `(1L shl 42)+hash("food|date|meal|name")` mit `#n`-Suffix, `skipped`- und `recognized`-Logik (Cronometer `servings.csv` → `data_food_csv_no_nutrition`).
- **Einheitlicher CSV-Router** `data/CsvImport.kt`: `parse(ctx, raw)` prüft zuerst Food (Treffer → `Foods`), dann Workout-CSV (`Workouts`), sonst `None(note)`; eine erkannte Food-Tabelle ohne Nährwerte fällt nie in den Workout-Parser. `importText`/`importUri` speichern über `Repo.saveFoods`/`Repo.saveWorkouts` und liefern `Outcome(kind, added, updated, skipped, message)`; `MainViewModel.importWorkoutsCsv` und `importFoodCsv` nutzen beide `importCsvFile` → jeder der beiden Buttons importiert beide Formate anhand des Headers (ein falscher Button schreibt nie in die falsche Tabelle); `SharedImport.importSummary` nutzt für CSV ebenfalls `CsvImport.parse`; `SharedImport.looksLikeCsv` sucht die Header-Zeile auch hinter einem kurzen Vorspann (bis 15 Zeilen).
- **Encoding-Erkennung** `data/CsvText.kt`: UTF-8 mit/ohne BOM, UTF-16 LE/BE (BOM oder NUL-Byte-Muster), sonst Windows-1252-Fallback; `read(cr, uri, maxBytes)` mit Limit (Default 8 MB; Share/Watched Folder 4 MB). Genutzt von `CsvImporter.parse`, `FoodCsvImporter.parse`, `CsvImport.importUri`, `MainViewModel.importSharedUri` und `WatchFolder.scan`.
- **Share-Text-Fallback:** `SharedImport.workoutFromText` importiert nur bei erkannten Übungssätzen (`parseWorkout(...).exercises.isNotEmpty()`); erstes gültiges Datum (`yyyy-M-d` oder `d.M.yyyy`, Jahr 2000–2100) wird Workout-Datum (`startTs` 12:00 für vergangene Tage, sonst jetzt); Name = erste Zeile, die kein Übungssatz ist; Datum/Uhrzeit darin werden entfernt (`Push day 15.12.2026 18:30` → `Push day`), reine Datums-/Zeitzeilen entfallen, sonst `data_default_workout_name`; ID bleibt `stableId("text|…")` (Re-Share aktualisiert). JSON ohne Workout-Objekte → `data_share_no_workouts` (kein Text-Fallback).
- **Barrierefreiheit:** `Sparkline`, `Donut`, `StackedBar` und `StackedMacroChart` nehmen optionale `contentDescription`s (Clear-Semantics nur auf der Chart-Canvas, damit zentrale Donut-Texte und Legenden lesbar bleiben); Aufrufe: Schlafphasen (Dashboard-Bar + Health-Donut, `a11y_sleep_stages`), Vitals-Sparklines (`"$label $value"`), Makro-Chart (`a11y_chart_macros`).
- **Widget Hell/Dunkel:** `widget/HealthWidget.kt` nutzt `ColorProvider(R.color.widget_bg/widget_text/widget_muted/widget_chip/widget_planned)`; Farben in `values/colors.xml` (hell) und `values-night/colors.xml` (dunkel, bisherige Werte); Akzent-Buttons/Ring unverändert.
- **Settings/Texte:** Karte „CSV-IMPORT“ mit „Import Food (CSV)“; `set_csv_note`/`set_food_csv_note` (EN/DE) erklären die automatische Formaterkennung beider Buttons; neue Strings `a11y_sleep_stages`, `a11y_chart_macros` (EN/DE).
- **Review mit frischen Augen (vor dem Commit):** Shared-CSV mit Vorspann-Zeilen wird erkannt (`looksLikeCsv` sucht bis Zeile 15); Namenszeile mit Datum/Uhrzeit behält den Namen (`Push day 15.12.2026 18:30` → `Push day`); `Added Sugars`/`zugesetzt` wird nicht als Gesamtzucker gelesen; `CsvImporter.num` liest US-/DE-Tausenderzeichen (`1,234`, `1,234.5`, `1.234,5`) und lässt Dezimalkommas (`12,5`, `0,125`) unverändert.
- **Tests:** neu `CsvTextTest` (5: UTF-8/BOM, UTF-16-BOM, BOM-loses UTF-16, Windows-1252, `read` mit Limit), `CsvImportTest` (5: Food-Import + Re-Import-Update, Workout-CSV über den Food-Pfad, Servings-Hinweis ohne Writes, Windows-1252-Datei mit Umlauten, unbekannte CSV); erweitert `FoodCsvImporterTest` (13: + FDDB/Yazio-Stil mit Dezimalkomma/`Menge (g)`, gesättigte Fette nicht als Fett, `Added Sugars` nicht als Zucker), `SharedImportTest` (13: + deutsches Datum, Datum+Name-Erkennung inkl. Datum/Uhrzeit im Namen, Default-Name bei reinen Sätzen, CSV mit Vorspann) und `CsvImporterTest` (8: + Tausender-/Dezimaltrennzeichen). Gesamt **439 Tests / 66 Klassen** je Variante (Debug + Release), 0 Fehler/übersprungen; `:app:assembleDebugAndroidTest` grün. Geräte-Checks (Widget-Rendering hell/dunkel, TalkBack, echte Cronometer-/LiftOff-Exporte) stehen aus.

---

## 1l) MONATSREPORT-PROMPT — 30 TAGE + VORPERIODE (umgesetzt)

- **Befund:** `Coach.monthlyReport()` forderte bereits „letzte 30 Tage“ und sendete über `buildSystemPrompt("general", null, actions = false, dataDays = 60, bodyDays = 90)` 60 Tage Daily/Food/Water/Workouts (Body 90 Tage) mit 30-vs-30-`PERIOD COMPARISON`; der User-Prompt sagte aber nur vage „compare with the previous period where data exists“, und kein Test rief `monthlyReport()` selbst auf (nur `buildSystemPrompt(dataDays = 60)` in `CoachPhase1Test`). Der offene Punkt „Monatsreport-Datenfenster“ in §16/Top-10 war damit veraltet.
- **Prompt-Fix (`ai/CoachReports.kt`):** Der User-Prompt nennt jetzt das Datenfenster und die Vergleichsblöcke explizit: „The data covers the last 60 days (body data up to 90 days): use the CURRENT PERIOD (last 30 days) for the report and compare every trend and change with the PREVIOUS PERIOD (the 30 days before) from PERIOD COMPARISON.“ (das Fenster-Cover nennt zusätzlich die 90-Tage-Body-Daten, damit das Modell ältere Gewichtswerte nicht ignoriert) Sektionen, 3 nummerierte Ziele, „Say what data is missing“, „Do not use any action tags“ bleiben; `dataDays = 60`, `bodyDays = 90`, `max_tokens = 2200`, `temperature = 0.4`, `actions = false` unverändert. Keine String-Ressourcen geändert.
- **Tests (`ai/CoachReportPromptTest`, 3):** fängt den echten HTTP-Request über `Coach.httpCall` ab und prüft: (1) `monthlyReport()` sendet `max_tokens 2200`, System-Prompt mit `last 60 days`, Tageszeilen Tag 0/29/59 enthalten und Tag 60 nicht, Body Tag 80 enthalten und Tag 95 nicht, `PERIOD COMPARISON` mit echten 30-vs-30-Zahlen (Schlaf 7h00 vs. 8h00, je 1 Workout 40 vs. 50 min, avg kcal 300 vs. 320, avg water 2000 vs. 1500 ml), Daten älter als 60 Tage (Workout/Food/Water Tag 62–65, Body Tag 95) nicht enthalten, Food-/Workout-Summenzeilen für ältere Tage, `No data-changing actions exist`, getaggte Antwort → `sanitizeReport` liefert nur den Text; User-Prompt mit „last 30 days (today included)“, „data covers the last 60 days (body data up to 90 days)“, `CURRENT PERIOD (last 30 days)`, `PREVIOUS PERIOD (the 30 days before)`, `PERIOD COMPARISON`, Sektionen und ohne „14 days“. (2) `weeklyReport()` bleibt bei 14 Tagen/7-vs-7 (`max_tokens 1400`, „last 7 days“/„previous week“). (3) Halbengrenzen: Tage 59 und 30 zählen zur Vorperiode (2 Workouts, 50 min), Tage 29 und heute zur aktuellen (2 Workouts, 15 min), Tag 60 fehlt.
- **Doku:** §16 Punkt 3/4 und offene Frage (g), Top-10-Punkt 3/Hinweis sowie §8 Reports/Briefings und `sanitizeReport`-Beschreibung aktualisiert.

---

## 1m) QUICK-COMMAND-UPGRADES, LEGACY-`<food>`-SPERRE, DUPLIKAT-TAG-SCHUTZ (umgesetzt)

- **Report-Quick-Commands:** `QuickCommand.parse` liefert für „weekly review“/„weekly report“/„wochenrückblick“/„wochenrueckblick“/„wochenbericht“/„wochenreport“ die Route `weekly_report`, für „monthly review“/„monthly report“/„monatsrückblick“/„monatsrueckblick“/„monatsbericht“/„monatsreport“ die Route `monthly_report`. `MainViewModel.runQuickCommand` ruft `generateReport(monthly = false/true)` auf (echter Report mit 14-/60-Tage-Prompt, gespeichert in `report`), statt einen Chat-Prompt zu senden. Groß-/Kleinschreibung, mehrfache Leerzeichen und Satzzeichen am Ende (`?`/`!`/`.`, auch nach Leerzeichen wie „Weekly review ?“) werden ignoriert; längere Sätze („weekly review please“) bleiben Coach-Freitext.
- **Neue lokale Quick Commands:** `undo`/`undo last`/`rückgängig`/`rueckgaengig` → `undoLastAiAction()` (letzte rückgängig machbare KI-Aktion); `fast start`/`start fast`/`start fasting`/`fasten start`/`fasten starten`/`fasten beginnen` → `startFast()`; `fast end`/`end fast`/`end fasting`/`fasten ende`/`fasten beenden`/`fasten enden` → `endFast()`. Alles lokal/offline, keine KI. `startFast`/`endFast` melden jetzt auch den Leerlauf (`data_coach_fast_already`/`data_coach_fast_none`), damit ein Quick Command ohne aktiven Fasten-Zustand nicht stumm bleibt.
- **Legacy `<food>` gesperrt:** In `Coach.applyActions` wurde der `<food>`-Lookup-Zweig entfernt; `<food>` löst keinen Lookup/Write/Queue mehr aus. Der Tag-Text wird weiter per `stripTags` entfernt; stattdessen erscheint der neue lokale Hinweis `data_coach_legacy_food_ignored` (EN: „⚠️ Food in the old format was not saved. Please send the message again.“, DE: „⚠️ Essen im alten Format wurde nicht gespeichert. Bitte sende die Nachricht erneut.“). Neue Food-Tags sind nur `<item>`/`<dish>`.
- **Duplikat-Tag-Schutz:** Neues `internal fun dedupeActionTags(raw)` in `ai/CoachActions.kt` (Regex über alle 20 Action-Tags, DOT_MATCHES_ALL) entfernt vor der Ausführung exakt gleiche Tags: Schlüssel `tag|normalisiertes JSON` (`canonicalJson` sortiert Objekt-Schlüssel rekursiv, auch in verschachtelten Objekten; sonst `body.trim()`); erster Treffer bleibt, spätere identische werden entfernt. `applyActions` nutzt `cleanedRaw` für `reply`, Hold-Back-Schleifen und `actionRaw`. Unterschiedliche Payloads laufen weiter (250 ml + 250 ml + 500 ml → 750 ml; 250 + 250 identisch → 250 ml).
- **Aliase/Lokalisierung:** `resolveItem` und `AiActions.estimateFromTag` akzeptieren zusätzlich `proteins`, `carbohydrates`/`carbohydrate`, `fats`; Fallback-Dish-Name ist `ctx.getString(R.string.dish_label)` statt `"Dish"`, und der Fallback übernimmt alle Dish-Felder außer `ingredients`/`items` (inkl. Makro-Aliase und `kcal`/`calories`). `FoodLookup.fromHistory(f, label)` und `FoodLookup.estimateCandidate(q, label)` verlangen `label` ohne Default (keine hartcodierten „Verlauf“/„Estimate“-Defaults mehr); `resolve()` übergibt `R.string.lookup_source_history`/`lookup_source_estimate`.
- **Tests:** `QuickCommandTest` (3 → 5: Report-/Undo-/Fasten-Aliase, Satzzeichen, deutsche Wasser-/Gewichts-Befehle, Freitext-Abgrenzung); `CoachTagsTest` (35 → 41: `<food>`-Sperre ohne Pending/DB-Write, Duplikat-Wasser einmalig inkl. Action-Log, unterschiedliche Payloads, Duplikat-Item einmalig, Schlüsselreihenfolge/Whitespace, Text bleibt; bisherige `<food>`-Lookup-Tests auf `<item>` umgestellt); neu `MainViewModelQuickCommandTest` (5: „Weekly review!“ speichert `weekly`-Report, „Monatsbericht“ speichert `monthly`-Report mit Monatsanfang als `weekStart`, „undo“ löscht die letzte KI-Food-Aktion samt Log, „fast start“/„fasten ende“ starten/beenden das Fasten, Freitext wird nicht geschluckt). `FoodLookupTest`/`CoachEstimateTest` an die neuen Label-Parameter angepasst. Gesamt **455 Tests je Variante, 68 Klassen**.
- **Doku:** README (neuer Abschnitt „Upgrade pass 4“), CHANGELOG, PROJECT_STATE; veraltete Stellen bereinigt (§8 `max_tokens`, §11 Voice/Foto-Direktsave, §14 String-Zählung/Lookup-Labels, §17.2 DDL inkl. `body.source`, `workout.hcId`, `workout_set` und Indizes).

---

## 1n) COMPANION-RUNDE — 12 IDEEN (umgesetzt, committet)

1. **Signiertes Release + App-ID:** `app/build.gradle.kts` liest optional `HC_APP_ID` aus Environment oder `local.properties` (Default `com.example.healthcoach`, Namespace unverändert); Signing nutzt weiter `HC_KEYSTORE`, `HC_KEYSTORE_PASSWORD`, `HC_KEY_ALIAS`, `HC_KEY_PASSWORD`. Mit temporärem Keystore außerhalb des Repos und Test-App-ID `com.example.healthcoach.check` gebaut und per `apksigner`/`aapt` geprüft. Echter Telefon-Check bleibt offen.
2. **Report-Zahlen lokal, KI nur Deutung:** `data/LocalReports.kt` (`ReportFacts`, `LocalReports.build/render`, Woche 7-gegen-7, Monat 30-gegen-30, 90-Tage-Gewichtskontext); `ai/CoachReports.kt` sendet feste Fakten an die KI und hängt nur die bereinigte Deutung an; neues `Coach.fixedReport(monthly)`; `generateReport()` speichert bei KI-Fehler die festen Zahlen trotzdem und meldet `x_report_fixed_only`. Strings `strings_reports_local.xml` (EN/DE).
3. **Wochenfokus:** `data/WeeklyFocus.kt` (`FocusKind`, `FocusItem`, `WeeklyFocus`, `FocusResult`, `proposeWeeklyFocus`, `evaluateWeeklyFocus`, `WeeklyFocusStore` mit Tokens `weekly_focus_current`/`weekly_focus_prev`, max. 2 Ziele, Rollover bei neuer Woche). `syncWeeklyFocus()` läuft im `init`, in `refreshToday()` bei jedem Resume und nach Reports/Restore; ein bereits gesetzter Fokus wird vom Wochenreport nicht überschrieben, der Rückblick nutzt den zuerst rollierten letzten Fokus. Today-Karte mit Fortschritt, letzter Woche und „Set focus“/„New focus“; `createWeeklyFocus()`.
4. **Datenprüfung:** `data/DataCheck.kt` (`DataIssue` mit `source`, `findDataIssues`: Gewichtssprung ≥3 kg in ≤7 Tagen, doppeltes Workout, 0-kcal-Tag mit gegessenem Essen). Today-Warnkarte + scrollbarer `DataCheckDialog` mit Löschbestätigung (Zeile/Workout löschen oder ausblenden); Health-Connect-Gewichtszeilen lassen sich nur ausblenden (Löschen dort), `resolveDataIssue` blendet sie defensiv aus statt sie lokal zu löschen; ausgeblendete IDs in Tokens `data_check_hidden` (Backup).
5. **Minimaltag:** `data/MinimumDay.kt` (`MinAction` MEAL/WATER_HALF/MOVE_10/SLEEP_6, `MinimumDayStore` Tokens `min_day_actions`, Default 3 Aktionen, leer = aus, `evaluateMinimumDay`, `keptMinimumDays`). Today-Karte mit heutiger Checkliste und 7-Tage-Zähler; Settings-Karte `MinimumDaySettingsCard`.
6. **Essens-Kürzel:** `data/FoodShortcuts.kt` (max. 20, Tokens `food_shortcuts`, normalisierte Phrasen; neues Kürzel am Limit verdrängt das älteste statt still verworfen zu werden, Ersetzen behält die ID); Speichern aus `FoodDetailDialog` (Aktionsbutton + Phrasen-Dialog), Loggen lokal in Chat/Sprache über `runQuickCommand`/`voiceLog`, Widget-Refresh bei Speichern/Löschen und Widget zeigt das erste Kürzel mit „Log“-Button statt Üblich-Essen, Settings-Karte `FoodShortcutsCard` mit Löschen.
7. **Restore-Vorschau + Sicherungskopie:** `Backup.preview()` (decodiert plain/verschlüsselt/.hcb ohne DB-Write, liefert nur die in der UI gezeigten Zeilenzahlen/Schema/Zeit/Flags); `validateBackupRoot` lehnt falsche Array-/Objektformen schon vor Preview und vor jedem Replace-Wipe ab; `RestorePreviewState` im VM mit abbrechbarem `previewRestore`-Job, Passwortabfrage und Merge/Replace-Dialog in `SettingsBackup`. Der Schlüssel, der die Vorschau geöffnet hat, bleibt bis zur Bestätigung erhalten; Fehler führen zurück in den Fehler-/Passwortdialog (Legacy `pendingRestore`/`restoreNeedsPassword`/`cancelRestorePassword` entfernt). `AutoBackup.snapshotBeforeRestore()` schreibt vor jedem Restore ein verschlüsseltes, atomares `.hcb`-Archiv inkl. Chatfotos (`Backup.archiveBytes(ctx, pw)`, Passwort oder Geräteschlüssel, neueste 3 unter `healthcoach-safety-*.hcb`, getrennt von Auto-Backups und aus Retention/`lastMs` ausgeschlossen, Liste in Settings); die gerade gewählte Restore-Quelldatei wird bei der Rotation nie gelöscht. Restore-Nebenwirkungen (Reminders, WorkManager, Widget) sind in `runCatching`, damit ein Scheduling-Fehler den erfolgreichen Restore nicht als Fehler wertet oder `dataEpoch` überspringt.
8. **Offline-Datenfragen:** `data/LocalQuery.kt` beantwortet zuletzt gegessenes Essen oder getrunkenes Wasser (`water`-Liste, „When did I last drink water?“ / „Wann habe ich zuletzt Wasser getrunken?“), Übungstrend, Wasser heute, Trainings diese Woche, Essen gestern (EN/DE-Muster) lokal; `QuickCommand` routet auf `local_query`; `answerLocalQuery` schreibt Frage + Antwort in den aktiven Chat-Thread; unverstandene Fragen fallen an die KI zurück. `lastFoodTarget` trimmt Satzzeichen, Übungs-Fehlermeldungen behalten die Schreibweise des Nutzers; unbenutzter `targets`-Parameter entfernt.
9. **Arzt-/Ernährungssummary:** `data/ClinicianSummary.kt` (`buildClinicianSummary`: Profil, Ziele, Durchschnitte, Gewicht, Training, Schmerz-Flags, Datenlücken, Disclaimer) für 30/90 Tage; im Reports-Dialog Vorschau, „Save .txt“ (`CreateDocument`) und Teilen; `saveTextDocument` im VM; Schmerz-Flags aus `TrainingFlags`, auf den gewählten Zeitraum gefiltert, chronologisch sortiert und auf die neuesten 8 begrenzt.
10. **Erinnerungs-Steuerung:** `notify/ReminderControls.kt` (Tokens `rem_pause_until`, `rem_quiet_enabled`, `rem_quiet_start`/`_end`, `rem_daily_cap`, `rem_sent_date`, `rem_sent_count`; Pause bis morgen, Ruhefenster 22–07 Default, Tageslimit Default 8/0=aus, `allow`/`record` nur für Reminder-Arten; unbenutzter `gate`-Alias entfernt). `Reminders.fire` plant weiter zuerst den nächsten Alarm und prüft dann die Steuerung; Rest-Timer/Fasten laufen immer. Settings: Pause/Fortsetzen, Ruhezeiten-Schalter + Zeiten, Cap-Chips (0/2/4/6/8/12/16/20), „heute gesendet“. `rem_quiet_*`/`rem_daily_cap` in Backup-LONG_SETTINGS, Pause-/Zähler-Keys gerätelokal.
11. **Batch-Kochen/Reste:** `data/Leftovers.kt` (`leftoverEntries`, `subtractUsedShopping` mit kg/l-Umrechnung; unbenutzter `nowMs`-Parameter entfernt). `MainViewModel.batchCook(p, portions)`: eine Portion als gegessen loggen, Plan-Eintrag löschen, restliche Portionen als geplante Reste an Folgetagen mit leeren Zutaten anlegen, offene Einkaufsartikel abziehen/erledigt setzen. Meal-Plan-Aktion „Cooked, made portions“ + Portionen-Dialog (2–8).
12. **Trainings-Sicherheit:** `data/TrainingSafety.kt` (`TrainingFlag`, `TrainingFlags` Tokens `training_flags`, max. 50; `StallInfo`, `stalledLifts` aus Sätzen mit Text-Fallback und optionalem 30-Tage-Fenster `today`, das der Training-Tab nutzt; `suggestedSwap`, `offerLighterWeek`; unbenutzter `shouldOfferLighterWeek`-Wrapper entfernt). VM: `addTrainingFlag`, `removeTrainingFlag`, `makeLighterRoutine` (Kopie mit ca. 70 % Gewicht, auf 0,5 kg gerundet). Training-Tab: Sicherheitskarte mit Hinweis (kein medizinischer Rat), Stalls + Tauschvorschlag, Flags mit Entfernen, Dialog für Schmerz/verpasstes Gewicht, Leichtere-Woche-Planauswahl.

**Tests 1n:** neu `LocalReportsTest`, `WeeklyFocusTest`, `DataCheckTest`, `MinimumDayTest`, `FoodShortcutsTest`, `LocalQueryTest`, `ClinicianSummaryTest`, `BackupPreviewTest` (7), `SafetySnapshotTest` (5), `ReminderControlsTest`, `LeftoversTest`, `TrainingSafetyTest`, `MainViewModelExtrasTest` (12: Kürzel-Quick-Command, Offline-Frage im Chat, Datenprüfung + Löschen, Minimaltag, Report-Fallback + Fokus, Batch-Kochen + Einkauf, Trainings-Flags + leichterer Plan, Restore-Vorschau + Sicherungskopie, Arzt-Summary inkl. Zeitraumfilter, verschlüsselte Vorschau→Bestätigung mit getipptem Passwort, Fokus-Rollover beim Start, Wochenreport überschreibt Fokus nicht); erweitert `QuickCommandTest`, `CoachReportPromptTest`; `MainViewModelQuickCommandTest` erwartet jetzt Fixfakten-Präfix statt exakt „Weekly summary“. Gesamt **547 Tests je Variante, 81 Klassen, 0 Fehler/übersprungen** (Debug + Release), `:app:assembleDebugAndroidTest` grün. Review-Fixes zusätzlich abgedeckt: Sicherheitsarchiv enthält Chatfotos, gewählte Sicherungskopie überlebt Rotation, kaputte Array-Form kann Replace-Wipe nicht auslösen, Kürzel-Limit behält neuestes, letzte-Wasser-Frage, 30-Tage-Stall-Fenster und neueste 8 Schmerznotizen. Behobene Testlauf-Fehler: Room-Hauptthread-Setup in `BackupPreviewTest`/`SafetySnapshotTest`, Ruhezeit-Grenzerwartung bei 00:00 (Ende exklusiv), fehlendes Satzzeichen-Trimming in `LocalQuery.lastFoodTarget`, Groß-/Kleinschreibung im Übungs-Fallback, Test-Ingredient-Reihenfolge und Routine-ID im Batch-/Lighter-Test. Entfernt: unbenutzte Preview-Zählfelder, tote Helfer/Parameter (`isEnabled`, `gate`, `shouldOfferLighterWeek`, `sleepGoal` im Minimaltag, `nowMs`, `targets` in LocalQuery), unbenutzte Strings (`x_focus_done`, `x_focus_open`, `x_doctor_empty`), Legacy-Restore-Pfad; `ReportFacts.calendarStart` und irreführende Kalenderwochen-Labels entfernt.

**Nicht auf Gerät geprüft:** Compose-UI aller neuen Karten/Dialoge, Widget mit Kürzel-Zeile, Notification-Gating unter Pause/Ruhe/Cap, Restore-Vorschau + Sicherheitskopien-Dialog, TalkBack, echte KI-Deutungstexte, Installation des signierten Release auf einem Telefon.

---

## 1o) KI-RUNDE — VOLLZUGRIFF, BUDGETIERTER VOLLKONTEXT, SCHÄTZUNG (umgesetzt, committet)

1. **Lesezugriff für die KI (`<read>`):** `ai/CoachData.kt` (`readData(query, today)`) beantwortet Datenabfragen mit `section` u. a. `all`, `food`, `workouts`, `water`, `body`, `measurements`, `daily`, `meal_plan`, `shopping`, `fasting`, `reports`, `custom`, `templates`, `routines`, `recipes`, `portions`, `shortcuts`, `flags`, `focus`, `min_day`, `dishes`, `action_log`, `data_check`, `settings`, `chats`, `counts` (Filter `date`, `search`, `id`, `limit`). `Coach.reply` führt `<read>{...}</read>` bis zu 3 Runden aus; Zwischenergebnisse bleiben im Request. Der Lesezugriff funktioniert auch im Chat-/Antworten-Modus (`actionsAllowed=false`). `ai/CoachPrompt.kt` dokumentiert die Read-Tags und hängt in Chat/Antworten-Modus `completeChatContext` an. Reports/Briefings rufen `buildSystemPrompt` direkt mit `actions=false` auf (ohne Read-Tools, weiter alte Fenster).
2. **Vollkontext im Chat (budgetiert):** `completeChatContext` liefert Profil, Fakten, Ziele, Körper-/Schlaf-/Aktivitätsdaten (30 Tage Daily, 365 Tage Body), Essen/Workouts/Wasser, Plan, Einkauf, Fasten, Reports, Vorlagen, Routinen, Rezepte, Portionen, Kürzel, Flags, Fokus, Minimaltag, Datenprüfung, Erinnerungs-Einstellungen und Aktionslog kompakt. `CHAT_CONTEXT_BUDGET_CHARS = 12_000` (~3.000 Tokens) begrenzt den Zusatzkontext; `READ_RESULT_BUDGET_CHARS = 10_000` begrenzt ein `<read>`-Ergebnis, `READ_TOTAL_BUDGET_CHARS = 20_000` alle Leseergebnisse einer Antwort. Reihenfolge der Sektionen: Einstellungen/Fokus/Minimaltag zuerst, dann gespeicherte Listen, Plan/Einkauf, Datenprüfung, Flags, Messungen, Wasser, Fasten, Reports; was nicht passt, wird gekürzt/ausgelassen und über `<read>` nachladbar. Im Chat werden nur die letzten 150 Body-Zeilen gedruckt (ältere per `<read>`). Der Kontext wird nur einmal angehängt (`Coach.reply` hängt kein zweites `completeChatContext` mehr an); `buildSystemPrompt(..., dataDays=30, bodyDays=365, readTools=true)` hängt ihn selbst an. Antworten-Modus behält `actions=false`, bekommt aber vollen Lese-Kontext. Schreibgeschützte Verbindungsdaten (AI-Key/Base-URL) und Backup-Restore/-Löschen bleiben gesperrt; Health-Connect-Gewichtszeilen sind weiter nicht löschbar.
3. **Erweiterte Schreibaktionen:** neue/erweiterte Tags in `ai/CoachActions.kt`: `edit_water`/`delete_water` (inkl. `Repo.updateWater`/`deleteWater`), `weight` mit Muskelmasse, `edit_weight`/`delete_weight` (HC-Zeilen geschützt), `edit_measurement`/`delete_measurement`, `delete_report`, Workout-Distanz/Durchschnittspuls/Typ, `set_goals` mit Größe, Erinnerungen mit Pause/Ruhe/Cap, Fasten bearbeiten/löschen, Favoriten-Update per ID, Vorlagen/Routinen/Plan per ID ändern, Einkauf ändern/wieder öffnen/löschen, `log_template`/`log_shortcut`/`log_recipe`/`log_dish`, Rezepte/Kürzel/Trainings-Flags speichern/ändern/löschen, `weekly_focus`, `minimum_day`, `profile`, `memory`, `data_check`. Destruktive Lösch-/End-Aktionen laufen über das bestehende Bestätigungs-Gate (`PendingAiAction`, `confirmSensitive=true`); jede Aktion schreibt einen Undo-Eintrag.
4. **Undo-Abdeckung:** `data/ActionLog.kt` um Undo-Fälle für Wasser, Gewicht, Messungen, Berichte, Favoriten, Vorlagen, Routinen, Plan, Einkauf, Fasten und Token-Snapshots erweitert (exaktes Wiederherstellen, `tokens_restore`); Erinnerungs-Undo setzt alle Erinnerungs-Keys auf den Snapshot zurück. `MainViewModelExtras.refreshAiState()` lädt nach Antworten/bestätigten Aktionen Ziele, Profil, Rezepte, Kürzel, Fokus, Flags, Aktionslog, Datenprüfung und Widget neu.
5. **Genauere Essensschätzung:** Schätzung liefert jetzt auch Ballaststoffe/Zucker/Natrium (`NutritionEstimate`, `AiActions`, `FoodLookup`, `PendingFoodStore`, `NutritionPrompts` mit `fiber100`/`sugar100`/`sodium100`); `sanitizePer100` kappt Zucker auf Kohlenhydrate; `refineEstimates` und `estimatePortion` senden den Nutzerkontext (Profil, Fakten, Ziele, gespeicherte Speisen/Rezepte/Kürzel/Portionen/Produkte/Verlauf inkl. Mikros).
6. **Neuer KI-Einstiegspunkt:** im manuellen Speisen-Editor (`FoodEditorDialog`) gibt es einen „AI estimate“-Button (Laden/Fehlerzustand); `MainViewModel.estimateFoodEntry` + `Coach.estimatePortion(name, grams)` liefern kcal/Makros/Mikros und tragen sie in den Editor ein. Der Editor merkt sich die Schätz-Basis (leere Gramm = 100 g) und skaliert die Schätzwerte bei Grammänderung neu, auch bei neuen Speisen. Neue Strings `strings_ai_access.xml` (EN/DE).
7. **Review-Fixes (frischer Blick):** doppelter Vollkontext-Anhang entfernt; Budgets + Tests; `MainViewModel.undoLastAiAction()` nutzt `refreshAiState()` (Profil, Rezepte, Kürzel, Fokus, Flags, Minimaltag, Datenprüfung werden nach Undo aktualisiert); Zucker-Kappung; Rezept-Indizes (Liste statt `indexOf`) korrigiert; `log_dish` speichert die Summe der Zutatengramm; `readData` sortiert Reports/Action-Log neuer-zuerst, Rezept-Suche mit 1-basierter Nummer; unbenutzte Import-Variable entfernt.
8. **Tests 1o:** neu `ai/CoachAccessTest.kt` (10: Prompt-Vollständigkeit, Read-Tools im Chat vs. Isolation in Reports, Datensektionen/Filter/Suche, Read-Schleife + Writes, Antworten-Modus mit Reads, Änderungen/Löschungen/Undo/Gates, gespeicherte Einträge/Einstellungen, Loggen gespeicherter Einträge, Schätzer-Kontext/Mikros + Zucker-Kappung, Budgetgrenzen + einzelner Kontext-Anhang). Gesamt **557 Tests je Variante, 82 Klassen, 0 Fehler/übersprungen** (Debug + Release), `StringParityTest` grün, `:app:assembleDebugAndroidTest` grün. Behoben: Suspend-Aufruf in Lambda und JVM-Compilerfehler „Method code too large“ (neue Vollzugriff-Schritte in lokale `applyFullAccess()` ausgelagert).

**Nicht auf Gerät geprüft:** neuer KI-Schätzen-Button im Editor, echte KI-Antworten mit `<read>`-Schleife und erweiterten Tags, Provider-Verhalten mit sehr langem Vollkontext, Compose-UI/Widget/Benachrichtigungen/TalkBack.

---

## 1p) QA- UND FEINSCHLIFF-RUNDE — GANZE APP TESTEN, FEHLERFIXES (umgesetzt, committet in `a07927a`)

1. **Eingaben, Dialoge und UI-Zustand:** `DishBuilder` skaliert über eine stabile `IngBase` (Leeren der Gramm verliert die Basis nicht, manuelle Makro-Änderung setzt sie neu); `PendingItemsDialog` validiert Gramm zentral (`allValid`, Fehlertext, Bestätigen deaktiviert, stabile Zeilen-Keys, Resync per `LaunchedEffect(list.size)`); `InlineCoach` führt reine Textbefehle vor der KI über `runQuickCommand` aus; Spracheingabe in `InlineCoach`/`NutritionScreen` übergibt `EXTRA_LANGUAGE`; `ReportsDialog` verwirft verspätete 30/90-Tage-Zusammenfassungen per Generationszähler; `HealthExtras` leert Ergebnis/Fehler bei Eingabeänderung; `BarcodeScannerScreen` löst CameraX asynchron mit `disposed`-Guard und beschriftet das manuelle Feld; `ChatScreen` leert die Thread-Suche beim Öffnen/Schließen/Auswählen; `HealthScreen` zählt nur manuelle Workouts ohne `hcId`; `MealPlanScreen` nutzt den lokalisierten `items_macros`-Text (deutsches `K`).
2. **Daten, Backup, Import und Repo:** `AutoBackup` löscht bei fehlgeschlagenem SAF-Umbenennen die alte Sicherung nicht mehr, rollt `.old` zurück und räumt verwaiste `.old` sicher auf; `Backup.mealPlan`-Restore prüft Datum und Namen, `wipeAll` leert `live_workout`; `FileUtil` begrenzt PDF-Text auf `MAX_BYTES + 1`; `Repo` löscht `hcId` erst nach erfolgreichem HC-Löschen (geplante Speisen/nicht exportierbare Workouts), neu `addMatchesWithIds`, `restoreFoodSnapshot`, `pendingWorkoutCount`; `Leftovers.onePortion` skaliert Mehr-Portions-Einträge (>100), `batchCook` loggt eine Portion und plant Reste als eine Portion; `mergeShoppingAmount` addiert kompatible Einheiten (kg/g, l/ml, Zahlen) und lässt unvereinbare Einheiten getrennt; `MainViewModelFood` bricht Rezept-Importe per Job/Generation ab und aktualisiert vorhandene My-Foods-Einträge beim Überschreiben; `refreshDataIssues()` läuft nach Speisen-, Gewichts-, CSV-/Share-/Workout-/Plan-/Kürzel-Mutationen (und im IO-Dispatcher statt Main-Resume).
3. **KI-Limits, Aktionen und Undo:** `CoachPrompt` kappt im Chat Workouts auf die letzten 100, Speisen-Einzelzeilen auf die letzten 150 (Tagessummen bleiben), Profil auf 1.500 Zeichen und weist auf `<read>` hin; `Coach` kappt Dokumenttext auf 12.000 und jede Historiennachricht auf 2.500 Zeichen (`[... truncated]`); `CoachActions` hält `<shopping delete>` und Fasten-Bearbeitung mit Ende an einem laufenden Fasten hinter dem Bestätigungs-Gate, nutzt eine UUID pro Antwort im `dishKey` (Rezepte/Disches kollidieren nicht mehr zwischen Antworten), kappt negative Nährwerte in `<edit_food>`/`<log_dish>` auf 0, verhindert Gewichts-Timestamp-Kollisionen, nimmt die Dish-Sicherung in `food_deleted`-Undo auf, priorisiert IDs bei `log_recipe`/`shortcut` (Kürzel-Phrase bleibt erhalten) und ergänzt `ai_action_delete_shopping` (EN/DE); `CoachData.readData("all")` verteilt ein faires Budget auf alle 25 Sektionen mit Kopfzeilen (keine abgeschnittenen Spätsektionen), Zeitreihen nehmen die neuesten Zeilen, viele Sektionen unterstützen ID/Datum/Suche; `ActionLog` stellt Dishes mit Zutaten wieder her, `food_added` nutzt die neuen IDs; `confirmPendingItems` schreibt `food_added` mit IDs, frischt Datenprüfung/KI-Zustand auf und ist undo-fähig; `FoodLookup` parst Natrium/Salz auch in mg/g (`Natrium 470 mg`, `Sodium 0.4 g`, `Salz 0.5 g`).
4. **Plattform, Erinnerungen, Widget und Texte:** `MainActivity` verarbeitet Mehrfach-Share-Streams defensiv (`Uri`, Iterable, Array, ClipData; Dateien vor Text), akzeptiert `ACTION_SEND_MULTIPLE`, klemmt Tabs auf `0..lastIndex` und validiert Persona/Tab; Manifest ergänzt `VIBRATE`, `SEND_MULTIPLE` und `@string/app_name`; `SettingsExtras` prüft `HealthConnectClient.getSdkStatus` und zeigt Export nur bei Verfügbarkeit, setzt `hc_export=1` erst nach Berechtigungen; `SettingsCore2` lehnt `http://`-Basis-URLs ab, entfernt das unbrauchbare Ollama-HTTP-Preset und aktualisiert den Hinweis `set_ai_bad_url`; `Reminders` persistiert Snooze-Fristen bis zum Feuern/Überspringen/Abbruch und zählt das Tageslimit nur bei tatsächlich geposteter Benachrichtigung; `HealthWidget` nutzt explizites `MainActivity`-Intent und `dishId = 0` für Übliche-Speisen-Kopie; Widget-Beschreibung ist verdrahtet; Backup-/Auto-Backup-Hilfetexte (EN/DE) beschreiben privaten Speicher, Aufbewahrung 1–30 und Fotos nur in `.hcb` korrekt.
5. **Tests 1p:** neu `data/RegressionPolishTest.kt` (11: Natrium-mg/g-Parsing, Mehr-Portions-Skalierung + Einkaufseinheiten, Bestätigungs-Gates für Einkauf-Löschen/Fasten-Bearbeitung, negative Nährwerte, eindeutige Dish-Keys, vollständiges Dish-Undo, Gewichts-Timestamp-Kollision, Kürzel-ID-Priorität, Read-Limit/alle Sektionen im Budget, Prompt-Kappung/Kontextbudget, `wipeAll` löscht Live-Workout); `MainViewModelPendingTest` +1 (bestätigte Einträge als `food_added` geloggt und per Undo entfernt, jetzt 6 Tests). Gesamt **569 Tests je Variante (Debug + Release), 83 Klassen, 0 Fehler/übersprungen**; `:app:testDebugUnitTest`, `:app:testReleaseUnitTest`, `:app:assembleDebug`, `:app:assembleRelease` und `:app:assembleDebugAndroidTest` grün. Ein Lauf zeigte einen Timing-Flake in `MainViewModelWiringTest` (`Dispatchers.Main` während `resetMain`), behoben durch `refreshDataIssues()` auf `Dispatchers.IO`.

**Nicht auf Gerät geprüft:** Compose-UI (DishBuilder, PendingItemsDialog, ReportsDialog, Barcode-Scanner, Einstellungen), Widget-/Benachrichtigungs-Rendering, Snooze-Alarme, SAF-Backup-Roundtrip, echte KI-Antworten mit neuen Gates/Read-Limits, Provider-Verhalten und TalkBack.

---

## 1q) UPDATE-SCHUTZ — ALTE DATEN BEIM UPDATE ERHALTEN (umgesetzt, committet in `a07927a`)

1. **Befund:** Ein normales App-Update löscht keine Daten; die Room-DB wird schrittweise von der alten Version auf v16 migriert. Die einzige Ausnahme war `fallbackToDestructiveMigrationFrom(1)` in `AppDb.get()`: Eine DB der Startversion v1 (früheste Beta) wurde beim Öffnen verworfen und neu erstellt, weil `MIGRATION_1_2` fehlte.
2. **Fix:** `MIGRATION_1_2` in `AppDb.kt` rebuildet `daily`, `body`, `workout`, `food`, `chat` in exakter v2-Form und kopiert jede vorhandene Spalte; fehlende Tabellen/Spalten bekommen sichere Defaults (z. B. `workout.source='manual'`, `chat.role='user'`; `meal='snack'` ergänzt 2→3). `AppDb.MIGRATIONS` enthält jetzt alle 15 Schritte `MIGRATION_1_2` … `MIGRATION_15_16`; `AppDb.get()` nutzt `addMigrations(*MIGRATIONS)` **ohne** destruktiven Fallback. Unbekannte zusätzliche Alt-Tabellen werden nicht gelöscht; bekannte Tabellen werden erst nach erfolgreicher Spaltenkopie ersetzt.
3. **Tests 1q:** neu `data/MigrationV1Test.kt` (2: v1-Basis-Schema mit daily/body/workout/food/chat und v1-Teil-Schema mit fehlenden Spalten/Tabellen; Daten bleiben erhalten, Defaults gesetzt, AUTOINCREMENT läuft weiter, Room validiert das Endschema v16). Gesamt **571 Tests je Variante (Debug + Release), 84 Klassen, 0 Fehler/übersprungen**; `:app:testDebugUnitTest` und `:app:testReleaseUnitTest` grün; `git diff --check` sauber; `:app:assembleDebug` grün gebaut (`:app:assembleRelease`/`:app:assembleDebugAndroidTest` zuletzt in 1p grün).

**Nicht auf Gerät geprüft:** echte v1-Datenbank auf einem Gerät (kein Emulator/Gerät, keine reale v1-Installation vorhanden); Migration ist per Robolectric/Room-Schema-Validierung getestet.

---

## 1r) CHAT-TASTATUR, KI-BESCHREIBEN, ESSENSSUCHE (umgesetzt, getestet, committet mit Runde 1s)

1. **Chat-Tastatur (vom Nutzer am Handy gemeldet):** Bei offener Tastatur waren Kopfbereich (Titel, Persona-Chips, Thread-Zeile, Antwortstil, Modus), `NutritionGapCard` und Mahlzeit-Chips plus Bottom-Navigation plus `imePadding` zu viel Höhe; die Chatliste schrumpfte auf fast 0 dp und das Eingabefeld wurde abgeschnitten. Fix: `Root` blendet die Bottom-Navigation bei `WindowInsets.isImeVisible` aus und nutzt `padding(pad).consumeWindowInsets(pad)`; `ChatScreen` zeigt bei offener Tastatur nur eine schmale Zeile (Avatar, Thread-Titel, Neuer Chat), versteckt Chips/Nährstoffkarte/Mahlzeit-Zeile und scrollt beim Öffnen der Tastatur zur neuesten Nachricht (`imePadding()` bleibt). Alle Tab-Listen (`Dashboard`, `NutritionScreen`, `TrainingScreen`, `HealthScreen`, `SettingsScreen`) haben `imePadding()`, damit das Inline-Coach-Feld über der Tastatur bleibt. Zusatzfix: Zeigt der Nutrition-Tab einen vergangenen Tag, erscheint im Chat ein Hinweis „Neue Einträge gehen auf <Datum>“ mit Heute-Button (`chat_date_note`, `goToToday`), damit Einträge nicht unbemerkt auf einem alten Tag landen.
2. **KI-Essen beschreiben im Nutrition-Tab:** neue Zeile „Per KI beschreiben & eintragen“ oben (über der Tagesübersicht), Eintrag im Plus-Sheet und Button am Ende des Essenssuch-Dialogs (übernimmt den Suchtext). `AiLogSheet` (`NutritionExtras.kt`) mit mehrzeiligem Textfeld, Spracheingabe (System-Recognizer, füllt das Feld), Mahlzeit-Chips (Auto/Breakfast/Lunch/Dinner/Snack), Tageshinweis bei vergangenem Tag und Notiz, dass die Werte geprüft werden. `MainViewModel.aiLogText(text, meal, date)` (`MainViewModelFood.kt`) bündelt Quick-Commands (Kürzel/lokale Fragen ohne KI) und den Dietitian-Aufruf mit `dateOverride`, `onItems` → `setPending` + `PendingFoodStore`, `onSensitive`; `voiceLog` ruft jetzt `aiLogText(text)` auf. Erfolgsmeldung `data_ai_log_see_chat`, Busy-Text `data_voice_logging`; nichts wird ohne Bestätigungskarte gespeichert. Doppelstart wird über `busy.value != null` verhindert.
3. **KI-Essenssuche-Prinzip:** Webseiten-Suche (DuckDuckGo + Händler-/Nährwertseiten) lief bisher für jedes Gericht ohne starken lokalen Treffer, auch für generische Lebensmittel (Apfel, Haferflocken, Hausmannskost) — langsam und meist ohne Nutzen. Jetzt `FoodLookup.wantsWebLookup(q)` = Marke, Laden oder bekannter Händler im Namen; nur dann Web-Suche. Ein starker Treffer in Cache/Verlauf überspringt zusätzlich die Open-Food-Facts-Anfrage (`localStrong`, kein Netz nötig). Generische Foods nutzen Verlauf + geprüfte KI-Schätzung (inkl. zweitem Schätz-Pass). `CoachPrompt` und `set_web_lookup_note` (EN/DE) beschreiben die neue Reihenfolge.
4. **Tests 1r:** neu `FoodLookupTest.webLookupIsOnlyUsedForBrandedOrStoreProducts` (generische Queries ohne Web, Marke/Laden/Händlername mit Web). **572 Tests je Variante (Debug + Release), 84 Klassen, 0 Fehler/übersprungen**; `:app:testDebugUnitTest`, `:app:testReleaseUnitTest`, `:app:assembleDebug` grün; `git diff --check` sauber; Debug-APK neu gebaut (`app/build/outputs/apk/debug/app-debug.apk`).

**Nicht auf Gerät geprüft:** Tastatur-/Insets-Verhalten und `AiLogSheet` in Compose, echte KI-Antworten für Beschreibungen und die neue Lookup-Reihenfolge (kein Emulator/Gerät in der VM).

---

## 1s) VERLAUFS-IMPORT (CSV, JSON, TEXT, PDF, WORD) MIT KI-FALLBACK UND ÜBERLAPPUNGS-ABFRAGE + REVIEW 1r (umgesetzt, getestet, committet)

1. **Review der 1r-Änderungen:** Der Datums-Hinweis im Chat („Neue Einträge gehen auf …“) wird bei offener Tastatur ausgeblendet, damit die Höhe für Verlauf und Eingabe bleibt. Die unnötige `voiceLog`-Hülle ist entfernt (der Sprach-Button im Nutrition-Tab ruft `aiLogText` direkt), ebenso die toten Strings `data_voice_heard`, die alten CSV-Button-Texte (`set_csv_*`, `set_food_csv_*`) und die ungenutzten CSV-Fehlertexte; die zwei alten Settings-CSV-Buttons sind durch den einen Verlaufs-Import ersetzt. Die übrigen 1r-Fixes (kompakter Chat-Kopf, ausgeblendete Bottom-Bar bei IME, `consumeWindowInsets`, `imePadding` auf allen Tab-Listen, `AiLogSheet`, Web-Suche nur für Markenprodukte mit lokalem Strong-Skip) bleiben unverändert.
2. **Import-Ablauf:** Settings-Karte „Verlauf importieren (CSV & mehr)“ (`set_import_*`) mit Mehrfachauswahl (`OpenMultipleDocuments`, MIME CSV/Text/JSON/XML/PDF/DOCX); das Upload-Icon im Training öffnet denselben Flow (`vm.importHistoryUris` in `MainViewModelImport.kt`). `HistoryImport.parseText` liest JSON-Workouts (`SharedImport.parseJsonWorkouts`), dann `CsvImport.parse` (Foods/Workouts; neues Flag `Parsed.None.isFoodTable`), dann Plain-Text-Workouts (`SharedImport.parsePlainWorkout`), sonst `needsAi`. Unbekannter Text geht an `Coach.extractHistory` (`ai/CoachImport.kt`, max. 16.000 Zeichen, strikte JSON-Antwort) → `HistoryImport.parseAiAnswer` (toleranter Parser inkl. Code-Fences und `items`-Wrapper, ISO- und deutsche Datumsformate, Clamping, Filter für Zukunft und Nahrungsmittel ohne Kalorien/Makros, deutsche Mahlzeiten, stabile IDs im Bereich ab 2^43, Workout-Quelle `import_ai`). Nahrungstabellen ohne Nährwerte (Cronometer `servings.csv`) werden weiter erklärt und nie an die KI gegeben. Fortschritt über `importBusy` + `ImportBusyDialog`; Fehler/Notizen als Snackbar.
3. **Überlappungen & Schreiben:** `HistoryImport.review` zählt Duplikate (gleiche ID oder gleicher Eintrag aus einer anderen Datei; Wiederholungen in derselben Datei bleiben erhalten) und findet Konflikte: Food = gleiche ID oder Datum + Mahlzeit + Name (normalisiert); Workout = gleiche ID, gleiches Datum mit gleichem/ähnlichem Namen (±15 Min. oder Textenthaltung) oder gleicher Beschreibung. `HistoryImportSheet` zeigt Datei-Hinweise, dann Konflikte mit „Vorhandenes behalten“ (Standard) / „Importiertes nehmen“ pro Eintrag plus Alle-Buttons, darunter neue Einträge (max. 60 sichtbar). `HistoryImport.apply` schreibt erst nach Bestätigung: frische Einträge über `Repo.saveFoods`/`Repo.saveWorkouts` (inkl. Sets), gewählte Konflikte löschen die überlappenden Altzeilen (`Repo.deleteFood`/`Repo.deleteWorkout`) und speichern den Import; ohne Bestätigung wird nichts geschrieben. Danach `refreshDataIssues()` und Ergebnis-Snackbar (`import_done`).
4. **Tests 1s:** neu `data/HistoryImportTest` (5: lokale Parser + unbekannter Text, KI-Antwort-Parsing/Clamping/stabile IDs/Wrapper/Müll, Überlappungs- und Duplikatregeln, Apply keep/replace), `ai/CoachImportTest` (2: TODAY/Dateiname/16k-Kappung/Antwortparsing, fehlender Key), `MainViewModelImportTest` (5: CSV-Review + Duplikat, Default-Keep vs. Ersetzen, KI-Textimport mit Workout-Sets, fehlgeschlagene KI-Note ohne Schreiben, Mischdateien + Abbrechen). Gesamt **584 Tests je Variante (Debug + Release), 87 Klassen, 0 Fehler/übersprungen**; `:app:testDebugUnitTest`, `:app:testReleaseUnitTest` und `:app:assembleDebug` grün; `git diff --check` sauber.

**Nicht auf Gerät geprüft:** Dateiauswahl (SAF), Review-Sheet und Busy-Dialog in Compose, echte KI-Antworten für freie Texte, echte PDF-/DOCX-Importe und Tastatur-Verhalten (kein Emulator/Gerät in der VM).

---

## 1t) UMBAU — TÄGLICHE KI-CHATS, TAB-CHATS, KI-VOLLZUGRIFF, AUFGERÄUMTE SCREENS (umgesetzt, getestet, committet mit Runde 1u)

1. **Chats in ihren Tabs:** Der Coach-Tab zeigt nur den allgemeinen Chat (`ChatScreen(vm, fixedContext = "general")`). Nutrition, Training und Health öffnen ihren Persona-Chat als Overlay im eigenen Tab (`tabChat`, `ChatScreen(vm, fixedContext = …, onClose = …)`), erreichbar über Chat-Symbol/`onAskCoach`; `pendingChat`/`requestChat` öffnen Tab + Chat auch aus Shortcuts (`persona`-Extra). `MainActivity`-Seiten: 1/2/3 = Tabs, 11/12/13 = Chat-Overlays, −1 = Settings; `BackHandler` schließt Settings/Chat/Tab.
2. **Täglicher Ernährungs-Chat:** `ensureThread("nutrition", now)` nutzt Token `thread_nutrition_day = yyyy-MM-dd:<id>`, Titel `chat_daily_title` („Ernährung · 26.12.2026“); ein vorhandener Thread mit heutigem Titel wird wiederverwendet, sonst neu angelegt. Alte Tages-Chats bleiben in `threads` (Verlaufs-Icon im Chat-Kopf). `newChat()` in Nutrition setzt das Tages-Token; `refreshToday()` öffnet den Nutrition-Kontext bei Tageswechsel neu. Andere Personas behalten einen aktiven Thread.
3. **Mehrfach-Anhänge:** `ChatScreen` hängt bis zu 10 Fotos + 10 Dateien an; `Chat.imagePath` speichert Pfade newline-getrennt (`splitImagePaths`/`joinImagePaths` in `data/ChatAttachments.kt`), `Attachments.names/buildAll/caption` in `ai/AiActions.kt`, `MainViewModel.sendAttachments(...)`; `Coach.reply` sendet alle `image_url`-Teile + kombinierte Dokumenttexte in einer Anfrage; `ChatImageCleanup` und `Backup.collectPhotos` verstehen Mehrfachpfade.
4. **Chat-Inhaltssuche:** `HealthDao.searchChats` (LIKE mit ESCAPE), `chatSearchSnippet` (Fundstelle ± 42 Zeichen), `searchChatThreads` (Titel + Nachrichtentexte, Wildcards `%`/`_` escaped, Mindestlänge 2).
5. **KI-Vollzugriff:** neues Tag `<app_settings>` (theme, coach_mode, style+context, autopilot, web_lookup) und erweitertes `<profile>` (diet_type/allergies/dislikes, sex, birth_year, height_cm, activity_level, energy_goal) in `CoachActions`/`CoachData`, Whitelist + numerische Undo-Tokens in `ActionLog`; `refreshAiState` lädt Diet-Profil, Theme, App-Lock, Coach-Modus, Autopilot und Chat-Stile. Weiter gesperrt (im Prompt dokumentiert): KI-Key/Base/Modell, Backup-Restore/-Löschen, Wipe, App-Lock.
6. **Ernährungsprofil:** `data/DietProfile.kt` (`DietProfile`, `DIET_TYPES`, `DietProfileStore`, `conflicts`), Settings-Karte `DietProfileCard` (Chips für Typ, Allergien, Abneigungen), Prompt-Block `DIET PROFILE`, Filter in `buildFoodOptions`/`habitFoods` sowie Hinweise in Vorschlägen, Erinnerungen, Widget und Schätzung.
7. **Sofort-Undo:** `UndoBar(message, actionLabel, onAction)`, `vm.undoBars`, `promptUndo(...)`; `MainActivity` zeigt die Snackbar mit Aktion und führt sie aus. Ausgelöst nach KI-Antwort mit ActionLog-Änderung, `confirmPendingItems`, `confirmPendingActions` und Verlaufs-Import.
8. **Verlaufs-Import:** `HistoryImport.Review.files` + `excluding(names)`, Dateiliste mit Abwahl im Sheet, `ApplyResult`-Undo-Daten + `HistoryImport.undo`, Batch-Undo im ViewModel.
9. **Fortschrittsfotos (Room v17):** `ProgressPhoto`/`progress_photo`, `MIGRATION_16_17`, `Backup.SCHEMA = 17` (Fotos nur in `.hcb`, Klartext-JSON ohne Dateien/Pfade), `ProgressPhotos`/`MainViewModelPhotos`, `ProgressPhotosCard` im Health-Tab, Cleanup/Wipe.
10. **Muskelbalance:** `data/MuscleBalance.kt` (`muscleGroupsFor`, `weeklyMuscleBalance`), `MuscleBalanceCard` in den Trainings-Statistiken (Wortanfangs-Regel für kurze Keywords, damit „Trizepsdrücken“ nicht als „Rücken“ zählt).
11. **App-Sperre:** `ui/AppLock.kt` + Keyguard-Prompt in `MainActivity` (`createConfirmDeviceCredentialIntent`, `ON_STOP` sperrt, `ON_START` fragt ab, Fallback offen ohne Gerätesperre), Token `app_lock` gerätelokal (`DEVICE_LONG_KEYS`, nicht im Backup), Standard aus, Settings-Schalter.
12. **Aufgeräumte Screens:** Today „Mehr für heute“-Einklapper (`dash_more_*`, Essentials oben), Training „Tools“ und „Statistiken“ (`train_section_*`), Nutrition „Plan & Vorschläge“ (`nut_section_week`), Health „Weitere Gesundheitsdaten“ (`health_section_more`), Settings mit Suche + 5 Akkordeon-Gruppen (`SettingsScreen.kt` neu). Nichts gelöscht.
13. **Tests 1t:** neu `MainViewModelReworkTest` (6), `DietSuggestionsTest`, `MuscleBalanceTest`, `ProgressPhotosTest`; erweitert `CoachAccessTest` (+3), `HistoryImportTest`, `MainViewModelImportTest`, `BackupTest` (+2), `MigrationSchemaTest` (`migrateFromV16`), `MigrationTest`, `MigrationV1Test`, `StringParityTest` (neue Strings EN/DE). Gesamt **618 Tests je Variante (Debug + Release), 91 Klassen, 0 Fehler/übersprungen**; `:app:testDebugUnitTest`, `:app:testReleaseUnitTest`, `:app:assembleDebug` grün; `git diff --check` sauber.

**Nicht auf Gerät geprüft:** Compose-UI (Tab-Chat-Overlays, Einklapper, Settings-Suche/Akkordeon, Mehrfach-Picker, Fortschrittsfotos), Keyguard-/App-Lock-Ablauf, echte KI-Antworten/Vision, Foto-Backup/-Restore, Widget und Benachrichtigungen (kein Emulator/Gerät in der VM).

---

## 1u) REVIEW-PASS — RUHIGERER KI-CHAT, EXAKTER TAGESKONTEXT, REVIEW-FIXES (umgesetzt, getestet, committet mit 1t)

1. **Falscher/erfundener Kontext im KI-Chat:** `CoachPrompt.buildSystemPrompt` trennt echten heute-Tag und angesehenen Tag: `viewDay` = `dateOverride` (nur Vergangenheit, nicht heute/Zukunft), `TODAY SO FAR` und `VIEWED DAY (selected in the app)` kommen aus derselben `dayLine`-Berechnung (kcal, P/C/F, Ballaststoffe, Zucker, Natrium, Wasser, `REMAINING` gegen Ziele). Ein angesehener Tag älter als das geladene 30-Tage-Fenster wird vollständig nachgelesen (`foodSince`, `waterTotalNow`), damit nie 0 erscheint. `FOCUS DAY`/`DATE OVERRIDE` sagen dem Modell, welcher Tag gemeint ist; die „Numbers rule“ verbietet erfundene Ziele/Restwerte und das Mischen der Tage; geplante Einträge sind in Tageszeilen, FOOD-LOG-Kopf und `<read> what=food` ausdrücklich nicht mitgezählt.
2. **Gleiche Ziele wie die UI:** Prompt nutzt `tokens.readTargets()` und `forTrainingDay` (+20 g Protein an Trainingstagen) für heute und den angesehenen Tag; `REMAINING` zeigt nur gesetzte Ziele (keine negativen Makros); ohne Kalorienziel: „not set (never invent …)“ / „no daily targets set …“. `askCoachIdea` nennt bei vergangenem Tag dessen Datum.
3. **Chat-Bilanzkarte:** `ChatScreen` zeigt die Nährstoffbilanz des angesehenen Tages (`vm.dayFood`/`vm.water`, Trainingsbonus für genau diesen Tag, Tages-Label) statt immer heute; eingeklappt zu einer schmalen Zeile (Tippen öffnet die Karte). `InlineCoach` nutzt denselben Trainingsbonus für den angesehenen Tag.
4. **Ruhigerer Chat-Kopf:** eine schmale Zeile (Zurück im Tab-Chat, Chat-Titel-Wähler mit Suche/Verlauf, Persona-Untertitel, Neuer Chat, Optionen, Menü); doppeltes Verlaufs-Icon und toter Persona-Chip-Zweig entfernt; Antwortstil (Kurz/Normal/Ausführlich) und Modus (Chat/Co-Pilot) öffnen sich über das Optionen-Icon. Keine Funktion entfernt.
5. **Review-Fixes:** `app_lock` liegt in `DEVICE_LONG_KEYS` (Replace-Restore behält die Sperre); `MainActivity` merkt sich `unlocked` per `rememberSaveable` und sperrt bei `ON_STOP` nur ohne `isChangingConfigurations` (keine PIN-Abfrage bei Drehung); `reloadFromTokens` lädt `dietProfile` und `appLock`; `DietProfile` matcht kurze Begriffe als echte Wörter (Aliase für Ei/Egg, „Reis“/„Eisbergsalat“ bleiben, „Rührei“/„Eier“/„Hühnchen“ werden erkannt) und behandelt Pflanzenmilch/-butter (Kokosmilch, Hafermilch, Erdnussbutter …) nicht als Milchprodukt; Muskelbalance: „Butterfly“ → Brust, „Reverse Butterfly“ → Schultern; `HistoryImport.ApplyResult.removedSets` + `Repo.restoreWorkout(..., sets)` stellen strukturierte Sätze beim Undo exakt wieder her, `ActionLog` speichert Sätze in `workoutJson` für Undo von Löschen/Bearbeiten; Backup-Vorschau zählt Fortschrittsfotos nur bei Archiven mit `photoFiles`.
6. **Tests 1u:** neu `CoachPromptContextTest` (5: angesehener Tag vs. heute inkl. Trainingsbonus und geplante Einträge, keine Ziele, Tag älter als Fenster, `<read>`-Hinweis, Undo stellt Sätze wieder her); erweitert `DietSuggestionsTest` (Wortgrenzen/Pflanzenmilch), `MuscleBalanceTest` (Butterfly), `BackupTest` (App-Lock + Foto-Vorschau), `HistoryImportTest` (Satz-Undo), `MainViewModelReworkTest` (`reloadFromTokens`). Gesamt **626 Tests je Variante (Debug + Release), 92 Klassen, 0 Fehler/übersprungen**; `:app:testDebugUnitTest`, `:app:testReleaseUnitTest`, `:app:assembleDebug` grün; `git diff --check` sauber.

**Nicht auf Gerät geprüft:** schmaler Chat-Kopf/Optionen-Menü/eingeklappte Bilanzkarte in Compose, App-Lock bei Drehung/Hintergrund, echte KI-Antworten mit neuem Tageskontext (kein Emulator/Gerät in der VM).

---

## 1v) VERTEILUNG — APK-AUTO-BUILD PER GITHUB ACTIONS (umgesetzt, getestet, als `142bb60` committet und gepusht; Workflow-Pfad-Fix `971f6c8`)

1. **Workflow:** `.github/workflows/apk.yml` **im Repo-Wurzelordner** (GitHub liest Workflows nur unter `.github/workflows/` auf Repo-Ebene; das Android-Projekt liegt im Unterordner `HealthCoach`, alle `run`-Schritte laufen per `defaults.run.working-directory: HealthCoach`; der erste Commit `142bb60` legte die Datei noch unter `HealthCoach/.github/workflows/` ab, wo GitHub sie ignorierte – korrigiert in `971f6c8`). Trigger: Push auf `main`/`feature/daily-companion-v2` mit Pfadfilter (`HealthCoach/app/**`, `HealthCoach/*.gradle.kts`, `HealthCoach/gradle.properties`, `HealthCoach/gradle/**`, `.github/workflows/apk.yml`; reine Doku-Pushes bauen nicht) + `workflow_dispatch` (Button nur, wenn die Datei auf dem Default-Branch liegt); `permissions: contents: write`; Concurrency-Gruppe `apk-fuer-handy`: Checkout, JDK 17 (temurin), `android-actions/setup-android@v3` + `sdkmanager "platforms;android-35" "build-tools;35.0.0"`, `gradle/actions/setup-gradle@v4` mit `gradle-version: "8.9"` (im Repo gibt es keine `gradlew`-Skripte, nur `gradle/wrapper/gradle-wrapper.properties`), Keystore aus Secret `DEBUG_KEYSTORE_BASE64` (Base64 der PC-Datei `%USERPROFILE%\.android\debug.keystore`) nach `$RUNNER_TEMP/debug.keystore` (fehlt das Secret: klare Fehlermeldung, Abbruch), `gradle :app:assembleDebug --console=plain --no-daemon`, `apksigner verify --print-certs`, dann `gh release view/create/edit/upload --clobber` der Datei `HealthCoach.apk` (Kopie in `$RUNNER_TEMP`, Asset-Name `HealthCoach.apk`) in das rollierende Prerelease `apk-latest` (Tag zeigt auf den Commit des Laufs); Download-URL in der Job-Zusammenfassung. Keystore wird nie committet. Der bestehende Workflow `.github/workflows/android.yml` („Android CI“) liegt ebenfalls im Wurzelordner und bleibt unverändert.
2. **Gemeinsame Debug-Signatur:** `app/build.gradle.kts` legt bei gesetztem `HC_DEBUG_KEYSTORE` die Signierkonfiguration `sharedDebug` an (Alias `HC_DEBUG_KEY_ALIAS` oder `androiddebugkey`, Passwörter `HC_DEBUG_KEYSTORE_PASSWORD`/`HC_DEBUG_KEY_PASSWORD` oder `android`) und nutzt sie für `debug`; ohne die Variable bleibt der Standard-Debug-Keystore. Damit hat die CI-APK dieselbe Application-ID und denselben Signaturschlüssel wie die per Android Studio installierte App: sie installiert als Update darüber, und die Daten inkl. verschlüsseltem KI-Key (`Tokens`, `ai_key` in `EncryptedSharedPreferences`, absichtlich nicht im Backup) bleiben erhalten.
3. **Doku:** README-Abschnitt „Phone updates without Android Studio (GitHub APK)“ (Secret-Einrichtung, Download am Handy, Signier-Details); CI-Zeile korrigiert (der vorhandene Workflow `.github/workflows/android.yml` „Android CI“ liegt im Repo-Wurzelordner und nutzt `working-directory: HealthCoach`); `CHANGELOG.md`-Eintrag.
4. **Prüfung:** `:app:assembleDebug` mit dem PC-Debug-Keystore grün (Alias/Passwort vorab per `keytool -list` geprüft: `androiddebugkey`, Zertifikat SHA-256 `4F:75:00:5E:…:89:D6`), `apksigner verify --print-certs` zeigt denselben Signer; Build ohne `HC_DEBUG_KEYSTORE` ebenfalls grün; `git diff --check` sauber; beide Workflows (`.github/workflows/apk.yml`, `.github/workflows/android.yml`) mit `actionlint` 1.7.7 geprüft (0 Fehler). **Nicht in der VM prüfbar:** der Workflow-Lauf auf GitHub (privates Repo, Lauf nicht aus der VM einsehbar; Secret `DEBUG_KEYSTORE_BASE64` vom Nutzer am 27.12.2026 angelegt) und das Update auf dem Handy (alte App → neue APK ohne Daten-/Key-Verlust).
5. **CI-Fixes nach den ersten GitHub-Läufen (27.12.2026, Commits `3e6afd7`, `267ed81`, `8386688`, `952e4ea`):** Alle Läufe scheiterten zuerst an `android-actions/setup-android@v3` (will das entfernte SDK-Paket `tools` installieren; betraf auch `.github/workflows/android.yml`). Beide Workflows nutzen jetzt das im `ubuntu-latest`-Image vorinstallierte Android-SDK: Schritt „Android-SDK vorbereiten“ setzt `ANDROID_HOME`/`ANDROID_SDK_ROOT` in `$GITHUB_ENV`, findet `sdkmanager` (PATH oder `find` unter dem SDK), akzeptiert Lizenzen und installiert `platforms;android-35` + `build-tools;35.0.0`; `gradle/actions/setup-gradle@v6` (Node 24) statt `@v4`. Das Keystore-Secret wird robust gelesen: Whitespace/CRLF entfernen, alle Base64-Blöcke ≥100 Zeichen (längste zuerst) mit 0–3 abgeschnittenen führenden Zeichen testen und den ersten nehmen, der sich per `base64 -d` dekodieren lässt und den `keytool -list` mit Passwort `android` lesen kann; sonst klare `::error::`-Meldung mit Secret-Länge. Grund: Das gesetzte Secret war kein reines Base64 (vermutlich Terminal-Zeile/Zeilenumbrüche mitkopiert). Der nächste Lauf war grün (Details §1w).

---

## 1w) IN-APP-UPDATE ÜBER GITHUB (umgesetzt, getestet, als `0f6b550` committet und gepusht)

- **Ziel/Setup:** Update mit einem Tipp in der App. Einziger Nutzer-Schritt: Repo auf GitHub öffentlich machen (Settings → General → Danger zone → Change repository visibility); `version.json` und APK sind dann ohne Login ladbar. Keystore, AI-Key und `local.properties` sind nicht im Repo (History geprüft; nur `local.properties.example`).
- **Versionierung:** `app/build.gradle.kts`: `versionCode = System.getenv("HC_VERSION_CODE")?.trim()?.toIntOrNull() ?: 6`; `.github/workflows/apk.yml`: Schritt „Versionsnummer für dieses Update setzen“ schreibt `HC_VERSION_CODE=$((1000 + GITHUB_RUN_NUMBER))` nach `$GITHUB_ENV` (GitHub-Ausdrücke können nicht addieren), Release-Schritt liest `versionName` per `aapt2 dump badging`, schreibt `version.json` (`versionCode`, `versionName`, `apkSize`) und lädt zuerst `HealthCoach.apk`, dann `version.json` (beide `--clobber`).
- **`data/AppUpdate.kt`:** `UpdateInfo(versionCode, versionName, apkUrl, apkSize)`; `AppUpdate.check(currentVersionCode)` lädt `<base>/version.json` (Default `https://github.com/99Jonathans/HealthCoach/releases/download/apk-latest`, `Http.streamClient`, `Cache-Control: no-cache`, max. 64 KB), liefert `null` bei `versionCode <= BuildConfig.VERSION_CODE`; Test-Seams `baseUrl`, `fetchText`, `downloadApk`, `resetHooks()`. `download(dir, info, onProgress)` lädt mit `Http.streamClient` (kein callTimeout, max. 400 MB) in `.part`, prüft Länge gegen `apkSize`, benennt um, nutzt eine vollständige vorhandene Datei per Größe erneut, löscht `.part` bei jedem Fehler; `clearDownloaded(ctx)`. `canInstall`, `unknownSourcesSettingsIntent`, `installIntent` (FileProvider `${applicationId}.fileprovider`, `ACTION_VIEW` + `application/vnd.android.package-archive`, `FLAG_GRANT_READ_URI_PERMISSION`).
- **Manifest/Ressourcen:** `REQUEST_INSTALL_PACKAGES`; `res/xml/file_paths.xml` zusätzlich `<files-path name="updates" path="updates/" />`.
- **`MainViewModelUpdate.kt`:** `UpdateUi(checking, checked, info, downloading, progressPct, readyFile, error)` als `val update` in `MainViewModel` (+ `updateLastCheckMs`); `autoCheckUpdate()` (App-Start in `MainActivity.onCreate`, max. einmal je 10 Minuten, Fehler still), `checkForUpdate(manual)` (bei aktuellem Build wird `filesDir/updates` gelöscht; Fehlertext nur bei manueller Suche oder wenn schon ein Update bekannt war), `downloadUpdate()` (Fortschritt 0–100 %, danach `installUpdate()`), `installUpdate()` (ohne Freigabe: Systemseite öffnen + Snackbar `set_update_allow_install`; sonst Installer-Intent; Fehler `set_update_install_failed`).
- **UI:** `ui/UpdateUi.kt` mit `UpdateCard` (Einstellungen → Gruppe „App“ → Eintrag „APP-UPDATE“: installierte Version, Hinweis, neue Version, Fehler, Fortschritt, Buttons „Nach Updates suchen“/„Jetzt aktualisieren“/„Update installieren“, Freigabe-Hinweis) und `UpdateBanner` (Today, oberhalb des Backup-Hinweises, nur wenn `update.info != null`); Strings EN/DE in `values/strings_update.xml` und `values-de/strings_update.xml` (17 Keys).
- **Tests:** neu `AppUpdateTest` (9) und `MainViewModelUpdateTest` (5); gezielt grün (Debug): `AppUpdateTest` 9/0, `MainViewModelUpdateTest` 5/0, `StringParityTest` 1/0; `HC_VERSION_CODE=1001 :app:assembleDebug` grün (`versionCode='1001' versionName='1.5'` per `aapt2 dump badging`, ca. 112 MB); `actionlint` 0 Fehler. **Nicht in der VM prüfbar:** Workflow-Lauf/Release-Assets auf GitHub, öffentliche Sichtbarkeit (macht der Nutzer), Installation/Update auf dem Handy (erster Wechsel von lokalem Build 6 auf CI-Build ≥1001, danach In-App-Update inkl. „Unbekannte Apps erlauben“ und Play-Protect-Dialog).
- **GitHub-Verifikation (27.12.2026):** Repo ist öffentlich; Lauf „APK fürs Handy“ #5 (`52162171177`, Commit `952e4ea`) grün; Release `apk-latest` enthält `HealthCoach.apk` (117.147.145 Bytes) und `version.json` `{"versionCode":1005,"versionName":"1.5","apkSize":117147145}` (Build 1005 = 1000 + Laufnummer 5); beide URLs ohne Login abrufbar (`version.json` HTTP 200, APK-Range-Abruf 206 mit ZIP-Magic). Android-CI-Build-Job für `952e4ea` (Unit-Tests, Debug-/Release-Build) grün, Emulator-Job beim Prüfen noch offen; Handy-Installation steht aus.

---

## 2) DATEIBAUM

### Projektroot / Gradle / Doku
- `settings.gradle.kts` — Projektname `HealthCoach`, Repositories Google/MavenCentral, Modul `:app`.
- `build.gradle.kts` — Plugin-Deklarationen (Android Application 8.7.3, Kotlin Android 2.0.21, Compose-Plugin 2.0.21, KSP 2.0.21-1.0.28, `apply false`).
- `gradle.properties` — AndroidX/JVM-Flags (u. a. `android.useAndroidX=true`, `org.gradle.jvmargs`).
- `local.properties.example` — Vorlage der Build-Keys (nur Namen in Abschnitt 4).
- `README.md` — Nutzer-/Entwicklerdoku (Features 1.2–1.5 + Upgrade-Lauf 1g, Room v15, Real-Device-Checkliste Poco F8 Ultra/HyperOS, bekannte Grenzen); `CHANGELOG.md` — v1.5 + Upgrade-Lauf 1g.
- `PRIVACY.md` — Datenschutzhinweise (lokale Daten, Health Connect, KI-Provider, Backups).
- `.github/workflows/apk.yml` — GitHub Actions (Repo-Wurzelordner): Debug-APK bauen, mit dem gemeinsamen Debug-Schlüssel (Secret `DEBUG_KEYSTORE_BASE64`) signieren, ins Prerelease `apk-latest` legen (Details §1v); `.github/workflows/android.yml` — bestehender Workflow „Android CI“ (Tests, Debug-/Release-Build, Emulator-Job) mit `working-directory: HealthCoach`.
- `app/build.gradle.kts` — App-Modul: SDK-Versionen, BuildConfig-Felder aus `local.properties`, Dependencies, Release-Signing aus Env-Variablen, Debug-Signing aus `HC_DEBUG_KEYSTORE` (optional).
- `app/proguard-rules.pro` — ProGuard-Regeln (Release).
- `app/src/main/AndroidManifest.xml` — Permissions, Activity/Alias, Provider, Receiver (inkl. `ProactiveActionReceiver`), Service, Share-Filter, Shortcuts.
- `app/src/androidTest/java/com/example/healthcoach/` — Instrumentation-Smoke-Tests (`HealthDaoSmokeTest` In-Memory-Room, `MainActivitySmokeTest` Compose-Root); `app/schemas/.../15.json` Room-Schema.

### Root-Paket (com.example.healthcoach)
- `MainViewModel.kt` — Kern der ViewModel-Klasse (Konstruktor, Flows, `init`, Ziele/Streak/Sync/Profil/Chat-Clear) plus `Connections`, `Targets`, `Tokens.readTargets()`; gemeinsame Felder/Helfer `internal`.
- `MainViewModelCoach.kt` — Extension-Funktionen `fun MainViewModel.*` für Threads, Chat/Senden/Streaming, Pending-Items/-AI-Actions, Briefing und Reports.
- `MainViewModelFood.kt` — Extension-Funktionen für Tageswechsel, Food-Log/-Suche/-Edit/-Delete, Barcode/Label/Rezept, `askCoachIdea`, Dishes, Voice-Log.
- `MainViewModelPlan.kt` — Extension-Funktionen für Wochenplan, Mahlzeitenplanung und Einkaufsliste.
- `MainViewModelTraining.kt` — Extension-Funktionen für Workouts, Live-Workout, Vorlagen und Templates.
- `MainViewModelBackup.kt` — Extension-Funktionen für Export, Restore, Wipe und Auto-Backup.
- `MainViewModelUpdate.kt` — `UpdateUi`, `autoCheckUpdate()` (still, 10-Minuten-Drossel), `checkForUpdate(manual)`, `downloadUpdate()`, `installUpdate()` (Details §1w).

### data/ (Kernlogik, Persistenz, Import/Export)
- `Entities.kt` — 19 Room-@Entity-Dataclasses (alle Tabellen, inkl. `WorkoutSet` und `Body.source`).
- `AppDb.kt` — Room-Datenbank (v16, `exportSchema = true`, `AppDb.VERSION = 16`), 15 Migrationen 1→16 in `AppDb.MIGRATIONS` inkl. `MIGRATION_1_2` (v1-Basis-Tabellen rebuild + Spaltenkopie), `MIGRATION_13_14` (Indizes, `IF NOT EXISTS`), `MIGRATION_14_15` (`workout.hcId`) und `MIGRATION_15_16` (`body.source` Default `manual`, Tabelle `workout_set` + Index `workout_set(workoutId)`), **kein destruktiver Fallback**.
- `HealthDao.kt` — ein DAO mit allen SQL-Queries/Inserts/Deletes.
- `Tokens.kt` — verschlüsselter Key-Value-Store (`EncryptedSharedPreferences` „secure_prefs", Fallback `secure_prefs_fallback`).
- `Repo.kt` — zentraler Schreibpfad für Food/Water/Workouts (DB + Health-Connect-Export + Widget-Refresh), `syncDish`, `addMatches`; Default-Goals (`DEFAULT_*`), Goal-Reader; `HcExport` (Nutrition/Hydration/Exercise-Write-Back inkl. `hcId`, Replace/Remove).
- `PendingFoodStore.kt` — dauerhafte Warteschlange für unbestätigte KI-Food-Treffer (Tokens `pending_food_items`, manuelles JSON, max. 50, fail-safe).
- `PendingAiActionStore.kt` — dauerhafte Warteschlange für zurückgehaltene destruktive KI-Aktionen (`PendingAiAction(tag, summary)`, Tokens `pending_ai_actions`, manuelles JSON, max. 20, fail-safe).
- `AiConfig.kt` — liest/speichert AI-Key/Base-URL/Modell in Tokens, BuildConfig-Fallbacks, URL-Normalisierung.
- `HealthCalc.kt` — BMI/BMI-Kategorie/gesunder Gewichtsbereich, `sleepScore` (55/30/15), Score-Label, `hm()`, `suggestedMeal()` (Tageszeit).
- `Insights`-Logik liegt in `ui/Insights.kt` (Schlafschuld, Konsistenz, Readiness, Trainings-Insight).
- `WeightTrend.kt` — Gewichtsveränderung kg/Woche und Tage bis Zielgewicht (30-Tage-Fenster).
- `AdaptiveTargets.kt` — adaptive Ziel-Anpassungslogik; auf Today verdrahtet (`DashboardScreen`), `adapt_until` sperrt neue Vorschläge 14 Tage nach Übernahme oder „Später".
- `EnergyProfile.kt` — Mifflin-St-Jeor-BMR/TDEE, Aktivitätslevel, Energieziel, Alters-/Geburtsjahr-Helfer.
- `Meals.kt` — `MEALS`, `normalizeMeal`, `mealLabel`, Meal-Konstanten.
- `MealPlan.kt` — `weekStart`, `servingsLabel`, `shoppingText`, Plan-Helfer.
- `Dishes.kt` — `dishTotals`, `splitAmount`, Rezept-/Dish-Helfer.
- `Portions.kt` — `foodKey`, `scaledTo`, `per100`, `portionScales`, `lastGramsGet/Put`.
- `FoodLookup.kt` — Produkt-Auflösung für KI-Items: Historie, `product_cache`, Open Food Facts, Web-Suche/Fallback (Coop/Migros/…), Estimate-Fallback, `recalc`, `remember` (erhält beim Re-Bestätigen die Originalquelle), `sourceLabel`.
- `FoodSuggestions.kt` — `Suggestion`, `buildFoodOptions`, `suggestFoods` (Fit-/Snack-Vorschläge).
- `NutritionEstimate.kt` — Schätz-/Reparaturregeln (4/4/9-Check, `fixKcal`), Referenztabelle, Per-100-g-Logik.
- `OpenFoodFacts.kt` — OFF-Suche/Barcode-Lookup mit Retry bei 429/5xx.
- `FoodLookup`-Webpfad (in `FoodLookup.kt`) — HTML-Scraping von Händler-/Nährwertseiten; `parseNutritionFromText` liest Makros zeilenweise in beiden Reihenfolgen („Label Wert“ / „Wert Label“), wählt kcal nahe der Makro-Position mit Atwater-Abgleich und liefert `WebNutrition`.
- `Recipes.kt` — `SavedRecipe`, `RecipeDraft`, JSON-Serialisierung `recipes_json`, `recipesGet`.
- `RecipeText.kt` — Laden von Rezept-URLs, HTML→Text, Mindestlänge 80 Zeichen.
- `CsvImporter.kt` — CSV-Workout-Importer (Header-Synonyme, Datumsformate, Per-Set-Gruppierung, stabile IDs); `parseCsv`/`num`/`DATE_FORMATS`/`parseDt` sind `internal` für den Food-Importer; `num` liest US-/DE-Tausenderzeichen und Dezimalkommas.
- `FoodCsvImporter.kt` — CSV-Food-Importer (Cronometer „Daily Nutrition“, eigener Food-Export, generische Tabellen; Header-Erkennung, Einheiten, stabile IDs, `FoodCsvResult`); liest Dateien über `CsvText.read`.
- `CsvImport.kt` — einheitlicher CSV-Router (`parse`/`importText`/`importUri`, `Parsed.Foods/Workouts/None`, `Outcome`) für beide Settings-Buttons und den Share-Import; Header entscheidet Food vs. Workout.
- `CsvText.kt` — Encoding-Erkennung für CSV-Dateien (UTF-8 mit/ohne BOM, UTF-16 LE/BE, Windows-1252-Fallback) plus größenbegrenztes `read`.
- `SharedImport.kt` — Share-Import (JSON, Workout-CSV, Food-CSV über `CsvImport.parse`, erkannter Trainings-Text mit Datum/Name-Erkennung) + `WatchFolder`/`WatchFolderWorker` (SAF, 15 min, `CsvText.read`).
- `WorkoutParse.kt` — Parsen von Übungs-/Satztexten („Bench Press: 80x8, 80x8") und Progressions-/PR-Helfer; `ParsedWorkout.explicitKg` markiert explizites „total volume".
- `WorkoutSets.kt` — strukturierte Sätze: `WorkoutExercise`, Text-/Zeilen-Konvertierung (`rowsFor`, `exercisesFromRows`, `exercisesFor`), `exercisesToDescription` (erzeugt `Name: 80x8, x10`; bereinigt `:`/`;` in Namen), `parsedWorkout` (Zeilen vor Text, explizites Volumen gewinnt), `liveToExercises`, `WorkoutSetBackfill` (einmalig + nach Restore).
- `ExerciseStats.kt` — PR-Berechnung (e1RM, bestes Volumen), Übungsstatistik.
- `WorkoutStats.kt` — Wochenvolumen/-minuten, Streak, meistfrequentierte Einheit, Volumen aus Sätzen (lb→kg).
- `FastingStats.kt` — 30-Tage-Fastenstatistik (Ø, längster, Zieltreffer).
- `NutrientBalance.kt` — Nährstoffbilanz über 7/14/30 Tage (Vorperiode, Zieltreffer).
- `NutritionStats.kt` — Ø kcal/Makros/Wasser, Streak, High/Low-Tage, Top-Mahlzeit.
- `WeeklyReview.kt` — Offline-Wochenrückblick (6 Metriken, bis 3 Aktionen, `ReviewActionType`).
- `Recap.kt` — Offline-„This week"-Recap (Logged Days, Ø kcal/Schlaf, Training, Protein-/Wasser-Ziele).
- `ReportFilter.kt` — Filter/Sortierung der Reportliste.
- `Backup.kt` — JSON-Export/-Restore, Settings-Listen, Schema 16 (ältere lesbar, neuere abgelehnt), `food.hcId`/`water.hcId`/`workout.hcId`, `body.source`, `workoutSets` (Fallback aus Beschreibung für alte Backups), Filter gegen ungültige Datums-/ID-Zeilen, JSON ohne `chat.imagePath` (`.hcb` mappt Fotos), `plainJson(ctx)`/`savedMessage(ctx)` für Auto-Backups, `auto_backup_key` in `DEVICE_STRING_KEYS`, CSV-Export Food/Workouts, Rezept-JSON (Schema 2), `.hcb`/Envelope-Erkennung, Limits (128 MB).
- `AutoBackup.kt` — täglicher Auto-Backup-Worker (lokal verschlüsseltes JSON in app-privatem `filesDir/backups`; SAF `.hcb`), immer verschlüsselt (Backup-Passwort oder zufälliger `auto_backup_key`), atomare Writes (Temp + Rename, SAF mit Größenprüfung), `migrateLegacy` aus altem externen Ordner, Aufbewahrung einstellbar 1–30 (Default 7), Folder-Picker-State.
- `BackupArchive.kt` — ZIP `.hcb` mit `backup.json` + `photos/`, Größenlimits (25 MB/Entry, 250 MB gesamt).
- `BackupCrypto.kt` — Envelope `HealthCoachVault` v1, PBKDF2-SHA256 120k, AES-256-GCM.
- `ImageUtil.kt` — EXIF-Rotation, Downscale (max. 1024 px), JPEG 80, Base64 `NO_WRAP`, Speichern in `filesDir/chat_images`, Thumbnails.
- `FileUtil.kt` — Bild-/Dokument-Erkennung, PDF (PDFBox-Android) / DOCX (XML) / Text-Extraktion, Längenlimit, `saveText`.
- `Http.kt` — OkHttp-Basisclient + `CallTimeout`-Tag mit Client-Cache pro Timeout (5 s–600 s geklemmt, read ≤120 s; 45/90/180 s in `Coach`), JSON-Helfer, `str()/dbl()/lng()`.
- `AppUpdate.kt` — In-App-Update: `UpdateInfo`, `check(versionCode)` (liest `version.json` der Release-URLs), `download(dir, info, onProgress)` (`.part`, Größenprüfung, Wiederverwendung), `clearDownloaded`, Installer-/Freigabe-Intents; Test-Seams `baseUrl`/`fetchText`/`downloadApk` (Details §1w).
- `Net.kt` — Online-Prüfung (`ConnectivityManager`).

### ai/
- `Coach.kt` — Kern: Companion/Test-Seams/Timeouts, `ctx`/`dao`/`tokens`/`cfg`/`appLanguage`/Tag-Regexe/`hm`/`persona`/`dateContext`, `retryDelayMs`, `completeOnce`, `completion`, `friendly()`, `summarize`, `completionStream`, `storeError`, `reply()`, `ask()`, `testConnection()`; alle gemeinsamen Felder/Helfer `internal`.
- `CoachPrompt.kt` — Extension `Coach.buildSystemPrompt` (Personas, Prompt-Bau inkl. `appLanguage()`/`LANGUAGE`-Regel, Datenfenster, Kompression).
- `CoachActions.kt` — Extensions `Coach.refineEstimates`, `Coach.applyActions` (alle Tags, lokalisierte Plural-Bestätigungen, Bestätigungs-Gate: destruktive Tags werden ohne `confirmSensitive = true` als `PendingAiAction` über `onSensitive` zurückgehalten), `Coach.stripTags`.
- `CoachReports.kt` — Extensions `Coach.briefing()`, `Coach.weeklyReport()`, `Coach.monthlyReport()`, `Coach.firstJsonObject`, `Coach.readLabel()`, `Coach.recipeFromText()`, `Coach.sanitizeReport`.
- `AiActions.kt` — Datumsauflösung (`resolveDate`), Tag-Regexe, Gramm-Skalierung, Validierungen (Zukunftsgrenzen, Zielbereiche).
- `NutritionPrompts.kt` — `ESTIMATION_RULES`, `VISION_ASK`, `RECIPE_SYSTEM` (engl. Prompt-Bausteine).

### sync/
- `HealthConnectSource.kt` — liest Health-Connect-Daten (Schlaf, Schritte, Kalorien, HF, Workouts, Gewicht/Körperfett, HRV/SpO2/Atemfrequenz/Ruhepuls), `mergeDaily`, `DayPatch`, Best-Effort-Isolation.
- `SyncManager.kt` — `syncAll`, Worker `SyncWorker`, stündlicher WorkManager-Job „auto_sync" (ohne Netzwerkzwang), Backfill-Flags/Status-Tokens.

### notify/
- `Reminders.kt` — exakte AlarmManager-Erinnerungen (Mahlzeiten, Wasser, Abendcheck, geplante Mahlzeit, Training), Snooze/Skip-Actions, Notification-Channels, `reschedule/fire/nextWaterDelay`.
- `RestTimer.kt` — Pausen-Timer: Live-Countdown-Notification (Low-Channel), Skip-Action, exakter End-Alarm, High-Channel „Rest finished" (Ringtone/Vibration).
- `FastReminder.kt` — Fastenziel-Alarm + Notification (Channel `fast_goal`).

### tile/ und widget/
- `tile/WaterTileService.kt` — Quick-Settings-Tile: +250 ml Wasser, Toast, Label/Subtitle (lokalisiert).
- `widget/HealthWidget.kt` — Glance-Widget (Kalorienring als Bitmap, Protein, Wasser, geplante kcal, „+250 ml", „Log food", übliches Lebensmittel), `WidgetUpdateWorker` stündlich, ActionCallback.

### ui/ (Compose)
- `MainActivity.kt` — Single-Activity-Host, Intent-Handling (Tab-Extra, Shortcuts-Actions, SEND), Onboarding-Gate, 5 Bottom-Tabs, Settings-Overlay, Plan-Fullscreen, globale Snackbar, `PendingItemsDialog` + `PendingAiActionsDialog`; `Handler`-Minutenticker in `onResume`/`onPause` ruft `vm.refreshToday()` (Mitternachts-Rollover); `onCreate` stößt `vm.autoCheckUpdate()` an (stiller Update-Check).
- `Theme.kt` — Designsystem „Ink & Jade": Dark/Light-Palette, Typografie, `Space`, `Radius`, `Elevation`, Farb-Aliase (`Gold`, `Pink`, `Blue`, `Green`, `Orange`, `Purple`, `Surf`, `Muted`, `Line`, …).
- `Components.kt` — `AppCard`, `ScreenHeader`, `SectionTitle`, `Stat`, `Ring`, `EmptyState`, `NumField`, `AppSheet`, `InlineCoach`-Basis, globale Kleinbausteine.
- `Sheets.kt` — `FoodEditorDialog`, `TargetsDialog`, `PortionDialog`? (PortionDialog in `NutritionExtras.kt`), `AppSheet`-basierte Editoren, `ConfirmDialog`e u. a. (Editor für Lebensmittel, Ziele, Gewicht s. eigene Dateien).
- `WeightDialog.kt` — Gewicht/Körperfett-Dialog + Zielgewicht-Dialog (`WeightGoalDialog`).
- `Dashboard.kt` — Today-Tab: Begrüßung, KI-Briefing, Berichtskarten, Wochenrückblick, Kalorienring, heutiges Training, Schlaf, Quick Stats, Recap, Abend-Snack-Vorschlag, Backup-Hinweis.
- `GoalsCard.kt` — Tagesziel-Karte (Kalorien/Makros) + Fortschritt.
- `NutritionScreen.kt` — Nutrition-Tab: Datum/Woche, Suche, Zusammenfassung, Fit-Karte, InlineCoach, Mahlzeitenkarten, Üblich/Quick-Add, Wasser, Fasten, FAB-Sheet, alle Food-Dialoge, Foto-/Label-/Voice-Launcher, Barcode-Scanner.
- `NutritionExtras.kt` — `WaterCard`, `PortionDialog` (Mahlzeit, Per-100-g-Werte editierbar, gespeicherte Portionen, Live-Summen).
- `NutritionSuggest.kt` — `SuggestionList`, `NutritionFitCard`, `EveningSnackCard`.
- `NutritionSearch.kt` — `FoodSearchDialog` (My foods, Recent mit Favoriten-Stern, OFF-Suche ab 3 Zeichen, 500 ms Debounce).
- `NutritionLibrary.kt` — `MyFoodsDialog` (Rezepte, Meal-Templates, Favoriten-Suche, Inline-Undo), `NameDialog`, `RecipeDialog`, `RecipeAiDialog`.
- `NutritionStatsUi.kt` — `NutritionStatsDialog` (7/14/30 Tage, Balken-/Makro-Chart, Kennzahlen, Nährstoffbilanz).
- `NutritionGap.kt` — Lücken-/Defizit-Hinweise auf dem Nutrition-Tab (Was fehlt noch?).
- `DishBuilder.kt` — `DishBuilderDialog` (Zutaten-Suche/Manuell/Quick-Add, Rescale, volle Makro-Bearbeitung, planned).
- `FoodDetail.kt` — `FoodDetailDialog` (Portion live skalieren, Per-100-g, Mahlzeit, geplant, Edit/Delete) und `DishDetailDialog` (Zutaten, Kalorienanteil, „Nochmal", „Als Rezept", Löschen mit Bestätigung).
- `TrainingScreen.kt` — Training-Tab: Wochenziel, Live-Workout-Start, Routinen, PR-Board, Diagramme, Verlauf mit Filter/Sortierung, manuelles Training (Satz-Editor), Import.
- `SetEditor.kt` — strukturierter Übungs-/Satz-Editor (`SetEditorExercise`, `SetEditorSet`, `setEditorFromText`, `setEditorToText`, Composable `SetEditor`) für manuelle Workouts und Routinen; bekannte Übungen als Chips.
- `PendingAiActionsDialog.kt` — Bestätigungskarte für zurückgehaltene destruktive KI-Aktionen (`pendingActions`, Bestätigen/Verwerfen).
- `LiveWorkout.kt` — Live-Workout-Screen (Sätze, Rest-Timer, Übungsvorschläge/Bibliothek, „Last time", Snapshot in SharedPreferences `live_workout`, Discard-Bestätigung).
- `ExerciseUi.kt` — Übungs-/Routinen-/Workout-Edit-Dialoge, Satz- und Kraft-/Cardio-Felder, PR-Badges.
- `HealthScreen.kt` — Health-Tab: Vitals, Eaten-vs-Burned, 7/14/30/90-Chips, Readiness, Trend-Insight, Schlaf, Aktivität, HF, Körper, Messungen, Zielrechner; Dialoge für Gewicht/Ziel/Größe/Messung.
- `HealthExtras.kt` — `TargetCalculatorCard` (Mifflin-St Jeor, speichert `sex`, `birth_year`, `activity_level`, `energy_goal`).
- `Insights.kt` — `sleepPoints`, `sleepParts`, `sleepDebtMin`, `sleepConsistency`, `sleepTrainingInsight`, `readiness`, `isFreshSleep`, `hasSleepStages`.
- `Charts.kt` — `Sparkline`, `LineChart`, `BarChart`, `Donut`, `StackedBar`, `StackedMacroChart`, `Ring` (mit optionaler `contentDescription`/Clear-Semantics für Screenreader), `scrubX` (Tap/Drag, Haptik), `stageSlices`, `weeklyBuckets` (in HealthScreen).
- `ChatScreen.kt` — Coach-Tab: Persona-Umschalter, Thread-Liste (Neu/Suchen/Umbenennen/Löschen), Nachrichten mit RichText, Bearbeiten/Löschen/Kopieren/Regenerate, Foto-/Dokument-Anhang, Voice, Style-Toggle, Streaming/Stop, Share.
- `InlineCoach.kt` — kompakter Coach-Eingriff auf Today/Nutrition/Health (Frage stellen, zur Vollansicht).
- `RichText.kt` — Parsing von **fett**, *kursiv*, Links (klickbar), Zeilenumbrüche; Link-Handling.
- `PendingItemsDialog.kt` — Bestätigungskarte für KI-Lebensmittel/Dishes (Gramm ändern, Kandidat wählen/„Anderes Produkt", entfernen, Quelle-Badge, speichern).
- `ReportsDialog.kt` — Reportliste mit Filter (daily/weekly/monthly), Sortierung, Kopieren/Teilen, Löschen.
- `WeeklyReviewCard.kt` — Offline-Wochenrückblick-Karte auf Today.
- `FastingCard.kt` — Fasten-Timer (Presets 12:12/14:10/16:8/18:6/20:4, Custom 10:00–23:00, Historie, Statistik).
- `BarcodeScannerScreen.kt` — CameraX-Preview + ML Kit Barcode (EAN-13/8, UPC-A/E), Permission-Flow.
- `SettingsScreen.kt` — Settings-Overlay/Rahmen: Header, Diagnose-Karte, Navigation zu Unterkarten (inkl. Eintrag „APP-UPDATE“ → `UpdateCard`), Batterie-/HyperOS-Hinweise, „Alles löschen", „Chats löschen".
- `UpdateUi.kt` — `UpdateCard` (Einstellungen: Version, Update suchen/herunterladen/installieren, Fortschritt, Freigabe-Hinweis) und `UpdateBanner` (Today-Hinweis bei neuer Version).
- `SettingsCore2.kt` — AI-Verbindung (Key/Base/Modell, Presets, Test, Reset), Darstellung (System/Hell/Dunkel), Datenschutz-Zusammenfassung, Hilfe/Über, persönliche Ziele, Erinnerungen-Zeiten/Planer.
- `SettingsExtras.kt` — LiftOff/Watched Folder, Health-Connect-Export-Schalter, Erinnerungen-Karte (Zeiten, Wasserintervall, geplante Mahlzeit, Training-Wochentage).
- `SettingsBackup.kt` — Backup/Restore-Karten (JSON, `.hcb`, Passwort, Auto-Backup, Backup jetzt), CSV-/Rezept-Export/Import, Restore-Dialoge (Merge/Replace, Passwortabfrage).
- `Onboarding.kt` — Intro, Health-Connect-Verbindung, AI-Key-Status/Helfer, Profil/Wasserziel, HyperOS-/Akku-Hinweis, „Los geht's".
- `GoalsCard.kt`, `Theme.kt`, `Components.kt` — s. o.

### res/
- `res/xml/shortcuts.xml` — 5 App-Shortcuts (`log_food`, `weekly_plan`, `log_water`, `log_label`, `ask_coach`).
- `res/xml/health_widget_info.xml` — AppWidget-Provider-Info (Mindestgröße, Preview, Update-Periode).
- `res/xml/file_paths.xml` — FileProvider-Pfade: `cache-path` für `photos/` (Kamera-Temp-Dateien) und `files-path` für `updates/` (heruntergeladene Update-APK).
- `res/values/strings*.xml` (19 Dateien, Englisch) — siehe Abschnitt 14.
- `res/values-de/strings*.xml` (19 Dateien, Deutsch) — identische Keys.
- `res/values/colors.xml` (+ `res/values-night/colors.xml` für die Widget-Farben im Dunkelmodus), `res/values/styles.xml` — nur Englisch-Basis (Farben, Theme `Theme.HealthCoach`); in `values-de` nicht vorhanden.
- `res/drawable/ic_shortcut_{coach,food,plan,scan}.xml`, `ic_tile_water.xml`, `ic_launcher_foreground.xml`, `mipmap-anydpi-v26/ic_launcher*.xml` — Icons.

### Test (`app/src/test/java/com/example/healthcoach/`)
85 Testklassen (Details in Abschnitt 15; die vollständige Liste steht in den Test-XML-Berichten): `ai/` (AiActionsFutureTest, AiActionsTest, CoachAccessTest, AiActionsV2Test, AiEstimateTest, CoachEstimateTest, CoachFixesTest, CoachPhase1Test, CoachReportPromptTest, CoachRetryTest, CoachTagsTest, CoachV2Test); `data/` (AdaptiveTargetsTest, AiConfigTest, AppUpdateTest, AutoBackupTest, BackupCryptoTest, BackupTest, BackupV13Test, CsvImportTest, CsvImporterTest, CsvTextTest, DataSafetyTest, DishesTest, EnergyProfileTest, ExerciseStatsTest, FastingStatsTest, FileUtilTest, FoodCsvImporterTest, FoodLookupTest, FoodSuggestionsTest, HealthCalcTest, LiveWorkoutLogicTest, MealPlanTest, MealsTest, MigrationSchemaTest, MigrationTest, NutrientBalanceTest, NutritionEstimateTest, NutritionStatsTest, OpenFoodFactsTest, PendingFoodStoreTest, PortionsTest, ProactiveTest, QuickCommandTest, RecipeTextTest, RegressionPolishTest, ReportFilterTest, SharedImportTest, WeeklyRecapTest, WeeklyReviewTest, WeightTrendTest, WorkoutParseTest, WorkoutSetsRepoTest, WorkoutSetsTest, WorkoutStatsTest); `notify/` (PendingFoodNotifyTest, ProactiveNotifyTest, RemindersTest); `sync/HealthSyncMergeTest`; `ui/` (InsightsGoalTest, NutritionMathTest, RichTextLinksTest, RichTextTest, SleepFreshnessTest); Root: `MainViewModelActionLogTest`, `MainViewModelPendingTest`, `MainViewModelQuickCommandTest`, `MainViewModelUpdateTest`, `MainViewModelWiringTest`, `StringParityTest`, `TargetsReadTest`.

---

## 3) ARCHITEKTUR & DATENFLUSS

- **Muster:** Single-Activity-Compose-App (MVVM, ohne Hilt/DI, ohne Navigation-Bibliothek). `MainActivity` hält `MainViewModel` (AndroidViewModel). Navigation = Integer-Tab-Index (0 Today, 1 Nutrition, 2 Training, 3 Health, 4 Coach), Settings = Overlay-Seite, MealPlan = Vollbild-Overlay (`planOpen`), Chat-Threads/Untertabs intern per State.
- **UI → ViewModel → Repo/DAO:** Screens collecten `StateFlow`s (`.collectAsStateWithLifecycle()`) und rufen ViewModel-Funktionen. `MainViewModel` hält Room-Flows (`dao.*Flow(...).state(...)`) und Tokens-Zustände.
- **Schreibpfad:** Food/Water laufen über `Repo.addFood/updateFood/deleteFood/addWater/undoWater` → Room + optional Health-Connect-Export (`HcExport`) + `HealthWidget.updateAll`. KI-Food läuft über `Repo.addMatches` (Dish-Gruppierung, `FoodLookup.remember`, HC-Export je Zutat). Andere Entitäten (Gewicht, Training, Fasten, Plan, Einstellungen) schreibt das ViewModel direkt via DAO/Tokens.
- **Datenquellen:**
  - **Room** (lokal, einzige Wahrheit für App-Daten).
  - **Health Connect** (`HealthConnectSource`, lesend; `HcExport`, schreibend für Nutrition/Hydration/Exercise-Workouts).
  - **Open Food Facts** (Barcode + Namenssuche, `OpenFoodFacts`), **Händler-/Webseiten** (Scraping in `FoodLookup`), **Produkt-Cache** (`product_cache`), lokale Historie.
  - **AI-Provider** (OpenAI-kompatible Chat-Completions-API; Default Gemini-Endpoint `https://generativelanguage.googleapis.com/v1beta/openai`, Modell `gemini-2.5-flash`; Key/URL/Modell aus `local.properties` oder in-app Settings).
  - **LiftOff-Import** über Share-Target, CSV-Datei oder SAF-Watched-Folder; **Food-CSV-Import** (Cronometer „Daily Nutrition“, eigener Export, andere Apps) über Einstellungen, Share-Target oder Watched Folder; kein LiftOff-/Cronometer-API-Sync.
  - **Widget (Glance)**, **Quick-Settings-Tile**, **AlarmManager-Reminders**, **WorkManager** (Sync stündlich, WatchFolder 15 min, AutoBackup täglich, Widget-Update stündlich).
  - Keine eigene Cloud, kein Strava-/Withings-OAuth (nur Legacy-Reste, s. Abschnitt 16).
- **Hintergrund:** `HealthApp.onCreate` plant stündlichen Sync (`SyncManager.schedule`), Widget-Update, `Reminders.reschedule` und (falls `watch_folder` gesetzt) `WatchFolder.schedule`. `BootReceiver` plant nach Boot/Update/Zeit-/Zeitzonenänderung neu.
- **Threading:** Room-Suspend-Calls über `viewModelScope`/`Dispatchers.IO`; Health-Connect-Reads parallel via `coroutineScope { async … }` mit Semaphore(6); Netzwerk via OkHttp (blockierend in `runInterruptible`/IO).

---

## 4) BUILD & MANIFEST

### Plugins
- `com.android.application` 8.7.3
- `org.jetbrains.kotlin.android` 2.0.21
- `org.jetbrains.kotlin.plugin.compose` 2.0.21
- `com.google.devtools.ksp` 2.0.21-1.0.28
- Kotlinx-Serialization-JSON wird als Library genutzt (kein eigenes Serialization-Plugin in `plugins`).

### Dependencies (`app/build.gradle.kts`)
| Artefakt | Version |
|---|---|
| androidx.core:core-ktx | 1.15.0 |
| androidx.documentfile:documentfile | 1.0.1 |
| androidx.activity:activity-compose | 1.9.3 |
| androidx.lifecycle:lifecycle-runtime-compose | 2.8.7 |
| androidx.lifecycle:lifecycle-viewmodel-compose | 2.8.7 |
| androidx.compose:compose-bom | 2024.10.01 (platform) |
| androidx.compose.ui:ui, material3, material-icons-extended | BOM-verwaltet |
| androidx.room:room-runtime / room-ktx / room-compiler (ksp) | 2.6.1 |
| androidx.work:work-runtime-ktx | 2.9.1 |
| androidx.health.connect:connect-client | 1.1.0-alpha10 |
| androidx.security:security-crypto | 1.1.0-alpha06 |
| com.squareup.okhttp3:okhttp | 4.12.0 |
| org.jetbrains.kotlinx:kotlinx-serialization-json | 1.7.3 |
| org.jetbrains.kotlinx:kotlinx-coroutines-android | 1.9.0 |
| com.tom-roush:pdfbox-android | 2.0.27.0 |
| androidx.glance:glance-appwidget | 1.1.1 |
| androidx.camera:camera-core / camera-camera2 / camera-lifecycle / camera-view | 1.4.1 |
| com.google.guava:guava | 31.1-android |
| com.google.mlkit:barcode-scanning | 17.3.0 |
| Tests: junit / robolectric / androidx.test:core / room-testing / coroutines-test | 4.13.2 / 4.14.1 / 1.6.1 / 2.6.1 / 1.9.0 |

Weitere Build-Details: `buildFeatures { buildConfig = true; compose = true }`, Java 17, Packaging-Excludes für META-INF; Release-Signing optional aus Env `HC_KEYSTORE`, `HC_KEYSTORE_PASSWORD`, `HC_KEY_ALIAS`, `HC_KEY_PASSWORD` (sonst unsigned).

### `local.properties`-Keys (nur Namen)
`AI_API_KEY` (erforderlich für KI), `AI_BASE_URL` (Default Gemini-OpenAI-Endpoint), `AI_MODEL` (Default `gemini-2.5-flash`), `STRAVA_CLIENT_ID`, `STRAVA_CLIENT_SECRET`, `WITHINGS_CLIENT_ID`, `WITHINGS_CLIENT_SECRET` (Legacy, in BuildConfig geschrieben, aber im aktuellen Code nicht verwendet), sowie `sdk.dir` (Android Studio). `local.properties` wird in `app/build.gradle.kts` gelesen und als `BuildConfig.*` eingebettet.

### Manifest (`AndroidManifest.xml`)
- **Permissions:** `INTERNET`, `ACCESS_NETWORK_STATE`, `RECEIVE_BOOT_COMPLETED`, `SCHEDULE_EXACT_ALARM`, `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`, `CAMERA`, `POST_NOTIFICATIONS`, `REQUEST_INSTALL_PACKAGES` (In-App-Update-Installer); Health Connect: `READ_SLEEP`, `READ_HEART_RATE`, `READ_STEPS`, `READ_TOTAL_CALORIES_BURNED`, `READ_EXERCISE`, `READ_WEIGHT`, `READ_BODY_FAT`, `READ_HEART_RATE_VARIABILITY`, `READ_OXYGEN_SATURATION`, `READ_RESPIRATORY_RATE`, `READ_RESTING_HEART_RATE`, `READ_DISTANCE`, `READ_HEALTH_DATA_IN_BACKGROUND`, `WRITE_NUTRITION`, `WRITE_HYDRATION`, `WRITE_EXERCISE` (jeweils `android.permission.health.*`).
- **Application:** `.HealthApp`, `allowBackup=false`, `usesCleartextTraffic=false`, Theme `@style/Theme.HealthCoach`, `android:label` etc.; `<queries>` für Speech-Recognition (`android.speech.action.RECOGNIZE_SPEECH`) und Health-Connect-Paket `com.google.android.apps.healthdata`.
- **MainActivity** (`exported=true`, launcher): MAIN/LAUNCHER; `androidx.health.ACTION_SHOW_PERMISSIONS_RATIONALE`; SEND mit `text/plain`, `text/*`, `application/json`, `text/csv`, `application/csv`, `application/vnd.ms-excel`, `application/octet-stream`; Meta-Data `android.app.shortcuts` → `@xml/shortcuts`; `launchMode`/Orientation aus Manifest (Standard).
- **Activity-Alias** `ViewPermissionUsageActivity` (Health-Connect-Berechtigungsbegründung), `VIEW_PERMISSION_USAGE`.
- **FileProvider** `${applicationId}.fileprovider`, `file_paths.xml` (`cache-path` `photos/`, `files-path` `updates/`).
- **Receiver:** `.notify.RestTimerReceiver` (Skip/End), `.notify.ReminderAlarmReceiver` (Alarm-Fire), `.notify.ReminderActionReceiver` (Snooze/Skip/Log-Snack), `.notify.FastGoalReceiver`, `.notify.BootReceiver` (`BOOT_COMPLETED`, `MY_PACKAGE_REPLACED`, `TIME_SET`, `TIMEZONE_CHANGED`), `.widget.HealthWidgetReceiver` (`APPWIDGET_UPDATE`, Meta-Data `health_widget_info`).
- **Service:** `.tile.WaterTileService`, Permission `BIND_QUICK_SETTINGS_TILE`, Intent-Filter `android.service.quicksettings.action.QS_TILE`.
- **Shortcuts (`res/xml/shortcuts.xml`):** `log_food` (Tab 1, Action `add_food`), `weekly_plan` (Tab 1, Action `plan`), `log_water` (Tab 1, Action `water`), `log_label` (Tab 1, Action `label`), `ask_coach` (Tab 4, Persona `general`).
- Kein Foreground-Service, kein `SEND_MULTIPLE`, kein `READ_MEDIA_IMAGES` (Galerie über `PickVisualMedia`).

---

## 5) DATENBANK (Room)

**Version 16**, 19 Entities, `exportSchema = true` (Schemata `app/schemas/com.example.healthcoach.data.AppDb/14.json`, `15.json`, `16.json`; v2–v13 werden in `MigrationSchemaTest` aus v2-DDL + Migrations-SQL nachgebaut). Alle Felder außer explizit `?`-Nullable sind `NOT NULL`. Migrationsliste: **1→2 … 14→15, 15→16** (15 Schritte, `MIGRATION_1_2` … `MIGRATION_15_16`; `MIGRATION_1_2` rebuildet die fünf v2-Basis-Tabellen aus der v1-DB und kopiert alle vorhandenen Spalten, Details 1q; Indizes auf food(date,dishId), dish(date), water(date), chat(threadId), chat_thread(context), workout(date,startTs), workout_set(workoutId), report(weekStart,kind), meal_plan(date), shopping_item(done), portion(foodKey), product_cache(lastUsedTs), measurement(date)); **kein destruktiver Fallback** (`AppDb.get()` nutzt `addMigrations(*AppDb.MIGRATIONS)`). Room-Schema-Validierung für v2–v15 durch `MigrationSchemaTest` (14 Tests) und für v1 durch `MigrationV1Test` (2 Tests).

### Entities (Tabelle: Felder)
- **daily** (PK `date` String): `steps` Long=0, `kcalBurned` Double=0.0, `avgHr` Long=0, `minHr` Long=0, `maxHr` Long=0, `sleepMin` Long=0, `deepMin` Long=0, `remMin` Long=0, `lightMin` Long=0, `awakeMin` Long=0, `hrvMs` Double=0.0, `spo2` Double=0.0, `respRate` Double=0.0, `restingHr` Long=0.
- **body** (PK `ts` Long): `weightKg` Double?, `fatPct` Double?, `muscleKg` Double? (alle nullable), `source` String="manual".
- **workout** (PK `id` Long, keine AutoGenerate): `date` String, `startTs` Long, `name` String, `type` String, `durationMin` Int, `distanceKm` Double, `kcal` Double, `avgHr` Double, `description` String, `source` String="manual", `hcId` String? (nullable).
- **workout_set** (PK `id` Long autoGenerate=true): `workoutId` Long, `exercise` String, `exerciseIndex` Int (0-basiert), `setIndex` Int (0-basiert), `weightKg` Double=0.0, `reps` Int=0; Index `index_workout_set_workoutId` auf `workoutId`.
- **food** (PK `id` Long autoGenerate=0): `date` String, `text` String, `kcal` Int, `protein` Int, `carbs` Int, `fat` Int, `meal` String="snack", `fiber` Int=0, `sugar` Int=0, `sodium` Int=0, `hcId` String? (nullable), `grams` Int=0, `planned` Boolean=false, `dishId` Long=0.
- **dish** (PK `id` Long autoGenerate=0): `date` String, `meal` String, `name` String, `grams` Int=0, `createdTs` Long=0, `recipe` String="".
- **chat** (PK `id` Long autoGenerate=0): `role` String, `content` String, `ts` Long, `context` String="general", `threadId` Long=0, `imagePath` String?.
- **chat_thread** (PK `id` Long autoGenerate=0): `title` String, `createdTs` Long, `context` String.
- **water** (PK `id` Long autoGenerate=0): `date` String, `amountMl` Int, `ts` Long, `hcId` String?.
- **report** (PK `id` Long autoGenerate=0): `weekStart` String, `createdTs` Long, `text` String, `kind` String="weekly".
- **routine** (PK `id` Long autoGenerate=0): `name` String, `createdTs` Long, `items` String.
- **custom_food** (PK `id` Long autoGenerate=0): `name` String, `kcal` Int, `protein` Int, `carbs` Int, `fat` Int, `fiber` Int=0, `favorite` Boolean=true.
- **meal_template** (PK `id` Long autoGenerate=0): `name` String, `meal` String, `items` String (Zeilen `name|kcal|protein|carbs|fat|fiber`).
- **portion** (PK `id` Long autoGenerate=0): `foodKey` String, `label` String, `grams` Int.
- **meal_plan** (PK `id` Long autoGenerate=0): `date` String, `meal` String, `name` String, `servingsX100` Int=100, `kcal` Int, `protein` Int, `carbs` Int, `fat` Int, `fiber` Int=0, `grams` Int=0, `recipe` String="", `ingredients` String="".
- **shopping_item** (PK `id` Long autoGenerate=0): `name` String, `amount` String="", `done` Boolean=false, `createdTs` Long=0, `fromPlan` Boolean=false.
- **product_cache** (PK `id` Long autoGenerate=0): `name` String, `brand` String="", `store` String="", `source` String="", `kcal100` Double, `protein100` Double, `carbs100` Double, `fat100` Double, `fiber100` Double=0.0, `sugar100` Double=0.0, `sodium100` Double=0.0, `servingG` Int=0, `lastUsedTs` Long=0.
- **measurement** (PK `id` Long autoGenerate=0): `date` String, `ts` Long, `waistCm` Double=0.0, `hipCm` Double=0.0, `chestCm` Double=0.0, `neckCm` Double=0.0, `armCm` Double=0.0.
- **fast** (PK `id` Long autoGenerate=0): `startTs` Long, `endTs` Long? (nullable), `goalMin` Int=960.

### Migrationen (SQL-Kurzfassung)
- **2→3:** `food ADD COLUMN meal TEXT NOT NULL DEFAULT 'snack'`; `chat ADD COLUMN context TEXT NOT NULL DEFAULT 'general'`.
- **3→4:** `food ADD COLUMN hcId TEXT`; Tabellen `water` und `report` neu.
- **4→5:** `food ADD COLUMN fiber INTEGER NOT NULL DEFAULT 0`; Tabellen `custom_food`, `meal_template` neu.
- **5→6:** Tabelle `chat_thread` neu; `chat` + `threadId INTEGER NOT NULL DEFAULT 0`, + `imagePath TEXT`; pro vorhandenem `context` Thread `'Earlier chat'` anlegen und `chat.threadId` zuordnen.
- **6→7:** `report ADD COLUMN kind TEXT NOT NULL DEFAULT 'weekly'`; Tabelle `routine` neu.
- **7→8:** `food ADD COLUMN sugar INTEGER NOT NULL DEFAULT 0`, `sodium INTEGER NOT NULL DEFAULT 0`.
- **8→9:** Tabelle `fast` neu.
- **9→10:** `food ADD COLUMN grams INTEGER NOT NULL DEFAULT 0`, `planned INTEGER NOT NULL DEFAULT 0`; Tabelle `portion` neu.
- **10→11:** `daily` + `hrvMs REAL`, `spo2 REAL`, `respRate REAL` (je DEFAULT 0), `restingHr INTEGER NOT NULL DEFAULT 0`; Tabellen `meal_plan`, `shopping_item`, `product_cache` neu.
- **11→12:** Tabelle `dish` neu; `food ADD COLUMN dishId INTEGER NOT NULL DEFAULT 0`.
- **12→13:** Tabelle `measurement` neu.
- Indizes ab v14 über `MIGRATION_13_14` (alle `CREATE INDEX IF NOT EXISTS`, idempotent) und Entity-Annotationen; `MIGRATION_14_15`: `ALTER TABLE workout ADD COLUMN hcId TEXT`; `MIGRATION_15_16`: `ALTER TABLE body ADD COLUMN source TEXT NOT NULL DEFAULT 'manual'`, Tabelle `workout_set` + Index `index_workout_set_workoutId`; `MIGRATION_1_2` (in 1q ergänzt): rebuildet `daily`, `body`, `workout`, `food`, `chat` in v2-Form und kopiert jede vorhandene Spalte, fehlende Tabellen/Spalten bekommen Defaults. `AppDb.get()` nutzt Singleton mit `Room.databaseBuilder(...).addMigrations(*AppDb.MIGRATIONS)` (1→2 … 15→16), **ohne** destruktiven Fallback.

### DAO-Methoden (`HealthDao`, Signatur + Zweck)
```kotlin
// Daily/Body/Workout
suspend fun upsertDaily(d: Daily)                      // REPLACE
suspend fun upsertBody(l: List<Body>)                  // REPLACE
suspend fun upsertWorkouts(l: List<Workout>)           // REPLACE
suspend fun addFood(f: Food): Long
suspend fun addFoods(l: List<Food>)
suspend fun addChat(c: Chat): Long
suspend fun updateFood(f: Food)
suspend fun foodById(id: Long): Food?
suspend fun deleteFood(id: Long)
suspend fun setFoodHcId(id: Long, hc: String?)
suspend fun deleteWorkout(id: Long)
suspend fun workoutById(id: Long): Workout?
fun recentFoods(): Flow<List<Food>>                    // letzte 8, ungeplant, DISTINCT nach text
fun foodDays(from: String): Flow<List<String>>         // Tage mit ungeplantem Food (Streak)
suspend fun dedupeWorkouts()                           // löscht health_connect-Workouts mit strava-Workout ±15 min (Legacy, scheinbar ungenutzt)
fun dailyFlow(from: String): Flow<List<Daily>>         // DESC
suspend fun dailySince(from: String): List<Daily>      // ASC
fun dailyWindow(from: String): Flow<List<Daily>>       // DESC
fun bodyFlow(): Flow<List<Body>>                       // DESC LIMIT 200
suspend fun bodySince(from: Long): List<Body>          // ASC
fun workoutsFlow(from: String): Flow<List<Workout>>    // DESC
suspend fun workoutsSince(from: String): List<Workout> // ASC
// Messungen
suspend fun addMeasurement(m: Measurement): Long
fun measurements(): Flow<List<Measurement>>            // DESC
suspend fun allMeasurements(): List<Measurement>
suspend fun deleteMeasurement(id: Long)
suspend fun restoreMeasurements(l: List<Measurement>)  // REPLACE
// Dishes
suspend fun addDish(d: Dish): Long
suspend fun updateDish(d: Dish)
suspend fun dishById(id: Long): Dish?
fun dishesOn(d: String): Flow<List<Dish>>
suspend fun deleteDish(id: Long)
suspend fun allDishes(): List<Dish>
suspend fun restoreDishes(l: List<Dish>)               // REPLACE
suspend fun foodsOfDish(id: Long): List<Food>
// Food/Water-Flows
fun foodOn(d: String): Flow<List<Food>>
suspend fun foodOnList(d: String): List<Food>
suspend fun foodSince(from: String): List<Food>
fun foodSinceFlow(from: String): Flow<List<Food>>
fun waterSinceFlow(from: String): Flow<List<WaterEntry>>
fun addWater(w: WaterEntry): Long
suspend fun setWaterHcId(id: Long, hc: String?)
fun waterTotal(d: String): Flow<Int>
suspend fun waterTotalNow(d: String): Int
suspend fun waterSince(from: String): List<WaterEntry>
suspend fun lastWater(d: String): WaterEntry?
suspend fun deleteWater(id: Long)
// Reports
suspend fun addReport(r: Report)
fun reports(): Flow<List<Report>>                      // createdTs DESC
suspend fun deleteReport(id: Long)
suspend fun deleteReportByDay(kind: String, start: String)
// Chat/Threads
fun chatFlow(thread: Long): Flow<List<Chat>>
suspend fun recentChat(thread: Long, n: Int): List<Chat>
suspend fun setChatText(id: Long, text: String)
suspend fun deleteChatsFrom(thread: Long, fromId: Long)
suspend fun deleteChatsAfter(thread: Long, afterId: Long)
suspend fun deleteChatsOf(thread: Long)
suspend fun imagePathsOf(thread: Long): List<String>
suspend fun addThread(t: ChatThread): Long
fun threads(ctx: String): Flow<List<ChatThread>>
suspend fun threadsNow(ctx: String): List<ChatThread>
suspend fun threadById(id: Long): ChatThread?
suspend fun renameThread(id: Long, title: String)
suspend fun deleteThread(id: Long)
suspend fun clearThreads()
suspend fun deleteChat(id: Long)
suspend fun clearChat()
// Custom Foods / Templates
suspend fun addCustom(c: CustomFood): Long
suspend fun restoreCustom(l: List<CustomFood>)
fun customFoods(): Flow<List<CustomFood>>
suspend fun customFoodsNow(): List<CustomFood>
suspend fun deleteCustom(id: Long)
suspend fun setCustomFavorite(id: Long, fav: Boolean)
suspend fun addTemplate(t: MealTemplate): Long
suspend fun restoreTemplates(l: List<MealTemplate>)
fun templates(): Flow<List<MealTemplate>>
suspend fun deleteTemplate(id: Long)
// Routinen
suspend fun csvWorkoutIds(): List<Long>
suspend fun addRoutine(r: Routine): Long
suspend fun restoreRoutines(l: List<Routine>)
fun routines(): Flow<List<Routine>>
suspend fun allRoutines(): List<Routine>
suspend fun deleteRoutine(id: Long)
suspend fun updateRoutine(id: Long, name: String, items: String)
// Fasten
suspend fun addFast(f: Fast): Long
fun activeFast(): Flow<Fast?>
suspend fun activeFastNow(): Fast?
fun fastHistory(): Flow<List<Fast>>                    // beendete, LIMIT 100
suspend fun endFast(id: Long, endTs: Long)
suspend fun deleteFast(id: Long)
suspend fun allFasts(): List<Fast>
suspend fun restoreFasts(l: List<Fast>)
// Portionen
suspend fun addPortion(p: Portion): Long
suspend fun restorePortions(l: List<Portion>)
fun portions(): Flow<List<Portion>>
suspend fun allPortions(): List<Portion>
suspend fun deletePortion(id: Long)
// Meal Plan / Shopping
suspend fun addPlan(p: PlanEntry): Long
fun planBetween(from: String, to: String): Flow<List<PlanEntry>>
suspend fun allPlan(): List<PlanEntry>
suspend fun deletePlan(id: Long)
suspend fun deletePlanBetween(from: String, to: String)
suspend fun restorePlan(l: List<PlanEntry>)
suspend fun addShopping(s: ShoppingItem): Long
suspend fun upsertShopping(s: ShoppingItem)
fun shopping(): Flow<List<ShoppingItem>>
suspend fun allShopping(): List<ShoppingItem>
suspend fun setShoppingDone(id: Long, done: Boolean)
suspend fun deleteShopping(id: Long)
suspend fun clearDoneShopping()
suspend fun clearPlanShopping()
suspend fun restoreShopping(l: List<ShoppingItem>)
// Product Cache
suspend fun addCachedProduct(p: CachedProduct): Long
suspend fun restoreCachedProducts(l: List<CachedProduct>)
suspend fun allCachedProducts(): List<CachedProduct>   // lastUsedTs DESC
fun cachedProducts(): Flow<List<CachedProduct>>
// Backup-All-Abfragen + Restores (REPLACE)
suspend fun allDaily/allBody/allWorkoutsList/allFood/allWater/allReports/allCustom/allTemplates/
    allChats/allThreads(): List<…>
suspend fun restoreThreads/restoreChats/restoreDaily/restoreFood/restoreWater/restoreReports(l)
```
**In v1.5 behoben** (Details 1b): `fallbackToDestructiveMigration()` ersetzt durch `fallbackToDestructiveMigrationFrom(1)` (in 1q durch `MIGRATION_1_2` und Entfernen jedes destruktiven Fallbacks abgelöst); `exportSchema = true` + `14.json`; `MIGRATION_13_14` + Index-Tests; `dedupeWorkouts()` entfernt; `hcId` für Food/Wasser in Backup/Restore.

---

## 6) VIEWMODEL (`MainViewModel`, 1716 Zeilen)

Konstruktor: `AndroidViewModel(application)`; hält `dao = AppDb.get(ctx).dao()`, `tokens = Tokens(ctx)`, `hc = HealthConnectSource(ctx, dao)`, `coach = Coach(ctx)`.

### StateFlows / States (öffentlich)
- **Daten-Flows aus Room:** `daily` (ab heute−89 Tage, DESC), `body` (letzte 200), `allWorkouts` (alle, DESC), `measurements`, `food` (heutiger Tag, wechselt mit `todayKey`), `weekFood`/`weekWater` (ab heute−6), `todayWater`, `statsFood`/`statsWater` (ab heute−29), `selectedDate: MutableStateFlow<LocalDate>` (Default heute, clamp auf ≤ heute), `dayFood`/`dayDishes`/`water` (bezogen auf `selectedDate`), `recentFoods`, `streak` (Streak aus 60 Tagen Food-Tagen), `reports`, `customFoods`, `templates`, `portions`, `routines`, `activeFast`, `fastHistory`.
- **Ziele/Settings:** `targets: StateFlow<Targets>` (t_kcal/P/C/F; fiber 30, sugar 50, sodium 2300 als Defaults), `targetsToday` (Protein-Ziel an Trainingstagen erhöht via `Targets.forTrainingDay`), `waterGoal` (Default 3000, 500–10000), `stepGoal` (10000, 1000–50000), `sleepGoal` (480 min, 300–720), `heightCm` (100–250, nullable), `workoutGoal` (3/Woche, 1–14), `weightGoal` (Dezitonnen-intern: Tokens `weight_goal` /10, 300–4000), `fastGoalMin` (960, 600–1380), `lastMeal` (Tokens `last_meal`, sonst tageszeitbasiert), `themeMode` (`system|light|dark`), `onboarded` (Bool aus Long).
- **UI-Steuerung:** `dataEpoch` (Reload-Trigger), `pendingTab: Int?`, `openPhoto` (Widget/Shortcut öffnet Foto-Auswahl), `pendingAction: String?` (`label|water|add_food|plan`), `planOpen`, `planWeekStart` (Montag), `planEntries` (Woche), `shopping`, `pendingItems: List<FoodMatch>?` (KI-Bestätigungskarte; bei Start/`onResumed` aus `PendingFoodStore` geladen, jede Bearbeitung wird gespeichert, Bestätigen/Verwerfen/Neuer-Send/Restore/Wipe leeren Karte + Queue), `pendingActions: List<PendingAiAction>?` (zurückgehaltene destruktive KI-Aktionen; Start/Resume aus `PendingAiActionStore`, Bestätigen/Verwerfen/Senden/Foto/Voice/Restore/Wipe leeren), `messages: MutableSharedFlow<String>` (Snackbar, buffer 8), `busy: String?` (Overlay-Text), `scanned: Product?`, `restoreNeedsPassword`, `backupFolder`, `backupPasswordSet`, `lastBackupMs`, `autoBackup`.
- **Sync:** `syncing`, `syncStep`, `status` (String aus `last_sync`), `lastSyncMs`, `connections: Connections` (`hcAvailable, hc, hcExercise, hcBody, hcBg, error`), `hcAvailable` etc.
- **Coach/Chat:** `coachContext` (`general|nutrition|training|health`), `activeThread: Long`, `threads` (Flow je Persona), `chat` (Flow je Thread), `streaming: String?` (Partieller Text), `chatStyles: Map<Persona,String>`, `thinking: Bool`, `briefing` (nur wenn `briefing_date == heute`), `briefingLoading`, `reportLoading`, `briefingError`.
- **AI/Rezepte:** `aiSettings: StateFlow<AiSettings>`, `aiTesting`, `aiTestResult`, `recipeDraft`, `recipeLoading`, `recipeError`, `recipeInput`, `recipes: MutableStateFlow<List<SavedRecipe>>`.
- **Profil:** `profile: String` (Tokens `profile`).

### Öffentliche Funktionen (Name — Zweck/Seiteneffekte)
- **UI/Steuerung:** `say(m)` (Snackbar), `saveThemeMode`, `rememberMeal`, `completeOnboarding`/`resetOnboarding` (Tokens `onboarded`), `requestTab`/`consumeTab`, `requestPhoto`/`consumePhoto`, `requestAction`/`consumeAction`, `onResumed()` (ruft `refreshToday()`, lädt Pending-Food- und Pending-Action-Queue nach und startet `ChatImageCleanup`), `refreshToday(now)` (setzt `todayKey` auf den neuen Tag; zieht `selectedDate` nur nach, wenn der Nutzer auf „heute" stand; blendet ein Briefing mit altem Datum aus; rollt `planWeekStart` nur, wenn der Nutzer auf der gerade beendeten Woche stand), `saveProfile`.
- **AI-Settings:** `saveAiSettings(key, baseUrl, model)`, `resetAiSettings()`, `testAi(key, baseUrl, model)` (Test mit Draft-Werten, Ergebnis in `aiTestResult`).
- **Ziele:** `saveWaterGoal`, `saveStepGoal`, `saveSleepGoal`, `saveHeight`, `saveWorkoutGoal`, `saveWeightGoal`, `saveTargets(kcal, protein, carbs, fat, fiber, sugar, sodium)`.
- **Sync:** `refreshConnections()` (Health-Connect-Status/Permissions), `syncIfStale()`, `sync()` (manueller Sync, setzt `syncing`/`status`; `SyncManager.syncAll`), implizit stündlicher Worker.
- **Training-/Food-Import:** `importWorkoutsCsv(uri)`, `importFoodCsv(uri)`, `importSharedText(text)`, `importSharedUri(uri)` (Share-Target; MIME/Ext-basiert).
- **Coach-Chat:** `setCoachContext(c)`, `selectThread(id)`, `newChat()`, `renameThread`, `deleteThread` (löscht Thread + Chats + Memory-Key; Foto-Dateien über `imagePathsOf`), `setStyle(ctxId, style)`, `send(text, meal?, image?, file?, dateOverride?)` (speichert User-Nachricht + Foto/Dokument-Extraktion, startet Job, streamt, führt Tags aus; `onItems` legt Food-Treffer in Karte + `PendingFoodStore`), `stopReply()` (cancelt Job), `retry(...)`, `editMessage(m, newText)` (kürzt alles ab Nachricht, löscht Memory), `regenerate(m)`, `deleteMessage(m)` (löscht ab Nachricht), `clearChat()`.
- **Briefing/Reports:** `loadBriefing()` (nur general, speichert `briefing_text`/`briefing_date`), `generateReport(monthly=false)` (weekly/monthly via Coach, speichert `Report` mit kind, löscht ggf. Tagesreport via `deleteReportByDay`), `deleteReport(id)`.
- **Nutrition:** `shiftDay(delta)`, `selectDate(d)`, `goToToday()`, `addFood(...)`, `quickAdd(f)`, `updateFood(f)`, `setFoodPlanned(f, planned)`, `deleteFood(f)`, `restoreFood(f)` (Undo), `copyMeal(entries, toMeal)`, `copyYesterday()`, `copyMeal`-Kopien mit Dishes, `logPhoto(uri, meal?)` (ImageUtil.saveJpeg → Coach.ask mit Bild → pendingItems + PendingFoodStore), `lookupBarcode(code)` (OFF), `dismissScan()`, `isOnline()`, `searchFoods(q)`, `readLabel(uri)` (Foto → `scanned`; temporäre Datei wird im `finally` gelöscht), `lastGrams(key)`/`rememberGrams(key, g)`, `savePortion`/`deletePortion`, `voiceLog(text)` (Dietitian-Prompt, `onItems` → Karte + `PendingFoodStore`, nichts wird direkt gespeichert), `importRecipe(input)` (URL/Text → Coach.recipeFromText), `saveRecipeDraft(d)`, `clearRecipeDraft()`, `saveRecipeFull(...)`, `logRecipe(r, portions, meal, planned)`, `deleteRecipe(r)`, `askCoachIdea(date)` (setzt Prompt-Idee in Nutrition-Chat).
- **Fasten:** `startFast()` (legt Fast an + FastReminder), `endFast()` (endTs + Cancel), `setFastGoal(min)`, `deleteFast(f)`.
- **Wasser:** `addWater(ml)` (auf `selectedDate`), `addWaterToday(ml)`, `undoWater()` (letzten Eintrag des Tages via `Repo.undoWater`).
- **Wochenplan:** `openPlan()`, `closePlan()`, `shiftPlanWeek(delta)`, `planWeekToday()`, `addPlanFromRecipe`, `addPlanEntry`, `deletePlanEntry`, `clearPlanWeek`, `copyPreviousPlanWeek`, `planEntryEaten` (verschiebt geplanten Eintrag als gegessen in Food), `updatePlanServings`, `autoFillPlanWeek` (aus Rezepten), `toggleShopping`, `addShoppingItem`, `deleteShoppingItem`, `clearDoneShopping`, `clearPlanShopping`, `fillShoppingFromPlan`.
- **KI-Bestätigung:** `setPending`/`clearPending`/`loadPendingFromStore` halten `pendingItems` und `PendingFoodStore` synchron; `pendingItemGrams(index, grams)` (skaliert Nährwerte via `FoodLookup.recalc`), `pendingItemChoose(index, candidate)`, `pendingItemRemove(index)` aktualisieren beides, `confirmPendingItems()` leert Queue + Karte und speichert `Repo.addMatches` (Rückmeldung über plurale Ressourcen `ai_items_logged*`/`ai_items_planned*`, auch für 1 Produkt/Gericht/Eintrag), `dismissPendingItems()` leert beides; `confirmPendingActions()` führt die gesammelten destruktiven Tags mit `confirmSensitive = true` aus und aktualisiert das Action-Log, `dismissPendingActions()` leert beides. `pendingReadyText()` nutzt `dish_ingredients_count` kombiniert mit `data_coach_dishes_ready` bzw. `data_coach_items_ready`.
- **Dishes:** `saveDish`, `updateDish`, `deleteDish`, `setDishPlanned`, `logDishAgain(dish, date, meal, portions)`, `saveDishAsRecipe`, `lookupIngredient(text, grams, onResult)`.
- **Training:** `logWorkout(name, minutes, kcal, notes, daysAgo, distanceKm?)` (via `Repo.addWorkout`), `updateWorkout(w)` (`Repo.updateWorkout`, hält `hcId` und ersetzt HC-Record), `deleteWorkout(w)` (`Repo.deleteWorkout` inkl. HC-Record), `restoreWorkout(w)` (`Repo.restoreWorkout`, ohne `hcId`), `saveRoutine(name, items)`, `deleteRoutine`/`restoreRoutine`, `updateRoutine`, `duplicateRoutine`.
- **Bibliothek:** `saveFavorite(name, kcal, protein, carbs, fat, fiber)`, `deleteCustom`/`restoreCustom`, `setCustomFavorite`, `logCustom(c, meal)`, `saveTemplate(name, meal, entries)`, `applyTemplate(t)`, `deleteTemplate`/`restoreTemplate`.
- **Backup/Export:** `exportBackup(uri)` (JSON oder `.hcb` je Endung; setzt `auto_backup_last`), `setBackupFolder(uri)`, `clearBackupFolder`, `saveBackupPassword(pw)`, `submitRestorePassword(pw)`, `cancelRestorePassword`, `exportFoodCsv(uri)`, `exportWorkoutsCsv(uri)`, `exportRecipes(uri)`, `importRecipes(uri)`, `restoreBackup(uri, replace=false, password?)` (PasswordRequired/WrongPassword → Dialog; lokale Auto-Backups entschlüsseln mit Backup-Passwort oder `AutoBackup.localKey`; danach `reloadFromTokens`, `Reminders.reschedule`, `AutoBackup.schedule`, Widget-Refresh, FastReminder, `dataEpoch++`), `wipeAllData()` (DB/Tokens/Files inkl. lokaler Auto-Backups, onboarded=false, alles neu planen), `saveAutoBackup(on)`, `runAutoBackupNow()`.
- **Körper:** `addWeight(kg, fatPct?)`, `addMeasurement(waist, hip, chest, neck, arm)`, `deleteMeasurement(m)`.

### Trigger
- **Sync:** manuell (`sync()`), beim App-Start/Resume (`syncIfStale`/`onResumed`), stündlich via WorkManager `auto_sync`.
- **Briefing:** `loadBriefing()` vom Today-Tab (nur wenn KI-Key vorhanden/online); Reports via `generateReport()` aus ReportsDialog.
- **Foto:** Kamera/Galerie in Nutrition (`logPhoto`), Label-Foto (`readLabel`), Chat-Foto (Anhang), Widget „Log food" → `openPhoto` → Foto-Sheet.
- **Barcode:** `BarcodeScannerScreen` → `lookupBarcode`.
- **Wasser:** UI `addWater`/`addWaterToday`, Widget/Tile (`Repo.addWater(250)` direkt), KI-Tag, Undo.
- **Backups:** Settings manuell (SAF-Picker), AutoBackup-Worker täglich, Restore mit/ohne Replace.
- **Reminders:** Settings speichern in Tokens und rufen `Reminders.reschedule`; BootReceiver/Zeitänderung; Worker nicht mehr (Legacy-WorkManager wird gecancelt).
- **Proaktive Benachrichtigungen:** `ProactiveNotify.schedule` beim App-Start (`HealthApp`), Boot (`BootReceiver`), `saveAutopilot`, Restore und Wipe; stündlicher WorkManager-Job `proactive_suggestions` (cancelt bei `autopilot=0`), maximal 1 Notification pro Lauf und 1 pro Vorschlagstyp/Tag (`proactive_notified`).

---

## 7) SYNC & HEALTH CONNECT

**Lesen (`HealthConnectSource.sync`):**
- Pflicht-Permissions (`REQUIRED`): `SleepSessionRecord`, `HeartRateRecord`, `StepsRecord`, `TotalCaloriesBurnedRecord`; optional `EXERCISE` (`ExerciseSessionRecord`, `DistanceRecord`), `BODY` (`WeightRecord`, `BodyFatRecord`), `METRICS` (`HeartRateVariabilityRmssdRecord`, `OxygenSaturationRecord`, `RespiratoryRateRecord`, `RestingHeartRateRecord`), `BACKGROUND` (nur Permission, kein Code-Pfad).
- Zeiträume: erster Sync (`hc_backfill == 0`) 90 Tage, sonst 30 Tage; Body erster Sync (`hc_body_backfill == 0`) 365 Tage, sonst 30 Tage (Aufruf `sync(days, bodyDays)`); Default-Parameter der Funktion selbst: 14 Tage.
- Schritte: `StepsRecord` ab `first` bis jetzt, **gruppiert nach Datum und `dataOrigin.packageName`**, pro Tag wird nur der Origin mit der höchsten Summe genommen (kein Doppelzählen Phone+Watch). Pagination 5000/Seite.
- Schlaf: `SleepSessionRecord` ab `first−1 Tag`, gruppiert nach lokalem Enddatum (Aufwachtag); ohne Stages = Gesamtdauer als asleep; mit Stages Summen deep/rem/light/awake (deep/rem/light zählen auch zu asleep, awake nicht). Schlafwerte pro Tag werden als Patch geschrieben (auch 0, wenn keine Session).
- Tages-Aggregate: `TotalCaloriesBurned.ENERGY_TOTAL`, `HeartRate.BPM_AVG/MIN/MAX` je lokalem Tag (`TimeRangeFilter` Tag-Grenzen), max. 6 parallele Aggregate via `Semaphore(6)`.
- Vitals: HRV (RMSSD), SpO2, Atemfrequenz, Ruhepuls werden je Tag gemittelt (nur positive/finite Werte; 0 wenn leer); Fehler pro Typ isoliert (`*Ok`-Flags), fehlende Permission = kein Read.
- Workouts: `ExerciseSessionRecord` ab `first`; Sessions, deren Startzeit innerhalb ±15 min und Name ähnlich zu einem manuellen Workout (`source=="manual"`) sind (`AiActions.findSimilarWorkout`), werden übersprungen. ID = `-abs(record.metadata.id.hashCode()) - 1` (negativ), Typ-Mapping auf `WeightTraining`, `Run`, `Walk`, `Ride`, `Hike`, `HIIT`, `Yoga`, `Swim`, sonst `Workout`; pro Session Aggregat für Kalorien, Ø-HF, Distanz (wenn `READ_DISTANCE`); `source="health_connect"`. Nach dem Upsert werden veraltete `health_connect`-Zeilen im Sync-Fenster gelöscht, die nicht mehr in Health Connect existieren (`staleHealthConnectWorkoutIds`, top-level); manuelle/CSV/LiftOff-Zeilen bleiben unberührt.
- Body: `WeightRecord`/`BodyFatRecord` der letzten `days`; Fettwert innerhalb 15 min um ein Gewicht wird in dieselbe `Body`-Zeile gemerged; übrige Fettwerte als eigene Zeile mit `weightKg=null`. `muscleKg` bleibt null (HC liefert keine Muskelmasse).
- Parallelisierung/Fehlertoleranz: `coroutineScope` mit `async` für Schlaf, Schritte, Tages-Aggregate, Workouts, Body, Vitals; jeder Quell-Read in `runCatching`; `null`-Felder im `DayPatch` bedeuten „Quelle fehlgeschlagen" und **überschreiben bestehende Werte nicht** (`mergeDaily`). Workout-/Body-Fehler werden nach dem Speichern der Daily-Werte erneut geworfen (Sync-Status zeigt Fehler, Daily bleibt erhalten). Tagesdaten werden per `upsertDaily` geschrieben.
- Background: WorkManager `auto_sync` stündlich, `NetworkType.NOT_REQUIRED`; zusätzlich `READ_HEALTH_DATA_IN_BACKGROUND` beantragt. Flags `hc_backfill`, `hc_body_backfill`; Status in `err_hc`, `last_sync` (`HH:mm — …`), `last_sync_ms`.

**Schreiben (`HcExport` in `Repo.kt`):**
- Food/Wasser: nur wenn Setting `hc_export == 1` **und** SDK verfügbar **und** `WRITE_NUTRITION` + `WRITE_HYDRATION` erteilt.
- `pushFood`: fügt den neuen `NutritionRecord` zuerst ein, löscht bei bestehender `food.hcId` erst danach den alten Record (außer `planned=true`, dort wird ein alter Record entfernt); Felder: `energy` kcal, `protein` g, `totalCarbohydrate` g, `totalFat` g, `dietaryFiber` g, `sugar` g, `sodium` mg, `name` (f.text), `mealType` (breakfast/lunch/dinner/snack); Zeitfenster: heute = 1 Minute bis jetzt, Vergangenheit = 1 Minute um 12:00 lokal; speichert neue Record-ID in `food.hcId`.
- `pushWater`: `HydrationRecord` mit `volume` ml, Fenster wie Food (heute `ts`, sonst 12:00), speichert `water.hcId`; `removeWater` löscht bei Undo/Delete.
- `removeFood` löscht `NutritionRecord` bei `food.hcId` (Delete in UI/KI); Update schreibt neu. Alles Best-Effort (Exceptions werden geschluckt, außer Cancellation).
- **Workout-Write-Back:** optional `WRITE_EXERCISE`; `HcExport.workoutRecord(w)` baut den `ExerciseSessionRecord` (Start `startTs`, Ende +Dauer, Typ-Mapping über Typ+Name-Schlüsselwörter, Titel ≤80, Notes ≤500). `pushWorkouts` schreibt manuelle Workouts (`source=="manual"`, `durationMin>0`, `hcId == null`, nicht im Legacy-Marker `hc_exported_workouts`) und speichert die neue Record-ID in `workout.hcId` (DB v15); Legacy-Marker bleibt für Altexporte bereinigt. `updateWorkout` hält `hcId` und ruft `replaceWorkout` (neuen Record zuerst, alten danach löschen, neue ID nur bei Erfolg; nicht exportierbare Workouts verlieren ihren HC-Record). `deleteWorkout` löscht den HC-Record und bereinigt den Legacy-Marker. Kein Write-Back für CSV/LiftOff/Health-Connect-Workouts.
- Widget-Refresh nach jedem Food/Water-Schreibvorgang (`Repo.refreshWidget`).

**Bekannte Grenzen:**
- Workout-Löschen/Ändern in der App entfernt/ersetzt den HC-Record nur, wenn die `WRITE_EXERCISE`-Permission (und SDK) vorhanden ist; ohne Permission bleibt der HC-Record bestehen.
- Gelöschte HC-Schlaf-/Body-Werte verschwinden weiterhin nicht aus Room (nur Workouts werden im Sync-Fenster bereinigt); HC-Workouts außerhalb des Sync-Fensters bleiben stehen.
- Kein Hintergrund-Read als eigenständiger Worker-Typ außer WorkManager; kein `READ_HEALTH_DATA_HISTORY`.
- Health-Connect-`NutritionRecord` unterstützt je nach Geräteversion evtl. kein `sugar`/`sodium` (nur auf Gerät prüfbar, im README als Risiko).
- Der 2-Minuten-Filter für manuelle Workouts gilt nur beim Sync; bei doppelten HC-Quellen (z. B. zwei Uhren-Apps) entstehen ggf. doppelte Sessions.
- `HcExport.WRITE` enthält nur Nutrition+Hydration; Settings prüft zusätzlich `WRITE_WORKOUTS` für Workout-Export.

---

## 8) AI COACH

### Personas (`coachContext`)
- `general` — allgemeiner Gesundheitscoach, beantwortet alles, kann Aktionen ausführen.
- `nutrition` — Ernährungsberater: Mahlzeiten, Kalorien/Makros vs. Ziele, الطعام-Logging, Vorschläge.
- `training` — Personal Trainer: Sätze/Wdh./Laststeigerung, Erholung, Trainingsplan.
- `health` — Schlaf-/Recovery-Spezialist: Schlafdauer/-stadien, HRV, Readiness, Regeneration.
- Jede Persona hat eigene Threads (mehrere pro Persona), eigenen Style (`normal|short|detailed`) und eigene System-Prompt-Basis; `general` wird für Briefing/Reports genutzt.

### System-Prompt (`Coach.buildSystemPrompt(context, meal, actions=true, style, memory, dateOverride, today)`)
Reihenfolge/Blöcke:
1. `PERSONA` (englischer Text je Persona) + `LANGUAGE`: `appLanguage()` liest `ctx.resources.configuration.locales[0].language` (`de` → German, sonst English) und setzt eine feste Regel: vollständige Antwort nur in der App-Sprache, unabhängig von Nutzernachricht, Daten oder früheren Antworten; keine Sprachmischung; Überschriften/Labels/Sektionsnamen aus dem Prompt in die App-Sprache übersetzen; Deutsch mit „du" außer der Nutzer schreibt „Sie".
2. `EARLIER CONVERSATION MEMORY` (nur wenn Memory-String nicht leer).
3. `Today is <date> (<weekday>), the time is <time>` + Style-Regel (`STYLE: NATURAL/SHORT max 4 Zeilen/DETAILED`).
4. `HOW TO UNDERSTAND THE USER` (Frage/Log/Korrektur/Smalltalk; eine Rückfrage bei Unklarheit; Datumsbezüge; Korrekturen statt Duplikate; keine erfundenen Zahlen/IDs; Format ohne Codeblöcke/Tabellen/Markdown-Headings).
5. `TRAINING`- und `WEEKLY REVIEW`-Regeln (Wochenrückblick-Sektionen Sleep/Training/Weight trend/Nutrition/Verdict + 3 Aktionen; Workout-Details nur letzte 3 Tage).
6. `ACTIONS`-Block (nur wenn `actions=true`) mit allen Tag-Schemata + Regeln + `NutritionPrompts.ESTIMATION_RULES`; bei `actions=false`: explizites Verbot aller Tags.
7. `Not a doctor`-Hinweis.
8. `DATE CONTEXT` für relative Tage (−7/+7 Tage, ISO).
9. `USER PROFILE / GOALS: <profile>`, `DAILY TARGETS`, `TODAY SO FAR` (gegessen, Makros, Ballaststoffe, Wasser heute/Ziel; `REMAINING` nur bei `t_kcal>0`).
10. Datenblöcke (Limits):
   - `DAILY METRICS`: max. **14 Tage** (Schlaf inkl. deep/rem/light/awake, Schritte, kcal burned, HF avg/min/max; HRV/SpO2 nicht im Prompt? nur Daily-Felder die gelistet werden — HRV/SpO2/Atem/Ruhepuls stehen nicht in der Daily-Zeile).
   - `BODY`: bis **45 Tage**, älteste zuerst (Gewicht/Körperfett).
   - `WORKOUTS`: **14 Tage** Übersichtszeilen; Detailbeschreibungen nur für die **letzten 3 Tage**.
   - `FOOD LOG`: **14 Tage** mit `#id`, Datum, Mahlzeit, Name, Gramm, kcal/Makros (inkl. Fiber/Sugar/Sodium soweit vorhanden), geplant-Kennzeichnung.
   - `WATER`: **14 Tage** Tageswerte.
   - `mealOverride` (falls in UI Mahlzeit gewählt) und `dateOverride` (wenn Nutrition einen anderen Tag anzeigt) werden injiziert.
- Karussell-Chats: System-Prompt wird pro Anfrage neu gebaut (frische DB-Daten). Report-Prompts nutzen `actions=false` und denselben Datenbestand.

### Action-Tags (exakte Formate, aus `Coach.kt`/`AiActions.kt`)
Alle Tags stehen am Ende der Antwort in eigenen Zeilen; `applyActions` entfernt sie aus dem Text und hängt Bestätigungszeilen an. Datumsregeln: `defaultDate` = `dateOverride` (betrachteter Tag) sonst heute; `today` = heute; nicht-geplante Tags dürfen nicht in der Zukunft liegen (`maxFutureDays=0`), geplante Food-Tags bis **30 Tage** voraus. `item`-Felder: `desc`, optional `brand`, `store`, `grams`, `date`, `meal`, `planned`, `kcal100`, `protein100`, `carbs100`, `fat100` (Schätzwerte pro 100 g, App skaliert auf `grams`).

```json
<item>{"desc":"Bio Joghurt Natur","brand":"","store":"Migros","grams":150,"date":"2026-12-22","meal":"breakfast","planned":false,"kcal100":63,"protein100":3.5,"carbs100":4.7,"fat100":3.5}</item>
<dish>{"name":"Spaghetti Bolognese","meal":"lunch","planned":false,"ingredients":[{"desc":"Spaghetti (cooked)","grams":220,"kcal100":158,"protein100":6,"carbs100":31,"fat100":1},{"desc":"Rinderhackfleisch (cooked)","store":"Coop","grams":100,"kcal100":250,"protein100":26,"carbs100":0,"fat100":17},{"desc":"Tomatensauce","grams":120,"kcal100":50,"protein100":1.6,"carbs100":6,"fat100":2.4}]}</dish>
<food>{"desc":"Apfel","grams":150,"kcal":78,"protein":0,"carbs":17,"fat":0,"date":"2026-12-22","meal":"snack","planned":false}</food>
<edit_food>{"id":12,"date":"2026-12-22","desc":"...","grams":200,"planned":false,"meal":"lunch","kcal":0,"protein":0,"carbs":0,"fat":0,"fiber":0}</edit_food>
<delete_food>{"id":12}</delete_food>
<set_targets>{"kcal":2600,"protein":160,"carbs":280,"fat":80,"fiber":30,"sugar":50,"sodium":2300}</set_targets>
<water>{"ml":250,"date":"2026-12-22"}</water>
<workout>{"name":"Push day","date":"2026-12-22","durationMin":45,"kcal":0,"description":"Bench Press: 80x8, 80x8; RPE 8"}</workout>
<edit_workout>{"id":123,"name":"...","date":"2026-12-22","durationMin":45,"kcal":0,"description":"..."}</edit_workout>
<delete_workout>{"id":123}</delete_workout>
<weight>{"kg":82.5,"fat":18.0,"date":"2026-12-22"}</weight>
```
Hinweis: Jedes Tag ist ein einzelnes Element `<tag>{JSON}</tag>`; die Beispiele zeigen den JSON-Inhalt. `desc`/`name` werden als Produktname ohne Gewicht interpretiert; Gewichtsangaben wie `(200 g)` oder `200 g` am Namensende werden erkannt und abgetrennt. `<food>` ist ein Legacy-Tag, wird noch geparst/ausgeführt, der Prompt verbietet es aber ausdrücklich (offener Widerspruch).

**Ausführung (`applyActions`):**
- `<dish>`: Ingredients werden zu `FoodMatch` aufgelöst (`FoodLookup`), optionale Gesamtgramm (`grams` am Dish) skalieren die Zutaten; Dish-Name als Fallback-Produkt, falls keine Zutat auflösbar. `dishKey` gruppiert Zutaten zu einem `Dish` (`Repo.addMatches`).
- `<item>`/`<dish>`: Auflösung über Historie → Product-Cache → Open Food Facts → Web (Händlerseiten, Fallback) → Estimate; danach zweite Schätzrunde `refineEstimates` nur für Items ohne echten Produkttreffer. Alle Lookups eines Aufrufs laufen parallel (max. 4 gleichzeitig, `Semaphore(4)`), die Reihenfolge bleibt erhalten; Dish-Gesamtgewicht wird danach skaliert. Mit `onItems`-Callback landet alles in `pendingItems` (Bestätigungskarte); die Bestätigungsnotiz ist lokalisiert und pluralisiert (`dish_ingredients_count` + `data_coach_dishes_ready` für Gerichte, `data_coach_items_ready` für Produkte). **Ohne Callback** (z. B. Hintergrundjob) werden die Treffer nie direkt gespeichert, sondern in `PendingFoodStore` gelegt (`data_coach_items_waiting`); die Karte erscheint beim nächsten App-Start und speichert erst nach Bestätigung.
- `<food>` (Legacy) — gesperrt (1m): wird nie ausgeführt (kein Lookup, kein Write, keine Queue); der Tag-Text wird entfernt, stattdessen Hinweis `data_coach_legacy_food_ignored` („altes Format wurde nicht gespeichert, bitte erneut senden“). Neue Food-Tags sind nur `<item>`/`<dish>`; der Prompt verbietet `<food>` weiterhin.
- `<edit_food>`: lädt `#id`; nur mitgegebene Felder ändern; Gramm-Änderung skaliert kcal/P/C/F/Fiber/Sugar/Sodium proportional, explizite Werte gewinnen; `planned:false` macht geplant → gegessen; Datum verschiebt.
- `<delete_food>`: löscht per ID (inkl. HC-Delete via Repo).
- `<set_targets>`: validiert Bereiche (kcal 0 oder 800–6000, Protein 0–400, Carbs 0–800, Fat 0–300, Fiber 1–300, Sugar 1–500, Sodium 500–10000), schreibt Tokens, Widget-Refresh.
- `<water>`: `ml` 1–2000, Datum optional, ohne Datum **heute** (`resolveDate(..., today, today, 0)`), `Repo.addWater`.
- `<workout>`: Name default lokalisiert (`data_default_workout_name`), Datum ohne Tag = `defaultDate` (betrachteter Tag, sonst heute; `resolveDate(..., today, defaultDate, 0)`), Dauer 0–600, kcal 0–5000, Beschreibung ≤2000, Start = Datum + aktuelle Uhrzeit (Sekunden genullt), ID deterministisch via `AiActions.workoutId(date, name, durationMin, description)` (SHA-256, positiv ≥ 2^42) mit `bump`-Schleife bei Kollision, `Repo.addWorkout`, `source="manual"`, `type` default `"Workout"`. Dedupe: `AiActions.findDuplicateWorkout` (gleicher Tag, ähnlicher Name und gleiche Dauer/Beschreibung oder Start ±15 min) gegen alle Workouts; Treffer → `data_coach_workout_duplicate` statt Doppelanlage.
- `<edit_workout>`: nur mit ID; Datum/Name/Typ/Dauer/kcal/Beschreibung; `startTs` bleibt bei gleichem Datum, sonst aktuelle Uhrzeit des neuen Datums.
- `<delete_workout>`: per ID.
- `<weight>`: `kg` 20–400, `fat` 1–80 optional, Datum optional (`defaultDate`), heute = jetzt, sonst 12:00; `Body(ts, kg, fat, null)`.
- Duplikat-Tags (1m): `dedupeActionTags(raw)` entfernt vor jeder Ausführung exakt gleiche Tags (Tag-Name + JSON-Inhalt, Schlüsselreihenfolge/Whitespace normalisiert); erster Treffer bleibt, unterschiedliche Inhalte laufen alle.
- `stripTags` entfernt danach auch unvollständige Tags am Textende; `sanitizeReport` entfernt komplette `<tag>…</tag>`-Blöcke.

### Reports/Briefings
- `briefing()`: `temperature 0.5`, System-Prompt `general` mit `actions=false`, User-Prompt „max. 80 Wörter, in der App-Sprache laut `LANGUAGE`-Regel, genau 3 Zeilen Recovery:/Training:/Nutrition:", `sanitizeReport`.
- `weeklyReport()`: `temperature 0.4`, `actions=false`, verlangt die App-Sprache laut `LANGUAGE`-Regel, Sektionen Overview/Sleep/Training/Nutrition & water/Achievements/Goals for next week, 3 numbered actions, `sanitizeReport`; im ViewModel als `Report(kind="weekly")` gespeichert.
- `monthlyReport()`: `temperature 0.4`, `max_tokens 2200`, `actions=false`, verlangt die App-Sprache laut `LANGUAGE`-Regel; System-Prompt mit `dataDays = 60, bodyDays = 90` (60 Tage Daily/Food/Water/Workouts, Food-Einzelzeilen nur letzte 14 Tage, Body 90 Tage), User-Prompt fordert **last 30 days (today included)** und verweist explizit auf `CURRENT PERIOD (last 30 days)` vs. `PREVIOUS PERIOD (the 30 days before)` aus `PERIOD COMPARISON`, Sektionen Overview/Sleep/Training/Nutrition & water/Trends/Goals for next month; `sanitizeReport`; gespeichert als `kind="monthly"`; getestet in `CoachReportPromptTest`.
- Reports/Briefings schreiben nie in die DB; `sanitizeReport` entfernt vollständige Tags per Regex `<[a-zA-Z_][\w-]*>.*?</[a-zA-Z_][\w-]*(?:\s[^>]*)?>` (DOT_MATCHES_ALL) und ruft danach `stripTags` (entfernt auch unfertige Tags am Ende); getestet in `CoachPhase1Test` und `CoachReportPromptTest`.

### Streaming, Stop, Fallback, Timeouts
- `completion(payload)` = non-streaming POST `/chat/completions` (OpenAI-kompatibel) via Seam `httpCall` (Default `Http.json`), `temperature` je Aufruf, `Authorization: Bearer <key>`; Timeout `callTimeout 90 s` (OkHttp-Client, keine separaten Connect/Read-Timeouts gesetzt). Antworttext aus `choices[0].message.content`; leerer Text wirft `"The AI returned an empty answer (... Tap Retry.)"`. **Retry:** bis `MAX_ATTEMPTS = 3` bei HTTP 429/5xx, Wartezeit `retryDelayMs`: Backoff 800/1600 ms oder `Retry-After` (auf 8 s gekappt), andere Fehler sofort; Seam `retrySleeper`.
- `completionStream(payload, onDelta)`: `stream:true`, Header `Accept: text/event-stream`, liest Zeilen `data: …`, parst `choices[0].delta.content`, beendet bei `[DONE]`; nicht-erfolgreiche Antworten werfen `HttpError(code, body, retryAfterSec)`; leere Antwort → `IOException("empty stream")`. Ein `launch { awaitCancellation() }`-Watcher cancelt den OkHttp-Call bei Stop/Cancellation. Seam `streamOverride` für Tests.
- `reply()`: nutzt Stream nur wenn `onDelta != null`; fängt `IOException` und fällt auf `completion(payload)` zurück (das selbst retried), **außer** HTTP 401/403, `SocketTimeoutException`, `InterruptedIOException`, bereits gestreamtem Text oder wenn der Job gecancelt wurde (Stop → kein Fallback). 429/5xx aus dem Stream fallen also auf den retry-fähigen Non-Stream-Pfad zurück.
- Fehler werden als Assistant-Nachricht `"⚠️ <friendly(e)>"` im Thread gespeichert (nicht bei Cancellation); `retry`/`Regenerate` nutzen die letzte User-Nachricht erneut.
- Seams (Tests): `httpCall`, `retrySleeper`, `onlineCheck`, `lookupCall`, `streamOverride`, `resetHooks()`; `completion`/Stream nutzen `onlineCheck(ctx)`.
- `max_tokens` pro Aufruftyp (Chat 500/1200/2200 nach Stil, `refineEstimates` 600–4000, Briefing 220, Weekly 1400, Monthly 2200, Label 350, Rezept 700, Test 16) und Timeouts 45 s (schnell) / 90 s (Chat) / 180 s (Reports); kein Streaming für Briefing/Reports/Label/Rezept/Test.

### Memory
- Thread-Historie: `recentChat(threadId, 100)` (aufsteigend, Fehler-Nachrichten `⚠️` gefiltert).
- Wenn `all.size > 24`: ältere Nachrichten `all.dropLast(16)` werden zu `memory` zusammengefasst (max. letzte 40 Nachrichten, je `User:`/`Coach:` + 160 Zeichen, Gesamtstring auf letzte **2200 Zeichen** gekürzt); Memory wird in Tokens `thread_mem_<threadId>` gespeichert; die letzten 16 Nachrichten gehen voll in den Prompt.
- Wenn `all.size <= 24`: vollständige Historie, `thread_mem_<id>` wird auf `""` gesetzt (entfernt veraltete Erinnerung).
- Gelöscht/geleert: `newChat`/Thread-Wechsel setzen ggf. Key auf `""`, `deleteThread` löscht Thread/Chats und Memory-Key (über VM-Logik), `editMessage`/`regenerate`/`deleteMessage`/`send`-Fehlerpfade leeren `thread_mem_<id>`. Kein LLM-generiertes Memory, keine separate Zusammenfassung.

### Fehlerbehandlung `friendly(e)`
Mappt Fehlermeldungen auf lokalisierte Strings: `AI_API_KEY` → kein Key; `HTTP 429` → Rate-Limit; `HTTP 401/403` → ungültiger Key; `HTTP 5xx` → Dienststörung; `UnknownHost/SocketTimeout/Connect` → keine Verbindung; `InterruptedIOException`/`timeout` → Zeitüberschreitung; `empty answer/no answer` → leere Antwort; `Could not read the photo` → Foto nicht lesbar; `nutrition values`/`label has no calories` → keine Nährwerte; `returned no recipe` → kein Rezept; `HTTP 400` → Anfrage abgelehnt; `HTTP 408` → Timeout; sonst generisch mit `m.take(160)`. Internet-Fehler werden vor dem Call in `completionStream` als `UnknownHostException("offline")` erzeugt.

### Foto/Vision-Pfad
- `NutritionScreen` startet Kamera (`FileProvider`-URI in `cacheDir/photos/meal_*.jpg`) oder Galerie (`PickVisualMedia`), ruft `vm.logPhoto(uri, meal)`.
- `ImageUtil.saveJpeg`: dekodiert URI, korrigiert EXIF-Rotation, skaliert auf max. **1024 px** (JPEG-Qualität **80**, `Base64.NO_WRAP`), speichert unter `filesDir/chat_images/img_<timestamp>.jpg`; Pfad wird an `Chat.imagePath` der User-Nachricht gebunden.
- `Coach.reply` erkennt Bildpfad der letzten User-Nachricht, kodiert Datei erneut als Base64 (`ImageUtil.fileBase64`) und sendet OpenAI-Vision-Format: Content-Array `[{"type":"text","text":<Caption oder NutritionPrompts.VISION_ASK bzw. Standard>}, {"type":"image_url","image_url":{"url":"data:image/jpeg;base64,<b64>"}}]`. Bei Nicht-Bild-Anhang wird extrahierter Text (`Attachments`/`FileUtil`) als `[ATTACHED FILE: name]` in die User-Nachricht eingefügt; ältere Anhänge erhalten nur Text-Hinweise.
- Label-Foto: `ImageUtil.saveJpeg` (eindeutiger Dateiname `img_<ms>_<uuid8>.jpg`) → `Coach.readLabel` (temperature 0.0, JSON-only, per 100 g; Fallback-Name `"Label product"`, Salz→Natrium ×400, Plausibilitätsgrenzen) → `vm.scanned` → `PortionDialog`; `MainViewModel.readLabel` löscht die temporäre Datei im `finally`.
- `ImageUtil.saveJpeg`: eindeutiger Dateiname, damit zwei Fotos in derselben Millisekunde sich nicht überschreiben; `ChatImageCleanup` entfernt unreferenzierte `chat_images` sofort sowie unreferenzierte `chat_files` und `cacheDir/photos` älter als 24 h (Aufruf bei Start/Resume/Delete/Restore).
- Rezept-URL/-Text: `RecipeText` lädt/extrahiert (max. 14 000 Zeichen Input) → `Coach.recipeFromText` (temperature 0.2, JSON, `fixKcal`).
- **Lücken:** Foto-Logging ohne Bestätigungskarte möglich, wenn `onItems` fehlt; Chat-Fotos werden bei Einzel-Löschung/„Clear chats" evtl. nicht von der Platte entfernt (offene Frage); keine Bildkompression vor dem Base64-Versand über 1024 px hinaus; keine Retry-Logik bei Bild-API-Fehlern.

---

## 9) UI-SCREENS

### Navigation & Struktur (`MainActivity`)
- Bottom-Navigation mit 5 Tabs: **Today (0), Nutrition (1), Training (2), Health (3), Coach (4)**; Settings ist Overlay-Seite (`-1`), wird über Zahnrad in Today/Health/Settings-Header geöffnet; MealPlan ist Vollbild-Overlay (`planOpen`), `BackHandler` schließt.
- `AnimatedContent`-Übergänge zwischen Tabs, globale `SnackbarHost` (Messages-Flow des ViewModels), globaler `PendingItemsDialog` (KI-Food-Bestätigung) und `PendingAiActionsDialog` (Bestätigung destruktiver KI-Aktionen), Onboarding-Bildschirm wenn `!onboarded`. Ein `Handler`-Minutenticker in `onResume`/`onPause` ruft `vm.refreshToday()` für den Mitternachts-Rollover.
- Intents: `EXTRA "tab"` (Reminder/Widget/Tile öffnen Tab), Share-Target (`ACTION_SEND` text/JSON/CSV/Excel/Octet-Stream → `importSharedUri`/`importSharedText`), Shortcut-Actions (`add_food`, `plan`, `water`, `label`, `ask_coach` → `pendingAction`/`pendingTab`/`coachContext`). `pendingTab`/`pendingAction` werden nach Verarbeitung konsumiert.
- Deep-Links: keine eigenen https/App-Links; nur Shortcuts, Share, Widget/Tile/Notifications.

### Today (Dashboard)
- Hauptfunktionen: Begrüßung/Header mit Settings-Zugang, KI-Briefing-Karte (Laden/Fehler/Text, „Berichte"), Wochenrückblick (`WeeklyReviewCard`), Kalorienring + Makros gegen `targetsToday`, heutiges Training, letzte Nacht Schlaf, Quick Stats (Streak, Wasser, Schritte, Gewicht), Offline-„This week"-Recap, `InlineCoach("general")`, `EveningSnackCard` (abends, Vorschlag aus Historie/offenen Zielen), Backup-Hinweis (wenn kein Backup/zu alt), ggf. Akku-Optimierungs-Banner.
- Dialoge: `ReportsDialog` (Filter/Sortierung/Kopieren/Teilen/Löschen), Bestätigungen für „Backup?" etc.
- Empty/Loading/Error: Skeleton/Platzhalter bei leerem Briefing (`briefingLoading`), Fehlertext + Retry; leere Kacheln mit „—"/Hinweistexten.

### Nutrition
- Hauptfunktionen (`NutritionScreen`): `DateBar` (◀ Datum ▶, Heute), `WeekStrip` (7 Tage mit kcal-Punkten, geplante Einträge zählen nicht), Plan-Button, Suchleiste + Barcode-Icon, `DailySummaryCard` (kcal/Makros/Fiber/Sugar/Sodium, Rest, geplante kcal, Trainings-Proteinbonus), `NutritionFitCard` (Vorschläge aus Favoriten/Recent/Historie, „Nächster Vorschlag", „Ask AI"), `InlineCoach("nutrition", dateOverride bei Vergangenheitstag)`, Empty-State mit 4 Schnellaktionen (Suche, Scan, Foto, Manuell) + Dish + „Copy previous day", Mahlzeitenkarten (`MEALS` breakfast/lunch/dinner/snack) mit Einträgen/Dishes, Swipe links = löschen (mit Snackbar-Undo), Swipe rechts = editieren, DropdownMenu je Eintrag, „Üblich" (`habitFoods`, letzte 30 Tage), Quick-Add (Favoriten max. 4, Recent max. 6), `WaterCard`, `FastingCard` (kompakt/aufgeklappt), Swipe-Hinweis.
- FAB → `ModalBottomSheet` mit 8 Aktionen (Suche, Scan, Foto, Label, Sprache, Bibliothek, Dish, Manuell) + „Frage die Ernährungsberatung"; separate Sheets für Fotoquelle (Kamera/Galerie) und Labelquelle.
- Dialoge/Sheets: `FoodEditorDialog` (Neu/Edit, inkl. Fiber/Sugar/Sodium, planned, Favorit speichern), `TargetsDialog`, `NutritionStatsDialog`, `PortionDialog` (nach Scan/Label/Suche), `FoodSearchDialog`, `MyFoodsDialog` (Rezepte/Templates/Favoriten mit Inline-Undo), `NameDialog` (Template speichern), `RecipeDialog`, `RecipeAiDialog`, `DishBuilderDialog`, `FoodDetailDialog`, `DishDetailDialog` (inkl. Löschbestätigung, „Nochmal" mit Datum/Mahlzeit/Portion), Kopier-Mahlzeit-Dialog (FilterChips Ziel-Mahlzeit), Barcode-Scanner-Vollbild.
- States: Busy-Overlay oben (Text + Spinner), Online/Offline-Hinweis in Suche, keine Daten → Empty-Card; `scanned` → Portion-Dialog; `pendingItems` → globaler Bestätigungsdialog.
- Besonderheiten: geplante Einträge zählen nicht zu Tageswerten/Streak/Copy; Datum wirkt auf Food/Water/Dishes und `dateOverride` für Coach; Trainings-Proteinbonus nur wenn `selectedDate == heute` und heutiges Workout existiert; Portionen werden pro `foodKey` gemerkt (`last_grams`).

### Training
- Hauptfunktionen (`TrainingScreen` + `LiveWorkout` + `ExerciseUi`): Header, Wochenziel-Karte (`workoutGoal`), „Live-Workout" (leer oder aus Routine, Play-Button), Routinen (anlegen/bearbeiten/duplizieren/löschen mit Undo, Start), Personal-Records-Board (e1RM/bestes Volumen/Rep-PRs), Übungs-Charts (Volumen/Wiederholungen), Verlauf mit Source-Filter + Sortierung (neueste, älteste, längste, kcal, Name), Suche/Filter, „Training hinzufügen" (manuell: Satz-Editor mit Übungen und Sätzen kg×Wdh. inkl. bekannter Übungschips, Name, Minuten, kcal, Notizen, Tage zurück, optionale Distanz; RPE im Edit; Routinen nutzen denselben `SetEditor` mit eigenem Notizfeld für Freitext), Import (CSV/Share/Watched Folder via Settings), „Last time"-Hinweise, Progressionsvorschlag.
- Live-Workout: Sätze mit Gewicht×Wdh., Done-Toggle startet Rest-Timer (60/90/120/180 s, zuletzt gewählte Dauer in Prefs `live_workout.rest`), laufender Timer, Übungsvorschläge aus Historie + eingebaute Übungsbibliothek nach Muskelgruppe, „Letztes Mal"-Hinweis, Satz löschen, Snapshot in SharedPreferences `live_workout.state` (überlebt Rotation/Prozess-Tod), Beenden speichert Workout (Name/Dauer/Beschreibung), Verwerfen mit Bestätigung.
- Dialoge: Workout-Editor, Routine-Editor, Übungs-Auswahl/Bibliothek, Satz-Edit, Discard-Bestätigung; Snackbar mit Undo nach Löschen.
- Empty State: keine Workouts → Hinweis + Import/Manuell/Live-CTAs.

### Health
- Hauptfunktionen (`HealthScreen`): Header + Coach-Icon, `InlineCoach("health")`, `VitalsCard` (HRV, SpO2, Atemfrequenz, Ruhepuls mit Datum + Sparkline + Workout-Write-Back-Button/Permission-Flow), Eaten-vs-Burned-Karte, Range-Chips **7/14/30/90**, Readiness-Karte (nur bei frischem Schlaf; Ring, 4 Score-Balken, Details, Disclaimer), Schlaf-Trend-Insight, Schlafkarte (Donut mit Stages/„Asleep"-Fallback, antippbare Legende, Score-Balken, Schlafschuld, Konsistenz, Interpretation, Liniendiagramm 7/14/30 Tage bzw. Wochenmittel bei 30/90, Durchschnitt, Stale-Hinweis bei altem Schlaf), Aktivität (Schritte-Ring, kcal burned, HF avg/min/max, Schritte-Chart), niedrigste HF (Chart), Körper (Gewicht/Fett/Muskel, BMI + gesunder Bereich bei Größe, Gewichts-Chart, Veränderung, Trend kg/Woche, Fettänderung, Zielgewicht-Fortschritt + ETA, Buttons Gewicht/Ziel/Größe), `MeasurementsCard` (Taille/Hüfte/Brust/Nacken/Arm mit Chart/Historie/Löschbestätigung), `TargetCalculatorCard` (Mifflin-St Jeor).
- Dialoge/Sheets: `WeightDialog`, `WeightGoalDialog`, `AppSheet` Größe, `MeasurementSheet`.
- Empty States: keine HC-/Body-Daten → `EmptyState` + „Quellen öffnen" + manuelles Gewicht; keine Schlafdaten → Text; keine Stages → Hinweis.
- Charts: `LineChart`/`BarChart` mit Tap/Drag-Scrub, Haptik, Tooltip-Zeile oben („Tippen für Details"), gestrichelte Gold-Ziellinie, Gridlines, Max-Referenzlabel, vertikaler Scroll bleibt möglich; `Donut` mit Slice-Auswahl; `Sparkline` ohne Interaktion.

### Coach (ChatScreen)
- Persona-Chips (General, Dietitian, Trainer, Sleep Coach) mit eigenen Threads; Thread-Drawer/Liste: neuer Chat, Suche, Umbenennen, Löschen (Bestätigung), Wechsel cancelt laufende Antwort.
- Nachrichten: User/Assistant-Bubbles, RichText (bold/italic/Links/Zeilenumbrüche), Zeitstempel; Aktionen je Nachricht: Bearbeiten (User), Löschen, Kopieren, Regenerate (Assistant), bei Fotos Thumbnail; Fehlerbubbles `⚠️`.
- Eingabe: Multiline-Textfeld, Senden, Stop während Streaming (cancel + Teiltext als Nachricht gespeichert mit „… stopped"-Suffix falls leer), Style-Toggle Short/Detailed/Normal je Persona, Foto (Kamera/Galerie) und Datei-Anhang (PDF/DOCX/TXT), Voice-Eingabe, Share-Thread als Text.
- Slash-/Inline-Coach: `InlineCoach` auf Today/Nutrition/Health sendet eine vorformulierte Frage in den jeweiligen Persona-Thread und öffnet die Vollansicht.
- Destruktive Co-pilot-Aktionen: `<delete_food>`, `<delete_workout>`, Löschen von Favorit/Template/Routine/Plan-Eintrag, `clear_done` der Einkaufsliste und Fasten-Ende werden zurückgehalten und erst im `PendingAiActionsDialog` bestätigt (Action-Log/Undo danach).
- Empty/Loading: leerer Thread zeigt Vorschlags-Prompts; `thinking`-Indikator; Streaming-Text live; Fehler als Bubble mit Retry.

### Settings & Diagnostics
- Einstieg über Zahnrad (Today/Health/Tab-Header) als Overlay mit Zurück.
- Karten: **AI-Verbindung** (Key anzeigen/verbergen, Base-URL validieren, Modell, Provider-Presets Gemini/OpenAI/OpenRouter/Groq (nur HTTPS), „Test connection" mit Draft-Werten, „Auf Build-Defaults zurücksetzen" mit Bestätigung), **Darstellung** (System/Hell/Dunkel), **Datenschutz** (In-App-Zusammenfassung), **Hilfe & Über** (FAQ, Version, Privacy, Open-Source-Hinweis, „Einführung erneut anzeigen"), **Persönliche Ziele** (Schritte, Schlaf, Größe, Training/Woche), **Erinnerungen** (Mahlzeiten 1/2, Wasser an/aus + Von/Bis + Intervall, Abendcheck, geplante Mahlzeit, Training + Wochentage), **LiftOff-Integration** (Watched Folder wählen/entfernen, letzter Import), **Health-Connect-Export** (Switch + Permission-Flow), **Backup** (Auto-Backup an/aus + „Backup now", Ordner wählen/entfernen, Passwort setzen/entfernen; lokale Auto-Backups verschlüsselt in `filesDir/backups`; JSON-Export/-Import, `.hcb`-Export, Restore-Dialog mit Merge/Replace + Passwort, CSV-Export Food/Workouts, Rezept-Export/-Import), **Diagnostics** (read-only: HC-Status, letzter Sync/Fehler, AI-Key konfiguriert ja/nein, Widget platziert, Tile, Notification-Permission, Watched Folder + letzter Import), **„Chats löschen"** (Bestätigung), **„Alle Daten löschen"** (Bestätigung; löscht DB, Tokens, lokale Dateien, Auto-Backups), **Akku-Optimierung/Autostart** (HyperOS-Hinweise + System-Settings-Intents).

### Onboarding
- Seiten/Steps: Intro, Health-Connect-Verbindung (Permission-Request), AI-Key-Status mit Helfer (BuildConfig oder in-app Key), Profil (Name/Profiltext), Tagesziele (Wasserziel etc.), HyperOS-Hinweis, „Los geht's" → `completeOnboarding` (Tokens `onboarded=1`). Danach Today. `resetOnboarding` über Settings zeigt es erneut.

### Designsystem (`Theme.kt`, `Components.kt`)
- **Farben „Ink & Jade":** dunkle und helle Palette (`DarkPalette`, `LightPalette`); Akzente `Gold` (Champagner), `Pink`, `Blue`, `Green` (Jade), `Orange`, `Purple`; Flächen `Surf`, `Surf2`, Linien `Line`, Text `TextPrimary`, `Muted`, `AccentRule`, `Warn`; Schlaf-Farben `DeepColor` (#6C5CE7), `RemColor` (=Blue), `LightColor` (#B9A7FF), `AwakeColor` (=Orange).
- **Typografie:** Serif-Display/Headings (z. B. `titleLarge`), Sans-Body; `labelSmall` 10.5 sp, bold, letterSpacing 1.8 (Uppercase-Labels); kleine 9–11.5-sp-Metadaten.
- **Abstände:** `Space.xs=4`, `s=8`, `m=12`, `l=16`, `xl=24` dp; Screen-Padding typ. 16 dp, vertikale Listen-Abstände 12 dp, Bottom-Padding 120 dp (FAB-Bereich) bzw. 24 dp.
- **Radien:** `Radius.s=12`, `m=16`, `l=22`, `xl=30` dp; Karten/Pills nutzen 14–22 dp; Buttons 14–16 dp.
- **Elevation:** 0/1/3/8 dp; `AppCard` mit 20 dp Innenabstand, farbigem Akzentbalken/Titel; `AppSheet` = `ModalBottomSheet` mit `Surf`-Hintergrund; Snackbars/Haptik (`LongPress`, `TextHandleMove`) vielfach.
- Diagramme sind eigene Canvas-Composables (kein MPAndroidChart o. ä.); Widget-Farben kommen aus `values`/`values-night` (`widget_*`, Ring als Bitmap).

---

## 10) TRAINING & LIFTOFF

### CSV-Importer (`CsvImporter`)
- Quelle: `ContentResolver`-URI (SAF) oder Text; BOM-Entfernung; Delimiter = `,`, `;` oder Tab (häufigstes in Zeile 1); eigener RFC-4180-ähnlicher Parser mit Quotes.
- Header: erste Zeile als Header erkannt, falls Buchstaben und keine Datumswerte; normalisiert (lowercase, Sonderzeichen→Space); sonst Default-Spalten `date,name,duration,description`. Spalten werden zuerst exakt, dann per `contains`, dann per Inhalt gesucht:
  - Exercise: `exercise name`, `exercise`, `movement`, `lift`.
  - Datum: `workout date`, `date`, `datum`, `start time`, `start`, `timestamp`, `performed`, `created`, `day` (sonst Inhaltssuche nach Datum).
  - Dauer: `duration`, `dauer`, `elapsed`, `total time`, `length`, `minutes`, `mins`, `time spent`.
  - Beschreibung: `description`, `notes`, `note`, `notiz`, `notizen`, `comments`, `comment`, `details`, `summary`, `beschreibung` (sonst längste Textspalte).
  - Kalorien: `calories`, `kcal`, `kalorien`, `energy`, `energie`.
  - Sätze: `reps`, `repetitions`; `weight`, `load`, `kg`, `lbs`; Einheit `lb` wenn Header `lb` enthält.
  - Workout-Name: `workout name`, `workout`, `name`, `title`, `routine`, `session`, `program` (sonst Inhaltssuche).
- Datumsformate (strict, Locale ENGLISH, optional `H:mm[:ss]`, ISO `T`/Millis/Zone werden bereinigt): `uuuu-M-d`, `uuuu/M/d`, `d.M.uuuu`, `d/M/uuuu`, `M/d/uuuu`, `d-M-uuuu`, `d MMM uuuu`, `d MMMM uuuu`, `MMM d, uuuu`, `MMMM d, uuuu`, `MMM d uuuu`; mind. 90 % der Datumswerte müssen passen, sonst Fehler.
- Dauer-Parsing: `45`, `45 min`, `1h 5m`, `01:05:00`, `1:05`, Sekunden/Minuten je Header (`sec`/`min`), nackte Zahl = Minuten (bzw. Sekunden wenn Header `sec`); 0–600 min.
- Zahl-Parsing `num`: erste Zahlenfolge, Einheiten ignoriert; `12,5`/`0,125` = Dezimalkomma, `1,234`/`1,234.5` (US-Tausender) und `1.234,5` (DE-Tausender) werden erkannt.
- Per-Set-Export: wenn `exercise`-Spalte und (`reps` oder `weight`) vorhanden → Gruppierung nach (Datum, Workout-Name); Übungen als `Name: w x r, w x r` (bzw. `r reps` ohne Gewicht) in Beschreibung, Dauer = Summe/übernommen, `type="WeightTraining"`, `source="csv"`. Ohne Per-Set: eine Zeile = ein Workout.
- IDs: deterministisch `hash("csv|$dt|$name")`, bei mehreren Workouts mit gleichem Datum+Name Suffix `#1`, `#2` …; `startTs` aus Datum/Uhrzeit; Re-Import derselben Datei überschreibt gleiche IDs (idempotent), Zähler added/updated/skipped in `CsvResult`.
- `parse` liefert `CsvResult(workouts, note, skipped)`; UI/Settings zeigt Hinweis (lokalisiert).

### Food-CSV-Importer (`FoodCsvImporter`)
- Quelle: `ContentResolver`-URI (SAF, gelesen über `CsvText.read` mit Encoding-Erkennung/8-MB-Limit) oder Text; BOM-Entfernung; alle Delimiter-Kandidaten `,`, `;`, Tab werden geparst; die erste passende Header-Zeile in den ersten 15 Zeilen gewinnt (Score aus erkannten Spalten), Vorspann-Zeilen werden übersprungen.
- Header-Normalisierung: lowercase, Nicht-Buchstaben/Zahlen → Space; Spalten exakt, dann per `contains` mit Ausschlüssen. Datum: `date, day, datum, tag, logged, start date, consumed on`; Energie: `energy kcal, kcal, calories, calorie, energie, kalorien, energy` (kJ ausgeschlossen); Protein: `protein g, protein, eiweiss, eiweiß`; Carbs: `carbs g, carbs, carbohydrates, kohlenhydrate` (`net carbs` ausgeschlossen, damit Cronometer `Carbs (g)` statt `Net Carbs (g)` trifft); Fett: `fat g, fat, fett, total fat, total fat g` (satur/trans/poly/mono/percent/prozent und deutsch `gesatt`/`gesätt`/`fettsauren`/`fettsäuren`/`mehrfach`/`einfach` ausgeschlossen); Ballaststoffe `fiber, fibre, ballaststoffe`; Zucker `sugars g, sugar g, total sugars g, total sugar g, sugars, sugar, zucker g, zucker` (ohne `alcohol`, `added`, `zugesetzt`); Natrium `sodium mg, sodium, natrium` (Header-Einheit `g` → ×1000 mg); Gramm `grams, gram, gramm, weight g, serving g, portion g, amount g, quantity g, menge g, menge in g`; Mahlzeit `group, meal, meal name, diary group, mahlzeit`; Name `food name, food, name, item, text, title, product, lebensmittel, speise, produkt, description`; geplant `planned, geplant`.
- Workout-Export-Schutz: Header mit `duration, workout, exercise, reps, repetitions, sets, routine, program` werden nie als Food erkannt. Food-Header braucht Datum + (Nährwertspalte oder explizite Food-Spalte); ohne Nährwertspalten (z. B. Cronometer `servings.csv` `Day,Time,Group,Food Name,Amount,Category`) → `recognized=true`, leere Liste, Hinweis `data_food_csv_no_nutrition` (kein Fallback auf den Workout-Parser).
- Cronometer „Export Daily Nutrition“: `Date, Group, Energy (kcal), Net Carbs (g), Carbs (g), Fiber (g), Sugars (g), Fat (g), Protein (g), Sodium (mg), Completed`; Gruppen-Zeilen (`Breakfast`, `Lunch`, `Dinner`, `Snacks`, …) werden je Mahlzeit ein Eintrag `Cronometer · <Group>`, `Total`/`Totals`-Zeilen (auch `… total`/`… totals`) werden übersprungen; ohne Group-Spalte heißt der Tageseintrag `Cronometer daily total` (`Cronometer Tagessumme`).
- Mahlzeit-Mapping: `breakfast/frühstück`, `lunch/mittag`, `dinner/abend/supper`, sonst `snack` (`normalizeMeal` + deutsche Begriffe).
- Datumsformate: `CsvImporter.DATE_FORMATS` (mind. 90 % der Datumswerte müssen passen); unlesbare Zeilen und leere Namen ohne Gruppe werden gezählt (`skipped`).
- IDs: deterministisch `(1L shl 42) + hash("food|$date|$meal|$name")`, bei Wiederholung Suffix `#1`, `#2` …; `Repo.saveFoods` schreibt per `upsertFoods` (REPLACE), `added`/`updated` über vorhandene IDs; kein Health-Connect-Export (wie bei Workouts); Meldungen `data_food_csv_import_result`/`data_food_import_summary`; Zähler `FoodCsvResult(foods, note, skipped, recognized)`.
- Einstieg: Settings-Karte „CSV-IMPORT“ → „Essen importieren (CSV)“ (`importFoodCsv(uri)` → `CsvImport.importUri`), Share-Target und Watched Folder über `SharedImport`/`CsvImport.parse`; beide Settings-Buttons erkennen Food und Workout automatisch (s. 1k).

### Shared Import (`SharedImport`) & JSON/Text
- JSON-Erkennung: Text beginnt mit `{`/`[`; rekursives Sammeln von Objekten mit `name|title|workout|workoutName|routine` und (`date|startTime|startedAt|start|timestamp|createdAt` oder `duration|durationMin|minutes`); verschachtelte `exercises` (Name/`exercise`, `sets` mit `weight|kg|load` + `reps|repetitions`) werden als `Name: wxr, …` in die Beschreibung übernommen; weitere Felder: `description|notes|comment`, `kcal|calories|energy`, `type|sport`, `avgHr|averageHeartRate`, `durationMin|duration|minutes` (0–600); Datum via ISO-Format oder `yyyy-M-d H:mm[:ss]`/`d.M.yyyy H:mm`, sonst heute; Start 12:00 lokal; `source="liftoff"`.
- Stabile IDs: `(1L shl 41) + (tag.hashCode().toLong() and 0xFFFFFFFFL)` mit `tag = "json|$date|$name"` (Text: `"text|${text.take(500)}"`).
- JSON ohne Workout-Objekte liefert `data_share_no_workouts` (kein Text-Fallback mehr).
- CSV-Erkennung im Shared Import (`looksLikeCsv`): ≥2 Zeilen; sucht in den ersten 15 Zeilen eine Header-Zeile mit ≥2 gleichen Delimitern und Header-Wort (`date|datum|day|exercise|workout|food|meal|kcal|calorie|energy|protein|carbs|group`) oder Datum in der Folgezeile (funktioniert auch mit Vorspann) → danach `CsvImport.parse`: Food-Treffer werden per `Repo.saveFoods` gespeichert (`data_food_import_summary`), Workout-Treffer per `saveWorkouts` (`data_liftoff_import`), eine erkannte Food-Tabelle ohne gültige Zeilen oder eine unbekannte Tabelle liefert deren Hinweis (`ImportSummary(0, 0, note)`).
- Plaintext-Fallback (entschärft): nur wenn `parseWorkout(text).exercises` nicht leer ist (erkennbare Übungen/Sätze wie „Bench Press: 80x8“), wird ein Workout angelegt; anderer Text (z. B. Chat-/Notiztext) liefert `ImportSummary(0, 0, data_share_no_workouts)` und schreibt nichts. Datum = erstes gültiges Datum im Text (`yyyy-M-d` oder `d.M.yyyy`, Jahr 2000–2100, sonst heute; `startTs` 12:00 für vergangene Tage, sonst jetzt). Name = erste Zeile, die kein Übungssatz ist (Datum/Uhrzeit darin entfernt, ≤60), sonst `data_default_workout_name`; Dauer 0, kcal 0, `type="WeightTraining"`, Beschreibung = Text (≤2000), `source="liftoff"`.
- Import: `upsertWorkouts` (REPLACE) bzw. `upsertFoods` (REPLACE), Zähler `added`/`updated` über vorhandene IDs; Workout-Meldung `data_liftoff_import`, Food-Meldung `data_food_import_summary`; keine Duplikate bei erneutem Share derselben Daten (gleiche IDs), außer Text ändert sich.
- Share-Target in `MainActivity`: eingehender Text/Stream → `importSharedText/importSharedUri`; MIME-Filter s. Manifest.

### Watched Folder (`WatchFolder`, `WatchFolderWorker`)
- SAF-Tree-URI in Tokens `watch_folder`; Worker `liftoff_watch` periodisch **15 min**, `NetworkType.NOT_REQUIRED`, `ExistingPeriodicWorkPolicy.UPDATE`; gescannt werden Root und **eine** Unterordnerebene.
- Dateiendungen: `.csv`, `.json`, `.txt` (case-insensitiv); nur lesbare, nicht-leere Dateien (Encoding-Erkennung via `CsvText.read`, Limit 4 MB); Aufnahme über `SharedImport.importSummary` (Workouts und Food-CSV, z. B. Cronometer-Exporte im Ordner).
- Seen-Tracking: Key `"$docUri:$lastModified"` in Tokens `wf_seen` (zeilengetrennt); wenn >500 Einträge werden nur die letzten 300 behalten. `wf_last` speichert die letzte Importmeldung (Diagnostics/Settings).
- Geplanter Start in `HealthApp` bei gesetztem `watch_folder`; `BootReceiver`/Reconnect plant neu (`WatchFolder.schedule`).

### Routinen, Live-Workout, Rest-Timer, PRs, Progression
- **Routinen (`Routine`):** Name + `items` (serialisierte Übungsliste), ein Tap startet Live-Workout; anlegen, bearbeiten, duplizieren, löschen mit Undo; `createdTs`.
- **Live-Workout (`ui/LiveWorkout.kt`, `LiveWorkoutLogic`):** Start leer oder aus Routine; Sätze (Gewicht, Wdh., Done), Rest-Timer, laufende Zeit; Satz-Done startet Timer; „Last time"-Hinweis + Ein-Tap-Übernahme; Übungsvorschläge (Historie + eingebaute Bibliothek nach Muskelgruppe); Satz löschen; Restdauer in `live_workout` SharedPreferences (`rest`, erlaubt 60/90/120/180); aktiver Zustand als JSON-Snapshot in `live_workout.state`; Finish erstellt Workout (Name, Dauer, Beschreibung aus Sätzen), Discard mit Bestätigung.
- **Rest-Timer (`notify/RestTimer.kt`):** Live-Countdown-Notification (Channel `rest_timer`, IMPORTANCE_LOW, ID 88), Skip-Action (`ACTION_SKIP`), exakter Alarm für Ende; bei Ende High-Channel `rest_timer_done` (IMPORTANCE_HIGH, Vibration, Kategorie ALARM) + In-App-Haptic/Snackbar wenn Prozess läuft; `RestTimerReceiver`/`ACTION_END`.
- **PRs (`ExerciseStats.kt`, `WorkoutParse.kt`):** e1RM pro Übung, bestes Satzvolumen (Gewicht×Wdh.), Best-Session-Volumen; Körpergewichtsübungen mit Wiederholungs-PRs; WorkoutParse liest Sätze aus Beschreibung (`Bench Press: 80x8, 80x8`), `lb`→kg.
- **Progressionsvorschlag:** aus letztem Training/„Last time" + PR-/Volumenlogik (UI-Hinweis im Training/Live-Workout; keine Automatik, nur Vorschlag).
- **Quellen-Labels:** `manual` (manuell), `csv`, `liftoff`, `health_connect`, Legacy `strava` (nur Label-Altlast; kein Strava-Sync). Quelle wird in Trainingliste und Filter angezeigt/sortiert.

---

## 11) NUTRITION

- **Suche:** `FoodSearchDialog` — lokale Treffer (My Foods + Recent mit Favoriten-Stern, case-insensitiv), Open-Food-Facts-Namenssuche erst ab **3 Zeichen**, **500 ms Debounce**, nur online; Offline-/Mindestlängen-/Kein-Treffer-Hinweise; Treffer sind Per-100-g-Produkte → `PortionDialog`.
- **Barcode:** `BarcodeScannerScreen` (CameraX Preview + ML Kit, Formate EAN-13, EAN-8, UPC-A, UPC-E; Permission-Flow mit „Erneut fragen"/App-Settings; Schließen-Button) → `vm.lookupBarcode` → `OpenFoodFacts.fetch(code)` (offline Hinweis, nicht gefunden Hinweis, Fehler mit Meldung) → `scanned` → `PortionDialog`.
- **Portion/Dialog:** Mahlzeit-Chips zuerst, Per-100-g-Anzeige, optionale Korrektur aller 7 Werte, Gramm-Feld, Quick-Chips (servingG, 50/100/150/200 g), gespeicherte Portionen (`portion`: foodKey, Label, Gramm; anlegen/löschen), Live-Summen, „letzte Grammzahl" (`last_grams`).
- **Foto:** Kamera/Galerie → `logPhoto` (siehe 8) → KI extrahiert `<dish>`/`<item>` → Bestätigungskarte (`PendingItemsDialog`, mit Gramm-Anpassung, Kandidatenwechsel, Entfernen, Quelle-Badge, „Speichern"). Voice- und Hintergrund-Calls nutzen dieselbe Karte bzw. die dauerhafte Warteschlange (`PendingFoodStore`); ohne Bestätigung wird nichts gespeichert.
- **Label-Foto:** Kamera/Galerie → `readLabel` → `scanned` → PortionDialog (Werte editierbar).
- **Voice:** System-Speech-Recognizer (`RecognizerIntent`, EXTRA_LANGUAGE_MODEL free_form, lokalisierter Prompt), Ergebnis → `voiceLog` an Dietitian-Persona; `onItems` → Bestätigungskarte (bzw. `PendingFoodStore` ohne UI), nie Direktsave; Fehler bei fehlendem Recognizer.
- **Manueller Editor (`FoodEditorDialog`):** Name, kcal/P/C/F/Fiber/Sugar/Sodium, Gramm, Mahlzeit, planned, optional als Favorit speichern; beim Editieren werden Werte bei Grammänderung proportional skaliert (außer geplante/Standalone? siehe Code: `scaledTo`/Rescale), Löschen mit Undo.
- **Copy:** „Copy previous day" (geplante Einträge werden nicht als gegessen kopiert), Meal-Kopie in andere Mahlzeit (Dishes bleiben zusammen), Meal-Templates (`meal_template`: Zeilen `name|kcal|protein|carbs|fat|fiber`) anwenden/löschen (Inline-Undo).
- **Custom Foods / Favoriten:** `custom_food` mit `favorite`-Flag, Stern-Toggle in My Foods und Suche, max. 4 Favoriten + 6 Recent als Quick-Add.
- **Rezepte:** `RecipeDialog` (manuell: Zeilen `name, kcal, protein, carbs, fat[, fiber]`, Division durch Portionen), `RecipeAiDialog` (URL/Text, mind. 20 Zeichen, `RecipeText` + `Coach.recipeFromText`, Ergebnis-Draft, speichern), `SavedRecipe` in Tokens `recipes_json` (JSON, Schema 2 `HealthCoachRecipes` für Export/Import), Portionen ½/1/2 loggen, Rezepttext einklappbar, Löschen; Dishes als Rezept speichern (`saveDishAsRecipe`).
- **Dishes:** AI oder `DishBuilderDialog`; Zutaten per Lookup (Text + Gramm, online/Historie/Cache), Quick-Add aus Favoriten/Recent, manuell; Gramm-Rescale; vollständige Makros editierbar; geplant-Flag; Detailkarte mit Zutaten, Kalorienanteil, „Nochmal" (Datum heute/gestern, Mahlzeit, ½/1/2), „Als Rezept", Löschen mit Bestätigung; alle Zutaten sind normale `food`-Zeilen mit `dishId`; `Repo.syncDish` pflegt Kopfzeile (Gramm, Mahlzeit, löscht Dish bei leer).
- **Wasser:** Ziel in Tokens `water_goal` (Default **3000 ml**, Bereich 500–10000, `Repo.DEFAULT_WATER_GOAL`/`waterGoalMl`; `Reminders.WATER_GOAL=3000` ungenutzt); `WaterCard` mit +250/+500 ml, Undo (letzter Eintrag des Tages), eigenem Betrag 1–2000 ml, Ziel ändern; Wasser wird pro `selectedDate` gebucht; KI/Widget/Tile nutzen 250 ml (KI 1–2000 ml); Export als `HydrationRecord`.
- **Wochenplan (`MealPlanScreen`):** Vollbild Mo–So, Wochenwechsel/„Heute", Tageschips mit geplanten kcal, Segmented Tabs „Plan"/„Einkauf", „Woche füllen" (Rezepte), „Vorwoche kopieren", „Woche leeren" (Bestätigung), Tages-/Wochen-Makros, 4 Mahlzeiten-Sektionen mit Einträgen (Portion ändern 0.5/1/1.5/2/3, „Gegessen" verschiebt in Food, löschen, hinzufügen aus Rezept (½/1) / Favorit / manuell), Einkaufsliste (Name/Menge, „Aus Plan füllen", Checkbox, löschen, erledigt/Plan-Einträge leeren, als Text teilen).
- **Web-Nährwerte & Cache (`FoodLookup`):** `parseNutritionFromText` liest Makros nur innerhalb derselben Zeile, zuerst „Fett 7,5 g“ (Label vor Wert), sonst „7,5 g Fett“ (Wert vor Label); dadurch keine Nachbarwerte aus Prosa wie „7,5 g Fett und 59,5 g Kohlenhydrate“. Makros müssen 0–100 g sein; „je/pro/per/each 100 kcal“ wird als Referenzspalte übersprungen; kcal-Kandidaten werden nach Abstand zu den Makro-Positionen plus Atwater-Abweichung (Protein×4 + Carbs×4 + Fett×9) gewählt, damit Portions- und Vergleichswerte außerhalb der Tabelle nicht gewinnen. Rückgabe `WebNutrition(kcal, protein, carbs, fat, fiber, sugar, sodium)`. `remember()` überschreibt bei erneutem Bestätigen eines Cache-Kandidaten die Quelle nicht mit `cache`, sondern behält `sourceLabel` der Originalquelle (`web`/`estimate`/…).
- **Felder:** kcal, Protein, Carbs, Fat, Fiber, Sugar, Sodium (alle `Int` in `food`; `Food`-Werte pro Portion, nicht pro 100 g); gespeichert in Room, exportiert in Health Connect (`NutritionRecord` inkl. Fiber/Sugar/Sodium), JSON-Backup (Food inkl. aller Felder), CSV-Export Food (Header/Spalten in `Backup.exportFoodCsv`), nicht im KI-Datenblock als Einzelwerte für Fiber/Sugar/Sodium? doch: `FOOD LOG` listet sie soweit vorhanden (laut README/Coach-Prompt-Template). **Food-CSV-Import:** `FoodCsvImporter` (Cronometer „Daily Nutrition“, eigener Export, andere Apps) über Settings/Share/Watched Folder, siehe Abschnitt 10.

---

## 12) HEALTH & INSIGHTS

- **Schlaf-Score (`Insights.sleepPoints`/`sleepParts`/`HealthCalc.sleepScore`):** max. 100 = Dauer 55 (Anteil `sleepMin/sleepGoalMin`, gedeckelt bei 1) + Regeneration 30 (Anteil `(deepMin+remMin)/sleepMin` gegen 40 %, gedeckelt; ohne Stages fest 15) + Effizienz 15 (`sleepMin/(sleepMin+awakeMin)` gegen 90 %, gedeckelt); 0 wenn `sleepMin<=0`; `scoreLabel`-Text (lokalisiert); `SleepPart`-Balken zeigen Punkte/Max.
- **Frische:** `sleepAgeDays(date, today)` = Tage zwischen Schlafdatum und heute; `isFreshSleep` = 0 oder 1 (letzte Nacht); älterer Schlaf wird mit Datum und „stale"-Hinweis angezeigt, Readiness nur mit frischem Schlaf.
- **Schlafschuld (`sleepDebtMin`):** Summe `max(0, need - sleepMin)` über die letzten **7 geloggten Nächte** (Default `need=480` min); Anzeige „keine Schuld" oder `hm(debt)` + Text mit Anzahl Nächte/Ziel.
- **Konsistenz (`sleepConsistency`):** letzte **14** Nächte mit Schlaf, mind. 4 Nächte sonst `null`; `100 - 0.8 * Standardabweichung(Minuten)`, clamped 0–100; Interpretation ≥80 regelmäßig, ≥60 schwankend, sonst unregelmäßig.
- **Readiness (`readiness`):** nur App-Schätzung, kein medizinischer Wert (Disclaimer). Gewichte: Schlafscore 40 %, Schlafschuld 20 % (Score = 100 − (debt/(geloggte Nächte×Ziel))/0.25×100, clamp 0–100), niedrigster Ruhepuls letzte Nacht vs. eigenes **14-Tage**-Baseline (Score = 80 − Differenz×6, clamp 20–100; ohne Historie 70, Detail-Text), Trainingslast letzte **2 Tage** (Summe Minuten; Score = 100 − Minuten×0.4, clamp 30–100). Gesamtwert = gewichtete Summe/100; `parts` mit Label/Score/Gewicht/Detail. Anzeige nur bei `freshSleep != null`.
- **Trend-Insight (`sleepTrainingInsight`):** letzte **30 Tage**; Trainingsminuten je Tag nach Nächten mit ≥7 h vs. <7 h Schlaf; mind. 5 „gute" und 3 „schlechte" Tage; Differenz <5 min = „gleich", sonst mehr/weniger Minuten; sonst `null`.
- **Charts:** 7/14/30/90-Tage-Chips gelten auf Health einheitlich für Schlaf, Schritte, HF, Gewicht und Messungen; bei 30/90 Tagen werden Schlaf/Schritte/HF zu **Wochenmitteln** (Montag-basiert, `weeklyBuckets`), Gewicht/Messungen bleiben Tageswerte. `LineChart`/`BarChart` mit Tap/Drag-Scrub, Haptik, Tooltip-Zeile oben, Gridlines, gestrichelter Gold-Ziel-Linie, Max-Label unten rechts, Animation (600–900 ms); Empty States `chart_no_data`; `Donut` für Schlafstadien (Fallback „Asleep"-Slice); `StackedMacroChart` für Makros; `StackedBar`/`Ring`/`Sparkline`.
- **Gewicht/Körperfett:** HC-Sync (Erst-Backfill 365 Tage, danach 30) + manueller Eintrag (`WeightDialog`: kg, optional Körperfett; `Body(ts, kg, fat, null)`); Anzeige letzter Wert, BMI + Kategorie + gesunder Bereich (Größe nötig), Gewichts-Chart (nicht null-basiert), Veränderung erster→letzter Wert im Range, Körperfett-Änderung ab ≥2 Werten; Muskelmasse nur wenn vorhanden (HC liefert keine, manuell auch nicht).
- **Gewichtsziel & Trend (`weightTrend`):** Ziel in 0.1 kg in Tokens `weight_goal`; Fortschritt vom ältesten bis neuesten Gewicht (Richtung beachtet), erreicht bei <0.05 kg Abstand, ETA aus `WeightTrend` (30-Tage-Fenster, ≥2 Punkte, ≥3 Tage Abstand; `perWeekKg`, `daysToGoal` nur bei Bewegung Richtung Ziel; Anzeige Tage <14 sonst Wochen).
- **Körpermaße (`Measurement`):** Taille, Hüfte, Brust, Nacken, Arm in cm (0 = nicht gemessen), `MeasurementSheet`, Karte mit Chips, Trend-Chart, Historie, Löschen mit Bestätigung; Backup inkl. `measurements`.
- **Vitals:** HRV, SpO2, Atemfrequenz, Ruhepuls (letzter Wert, Datum, Mini-Trend 14 Werte, Ø-Anzeigen in Karten); Workout-Write-Back-Button („noch nicht exportierte manuelle Workouts").
- **Zielrechner (`TargetCalculatorCard`):** Mifflin-St Jeor aus Geschlecht (`m`/`f`), Alter/Geburtsjahr, Größe, Gewicht, Aktivitätslevel (5 Stufen), Ziel (abnehmen/halten/zunehmen); zeigt BMR/TDEE + Vorschlag (kcal/P/C/F/Fiber), „Übernehmen" speichert Targets + Größe + `sex`/`birth_year`/`activity_level`/`energy_goal` in Tokens (nur `sex`/`birth_year`/`activity_level` im Backup; `energy_goal` nicht in Backup-Settings).

---

## 13) AUTOMATION & ECOSYSTEM

### Widget (`widget/HealthWidget.kt`, Glance)
- Inhalt: fester dunkler Hintergrund (`#11161D`), Kalorienring (als Bitmap, Farbe normal rosa / über Ziel rot), kcal-Zeile + Ziel-Zeile („X kcal übrig" bzw. „X über Ziel"), geplante kcal (wenn >0), Protein-Zeile + Fortschrittsbalken (Protein-Ziel an Trainingstagen angepasst), Wasser-Zeile, Zusatzziel-Zeile für übliches Lebensmittel (Quick-Log-Button), „+250 ml"-Button, „Log food"-Button.
- Aktionen: „Log food" startet MainActivity (Nutrition-Tab + Foto-Sheet via `openPhoto`), „+250 ml" `ActionCallback` → `Repo.addWater(250)`, „übliches Lebensmittel" loggt den Vorschlag (food-Row/Repo).
- Update: stündlicher WorkManager-Job `widget_update` (1 h, KEEP) + Refresh nach jedem Food/Water-Schreibvorgang (`Repo.refreshWidget`) + Restore. Alle Labels über `R.string` außer dem hartcodierten `"+250 ml"`.

### Quick Settings Tile (`tile/WaterTileService.kt`)
- Ein Tap = +250 ml Wasser über `Repo.addWater(appContext, 250)`, Toast mit lokalisiertem Text und aktuellem Tagesstand (`tile_toast`), Tile aktiv (`STATE_ACTIVE`), Label `tile_label`, ab API 29 Subtitle `tile_subtitle` mit ml (lokalisiert). Aktualisierung im `onStartCommand`/Tile-Listener; kein Öffnen der App.

### Reminders (`notify/Reminders.kt`)
- Exakte Alarme via `AlarmManager.setExactAndAllowWhileIdle` (RTC_WAKEUP), Fallback `setAndAllowWhileIdle` ohne Exact-Permission; `reschedule` cancelt alle alten Alarme + Legacy-WorkManager-Jobs und plant neu aus Tokens; BootReceiver/Zeit-/Zeitzonenänderung plant neu.
- Tokens: `rem_meals`, `rem_water`, `rem_evening`, `rem_planned`, `rem_workout` (0/1); Zeiten in Minuten nach Mitternacht: `rem_m1` (Default 720 = 12:00), `rem_m2` (1080 = 18:00), `rem_ws` (540 = 09:00), `rem_we` (1260 = 21:00), `rem_et` (1230 = 20:30), `rem_pt` (1020 = 17:00), `rem_wt` (1020 = 17:00); `rem_wi` Intervall in Stunden (Default 2, 1–12); `rem_wd` Wochentags-Bitmaske (Montag Bit 0, Default 0x1F = alle Tage).
- Slots/Kinds: `meal` (zwei Slots), `water` (festes Raster ab Fensterstart + n×Intervall, auch über Mitternacht), `evening`, `planned`, `workout`. Jeder Slot plant beim Feuern seinen nächsten Lauf (`delayTo`/`nextWaterDelay`). Wasser zeigt nur innerhalb Fenster und wenn Tagesmenge < Ziel; geplante Mahlzeit nur wenn heute geplante Einträge existieren; Training nur an passenden Wochentagen; Abendcheck berechnet Rest-kcal/Protein, schlägt Snack aus Historie vor.
- Notification-Aktionen: Standard `Snooze 10 min` + `Skip today`; Abendcheck `Log snack` (loggt Vorschlag), `Later (30 min)`, `Skip today`; Notification-Texte/Channels/Titel/Aktionen über `R.string` (lokalisiert). Notification-IDs: Wasser 77, Abend 78, geplant 79, Training 80, Fasten 87, Rest 88; Channels `reminders`, `rest_timer`, `rest_timer_done`, `fast_goal`.
- Fasten: `FastReminder.schedule` exakter Alarm zum Zielzeitpunkt, Notification bei Erreichen (öffnet Nutrition), `cancel` beim Beenden.

### Shortcuts & Share-Targets
- Shortcuts s. Manifest/Abschnitt 4; Aktionen landen als `pendingTab`/`pendingAction` im MainViewModel (Nutrition: `add_food` öffnet FAB-Sheet, `label` öffnet Label-Sheet, `water` bucht 250 ml, `plan` öffnet MealPlan, `ask_coach` öffnet Coach mit Persona general).
- Share-Target: `ACTION_SEND` für Text/JSON/CSV/Excel/Octet-Stream → `importSharedUri/text` → `SharedImport` → Workouts-Tabelle (JSON/Workout-CSV/erkannter Trainings-Text) oder Food-Tabelle (Food-CSV, z. B. Cronometer) mit added/updated-Meldung; kein Share-Target für Bilder/Dokumente ins Chat.

### Backup/Restore (`data/Backup.kt`, `AutoBackup.kt`, `BackupArchive.kt`, `BackupCrypto.kt`)
- **JSON:** `app="HealthCoach"`, `schema=16`, `exportedAt`; enthält `settings` (LONG_SETTINGS + STRING_SETTINGS), `daily`, `body`, `measurements`, `workouts`, `workoutSets`, `dishes`, `food`, `water`, `reports`, `customFoods`, `templates`, `threads`, `chats`, `routines`, `fasts`, `portions`, `mealPlan`, `shopping`, `productCache`, optional `photoFiles`; komprimiert? nein, reines JSON (UTF-8).
- **LONG_SETTINGS:** `t_kcal, t_protein, t_carbs, t_fat, t_fiber, t_sugar, t_sodium, water_goal, weight_goal, fast_goal, step_goal, sleep_goal, height_cm, workout_goal, rem_meals, rem_water, rem_m1, rem_m2, rem_ws, rem_we, rem_wi, rem_evening, rem_et, rem_planned, rem_pt, rem_workout, rem_wt, rem_wd, auto_backup, birth_year, activity_level`. **STRING_SETTINGS:** `profile, style_general, style_nutrition, style_training, style_health, sex, activity, recipes_json`. Nullen werden mit exportiert, damit Restore Erinnerungen/Ziele auch abschalten kann. **`ai_key` wird nie exportiert.**
- **Nicht im JSON:** `pending_food_items` und `pending_ai_actions` (unbestätigte KI-Queues bleiben gerätelokal), `auto_backup_key` (Geräteschlüssel für lokale Auto-Backups), `chat.imagePath` wird für `.hcb` über `photoFiles`-Mapping ersetzt; `food.hcId`, `water.hcId` und `workout.hcId` werden exportiert/restauriert; ein ungesetztes `autopilot` wird als 1 exportiert (Default = Vorschlagen). `last_grams`, `briefing_*`, `thread_*`/`thread_mem_*`, `hc_*` Flags, `theme_mode`, `onboarded`, `last_meal`, `watch_folder`/`wf_*`, `energy_goal`, `auto_backup_last` sind nicht Teil der Settings.
- **`.hcb`/ZIP (`BackupArchive`):** ZIP mit `backup.json` + `photos/` (Chat-Fotos); Max-Eintrag 25 MB, Gesamt 250 MB, Backup-Leselimit 128 MB. Ohne Passwort normales ZIP; mit Passwort Verschlüsselung der **gesamten** Archiv-Bytes in Envelope `{"app":"HealthCoachVault","v":1,"kdf":"pbkdf2-sha256","iter":120000,"salt":…,"data":…}` (AES-256-GCM; ZIP-Prefix `HCZIP:`), Passwort min. nicht-leer.
- **Restore:** akzeptiert altes JSON, verschlüsselte Datei, `.hcb`; falsches/fehlendes Passwort → `BackupWrongPassword`/`BackupPasswordRequired` → Passwortdialog (erneut fragen). Modi: **Merge** (vorhandene Zeilen mit gleicher ID werden via REPLACE überschrieben, Rest bleibt) und **Replace** (`wipeAll` vorher, danach Geräte-Settings wiederherstellen). **Device-local (nicht aus Datei):** `ai_key`, `ai_base`, `ai_model`, `backup_tree`, `backup_pw`, `auto_backup_key`, `onboarded`, `hc_export`, `watch_folder`, `theme_mode`, `last_meal`. Nach Restore: `Reminders.reschedule`, `AutoBackup.schedule`, `Repo.refreshWidget`, FastReminder, `reloadFromTokens`, `dataEpoch++`.
- **Auto-Backup:** täglicher WorkManager `auto_backup_work` (1 Tag); ohne SAF-Ordner lokales, immer verschlüsseltes JSON `healthcoach-auto-YYYY-MM-DD.json` in `filesDir/backups` (app-privat; alte JSON-Dateien aus dem externen Ordner werden per `migrateLegacy` verschlüsselt übernommen); Verschlüsselung mit `backup_pw` oder zufälligem `auto_backup_key` in Tokens; atomarer Ersatz per `Files.move` (`ATOMIC_MOVE`/`REPLACE_EXISTING`; alte Datei bleibt bei Fehlschlag erhalten); mit SAF-Ordner (`backup_tree`) `.hcb`-Archive `healthcoach-auto-YYYY-MM-DD.hcb` (Temp + Rename, Größenprüfung); Aufbewahrung einstellbar 1–30 (Default 7); Schreibfehler werden über `data_backup_write_failed` gemeldet; `auto_backup_last` wird auch bei manuellem Export gesetzt; `AutoBackup.lastMs` liest diesen Wert.
- **Weitere Exporte:** `exportFoodCsv`, `exportWorkoutsCsv`, `exportRecipesJson`/`importRecipesJson` (`app="HealthCoachRecipes"`, `schema=2`, `exportedAt`, customFoods + templates); Datei-Limits/Fehlerbehandlung mit lokalisierten Fehlermeldungen (außer internen `error(...)`-Texten in AutoBackup/BackupCrypto/RecipeText, die via Wrapper teilweise roh durchgereicht werden).
- **Diagnostics-Karte:** Health-Connect verfügbar/verbunden/Permissions, letzter Sync-Text + Fehler (`err_hc`/`last_sync`), AI-Key konfiguriert ja/nein, Widget platziert, Tile, Notification-Permission, Watched Folder gesetzt + `wf_last`, ggf. Workout-Export-Status. (Konkrete Kartenwerte aus `SettingsScreen.kt`, read-only.)

---

## 14) LOKALISIERUNG

- **Struktur:** `res/values/` (Englisch) und `res/values-de/` (Deutsch) enthalten **je 18 `strings*.xml`** mit identischen Key-Sets; `StringParityTest` prüft bei jedem Testlauf, dass alle String- und Plural-Keys in beiden Sprachen übereinstimmen und jede EN-Datei eine DE-Datei hat:
  | Datei | Strings | Plurals | Datei | Strings | Plurals |
  |---|---|---|---|---|---|
  | strings.xml | 23 | 0 | strings_plan.xml | 29 | 0 |
  | strings_chat.xml | 83 | 2 | strings_premium.xml | 58 | 3 |
  | strings_core2.xml | 80 | 0 | strings_recipe2.xml | 2 | 0 |
  | strings_data.xml | 199 | 2 | strings_review.xml | 24 | 0 |
  | strings_dish.xml | 62 | 4 | strings_settings.xml | 172 | 0 |
  | strings_energy.xml | 32 | 0 | strings_share.xml | 12 | 0 |
  | strings_health.xml | 110 | 2 | strings_training.xml | 100 | 4 |
  | strings_live.xml | 39 | 0 | strings_ui.xml | 175 | 1 |
  | strings_notify.xml | 39 | 1 | strings_nutrition.xml | 224 | 1 |
  - Summe **1.463 Strings + 20 Plurals** je Sprache (identische Key-Sets EN/DE). `values/` enthält zusätzlich `colors.xml` (inkl. Widget-Farben) und `styles.xml`, `values-night/` nur `colors.xml` (Widget dunkel); `values-de/` nur Strings (Farben/Theme sind sprachneutral).
- **Verhalten:** App folgt der Systemsprache (Android-Ressourcenqualifier), **kein In-App-Sprachumschalter**. Theme (System/Hell/Dunkel) ist separat wählbar (`theme_mode`). Widget, Tile, Notifications, Shortcuts, Reminder-Texte, Fehlermeldungen aus `friendly()` und Datums-/Zahlenformatierungen sind lokalisiert (soweit `R.string`/Locale).
- **KI:** Prompts, System-Personas, Schätzregeln und Tool-/Tag-Anweisungen sind fest englisch. Die Antwortsprache wird aus der App-Sprache abgeleitet (`Coach.appLanguage()` aus `resources.configuration.locales[0]`: `de` → Deutsch, sonst Englisch), nicht aus der Nutzernachricht oder Historie. Die `LANGUAGE`-Regel verlangt eine vollständige Antwort nur in dieser Sprache, verbietet Mischung und verlangt die Übersetzung von Prompt-Überschriften/-Labels; Deutsch mit „du" außer der Nutzer schreibt „Sie". Gleiches gilt für Briefing und Wochen-/Monatsreport.
- **Plurals (KI-Bestätigung):** `pending_dish_header`, `data_coach_dishes_ready` (kombiniert mit `dish_ingredients_count` als `%2$s`), `data_coach_items_ready`, `ai_items_planned`, `ai_items_planned_one_dish`, `ai_items_logged` und `ai_items_logged_one_dish` sind in EN/DE als `<plurals>` gepflegt (Gericht, Zutat, Eintrag, Produkt; auch 1 Gericht mit 1 Zutat bzw. 1 Eintrag). `ai_items_planned_dishes`/`ai_items_logged_dishes` gelten nur noch für ≥2 Gerichte. Neu: `data_coach_actions_waiting` (Anzahl zurückgehaltener destruktiver KI-Aktionen) sowie `a11y_*` für Screenreader-Beschreibungen.
- **Hartcodierte Strings / Stellen (nicht über Ressourcen):**
  - `widget/HealthWidget.kt`: Widget-Texte und Button-Label laufen über `R.string` (`widget_add_water`); der statische Schnellzugriff `dash_quick_water` ist ebenfalls lokalisiert.
  - `data/FoodLookup.kt`: `fromHistory(f, label)`/`estimateCandidate(q, label)` verlangen seit 1m ein explizit lokalisiertes `label` (keine hartcodierten „Verlauf"/„Estimate"-Defaults mehr; `resolve()` übergibt `lookup_source_history`/`lookup_source_estimate`); `"Open Food Facts"` (Markenname) und Web-Host-Labels bleiben fest.
  - `MainViewModelCoach.kt`: Thread-Titel `"New chat"` beim Anlegen (Anzeige in ChatScreen über `chat_new_chat` lokalisiert? Titel wird in DB als `"New chat"` gespeichert; Migration legt `'Earlier chat'` fest an — englisch in der Threadliste, sofern nicht umbenannt/übersetzt).
  - `ai/Coach.kt`/`ai/CoachReports.kt`: Fehler-/Fallbacktexte (`"No AI_API_KEY set in local.properties"`, `"The AI returned no answer"`, `"The AI returned an empty answer (... Tap Retry.)"`, `"Could not read the photo"`, `"The AI returned no nutrition values"`, `"The label has no calories"`, `"The AI returned no recipe"`, `"AI_API_KEY is not set"`, `"Workout"`, `"Label product"`, `"Reply with the single word OK."`, `"offline"`, `"empty stream"`, HTTP-Texte) — werden über `friendly()` größtenteils gemappt; einige (z. B. `"Label product"`, `"Workout"`, Rezept-Fallbacks) können als Daten/Text sichtbar werden.
  - `data/SharedImport.kt`/`CsvImporter.kt`: Fallback-Namen `"Workout"`, `type="WeightTraining"`, `source`-Werte (technische Strings, UI mappt Quelle auf lokalisierte Labels); `FileUtil`: `"(file shortened)"` im extrahierten Dokumenttext; `RecipeText`: `"Not a link"`, `"The page has no readable recipe text"` (werden über Fehler-Wrapper englisch angezeigt).
  - `data/Backup.kt`/`AutoBackup.kt`/`BackupCrypto.kt`: interne `error("File too large")`, `"Backup folder is not available"`, `"Not writable"`, `"Could not create the backup file"`, `"Empty backup password"` — teilweise via `data_backup_failed`/`data_restore_failed` mit englischem Detailtext angezeigt.
  - `data/FoodLookup.kt`-Web-/Estimate-Labels sowie diverse Fallback-Workout-Namen in KI/Import.
  - Zahlenformatierung nutzt teilweise `"%,d".format(...)`/`String.format` ohne explizite Locale (meist Default-Locale, aber Tausender-/Dezimaltrennung kann in `%,d` je nach Locale abweichen; `"%.1f"` ohne Locale in einigen Stellen → uneinheitlich).
- **Barrierefreiheit (Upgrade-Lauf 3):** `Ring`, `LineChart` und `BarChart` nehmen optionale `contentDescription`s (Clear-Semantics) und werden an den Hauptstellen (Readiness-/Kalorien-/Schritte-/Fasten-Ring, Schlaf-/Schritte-/HF-/Trainingschart) mit den neuen `a11y_*`-Strings beschrieben; Checkbox-Zeilen für geplant/Favorit in `FoodDetail`, `DishBuilder` und `NutritionScreen` sind als `toggleable(role = Role.Checkbox)` mit einer Aktion versehen; das Lösch-Icon gespeicherter Portionen hat eine 24-dp-Trefferfläche. In der CSV-/UX-Runde kamen `Sparkline`, `Donut`, `StackedBar` und `StackedMacroChart` hinzu (Schlafphasen, Vitals-Zellen, Makro-Chart; Clear-Semantics nur auf der Chart-Canvas, damit zentrale Donut-Texte und Legenden für TalkBack lesbar bleiben). Widget-Farben folgen jetzt dem System-Theme (`values`/`values-night`).

---

## 15) TESTS

**Start:** Im Projektroot `gradle :app:test` (JVM, JUnit 4 + Robolectric) bzw. `gradle :app:testDebugUnitTest`/`:app:testReleaseUnitTest`. Letzter voller Lauf Runde 1y (28.12.2026): **649 Tests (Debug), 96 Klassen, 0 Fehler/übersprungen** (neu `AppearanceTest.kt` mit 4 Tests, `BackupTest` um `theme_color`/`theme_design` erweitert); davor Runde 1x (27.12.2026): 645 Tests/95 Klassen mit `data/ReviewPassTest.kt` (4: Dezimalhelfer, Backup-Defaults/Merge/Dezimal-Roundtrip, RoutinePlanner, Schlafregelmäßigkeit/Muskelzuordnung/QuickCommands), `MigrationSchemaTest` um `migrateFromV17` erweitert, `CoachAccessTest`/`RegressionPolishTest` auf die `<log_dish>`-Bestätigung umgestellt; Release-Variante in 1x nicht gelaufen. Davor Runde 1q (25.12.2026): **571 Tests je Variante (Debug + Release), 84 Klassen, 0 Fehler/übersprungen** (neu: `MigrationV1Test` 2 — v1-Basis-Schema und v1-Teil-Schema → v16, Daten erhalten, Defaults, AUTOINCREMENT, Room-Schema-Validierung; davor 1p: `RegressionPolishTest` 11, `MainViewModelPendingTest` +1 = 569 / 83). Davor KI-Runde 1o: 557 Tests / 82 Klassen (`CoachAccessTest` 10). Davor Quick-Command-/Tag-Runde (24.12.2026): 455 Tests je Variante (Debug + Release), 68 Klassen, 0 Fehler/übersprungen (neu: `MainViewModelQuickCommandTest` 5 — Wochen-/Monatsreport per Quick Command über `Coach.httpCall`-Seam gespeichert, `undo` entfernt die letzte KI-Food-Aktion, Fasten-Start/-Ende, Freitext bleibt Coach; `QuickCommandTest` 5 — Report-/Undo-/Fasten-Routen inkl. EN/DE-Aliase und Satzzeichen; `CoachTagsTest` 41 — `<food>`-Sperre + 5 Duplikat-Tag-Tests, Lookup-Tests auf `<item>` umgestellt); `:app:assembleDebugAndroidTest` grün (5 Instrumentationstests in 4 Klassen kompiliert, nicht ausgeführt wegen fehlendem Emulator/Gerät). Neu in der Monatsreport-Runde: `CoachReportPromptTest` (3 — echter `monthlyReport()`-Request mit 60-Tage-Systemprompt, 30-Tage-User-Prompt mit `CURRENT PERIOD`/`PREVIOUS PERIOD`, 30-vs-30-Vergleichszahlen, Ausschluss älterer Daten, read-only + sanitisierte Antwort; `weeklyReport()` bleibt 14 Tage/7-vs-7; Halbengrenzen Tag 29/30/59/60). Neu in Upgrade-Lauf 3: `MigrationSchemaTest` (14 — Room-Schema-Validierung für jede Startversion v2–v15 beim Öffnen mit v16), seit 1q `MigrationV1Test` (2 — v1→v16), `StringParityTest` (1 — EN/DE-Key-Parität aller 18 String-Dateien), `MainViewModelWiringTest` (6 — Mitternachts-Rollover inkl. Ausblenden des alten Briefings und Nachziehen der Planwoche, Wasser-Undo am Vergangenheitstag, Pending-AI-Actions laden/verwerfen/bestätigen, lokaler Auto-Backup-Restore ohne Passwort); erweitert: `AutoBackupTest` (8 — verschlüsselter app-privater Auto-Backup, atomarer Ersatz inkl. Fehlerpfad, verschlüsselte Alt-Migration, Rotation), `CoachV2Test` (15 — destruktive Aktionen warten auf Bestätigung), `CoachTagsTest` (35 — `confirmSensitive`), `WorkoutSetsTest` (8 — `exercisesToDescription`, Legacy-Routine-Roundtrip). Im Food-CSV-Lauf: `FoodCsvImporterTest` (10 — Header-Erkennung inkl. Vorspann, Cronometer Daily Nutrition mit Gruppen/Total/Net-Carbs, eigener Export, deutsche Header, stabile IDs/Wiederholungen, übersprungene Zeilen, Servings ohne Nährwerte, Workout-CSV-Schutz), `SharedImportTest` (9 — strikter Text-Fallback ohne/mit erkannten Sätzen, Workout-CSV, Cronometer-Food-CSV idempotent, eigener Food-CSV mit Komma, Servings ohne Nährwerte, JSON-Import/Update, JSON ohne Workouts, leerer Share). Neu in der CSV-Import-/UX-Runde: `CsvTextTest` (5 — UTF-8 mit/ohne BOM, UTF-16-BOM, BOM-loses UTF-16, Windows-1252, `read` mit Limit), `CsvImportTest` (5 — Food-Import + Re-Import-Update, Workout-CSV über den Food-Pfad, Servings-Hinweis ohne Writes, Windows-1252-Datei mit Umlauten, unbekannte CSV); erweitert: `FoodCsvImporterTest` (13 — + FDDB/Yazio-Stil mit Dezimalkomma/`Menge (g)`, gesättigte Fette nicht als Fett, `Added Sugars` nicht als Zucker), `SharedImportTest` (13 — + deutsches Datum, Datum+Name-Erkennung inkl. Datum/Uhrzeit im Namen, Default-Name bei reinen Sätzen, CSV mit Vorspann), `CsvImporterTest` (8 — + Tausender-/Dezimaltrennzeichen).

**Historie:** 1g 352 Tests / 55 Klassen, Upgrade-Lauf 2 374 / 59, Upgrade-Lauf 3 402 / 62, Food-CSV-Import 421 / 64, CSV-/UX-Runde inkl. Review-Fixes 439 / 66, Monatsreport-Prompt-Runde 442 / 67, Quick-Command-/Tag-Runde 455 / 68, Companion-Runde 1n 547 / 81, KI-Runde 1o 557 / 82, QA-/Feinschliff-Runde 1p 569 / 83, Update-Schutz-Runde 1q 571 / 84, Chat-/Essens-Runde 1r 572 / 84, Verlaufs-Import-Runde 1s 584 / 87. Emulator-Prüfung mit lokalem Mock-KI-Server (Phase 0): Web-Nährwertseiten, Bestätigungskarte, Pluraltexte, App-Sprachregel DE/EN.

**Aktuelle Klassenverteilung (aus den Test-XML-Berichten, je Variante identisch):**

| Paket | Testklassen (Anzahl @Test) |
|---|---|
| ai | AiActionsFutureTest (4), AiActionsTest (5), AiActionsV2Test (4), AiEstimateTest (10), CoachAccessTest (10), CoachEstimateTest (3), CoachFixesTest (9), CoachImportTest (2), CoachPhase1Test (7), CoachReportPromptTest (3), CoachRetryTest (12), CoachTagsTest (41), CoachV2Test (15) |
| data | AdaptiveTargetsTest (7), AiConfigTest (4), AutoBackupTest (8), BackupCryptoTest (5), BackupTest (21), BackupV13Test (2), CsvImportTest (5), CsvImporterTest (8), CsvTextTest (5), DataSafetyTest (9), DishesTest (8), EnergyProfileTest (7), ExerciseStatsTest (5), FastingStatsTest (4), FileUtilTest (4), FoodCsvImporterTest (13), FoodLookupTest (22), FoodSuggestionsTest (6), HealthCalcTest (4), HistoryImportTest (5), LiveWorkoutLogicTest (6), MealPlanTest (6), MealsTest (3), MigrationSchemaTest (14), MigrationTest (1), NutrientBalanceTest (3), NutritionEstimateTest (7), NutritionStatsTest (4), OpenFoodFactsTest (6), PendingFoodStoreTest (3), PortionsTest (3), ProactiveTest (5), QuickCommandTest (5), RecipeTextTest (6), RegressionPolishTest (11), ReportFilterTest (3), SharedImportTest (13), WeeklyRecapTest (3), WeeklyReviewTest (12), WeightTrendTest (5), WorkoutParseTest (7), WorkoutSetsRepoTest (4), WorkoutSetsTest (8), WorkoutStatsTest (5) |
| notify | PendingFoodNotifyTest (2), ProactiveNotifyTest (8), RemindersTest (11) |
| root | MainViewModelActionLogTest (1), MainViewModelImportTest (5), MainViewModelPendingTest (6), MainViewModelQuickCommandTest (5), MainViewModelWiringTest (6), StringParityTest (1), TargetsReadTest (1) |
| sync | HealthSyncMergeTest (8) |
| ui | InsightsGoalTest (3), NutritionMathTest (4), RichTextLinksTest (3), RichTextTest (3), SleepFreshnessTest (3) |

**Nicht durch Tests abgedeckt:** echte LiftOff-/Cronometer-Exporte (nur Fixtures), echte Health-Connect-Geräte/SDK-Integration (nur Merge-/Helferlogik + `HcExport.workoutRecord`/Replace-Pfade ohne echten HC-Client), echte KI-/Netzwerk-Calls und SSE-Streaming gegen Provider (Retry/Stream-Fallback/Parallelität nur über Seams/Mocks getestet), Open-Food-Facts-/Web-Live-Antworten (nur Fixtures/Mocks), CameraX/ML-Kit-Scanning, Compose-UI-/Instrumentationstests (5 Smoke-Tests vorhanden und kompiliert, aber **nicht auf Gerät/Emulator ausgeführt**), echte AlarmManager-/WorkManager-Ausführung, Widget-/Tile-Rendering, Keystore/EncryptedSharedPreferences auf Gerät (Robolectric-Fallback), SAF-Backup-Roundtrip auf echtem Gerät, HyperOS-Doze/Background-Verhalten, echte Migration älterer installierter DBs auf einem Gerät (das Room-Endschema für jede Startversion v1–v15 ist durch `MigrationSchemaTest`/`MigrationV1Test` abgedeckt, nicht aber reale Upgrade-/Prozess-Todes-Pfade) und Performance/Netzwerk-Timeouts unter realen Bedingungen.

---

## 16) BEKANNTE PROBLEME / TODOS / RISIKEN

**Hinweis (Upgrade-Lauf 1g/3):** Die Nummern 1–29 sind historisch aus v1.5 und teils überholt. In 1g behoben: KI-Direktsave ohne Bestätigung (#5, jetzt `PendingFoodStore`), `<workout>`-Datum/defaultDate + Idempotenz/Dedupe (#6/#7, inkl. Legacy-`<food>` über Lookup-Pipeline #8), Health-Connect-Workout-Update/Delete/`hcId` + Stale-Cleanup (#10, außer Schlaf/Body), Lookup-Parallelität + KI-Retry (#19), Foto-Cleanup/Label-Temp/24-h-Regeln (#18), lokalisierte FoodLookup-Labels, `FileUtil`-Suffix, Rezept-Fetch-Fehler und Default-Workout-Namen (#17), Backup-Schema 15 mit Workout-`hcId` (alte Schema-Angabe in #2). In Upgrade-Lauf 3 zusätzlich behoben: #20 (lokale Auto-Backups app-privat + immer verschlüsselt), destruktive KI-Aktionen mit Bestätigungs-Gate (#5-Umfeld), Schema-Validierungstests für v2–v16. In der CSV-Import-/UX-Runde zusätzlich: Food-CSV-Import + einheitlicher CSV-Router (falscher Button schreibt nie in die falsche Tabelle), Encoding-Erkennung für Excel-Dateien, Datum/Name im Share-Text-Fallback, A11y-Beschreibungen für die restlichen Hauptcharts, Widget-Farben für Hell/Dunkel (#21 teilweise). In der Monatsreport-Runde zusätzlich behoben: #3/#4-Datenfenster und Prompt des Monatsreports (siehe 1l; `CoachReportPromptTest`). In der Quick-Command-/Tag-Runde (1m) zusätzlich: Legacy-`<food>` gesperrt (#8), Duplikat-Tags einmalig ausgeführt (#9), `FoodLookup`-Label-Defaults entfernt. Weiterhin offen: zentrale Defaults, echte Geräte-Checks (Health Connect, WorkManager, Instrumentation, Widget-Rendering, TalkBack), Provider-Tool-Calling, 3-s-Auto-Apply.

1. **`AppDb.kt` — erledigt (1q):** `fallbackToDestructiveMigrationFrom(1)` ist entfernt; `MIGRATION_1_2` übernimmt v1-Daten (Rebuild der Basis-Tabellen + Spaltenkopie), `AppDb.MIGRATIONS` umfasst 1→2 … 15→16, `exportSchema = true`, `MigrationSchemaTest` (v2–v16) + `MigrationV1Test` (v1→v16).
2. **`Backup.kt` vs. Room:** Backup-Schema ist **12**, Raum ist **13** (Messungen sind enthalten, Nummer nicht erhöht). README-Kopf nennt „Room (v12)" → Doku-Drift. Restore setzt `food.hcId`/`water.hcId` nicht; nach Restore können Health-Connect-Duplikate entstehen, weil Updates alte HC-Records nicht finden.
3. **Monatsreport (`Coach.monthlyReport`) — behoben (1l):** `buildSystemPrompt` erhält `dataDays = 60, bodyDays = 90` (Daily/Food/Water/Workouts 60 Tage, Food-Einzelzeilen für die letzten 14 Tage, ältere Tage als Tages-Totals, Body 90 Tage), `PERIOD COMPARISON` enthält `CURRENT PERIOD` (Tag 0–29) und `PREVIOUS PERIOD` (Tag 30–59) mit echten Zahlen; der User-Prompt fordert „last 30 days (today included)" und verweist explizit auf beide Perioden; Regressionstests in `CoachReportPromptTest` (3).
4. **Monats-/Wochenreports & Briefing — behoben (1g/1h/1l):** Monatsreport 60 Tage + 90 Tage Body, Wochenreport/Briefing 14 Tage; `max_tokens` pro Aufruftyp (Monthly 2200, Weekly 1400, Briefing 220), Food-Einzelzeilen im 60-Tage-Prompt nur für die letzten 14 Tage; `sanitizeReport` entfernt vollständige Tags jeder Schreibweise (Regex `<[a-zA-Z_][\w-]*>…</[a-zA-Z_][\w-]*(?:\s[^>]*)?>`) und ruft `stripTags` für unfertige Tags; getestet in `CoachPhase1Test` und `CoachReportPromptTest`.
5. **KI-Bestätigung umgehbar:** `<item>`/`<dish>` werden bei `onItems == null` direkt gespeichert (`Coach.applyActions`); betrifft mind. `voiceLog` (und andere Aufrufer ohne Callback). README verspricht Bestätigungskarte; offene Frage: gewollt für Voice?
6. **Workout-Tag-Datum:** `<workout>` nutzt `AiActions.resolveDate(j["date"], today)` statt `defaultDate`/`dateOverride`; ohne Datum landet ein auf einem Vergangenheitstag geloggtes Workout heute. Food/Wasser/Gewicht nutzen `defaultDate`.
7. **Workout-Tag ohne Idempotenz/Dedupe:** ID wird bei Kollision hochgezählt (`while (workoutById != null) id += 1`); erneutes Senden derselben Nachricht erzeugt ein weiteres Workout. Kein Abgleich mit Health Connect/CSV; `dedupeWorkouts()` ist Legacy (`strava`) und ungenutzt.
8. **Legacy `<food>` — behoben (1g/1m):** läuft nicht mehr direkt und wird seit 1m gar nicht mehr ausgeführt (kein Lookup, kein Write, keine Queue); Tag wird entfernt, Hinweis `data_coach_legacy_food_ignored`; Tests in `CoachTagsTest`.
9. **Tag-Entfernung — behoben (1m):** `dedupeActionTags(raw)` entfernt exakt gleiche Tags (Tag + normalisierter JSON-Inhalt) vor der Ausführung; identische Tags laufen einmal, unterschiedliche Inhalte weiter. Tests in `CoachTagsTest` (Wasser, Item, Schlüsselreihenfolge, Text bleibt).
10. **Health-Connect-Grenzen:** gelöschte HC-Daten verschwinden nicht aus Room; Workout-Write-Back kann nur anlegen, nicht aktualisieren/löschen (kein `hcId` für Workouts, kein Delete-Hook in `deleteWorkout`/`updateWorkout`); `hc_exported_workouts` wächst als CSV-String; keine Muskelmasse; Background-Permission wird angefragt, aber kein eigener Background-Read-Code; `sugar`/`sodium` im `NutritionRecord` geräteabhängig.
11. **Nutrition-/Stats-Zeitfenster:** `statsFood`/`statsWater` sind an `todayKey` gebunden (letzte 30 Tage ab heute), nicht an `selectedDate`; auf einem Vergangenheitstag zeigen `NutritionStatsDialog`/Fit-/Habit-Karten trotzdem Fenster relativ zu heute. `daily` lädt nur 89 Tage → 90-Tage-Ansicht kann den ältesten Tag verlieren. Offene Frage: gewollt oder Bug?
12. **Trainings-Proteinbonus:** `targetsToday`/`isTrainingDay` berücksichtigen nur `selectedDate == heute`; auf Vergangenheitstagen wird der Bonus nicht angewandt/angezeigt.
13. **Tote/legacy Codepfade:** `STRAVA_CLIENT_ID/SECRET`, `WITHINGS_CLIENT_ID/SECRET` in BuildConfig und Manifest-Queries? (nur BuildConfig) ohne Nutzung; `Workout.source`-Default `"strava"`; `dedupeWorkouts()`; `Reminders.WATER_GOAL=3000` ungenutzt (Duplikat zu `Repo.DEFAULT_WATER_GOAL` und Coach-Fallback 3000); `Strings` `strings_premium.xml` (58 Strings + 3 Plurals = 61 Keys; die KI-Bestätigungs-/Produktmeldungen sind aktiv genutzt); Token `activity` wird exportiert/restauriert, aber nirgends geschrieben; `AdaptiveTargets.kt`/`adapt_until` ohne Verdrahtung; offene Frage zu geplanter Entfernung.
14. **Duplizierte Defaults:** Reminder-Zeiten/Defaults stehen doppelt in `Reminders.kt` und `SettingsExtras.kt` (720/1080/540/1260/2/1230/1020/0x1F); Wasserziel 3000 an drei Stellen; Zielbereiche (Ziele, Mengen, Portionen) in Prompt, `applyActions`, UI und Settings teils unterschiedlich definiert (Drift-Risiko).
15. **Backup-Settings-Lücken:** `energy_goal` (Zielrechner) wird nicht gesichert/restauriert; `theme_mode`/`last_meal` bewusst geräte-lokal; `style_*` und `recipes_json` im Backup, aber nicht `thread_*`/`thread_mem_*`; Chat-Fotos nur in `.hcb`, nicht in JSON; Restore eines JSON mit `imagePath` verweist auf alte absolute Pfade (offene Frage). `Backup.importRecipesJson`-Schema 2 vs. ältere Formatversionen tolerant? (Code prüft `app`-Namen, offene Frage zu Schema-Checks).
16. **Auto-Backup-Rotation — behoben (Upgrade-Lauf 3):** Lokale Backups werden nur noch in `filesDir/backups` als verschlüsselte `.json` geschrieben und dort nach der einstellbaren Aufbewahrung (1–30) rotiert; SAF-Archive werden separat gehalten; `latest()` liest die lokale Liste.
17. **Fehlertexte:** Interne `error(...)`-Strings (Backup, AutoBackup, RecipeText, FileUtil `"(file shortened)"`) sind englisch und werden teils roh an den Nutzer durchgereicht; `friendly()` deckt nur AI-Fälle ab. Inkonsistente Locale-Nutzung bei `"%,d"`/`"%.1f"`.
18. **Dokument-/Foto-Handling:** `ImageUtil` speichert jedes Chat-/Label-/Mahlzeitenfoto dauerhaft unter `filesDir/chat_images` (Label-/Mahlzeitenfotos werden nicht gelöscht, nur Chat-Fotos bei Thread-Löschung via `imagePathsOf`); Speicherwachstum möglich. Kein Cleanup für `cacheDir/photos`-Temp-Dateien der Kamera (offene Frage).
19. **Netzwerk/API:** `FoodLookup` führt pro Item/Zutat nacheinander mehrere HTTP-Aufrufe aus (Cache → OFF → Web-Suche → Seiten-Fetch); bei Dishes mit vielen Zutaten lange Latenz und Rate-Limit-Risiko. KI: kein Retry bei 429/5xx, kein `max_tokens`, `callTimeout` 90 s global (auch für kleine OFF-/Test-Calls). Web-Scraping (Händlerseiten/DuckDuckGo) ist fragil bei Layout-/Bot-Änderungen (bereits 403-Fix nötig).
20. **Sicherheit/Policy:** Fallback auf unverschlüsselte SharedPreferences (`secure_prefs_fallback`), wenn Keystore fehlschlägt; `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` und `SCHEDULE_EXACT_ALARM` können Play-Store-Prüfungen/Richtlinien betreffen; Release unsigned ohne Env-Keys; `allowBackup=false` (gut); lokale Auto-Backups liegen seit Upgrade-Lauf 3 app-privat unter `filesDir/backups` und sind immer verschlüsselt (behoben).
21. **Widget/Tile:** Widget-Texte und Button-Label lokalisiert (`widget_add_water`); Farben folgen seit der CSV-/UX-Runde dem System-Theme (`values`/`values-night`-Farben, `ColorProvider(R.color.widget_*)`), Ring-Bitmap-Track bleibt fest; Widget-Action nutzt `Repo.addWater` ohne UI-Feedback (Toast nur Tile); Tile-Tagesstand wird nur bei `onStartCommand`/Tile-Update aktualisiert.
22. **Reminder-Robustheit:** exakte Alarme können ohne Permission verspätet sein; `fire` plant nächsten Slot innerhalb des Broadcast-Receivers (`goAsync` + IO-Coroutine) — bei Prozess-Kill während Ausführung kann der nächste Slot fehlen (Risiko, offene Frage); `WaterSkips`/Snooze-Interaktionen (Skip setzt nächsten Lauf auf morgen? Code: `skipToday` → `tomorrowDelay(start)`) nicht durch UI-Tests abgedeckt.
23. **Daten-/Logikdetails:** `HealthDao.dedupeWorkouts` nutzt Legacy-Logik; `workoutStats` (Volumen aus Sätzen) und `ExerciseStats` parsen nur das Textformat aus Beschreibungen (keine strukturierten Sätze in DB) → Sätze mit anderen Schreibweisen werden nicht erkannt; `CSV`-Per-Set-Erkennung verlangt `exercise`-Spalte; `startTs` bei JSON-Import ist immer 12:00 (Uhrzeit geht verloren, wenn kein Datetime-Feld).
24. **Chat-Memory:** `summarize` nimmt nur die letzten 40 älteren Nachrichten (je 160 Zeichen) und schneidet auf 2200 Zeichen; sehr lange Threads verlieren frühe Fakten. Memory-Key wird bei `deleteThread` gelöscht? (VM prüft `tokens.put("thread_mem_$id","")`, kein `remove` — leerer String bleibt als Key; funktional ok, aber sammelt Keys gelöschter Threads an.)
25. **Onboarding-Key-Erkennung:** README erwähnt „AI key helper recognises in-app key"; Onboarding-Status hängt an BuildConfig/in-app Key (nicht im Detail geprüft); offene Frage, ob Onboarding nach `wipeAll` (AI-Key bleibt device-local? `wipeAllData` löscht alle Tokens inkl. `ai_key`? Backup.wipeAll löscht Tokens komplett außer? — Code prüfen: `wipeAllData` → `Backup.wipeAll(includeBackups=true)` löscht Tokens vollständig, d. h. **auch in-app AI-Key/Backup-Passwort/Ordner**; Device-Keep gilt nur beim Restore-Replace, nicht beim Wipe — im Einklang mit „Delete all data", aber prüfen ob gewünscht).
26. **Wasser-/Food-Zeitstempel:** Für vergangene Tage wird `ts` auf 12:00 gesetzt (Water/Food/Snack-Export); Reihenfolge/Undo innerhalb des Tages basiert auf `ts`/`id` — bei nachgetragenen Einträgen kann „letzter Eintrag" (Undo) nicht der zuletzt eingegebene sein (Water Undo nutzt `ORDER BY ts DESC LIMIT 1`). Offene Frage/UX-Risiko.
27. **Health-Connect-Schlaf:** Sessions ohne Stages liefern `deep/rem/light=0`; Score gibt dann 15 Regenerationspunkte fix, „keine Stages"-Hinweis. Sessions, die über Mitternacht gehen, werden korrekt dem Enddatum zugeordnet; fehlerhafte `date`-Werte werden in `sleepAgeDays` auf 99 geklemmt. Kein Umgang mit mehreren Schlaf-Sessions am selben Morgen außer Summierung.
28. **Locale-/Formatierungsdetails:** Datumsanzeigen teils mit festen Patterns `"d/M"`, `"EEE d MMM"` und `Locale.getDefault()` gemischt; Zahlen in Prompts englisch (beabsichtigt). Plural-Handling der KI-Bestätigungsmeldungen ist für Gericht/Zutat/Eintrag/Produkt in EN/DE konsistent pluralisiert; einzelne übrige Formatstrings (z. B. `data_coach_logged_food`) können bei Einzahl grammatisch unsauber sein.
29. **KI-Sprachregel nur per Prompt:** Die App prüft die Modellantwort nicht nachträglich auf die App-Sprache; ein Modell kann trotz `LANGUAGE`-Regel mischen. Bestätigungs-/Action-Notizen werden dagegen lokal aus Ressourcen in der App-Sprache angehängt. Geprüft ist nur ein Mock-Server, der die Prompt-Regel befolgt; echte Modell-Compliance steht aus.

**Offene Fragen (explizit):** (a) Soll `MIGRATION_1_2` ergänzt oder Mindestversion erzwungen werden? — erledigt (1q: `MIGRATION_1_2` ergänzt, kein destruktiver Fallback). (b) Soll das Backup-Schema auf 13 erhöht und `hcId`s mitgesichert werden? (c) Ist der Direktsave bei Voice/KI ohne Bestätigung gewollt? (d) Soll `<workout>` `defaultDate` respektieren und dedupliziert werden? (e) Sind `AdaptiveTargets`/`adapt_until`, `dedupeWorkouts`, Strava/Withings-Config und `strings_premium` tot und entfernbar? (f) Wie soll mit Foto-Cleanup und `cacheDir/photos` umgegangen werden? (g) Monatsreports mit echten 30-Tage-Daten? — erledigt (1l: 60 Tage inkl. 30-Tage-Vorperiode, `CoachReportPromptTest`).

---

## 17) KURZE CODE-REFERENZEN

### 17.1 Exakte AI-Action-Tag-JSONs
Die Tags sind jeweils `<tag>…</tag>`; unten der JSON-Inhalt in Tag-Reihenfolge `<item>`, `<dish>`, `<food>` (Legacy), `<edit_food>`, `<delete_food>`, `<set_targets>`, `<water>`, `<workout>`, `<edit_workout>`, `<delete_workout>`, `<weight>`:
```json
{"desc":"Bio Joghurt Natur","brand":"","store":"Migros","grams":150,"date":"2026-12-22","meal":"breakfast","planned":false,"kcal100":63,"protein100":3.5,"carbs100":4.7,"fat100":3.5}

{"name":"Spaghetti Bolognese","meal":"lunch","planned":false,"ingredients":[{"desc":"Spaghetti (cooked)","grams":220,"kcal100":158,"protein100":6,"carbs100":31,"fat100":1},{"desc":"Rinderhackfleisch (cooked)","store":"Coop","grams":100,"kcal100":250,"protein100":26,"carbs100":0,"fat100":17},{"desc":"Tomatensauce","grams":120,"kcal100":50,"protein100":1.6,"carbs100":6,"fat100":2.4}]}

{"desc":"Apfel","grams":150,"kcal":78,"protein":0,"carbs":17,"fat":0,"date":"2026-12-22","meal":"snack","planned":false}

{"id":12,"date":"2026-12-22","desc":"...","grams":200,"planned":false,"meal":"lunch","kcal":0,"protein":0,"carbs":0,"fat":0,"fiber":0}

{"id":12}

{"kcal":2600,"protein":160,"carbs":280,"fat":80,"fiber":30,"sugar":50,"sodium":2300}

{"ml":250,"date":"2026-12-22"}

{"name":"Push day","date":"2026-12-22","durationMin":45,"kcal":0,"description":"Bench Press: 80x8, 80x8; RPE 8"}

{"id":123,"name":"...","date":"2026-12-22","durationMin":45,"kcal":0,"description":"..."}

{"id":123}

{"kg":82.5,"fat":18.0,"date":"2026-12-22"}
```
Hinweis: `<item>`-Felder sind `desc` (Pflicht), optional `brand`, `store`, `grams`, `date`, `meal`, `planned`, `kcal100`, `protein100`, `carbs100`, `fat100`; `<dish>` enthält `name`, `meal`, `planned`, optional `grams` und 2–8 `ingredients` mit denselben Feldern wie `<item>`; `<set_targets>` erlaubt nur die o. g. Bereiche; `<edit_food>` braucht nur `id` + geänderte Felder (`grams` skaliert Makros); `<water>` ml 1–2000; `<workout>` durationMin 0–600, kcal 0–5000; `<weight>` kg 20–400, fat 1–80 optional; `<edit_workout>` braucht `id`. `<dish>`/`<item>` können in der App nur mit Bestätigungskarte gespeichert werden, wenn `onItems` übergeben wird; `refineEstimates` und `FoodLookup` liefern die finalen `FoodMatch`-Werte. `<food>` ist seit 1m gesperrt (wird nie ausgeführt, nur entfernt); für `<edit_food>`, `<workout>`, `<edit_workout>`, `<weight>`, `<water>`, `<set_targets>` gibt es keine Bestätigungskarte, sie wirken sofort; destruktive Tags (`<delete_food>`, `<delete_workout>`, Löschen von Favorit/Template/Routine/Plan, `<shopping clear_done>`, `<fasting action="end">`) werden ohne `confirmSensitive` zurückgehalten und im `PendingAiActionsDialog` bestätigt (§1i).

### 17.2 Room-Tabellen-DDL-Kurzfassung (SQLite-Namen)
```
daily(date TEXT PK NOT NULL, steps INTEGER NOT NULL, kcalBurned REAL NOT NULL, avgHr INTEGER NOT NULL,
      minHr INTEGER NOT NULL, maxHr INTEGER NOT NULL, sleepMin INTEGER NOT NULL, deepMin INTEGER NOT NULL,
      remMin INTEGER NOT NULL, lightMin INTEGER NOT NULL, awakeMin INTEGER NOT NULL, hrvMs REAL NOT NULL,
      spo2 REAL NOT NULL, respRate REAL NOT NULL, restingHr INTEGER NOT NULL)
body(ts INTEGER PK NOT NULL, weightKg REAL, fatPct REAL, muscleKg REAL, source TEXT NOT NULL DEFAULT 'manual')
workout(id INTEGER PK NOT NULL, date TEXT NOT NULL, startTs INTEGER NOT NULL, name TEXT NOT NULL,
        type TEXT NOT NULL, durationMin INTEGER NOT NULL, distanceKm REAL NOT NULL, kcal REAL NOT NULL,
        avgHr REAL NOT NULL, description TEXT NOT NULL, source TEXT NOT NULL, hcId TEXT)
workout_set(id INTEGER PK AUTOINCREMENT NOT NULL, workoutId INTEGER NOT NULL, exercise TEXT NOT NULL,
            exerciseIndex INTEGER NOT NULL, setIndex INTEGER NOT NULL, weightKg REAL NOT NULL, reps INTEGER NOT NULL)
food(id INTEGER PK AUTOINCREMENT NOT NULL, date TEXT NOT NULL, text TEXT NOT NULL, kcal INTEGER NOT NULL,
     protein INTEGER NOT NULL, carbs INTEGER NOT NULL, fat INTEGER NOT NULL, meal TEXT NOT NULL,
     fiber INTEGER NOT NULL, sugar INTEGER NOT NULL, sodium INTEGER NOT NULL, hcId TEXT, grams INTEGER NOT NULL,
     planned INTEGER NOT NULL, dishId INTEGER NOT NULL)
dish(id INTEGER PK AUTOINCREMENT NOT NULL, date TEXT NOT NULL, meal TEXT NOT NULL, name TEXT NOT NULL,
     grams INTEGER NOT NULL, createdTs INTEGER NOT NULL, recipe TEXT NOT NULL)
chat(id INTEGER PK AUTOINCREMENT NOT NULL, role TEXT NOT NULL, content TEXT NOT NULL, ts INTEGER NOT NULL,
     context TEXT NOT NULL, threadId INTEGER NOT NULL, imagePath TEXT)
chat_thread(id INTEGER PK AUTOINCREMENT NOT NULL, title TEXT NOT NULL, createdTs INTEGER NOT NULL, context TEXT NOT NULL)
water(id INTEGER PK AUTOINCREMENT NOT NULL, date TEXT NOT NULL, amountMl INTEGER NOT NULL, ts INTEGER NOT NULL, hcId TEXT)
report(id INTEGER PK AUTOINCREMENT NOT NULL, weekStart TEXT NOT NULL, createdTs INTEGER NOT NULL, text TEXT NOT NULL, kind TEXT NOT NULL)
routine(id INTEGER PK AUTOINCREMENT NOT NULL, name TEXT NOT NULL, createdTs INTEGER NOT NULL, items TEXT NOT NULL)
custom_food(id INTEGER PK AUTOINCREMENT NOT NULL, name TEXT NOT NULL, kcal INTEGER NOT NULL, protein INTEGER NOT NULL,
            carbs INTEGER NOT NULL, fat INTEGER NOT NULL, fiber INTEGER NOT NULL, favorite INTEGER NOT NULL)
meal_template(id INTEGER PK AUTOINCREMENT NOT NULL, name TEXT NOT NULL, meal TEXT NOT NULL, items TEXT NOT NULL)
portion(id INTEGER PK AUTOINCREMENT NOT NULL, foodKey TEXT NOT NULL, label TEXT NOT NULL, grams INTEGER NOT NULL)
meal_plan(id INTEGER PK AUTOINCREMENT NOT NULL, date TEXT NOT NULL, meal TEXT NOT NULL, name TEXT NOT NULL,
          servingsX100 INTEGER NOT NULL, kcal INTEGER NOT NULL, protein INTEGER NOT NULL, carbs INTEGER NOT NULL,
          fat INTEGER NOT NULL, fiber INTEGER NOT NULL, grams INTEGER NOT NULL, recipe TEXT NOT NULL, ingredients TEXT NOT NULL)
shopping_item(id INTEGER PK AUTOINCREMENT NOT NULL, name TEXT NOT NULL, amount TEXT NOT NULL, done INTEGER NOT NULL,
              createdTs INTEGER NOT NULL, fromPlan INTEGER NOT NULL)
product_cache(id INTEGER PK AUTOINCREMENT NOT NULL, name TEXT NOT NULL, brand TEXT NOT NULL, store TEXT NOT NULL,
              source TEXT NOT NULL, kcal100 REAL NOT NULL, protein100 REAL NOT NULL, carbs100 REAL NOT NULL,
              fat100 REAL NOT NULL, fiber100 REAL NOT NULL, sugar100 REAL NOT NULL, sodium100 REAL NOT NULL,
              servingG INTEGER NOT NULL, lastUsedTs INTEGER NOT NULL)
measurement(id INTEGER PK AUTOINCREMENT NOT NULL, date TEXT NOT NULL, ts INTEGER NOT NULL, waistCm REAL NOT NULL,
            hipCm REAL NOT NULL, chestCm REAL NOT NULL, neckCm REAL NOT NULL, armCm REAL NOT NULL)
fast(id INTEGER PK AUTOINCREMENT NOT NULL, startTs INTEGER NOT NULL, endTs INTEGER, goalMin INTEGER NOT NULL)
```
Booleans sind SQLite `INTEGER` (0/1). Indizes bestehen seit v14 (u. a. `food(date)`, `food(dishId)`, `dish(date)`, `chat(threadId)`, `chat_thread(context)`, `workout(date)`, `workout(startTs)`, `water(date)`, `report(weekStart,kind)`, `meal_plan(date)`, `shopping_item(done)`, `portion(foodKey)`, `product_cache(lastUsedTs)`, `measurement(date)`, `workout_set(workoutId)`).

### 17.3 SharedPreferences / Tokens-Keys (`Tokens`: `secure_prefs`, Fallback `secure_prefs_fallback`; Typen `String` = `str`, `Long` = `lng`; alle Long als 0/1-Flags oder Zahlen)
| Key | Typ | Bedeutung |
|---|---|---|
| `onboarded` | Long | 0/1 Onboarding abgeschlossen (device-local, im Backup ausgenommen) |
| `theme_mode` | String | `system` (Default), `light`, `dark` (device-local) |
| `profile` | String | Freitext-Profil (Name/Ziele) für KI-Prompt |
| `t_kcal`,`t_protein`,`t_carbs`,`t_fat` | Long | Tagesziele; kcal 0 = kein Ziel; Protein-Carbs-Fett-Grenzen s. o. |
| `t_fiber`,`t_sugar`,`t_sodium` | Long | Zusatzziele (Defaults 30 g / 50 g / 2300 mg; Bereiche 1–300 / 1–500 / 500–10000) |
| `water_goal` | Long | ml/Tag, Default 3000, gültig 500–10000 |
| `step_goal` | Long | Schritte/Tag, Default 10 000, 1000–50 000 |
| `sleep_goal` | Long | Schlafziel in Minuten, Default 480, 300–720 |
| `height_cm` | Long | Körpergröße cm für BMI, gültig 100–250 (0 = nicht gesetzt) |
| `workout_goal` | Long | Trainingseinheiten/Woche, Default 3, 1–14 |
| `weight_goal` | Long | Zielgewicht ×10 (z. B. 825 = 82,5 kg), gültig 3000–40 000 |
| `fast_goal` | Long | Fastenziel in Minuten, Default 960, 600–1380 |
| `sex` | String | `"m"`/`"f"` für Zielrechner |
| `birth_year` | Long | Geburtsjahr (Zielrechner) |
| `activity_level` | Long | 0–4 (Aktivitätsindex im Zielrechner) |
| `energy_goal` | Long | 0–2 (Lose/Maintain/Gain; **nicht im Backup**) |
| `activity` | String | Altlast (in Backup-STRING_SETTINGS, wird nirgends geschrieben — offene Frage) |
| `last_meal` | String | zuletzt gewählte Mahlzeit (`breakfast|lunch|dinner|snack`, device-local) |
| `last_grams` | String | codierte Map foodKey→letzte Grammzahl (`lastGramsGet/Put`) |
| `recipes_json` | String | JSON-Liste `SavedRecipe` (Name, Portionen, Makros, Text, etc.) |
| `style_general`,`style_nutrition`,`style_training`,`style_health` | String | Antwortstil je Persona (`normal`, `short`, `detailed`) |
| `thread_<context>` | Long | aktive Thread-ID je Persona (`thread_general`, `thread_nutrition`, `thread_training`, `thread_health`) |
| `thread_mem_<threadId>` | String | kompaktes Memory (max. 2200 Zeichen) oder `""` |
| `ai_key` | String | API-Key (in-app; hat Vorrang vor BuildConfig; **nie im Backup**) |
| `ai_base` | String | Base-URL (in-app; leer = BuildConfig/Default-Endpoint) |
| `ai_model` | String | Modellname (in-app; leer = BuildConfig/Default `gemini-2.5-flash`) |
| `briefing_date` | String | ISO-Datum des gespeicherten Briefings |
| `briefing_text` | String | Briefing-Text (nur gültig für `briefing_date == heute`) |
| `backup_tree` | String | SAF-Tree-URI des Backup-Ordners (device-local) |
| `backup_pw` | String | Backup-Passwort im Klartext in EncryptedPrefs (device-local) |
| `auto_backup` | Long | 0/1 tägliches Auto-Backup (im Backup enthalten) |
| `auto_backup_last` | Long | Zeitstempel ms des letzten manuellen/automatischen Backups |
| `watch_folder` | String | SAF-Tree-URI Watched Folder (device-local) |
| `wf_seen` | String | zeilengetrennte Seen-Keys `docUri:lastModified` |
| `wf_last` | String | Text des letzten Watched-Folder-Imports |
| `hc_export` | Long | 0/1 Health-Connect-Export (Nutrition/Hydration) (device-local) |
| `hc_exported_workouts` | String | CSV-Liste der bereits nach HC exportierten manuellen Workout-IDs |
| `hc_backfill` | Long | 0/1 erster 90-Tage-Backfill erledigt |
| `hc_body_backfill` | Long | 0/1 erster 365-Tage-Body-Backfill erledigt |
| `last_sync` | String | formatierter Sync-Status inkl. Uhrzeit |
| `last_sync_ms` | Long | Zeitstempel ms des letzten Sync-Versuchs |
| `err_hc` | String | letzter HC-Fehlertext (leer = OK) |
| `rem_meals`,`rem_water`,`rem_evening`,`rem_planned`,`rem_workout` | Long | 0/1 Schalter der Erinnerungen |
| `rem_m1`,`rem_m2` | Long | Mahlzeiten-Erinnerungen in Minuten nach Mitternacht (Default 720/1080) |
| `rem_ws`,`rem_we` | Long | Wasserfenster Start/Ende in Minuten (Default 540/1260) |
| `rem_wi` | Long | Wasserintervall in Stunden (Default 2, 1–12) |
| `rem_et` | Long | Abendcheck-Zeit in Minuten (Default 1230) |
| `rem_pt` | Long | Erinnerung geplante Mahlzeit in Minuten (Default 1020) |
| `rem_wt` | Long | Trainings-Erinnerung in Minuten (Default 1020) |
| `rem_wd` | Long | Wochentags-Bitmaske Training (Bit 0 = Montag; Default 0x1F) |
| `adapt_until` | – | im aktuellen Code **nicht verwendet** (keine Schreib-/Lesestelle gefunden) |
| `activity_level` | – | s. o. |

**Weitere SharedPreferences-Dateien (nicht `Tokens`):**
- `live_workout` (MODE_PRIVATE): `state` (String, JSON-Snapshot des aktiven Live-Workouts), `rest` (Int, 60/90/120/180 s).
- `secure_prefs` / `secure_prefs_fallback`: Inhalt = Tokens; Fallback nur bei Keystore-Fehler (Klartext-Datei im privaten App-Verzeichnis).

---

## Top-10-Prioritäten für den nächsten Fix-Lauf

**Hinweis (Stand Upgrade-Lauf 3):** Umgesetzt sind Punkte 4 (KI-Tag-Härtung), 5 (Workout-`hcId`/Update/Delete), 7–9 (Lokalisierung, Netzwerk/KI, Cleanup), 1/2 (Schema v16, Backup-Schema 16, Schema-Validierungstests v2–v16 in Upgrade-Lauf 3) sowie 6 (Zeitfenster/Statistiken) und 8 (zentrale Defaults); Punkt #3 (Monatsreport-Datenfenster) ist in der Monatsreport-Runde erledigt (siehe 1l, `CoachReportPromptTest`); offen bleiben v. a. echte Geräte-/Instrumentation-Prüfung, Provider-Tool-Calling und die in §16 genannten Restpunkte.

1. **DB-Sicherheit — erledigt (1q):** `MIGRATION_1_2` ergänzt, `fallbackToDestructiveMigrationFrom(1)` entfernt, `AppDb.MIGRATIONS` umfasst 1→16; `exportSchema = true`, `MigrationSchemaTest` (v2–v16) und `MigrationV1Test` (v1→v16) validieren das Endschema.
2. **Backup-Konsistenz:** Backup-Schema auf 13+ anheben, `hcId`s (Food/Water) sichern/wiederherstellen, `energy_goal` in Settings aufnehmen, Schema-Validierung beim Import, Klärung Foto-/JSON-Pfade; Test für Restore→Health-Connect-Update-Duplikate.
3. **Monatsreport-Daten — erledigt (1l):** `monthlyReport()` sendet 60 Tage Daily/Food/Water/Workouts + 90 Tage Body und vergleicht die letzten 30 Tage im User-Prompt und in `PERIOD COMPARISON` mit den 30 Tagen davor; `sanitizeReport` entfernt alle Tags/Teil-Tags; Tests `CoachReportPromptTest` (3).
4. **KI-Tag-Härtung:** `<workout>` an `defaultDate` binden und deterministisch idempotent machen (Dedupe gegen gleiche Nachricht/Zeitfenster); Legacy-`<food>` entfernen oder absichern; Direktsave bei `onItems==null` (Voice) nur nach expliziter Bestätigung oder klar dokumentieren; Prompt-Tagregeln und Parser-Reihenfolge testen.
5. **Health-Connect-Write-Back & Sync:** Workout-`hcId`/Update/Delete-Link einführen (oder Export nur einmalig klarstellen), verwaiste HC-Daten-Reste dokumentieren/bereinigen; `dedupeWorkouts`/Legacy-Quellen aufräumen; Background-Sync-Verhalten auf Android 14+ prüfen.
6. **Nutrition-Zeitfenster:** `statsFood`/`statsWater`, Fit-/Habit-Karten und `NutritionStatsDialog` an `selectedDate` koppeln (oder klar als „ab heute" kennzeichnen); 90-Tage-Datenabdeckung in `daily`/Statistiken sicherstellen; Trainings-Proteinbonus für Vergangenheitstage klären.
7. **Lokalisierung & Fehlertexte:** Hartcodierte Strings (`"+250 ml"`, `"Verlauf"`, `"Estimate"`, `"Workout"`, `"Label product"`, `"New chat"`/`"Earlier chat"`, interne Backup-/Recipe-/File-Fehler) in `R.string` überführen; Locale-konsistente Zahlenformatierung; `values-de` auf verbleibende englische Texte prüfen.
8. **Defaults zentralisieren:** Wasserziel 3000, Reminder-Zeiten/-Intervalle, Zielbereiche und Portionsgrenzen nur einmal definieren (z. B. in `Repo`/`Reminders`), von UI/Settings/Prompt/ApplyActions nutzen; tote Konstanten (`Reminders.WATER_GOAL`, `activity`, Strava/Withings, `AdaptiveTargets`/`adapt_until`) entfernen oder verdrahten.
9. **Robustheit Netzwerk/KI:** Sequenzielle Lookup-Kette für Dishes parallelisieren/abbrechen (Timeouts pro Request), Retry/Backoff für KI-429/5xx, `max_tokens`/REquest-Timeout konfigurieren, Web-Scraping-Fehlerfreundlichkeit; KI-/Foto-Cleanup (Chat-Bilder, `cacheDir/photos`) implementieren.
10. **Tests & Doku — erledigt:** Unit-Tests für neue Flows (402 je Variante in Upgrade-Lauf 3 inkl. Schema-Validierung v2–v16 und String-Parität), README-Kopf (Room v16, Version 1.5), `CHANGELOG.md`, Real-Device-Checkliste (Poco F8 Ultra/HyperOS) in README; offene Geräte-Checks (Health Connect, Widget/Tile, Alarme, Instrumentation) siehe CHANGELOG-Grenzen.
