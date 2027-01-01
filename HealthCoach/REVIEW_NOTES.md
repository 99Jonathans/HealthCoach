# Review 27.12.2026 — Bestandsaufnahme (nur Analyse, kein App-Code geändert)

## Finalisierungsrunde 31.12.2026 — neue Befunde (P0–P4)

> Arbeitsliste der laufenden Mehrphasen-Runde (Details/Commits in `CHANGELOG.md`, `PROJECT_STATE.md` §1ao ff.).

### Runde 1be 01.01.2027 (Details §1be, Commits `660fbc1` / `d0c7a09` / `6579c84`)

- [x] **P2 Lint (Rest):** `mipmap-anydpi-v26` → `mipmap-anydpi` (früheres Resource-Linking-Problem war veralteter inkrementeller Merge; Clean-Build grün), 52 `AutoboxingStateCreation` → primitive State-Holder, 144 ungenutzte Ressourcen entfernt; 8 kompatible Dependency-Updates separat (`6579c84`); `health.connect 1.1.0` verworfen (compileSdk 36/AGP 8.9.1 nötig). Lint **0 Fehler / 23 Warnungen** (von 0/228): 16 `GradleDependency`, 3 `UnusedAttribute`, 3 BouncyCastle-TrustManager, 1 `ExifInterface`.
- [x] **P1 Tagesgrenze/Drehung:** Food-/Dish-Detaildialoge über `rememberSaveable`-IDs + Live-DB-Auflösung, `today`-Parameter, `foodMoveDate`/`dishAgainDate`, Schließen beim Tageswechsel; `PendingItemsDialog`/`FastingCard` reaktiv; Mahlplan folgt heute nach Mitternacht (`mealPlanDayAfterRollover`), `LogWorkoutDialog` mit `today`-Parameter; `fastGoalText`/Rest-Timer `Locale.ROOT`; neuer `FoodDialogDayTest` (3 Tests).
- [x] **P1 Emulator-Tests:** Backup/Restore 2 Tests (JSON + `.hcb` mit Foto), App-Sperre 3 Tests (Kaltstart, PIN-Entsperren + Hintergrund/Return, Prompt ohne Anmeldung geschlossen ohne Loop), Erinnerungs-Alarm 1 Test (`AlarmManager`/`dumpsys alarm`, zweites Reschedule); Test-Reihenfolge-Fix (wartet auf Credential-Fenster). **11 Tests in 7 Klassen grün** auf API 34.
- [x] **P2 Emulator-Tiefe:** Kaltstart 3,8 s / Hot 0,41 s, PSS 136 MB, gfxinfo 49/49 Frames über Budget (Headless-Software-GPU ohne KVM, kein Release-Maßstab), Query-Pläne mit Indizes (`index_food_date`, `index_water_date`, `index_workout_date`); Reboot: WorkManager-Jobs per `RescheduleReceiver` wiederhergestellt, kein `FATAL EXCEPTION`, Direct-Boot-Guard ok; ohne Erinnerungen 0 Alarme, aktivierter Pfad per Test.
- [x] **P2 Doku:** README-Geräte-Checkliste mit 9 Pfaden (Erwartung, Fehlerbild, `adb`/`dumpsys`/Logcat), klarer Emulator-vs-Gerät-Trennung, Testzahl 11/7; CHANGELOG/PROJECT_STATE/REVIEW_NOTES aktualisiert.
- [x] **Review-Durchlauf 1be:** Funde umgesetzt (oben); zweiter Durchlauf ohne neue sinnvolle Code-Funde – bewusst belassen: Default-Dateiname im Backup-Sheet nutzt den Tag beim Öffnen des Settings-Screens (nur Dateinamensvorschlag), `android.media.ExifInterface` (AndroidX-Migration wäre neue Abhängigkeit). Offen bleiben nur die echten Geräte-Pfade.

### Emulator-/Lint-Runde 01.01.2027 (Details §1bd)

- [x] **P0 Lint:** `:app:lintDebug` erstmals vollständig ausgewertet: 6 Fehler (`ProduceStateDoesNotAssignValue`, 8 Stellen) → `remember` + `LaunchedEffect`; 0 Fehler im Nachlauf (Zwischenlauf brach wegen Gradle-Daemon-Absturz ab, kein Codefehler).
- [x] **P0 Emulator:** API-34-Emulator eingerichtet (SDK-Pakete + lokale X11-Libs, AVD `hc34`), App installiert und geprüft: Upgrade-Installation mit erhaltenen Daten + Update-Banner, Dreh-Erhalt im Gewichts-Dialog (`77.5`), App-Sperre inkl. Abbruch ohne Endlosschleife, DE/EN-Umschaltung, Dark/Light, Start ohne Fatal Exception.
- [x] **P1 Emulator-Fund:** `AppCard` (Elevated) zeigte dunklen Rechteck-Artefakt hinter Look-Hero/Form → Gradient in innere `Box`; per Screenshot bestätigt.
- [x] **P1 Emulator-Fund:** Datenschutztext behauptete „Fotos nie im Backup“ → EN/DE-Strings, README, KDoc korrigiert (Fotos nur im `.hcb`, mit Passwort verschlüsselt).
- [x] **P1 Reaktivität:** `NutritionScreen`/`MealPlanScreen` blieben nach Tageswechsel auf gestern → `todayKey` gesammelt, `today` per `remember(todayKey)`.
- [x] **P1 Lokalisierung:** `.uppercase()`/`.lowercase()` in 16 Dateien auf `Locale.ROOT` (türkisches „i“).
- [x] **P0 Datenverlust beim Restore:** Fremde Fortschrittsfoto-/Dokumentpfade fielen auf `chat_images` (Cleanup-Gefahr) → typgerechte Fallback-Ordner + eindeutige Namen, neuer `BackupTest`.
- [x] **P1 Lint-Konfiguration:** `app/lint.xml` begründet pro Kategorie (PluralsCandidate, AppBundleLocaleChanges, BatteryLife, Typos nur DE-Dateien, TrustAllX509TrustManager nur BouncyCastle); Data-Extraction-Rules ergänzt (kein Cloud-Backup/Geräte-Transfer).
- [x] **P2 Doku-Drift:** README Database-Abschnitt war Room v18/Schema 18 → auf v19/Migration 18->19/Schema 19 aktualisiert; Emulator-Ergebnisse, Grenzen und Logcat-/dumpsys-Befehle ergänzt.
- [ ] **Offen (nur echtes Gerät):** echter KI-Call, Health-Connect-Sync/Export, Widget auf Launcher, Quick-Settings-Tile (adb-Befehl hing), echte Alarme/Benachrichtigungen nach Boot, SAF-Backup/Restore, Kamera, GitHub-APK-Download, HyperOS-Autostart/Akku.
- [x] **Instrumentiert (erledigt §1bd):** `:app:connectedDebugAndroidTest` auf dem API-34-Emulator: 5 Tests in 4 Klassen, 0 Fehler/übersprungen. Dabei gefunden und behoben: WorkManager-Initialisierung im Testprozess (`Configuration.Provider` + Initializer entfernt), Direct-Boot-Crash vor dem ersten Entsperren (`UserManager.isUserUnlocked`-Guard), nicht-atomare Workout-/Satz-Transaktionen in `Repo`, veraltete Test-Assertion (Int vs. Double) und Tab-Testtags.


- [x] **P1 Backup (erledigt §1ao):** `ai_image_model` und `hc_sync_enabled` fehlten in den Device-Keep-Listen → Replace-Restore verlor die Geräteeinstellungen.
- [x] **P2 Backup/Diagnose (erledigt §1ao):** `AutoBackup.run` (manuelles Backup) löschte `auto_backup_error` nach Erfolg nicht.
- [x] **P4 Update (erledigt §1ao):** `AppUpdate.sha256` formatierte Hex ohne `Locale.ROOT`.
- [x] **Review-Durchlauf 3, Teil 6 (erledigt §1bc):** Backup-Zusammenfassung, KI-Datenübersicht und Chat-Anhangspfade luden komplette Tabellen (`allFood`, `allChats` & Co.) nur für Zählung/Pfade → leichte `COUNT(*)`-Queries und `allImagePaths()` ergänzt; Room-Schema unverändert.
- [x] **Review-Durchlauf 3, Teil 5 (erledigt §1bb):** `Tokens(ctx)` öffnete bei jedem Aufruf neu den Keystore → pro App-Kontext gecachter Store (+Test); `previewRestore`/`restoreBackup` lasen Auto-Backup-Ordner/Geräteschlüssel auf dem Main-Thread → IO; `clearChat` löschte Anhangsordner auf dem Main-Thread und ließ `thread_mem_reset_*` verwaist → IO + Reset.
- [x] **Review-Durchlauf 3, Teil 4 (erledigt §1ba):** Look-Daten (Profil, Checks, Try-ons, Prognosen, Hautroutinen/-tagebuch, Favoriten, Look-KI-Chat, Ratschläge, eigene Schritte) fehlten im Backup komplett und `appearance_photos` fehlten im `.hcb`-Archiv → Look-Stores werden gesichert/restauriert, Pfade remapped/bei JSON geleert, Fotos im Archiv; +2 Tests (Look-Roundtrip, Rezeptimport).
- [x] **Review-Durchlauf 3, Teil 3 (erledigt §1az):** Datei-Existenzprüfungen in Settings/Look liefen in der Komposition auf dem Main-Thread → `produceState` + IO; weitere Text-/Suchfelder (LiveWorkout, NutritionScreen) verloren Eingaben bei Drehung → `rememberSaveable`; `importRecipesJson` schrieb `recipes_json` pro Rezept neu → einmal laden/speichern.
- [x] **Review-Durchlauf 3, Teil 2 (erledigt §1ay):** `AutoBackup.lastMs`/Backup-Listen liefen teils auf dem Main-Thread (SAF-Cloud-Ordner kann blockieren) → suspend/IO bzw. `produceState`; `AppUpdate.validateDownloaded` verglich Signer per 32-Bit-Hash → volle Bytes; `TodayNext` schlug Wasser/Protein noch ab 22 Uhr vor → Abendgrenze; zahlreiche Dialog-/Formularfelder verloren Eingaben bei Drehung → `rememberSaveable`; README-Aussage zur `.hcb`-Verschlüsselung korrigiert.
- [x] **Review-Durchlauf 3, Teil 1 (erledigt §1ax):** Restliche Locale.ROOT-Fallen in Look-KI (`parseLookAssistant` verwarf auf `tr-TR` fast alle Aktionen/Profilwerte), Coach-Prompt-Wochentag (`frıday`), `CoachData`/`CoachActions` (`WELLBEING`, `protein_days`), Provider-Erkennung, Übungssuche/-zählung und Trainings-/Thread-Suche; `WeightDialog`/`WeightGoalDialog` überleben Drehung; README-`Known limitations` an den Code angeglichen. 4 neue Tests, fokussiert grün.
- [x] **P2 Feature (erledigt §1ap):** Haupt-Coach-Chat (alle Personas) sah Gesichts-/Physique-Checks nicht → `lookCheckContextLines` + Sektion im `completeChatContext`.
- [x] **P4 L10n (erledigt §1ap):** `ui/LookForm.kt` formatierte Dezimalzahlen mit eigenem `BigDecimal.toPlainString()` (immer Punkt statt Dezimalkomma) → `fmt1`/`signedFmt1`.
- [x] **P4 Fehlermeldung (erledigt §1ap):** „Could not save the photo“ fiel auf den englischen Rohtext in `data_ai_generic` → `look_error_save_photo` EN/DE.
- [x] **P2 Feature (erledigt §1aq):** Fortschrittsfoto-Datum/Notiz nicht nachträglich änderbar → Bearbeiten-Dialog in Look-Form und Health, `ProgressPhotos.update` (validiert, ohne Datei-/Timestamp-Änderung); Vergleich sortiert nach Datum.
- [x] **P4/A11y (erledigt §1ar):** `look_physique_history_count` → `<plurals>`; alle 35 `IconButton`s unter 48 dp auf 48 dp angehoben. Lint-Vollauswertung erledigt §1au (10 Fehler behoben, 0 Fehler/389 Warnungen). Sichtprüfung Kontrast/Dark/Light/dynamische Schrift bleibt Geräte-Thema (out of scope in der VM).
- [x] **P3 Performance (erledigt §1ar):** Diagnose-Karte (`AutoBackup.lastMs`/Fehler/Key) und Restore-Fehlerdialog laden jetzt per `produceState` auf `Dispatchers.IO` statt in der Composition.
- [x] **Review-Durchlauf 1 (erledigt §1as, 10 Punkte):** Locale.ROOT-Härtung in KI-Fehler-Mapping, Aktions-/Import-Parsern, Schlüsseln und englischem Datums-Prompt; einheitliche Bilderkennung über `FileUtil.isImagePath` (3 Picker, HEIC-Fix); tote `IMAGE_EXTS` entfernt; Rezept-Seitenlimit 2 MB; Tile-Fehler abgefangen; 2 neue Locale-Tests.
- [x] **Look-Umbau, voller KI-Chat & Heute-Neustrukturierung (erledigt §1aw):** Look-Übersicht als Hub mit 6 Bereichs-Karten (Gesicht, Form, Frisur, Haut, Stil, Profil inkl. Top-Frisur-Match und Profilvollständigkeit), Bereiche mit Zurück-Leiste und „KI fragen“-Vorbelegung; `LookTabBar` entfernt, `LookSection.CHAT` neu. Voller Chat (`LookChatSection`/`LookChatPanel`) mit Schnellfragen, `followups`-Chips, Retry (`retryLookAiMessage`), IME-Senden und Persistenz (`LookAiChatStore`, max. 24, Fehler nicht gespeichert, Leeren löscht Store). KI-Snapshot um Historie, Form-Check, Adhärenz/Serie, Frisur-Katalog/Top-3, Favoriten, Anproben, Vorschauen, Ratschläge und nächste Schritte erweitert; neue Aktionen `Habits`, `DeleteDiary`, `DeleteCustomStep`, `FavoriteHair` (validiert). Neue Helfer `lookProfileCompleteness`, `lookRoutineStreak` (Serie in „Dein Tag“). Heute-Tab: `todayNextAction`/`TodayNextStepCard` als „Nächster Schritt“ nach dem Hero, Training/Schlaf/Schnellstatistik vor „Mehr“, „Mehr“ gruppiert in Fortschritt / Woche & Ziele / KI & Berichte, Karten-anpassen am Ende. Voller Lauf: **999 Tests/131 Klassen, 0 Fehler**, APK + AndroidTest-Kompilierung grün. Lint-Nachlauf: `:app:lintDebug` 0 Fehler/389 Warnungen (3 neue Warnungen behoben: Plural, ungenutzte Strings, ungenutzte Imports). Offen nur Geräte-/Sichtprüfung (README 16e) und echter KI-Call — in der VM nicht möglich.
- [x] **Food-Karte, Zuordnung & KI-Prüfung (erledigt §1av):** `AiActions.normalizeFoodTags` (Groß-/Kleinschreibung, Attribute, fehlendes Closing bei balanciertem JSON), `stripTags` tolerant; `Coach.reply` wiederholt bis zu 2× bei abgeschnittener Antwort, kaputtem Tag oder Essen-Behauptung ohne Tag (`missingFoodTagNeedsRetry`/`MISSING_FOOD_TAG_RETRY_PROMPT`) und warnt danach sichtbar statt still zu verlieren; `FoodLookup.isStrongMatch` prüft Zusatzwörter jetzt auch für `cache`/`history` (gemerkte Web-Produkte ausgenommen), `foodSearchRank` sortiert Verlauf/Meine Lebensmittel/Zuletzt, `OpenFoodFacts.search` sortiert nach `nameScore` und dedupliziert; neue gebündelte KI-Prüfung `Coach.reviewNutrition` (`REVIEWER_SYSTEM`, `parseReviewResponse`, `NutritionReview`, `applyReviews`) für alle Items vor der Karte (Schätzungen verfeinert; echte Produkte nur bei `ok=false`+`fix` ersetzt, Original als Alternative, `aiNote`/`aiCorrected` in `FoodMatch` + `PendingFoodStore` + `PendingItemsDialog`, EN/DE Strings); `PendingItemsDialog` setzt Texte bei neuer Karte mit gleicher Zeilenzahl zurück; Hold-Block in `holdSensitiveTags()` ausgelagert (`Method too large`). Voller Lauf: **989 Tests/130 Klassen, 0 Fehler**, APK + AndroidTest-Kompilierung grün. Offen nur Geräte-/Sichtprüfung (README 16d) und echter KI-Call — in der VM nicht möglich.
- [x] **Lint + Phase 7 (erledigt §1au):** `:app:lintDebug` vollständig gelaufen (5 min 27 s): 10 Fehler (`ProduceStateDoesNotAssignValue`) in 6 UI-Dateien durch `remember`+`LaunchedEffect` behoben, 3 weitere echte Warnungen bereinigt (`BootReceiver`-Action-Prüfung, `SetEditor`-`listOfNotNull`, tote SDK-Prüfung in `AppUpdate.canInstall`), 389 Warnungen triagiert (u. a. 144 ungenutzte Ressourcen bewusst behalten, 3 Trust-Manager-Warnungen aus BouncyCastle). Phase-7-Moonshot „Stagnations-Check“: lokaler `stalledLifts`-Vorschlag auf Today und als proaktive Benachrichtigung (einmal pro Tag, EN/DE, Test `ProactiveNotifyTest.stalledLiftSendsPlateauSuggestionOncePerDay`). Voller Lauf: 973 Tests/130 Klassen, 0 Fehler, APK grün. Offen bleiben nur Geräte-/Sichtprüfungen (README 16b/16c) — in der VM nicht möglich.
- [x] **Review-Durchlauf 2 (erledigt §1at, 12 Punkte):** letzte Locale.ROOT-Lücken (CoachImport-Wochentag, CsvImporter-Header/Minuten, CsvImport.guessMapping, HistoryImport-Normalisierungen, FoodLookup-Einheiten, Backup-MIME/Dedupe, OpenFoodFacts-Cache/Schlüssel); Look-Datenschutzhinweise in den Face-/Form-Strings und in PRIVACY.md (EN + DE) ergänzt; flaky Test in MainViewModelLookTest (Lösch-Reihenfolge Bild/Vorher-Kopie) behoben; neuer Türkisch-Test für Workout-CSV-Header; README (Finalisierungsabschnitt, Geräte-Prüfpunkt 16b), CHANGELOG und PROJECT_STATE aktualisiert. **Ergebnis:** im verbleibenden Durchgang keine weiteren sinnvollen Code-Funde; offen bleiben nur Dinge, die Gerät/Emulator oder Lint brauchen. Der Abschnitt „Review 27.12.2026“ unten ist historisch und durch die späteren Runden überholt.

---


> **Status 27.12.2026: umgesetzt.** Alle drei Pakete und die aufgeführten Ideen sind im Code umgesetzt und getestet (Details in `CHANGELOG.md` und `README.md`, Abschnitt „Review pass 27.12.2026“)
>
> **Nachtrag 01.01.2027:** Die `- [ ]`-Kästchen unten sind das historische Protokoll vom 27.12.2026 und keine aktuelle Todo-Liste. Der Umsetzungsstand jedes Punktes steht in `PROJECT_STATE.md` (§§1x–1bd) und `CHANGELOG.md`; die aktuelle Arbeitsliste mit offenen Punkten steht oben unter „Finalisierungsrunde“ und „Emulator-/Lint-Runde“. Offen ist dort nur noch die echte Geräteprüfung (KI, Health Connect, Widget/Tile, Alarme, SAF, Kamera, HyperOS).
. Offen bleiben nur Dinge, die eine neue DB-Spalte/AppCompat oder ein echtes Gerät brauchen; siehe Risiken in `PROJECT_STATE.md`.

Stand des Codes: `51e931a` (Branch `feature/daily-companion-v2`). Pfade unten sind relativ zu
`HealthCoach/app/src/main/java/com/example/healthcoach/`, sofern nicht anders angegeben.
Zeilenangaben sind ca.-Angaben. Diese Notiz ist eine Arbeitsliste, keine App-Doku.

Geprüft wurden alle 141 Kotlin-Dateien in sechs Bereichen (Today/Settings, Nutrition, Training,
Health/Sync/Erinnerungen/Widget, KI/Coach, Daten/Backup/Import/Update). Die wichtigsten Befunde
wurden danach direkt im Code gegengeprüft.

## Kurzfazit

- Die App ist funktional sehr weit und die Doku ist gut. Die größten Risiken liegen nicht in
  fehlenden Features, sondern in **Datenrichtigkeit und Datenverlust**:
  Backup/Restore, Portionsgenauigkeit, KI-Kontext nach Bearbeiten/Neu generieren, Gericht-Zutaten,
  Live-Workout, App-Sperre und Health Connect.
- Viele Features sind „da“, aber im Alltag noch holprig: Update-Weg, Onboarding, Rest-Timer,
  Rezept-/Einkaufsliste, Muskelbalance, Teil-Berechtigungen bei Health Connect.
- Es gibt fast keine offenen `TODO`-Marker. Die Probleme stecken in Details und Randfällen.

---

## Teil 1 — Was noch nicht perfekt ist (Feature-Lücken)

### Update-Weg (GitHub)
- [ ] Kein „Was ist neu“ (Release Notes) im Update-Banner oder in den Einstellungen.
- [ ] Keine Größenanzeige (~112 MB), kein Hinweis auf mobile Daten, kein Abbrechen, kein „nur WLAN“.
- [ ] Banner auf Today nicht schließbar; „Diese Version überspringen“ fehlt.
- [ ] Update-Prüfung nur beim Kaltstart (`MainActivity.onCreate`), nicht bei Rückkehr in die App.
- [ ] VersionName bleibt immer „1.5“; nur die Build-Nummer steigt.
- [ ] Kein SHA-256/Format-Check der geladenen APK (nur Dateigröße).

### Onboarding
- [ ] KI-Schlüssel kann nicht direkt im Onboarding eingetragen/getestet werden; der Text verweist
      auf `local.properties` (Entwickler-Wortlaut) und auf Einstellungen, die vor dem Abschluss
      nicht erreichbar sind.
- [ ] Ein langer Scroll ohne Schritte/Fortschritt; keine Schlaf-/Schritt-/Trainingsziele.
- [ ] Erststart-Erfahrung nicht auf einen Nicht-Entwickler zugeschnitten.

### Today
- [ ] Tag/Uhrzeit werden in der Compose-Ansicht nicht reaktiv aktualisiert (siehe B2).
- [ ] „Mehr für heute“ klappt bei jedem Tab-Wechsel zu (`remember` statt `rememberSaveable`).
- [ ] Proaktive Vorschläge lassen sich nicht ausblenden; +250 ml hat kein direktes Undo.
- [ ] Arzt-/Ernährungs-Zusammenfassung wird nicht als Bericht gespeichert (nur Vorschau/Teilen).
- [ ] Feste Berichts-Fakten erscheinen nur zusammen mit KI; ohne KI-Schlüssel bleibt der Bericht leer.

### App-Sperre
- [ ] Keine Sperr-Verzögerung (sofort / 1 Min / 5 Min) und kein „Jetzt sperren“.
- [ ] Jeder System-Dialog (Dateiauswahl, Health Connect, Browser) löst beim Zurückkommen
      erneut die Abfrage aus.
- [ ] Lebenszyklus-Risiko beim Abbrechen der Abfrage (siehe B1).

### Einstellungen
- [ ] Suche findet keine Umlaute/Schreibweisen ohne Umlaut und keine Mehrwort-Suchen (B2).
- [ ] Keine „Gespeichert“-Bestätigung beim Profil; Schlüsselfeld verliert Eingabe bei Drehung.
- [ ] Kein Backup-Status (letztes Auto-Backup, letzter Fehler) in der Diagnose.
- [ ] In-App-Sprachumschalter nur ab Android 13 (Systemseite).

### Nutrition
- [ ] Rezepte sind nur Freitext mit Komma-Zeilen; kein strukturierter Editor, nicht bearbeitbar
      im Bestand, Löschen ohne Undo.
- [ ] Einkaufsliste: Einträge nicht per Tipp bearbeitbar, kein Undo, keine Kategorien/Gruppen.
- [ ] Abdeckung der Nährstoffe (an wie vielen Tagen Daten vorliegen) wird nicht angezeigt;
      fehlende Zucker-/Natriumwerte zählen als „eingehalten“ (B2).
- [ ] Wasser-Einträge lassen sich nicht einzeln bearbeiten/löschen (nur Undo für den letzten).
- [ ] Fasten-Start/-Ende nachträglich korrigieren fehlt.
- [ ] Tagesplan: keine einzelne Mahlzeit/keinen Tag kopieren; man kann nur Rezepte eintragen,
      keine freien Lebensmittel aus Verlauf/Tagebuch ins Raster legen.
- [ ] „Portion gegessen“ ohne Undo.
- [ ] Manuell/barcode-erfasste Produkte landen nicht im Offline-Cache; Per-100-g-Anzeige rundet.

### Training
- [ ] Rest-Timer im Live-Workout-Dialog nicht sichtbar (nur System-Benachrichtigung).
- [ ] Kein „Letztes Workout wiederholen“ / „Workout auf heute kopieren“.
- [ ] Keine Zusatzfelder pro Satz (RPE, Aufwärm-/Fehlsatz), kein Plate-Rechner, kein kg/lb-Schalter.
- [ ] Übungsfortschritt nur letzte 12 Einheiten; kein Langzeit-e1RM-/Volumen-Trend.
- [ ] Muskelbalance ordnet Übungen der eingebauten Bibliothek falsch zu (B2) und zeigt nicht,
      welche Übungen gezählt haben; keine Sollwerte (z. B. Sätze/Woche pro Gruppe).
- [ ] Routinen: Reihenfolge nicht änderbar, Kopien heißen immer „ 2“, nicht in den Wochenplan
      planbar, Notizen werden als Übung gezählt.
- [ ] Workout-Datum nachträglich ändern fehlt in der Oberfläche.

### Health / Sync / Erinnerungen / Widget
- [ ] Readiness nur für heute; kein Verlauf/ Trend.
- [ ] „Verbrannt“ mischt aktive Kalorien und Grundumsatz; keine klare Trennung.
- [ ] Health Connect: kein Schalter für automatischen Workout-Export; kein Schreiben von
      Gewicht/Körperfett nach HC; keine Quellenwahl (Uhr/Handy); kein Sync-Status pro Datentyp.
- [ ] Erinnerungen: kein dauerhaftes „Heute überspringen“; Pause/Ruhezeiten gelten nicht für
      proaktive Hinweise; Wasser-Erinnerung ohne „+250 ml“-Aktion.
- [ ] Widget: „Log food“ öffnet direkt die Kamera; Tile zeigt keinen Fortschritt/Ring und
      aktualisiert sich nicht bei Wasseränderungen; Widget ohne Readiness/nächste Erinnerung.
- [ ] Körper/Schlaf: Gewicht und Umfang nicht überlagert, kein Muskelmasse-Chart,
      kein Vorher/Nachher der Fortschrittsfotos, keine Schlaf-Regelmäßigkeit (Einschlafzeit).
- [ ] Fasten: Ziel-Erinnerung wird nach Neustart/verpasstem Zeitpunkt nicht nachgeholt;
      aktives Fasten nicht im Widget/Tile.

### Coach / KI
- [ ] Ältere Anhänge sind in späteren Runden nicht mehr lesbar/nutzbar (nur Platzhalter;
      kein `<read>` für Chat-Dateien).
- [ ] Keine Aktionsquittung pro Nachricht mit eigenem Undo (nur globales „Letzte rückgängig“).
- [ ] Kein „Erneut versuchen“ für eine unbeantwortete Nutzernachricht.
- [ ] Langer Thread: Memory ist harte Kürzung (letzte 40 Nachrichten × 160 Zeichen, max. 2200);
      kein sichtbares/strukturiertes Gedächtnis mit „vergessen“.
- [ ] Mehrdeutige Quick Commands (z. B. „82“, „Plan …“) werden still umgedeutet (B2).
- [ ] Kein Hinweis auf Anhangs-Budget (viele PDFs/Fotos → riesige Anfrage).
- [ ] Nach `<read>`-Runden wird die gestreamte Antwort verworfen und erscheint auf einmal.
- [ ] Stop bricht laufende nicht-gestreamte HTTP-Aufrufe nicht wirklich ab.

### Backup / Import
- [ ] Backup-Vorschau zeigt nicht, welche Einstellungen sich ändern; kein „nur Daten“-Merge.
- [ ] Kein Hinweis/Warnung beim Ändern/Entfernen des Backup-Passworts (alte Dateien bleiben
      mit altem Passwort verschlüsselt).
- [ ] Cloud-Auto-Backup ist ohne Passwort ein unverschlüsseltes ZIP (inkl. Fotos) (B2).
- [ ] CSV-Export ist kein Rundlauf: IDs/Sätze/ Gerichte fehlen, Re-Import erzeugt Duplikate.
- [ ] Import-Verlauf (welche Datei wann importiert) und Spaltenzuordnung für unbekannte CSV fehlen.

---

## Teil 2 — Fehler

### B1 — Hoch (Daten, Genauigkeit, Aussperr-Risiko)

1. **Restore schaltet nie geänderte Einstellungen still auf 0.**
   `data/Backup.kt:164-166` exportiert alle `LONG_SETTINGS` mit `t.long(k)`, also `0` für nie
   gesetzte Schlüssel; `data/Backup.kt:605` schreibt die 0 zurück. Nur `autopilot` ist speziell.
   Betroffen: `web_lookup` (Default AN, `data/FoodLookup.kt:600`, `ai/CoachData.kt:140`),
   `rem_wd` (Default Mo–Fr `0x1F`, `notify/Reminders.kt:397` → nach Restore 0 = Training-Erinnerung
   feuert nie), `rem_quiet_start`/`rem_quiet_end` (Default 22–07, `notify/ReminderControls.kt:63-65`
   → 00:00–00:00 = keine Ruhezeit), `rem_daily_cap` (Default 8, `:75-79` → 0 = aus).
   *Fix:* Nur vorhandene Keys exportieren (oder `has`-Flag) und beim Restore nur gesetzte Werte
   anwenden; Test für diese vier Keys.

2. **PortionDialog rundet Per-100-g-Werte vor dem Rechnen.**
   `ui/NutritionExtras.kt:113-124`: `kcal100`/`protein100`/… werden als ganze Zahlen vorbelegt und
   danach mit diesen gerundeten Strings gerechnet. Beispiel: 3,5 g Protein/100 g → 4 → bei 150 g
   6 g statt 5 g; Ballaststoffe < 0,5 g/100 g werden 0. Betrifft alle OFF-/Label-Produkte.
   *Fix:* Rohwerte als `Double` halten, nur die Anzeige runden, erst das Portionsergebnis runden.

3. **App-Sperre: Abbrechen der PIN-Abfrage kann sofort wieder abfragen (Schleife).**
   `ui/MainActivity.kt:279-312`: `ON_STOP` setzt `unlocked=false` **und** `unlocking=false`; bei
   Rückkehr ruft `ON_START` `askUnlock()` auf, wenn `!unlocked`. Gibt der Nutzer die Credential-
   Abfrage mit „Zurück“ auf (Ergebnis cancelled), ist `unlocking=false` und `unlocked=false` →
   `ON_START` startet die Abfrage neu. Zusätzlich löst jeder System-Picker beim Zurückkommen eine
   neue Abfrage aus. Nicht auf Gerät geprüft (kein Gerät/Emulator in der VM).
   *Fix:* Nur über den „Entsperren“-Knopf auf dem Sperrbildschirm starten (nicht in `ON_START`),
   `unlocking` nicht in `ON_STOP` löschen; auf dem Handy prüfen.

### B2 — Mittel

**KI / Chat**
- **Bearbeiten/Neu generieren verliert betrachteten Tag und Mahlzeit.** `MainViewModelCoach.kt:303`
  und `:315` rufen `launchReply(m.context, null, …)` ohne `meal`/`dateOverride`; `ui/ChatScreen.kt`
  hat beides, übergibt es nur an `retry`. Auf einem vergangenen Tag loggt die KI danach auf heute.
  *Fix:* `meal`/`dateOverride` an `editMessage`/`regenerate` durchreichen.
- **Erste Nachricht nach Persona-Wechsel kann zwei Threads anlegen und die Antwort verstecken.**
  `MainViewModelCoach.kt:56` (`openContext` als Launch), `:71` (`setCoachContext`), `:230`
  (`sendAttachments.ensureThread`): beide `ensureThread`-Pfade laufen parallel. *Fix:* Mutex oder
  Senden wartet auf `openContext`.
- **`<log_dish>` speichert ohne Lookup und ohne Bestätigung.** `ai/CoachActions.kt:1261-1310`
  schreibt `dao.addDish` + `Repo.addFood` direkt (nur Undo), obwohl README „jedes neue KI-Essen
  wird nachgeschlagen und bestätigt“ verspricht. *Fix:* über die Pending-Queue wie `<dish>`.
- **Anhänge ohne Gesamtbudget; neueste Nutzernachricht wird gekürzt.** `ai/Coach.kt:303-307`
  (je Dokument 12.000 Zeichen, bis 10+10 Anhänge, keine Summengrenze) und `:359` kürzt jede
  Nachricht auf 2.500 Zeichen. *Fix:* Summenbudget, aktuelle Nachricht nie kürzen.
- **Neu generieren an älterer Antwort löscht neuere Nachrichten.** `ui/ChatScreen.kt:531` bietet
  Regenerate an `m.id == lastAssistantId` (nicht letzte Nachricht); `MainViewModelCoach.kt:315-322`
  löscht alles ab dieser Antwort. Eine unbeantwortete letzte Nutzernachricht hat keinen Retry.
  *Fix:* Regenerate nur für die letzte Nachricht; Retry für unbeantwortete Nutzernachricht.
- **Geplantes Essen >30 Tage in der Zukunft landet still auf heute.** `ai/CoachActions.kt:270`
  (`j.date(planned)` → `AiActions.resolveDate` kappt auf heute); `<meal_plan>` lehnt so ein Datum
  dagegen ab. *Fix:* Ablehnung mit Hinweis statt Klemmen.
- **Quick Command „plan …“ ersetzt jeden Satz, der mit „plan/plane“ beginnt.** `data/QuickCommand.kt:78-82`:
  „Plan my week“, „Plan a high-protein dinner“, „Plane einen Ausflug“ werden zu einem festen Prompt.
  *Fix:* nur exakte kurze Befehle matchen.
- **`<fasting>`-Bearbeitung öffnet beendetes Fasten wieder / erlaubt Ende vor Start.**
  `ai/CoachActions.kt:1002-1008`: leerer/unlesbarer `end`-Wert → `null` = laufend. *Fix:* nur
  fehlendes `end` = behalten, sonst validieren.
- **Inline-Coach-Vorschau zeigt bei mehreren Anhängen kein Bild.** `ui/InlineCoach.kt:380` prüft
  `isImagePath` auf dem zusammengefügten Pfadstring. *Fix:* wie `Bubble` über `splitImagePaths`.

**Nutrition**
- **Zutat eines Gerichts ändern zerreißt das Gericht.** `ui/FoodDetail.kt:77-85` erlaubt Mahlzeit
  und „Geplant“ pro Zutat; `data/Repo.kt:253-260` setzt `Dish.meal` nur auf die Mahlzeit des ersten
  Eintrags und die `date` nie. Gleiches Gericht erscheint in zwei Mahlzeiten (Teil-Summen), die
  Gericht-Zeile zeigt bei gemischt geplant/gegessen die volle kcal. *Fix:* bei `dishId > 0`
  Mahlzeit/Geplant für alle Zeilen anwenden, Datum mitziehen, „teilweise geplant“ anzeigen.
- **Fehlende Zucker-/Natriumwerte zählen als „Limit eingehalten“.** `data/NutrientBalance.kt:40-45`:
  `lowSugarDays`/`lowSodiumDays` zählen jeden Tag mit Summe 0 (z. B. manuelle Einträge ohne Mikros).
  *Fix:* nur Tage mit Daten > 0 werten und Abdeckung anzeigen.
- **KI-Sheet an einem vergangenen Tag schreibt Shortcuts/Wasser auf heute.**
  `MainViewModelFood.kt:534-535`, `:179`, `MainViewModelExtras.kt:198` (`logShortcut`, Wasser →
  `LocalDate.now()`), obwohl das Sheet den gewählten Tag anzeigt. *Fix:* Zieldatum durchreichen.
- **„Als Rezept speichern“ erzeugt Text, den der Einkaufslisten-Parser nicht versteht.**
  `MainViewModelFood.kt:502-511`: „Hähnchenbrust (150 g) – 250 kcal“; `data/MealPlan.kt:30-52`
  erwartet Menge zuerst. *Fix:* „150 g Hähnchenbrust“ schreiben oder Parser erweitern.
- **„Woche füllen“ nutzt bei gerader Rezeptanzahl nur die Hälfte.** `MainViewModelPlan.kt:150`:
  `d.dayOfYear * 2 + meal.hashCode()` ist immer gerade; bei 2 Rezepten jeden Tag dasselbe.
  *Fix:* `toEpochDay()` plus Mahlzeit-Index.
- **Rezept-Dialog mit Dezimalkomma bricht Spalten.** `ui/NutritionLibrary.kt:202-205`: `split(',')`.
  *Fix:* dezimalbewusster Parser oder strukturierte Zeilen.
- **Mahlzeit-Vorlage verliert „Geplant“-Status** (`encodeItems` ohne `planned`, `MainViewModelTraining.kt:76-80`).
- **Einkaufsliste: Doppelzeile bei Zutat ohne Menge** (`MainViewModelPlan.kt:28-36`).
- **Gramm-Grenzen widersprüchlich:** Dialog bis 99999 g, `addFood` kappt 10000, `updateFood` gar
  nicht, andere Pfade 5000 (`ui/NutritionExtras.kt:123`, `MainViewModelFood.kt:39,50`).
- **Doppelte Favoriten** aus dem manuellen Editor (`saveFavorite` prüft Namen nicht).
- **„Mahlzeit kopieren“** erlaubt gleiche Quelle/Ziel (verdoppelt still) und kopiert geplante
  Einträge mit (`MainViewModelFood.kt:93-105`).

**Training / Live-Workout**
- **Live-Workout verwirft ausgefüllte, nicht abgehakte Sätze still.** `data/LiveWorkoutLogic.kt:77-80`:
  sobald ein Satz abgehakt ist, zählen nur abgehakte Sätze; andere mit Wiederholungen verschwinden
  ohne Warnung beim Speichern (per Test so festgelegt). *Fix:* Warnung/Hinweis beim Speichern.
- **Rest-Timer im Live-Dialog unsichtbar.** `ui/LiveWorkout.kt:93,290` ruft nur `onRest(restSec)`;
  die Karte liegt hinter dem Vollbild-Dialog (`ui/TrainingScreen.kt:132-139, 394-405`); ohne
  Benachrichtigungs-Recht (`notify/RestTimer.kt:150-152`) sieht man gar nichts. *Fix:* Countdown
  im Dialog anzeigen.
- **Rest-Timer überlebt Prozess-Tod nicht** (`notify/RestTimer.kt:37,45` nur im Speicher) und
  **„Verwerfen“ stoppt ihn nicht** (`ui/LiveWorkout.kt:162-166, 384-400`).
- **Exakte Alarme auf Android 14+ oft nicht erlaubt** → Rest-Ende kann verspätet klingeln
  (`notify/RestTimer.kt:211-222`); Training-Tab hat keinen Hinweis (nur Diagnose).
- **Muskelbalance ordnet Bibliotheks-Übungen falsch zu.** `data/MuscleBalance.kt:52-97` vs.
  `data/LiveWorkoutLogic.kt:107-114`: „Incline Dumbbell Press“, „Seated Dumbbell Press“,
  „Chin-up“ passen auf keine Regel (fehlen in der Karte); „Rowing“ (Cardio) zählt als RÜCKEN
  (Wortanfang `row`); „Romanian Deadlift“ zählt nur als BEINE (Legs-Regel vor Deadlift).
  *Fix:* Keywords ergänzen, `rowing` ausschließen, Test über die ganze Bibliothek.
- **Alte gespeicherte Live-Session überschreibt Routine-Vorauswahl** (`ui/LiveWorkout.kt:98-118, 204-208`):
  Routine B antippen öffnet kommentarlos Session A. *Fix:* Auswahl „Fortsetzen / Neu starten“.
- **Drehung/Prozess-Tod verliert Eingaben in manuellen Dialogen** (`ui/TrainingScreen.kt:117-121`,
  alle Felder mit `remember` statt `rememberSaveable`).
- **Workout-Datum im Bearbeiten nicht änderbar** (`ui/TrainingScreen.kt:621-628`).
- **Freitext-Notizen einer Routine werden zu leeren Übungen** (`data/LiveWorkoutLogic.kt:58-70`,
  Zählung in `TrainingScreen.kt:317`).
- **„80 kg x 8“ wird als 0 kg × 8 gelesen** (`data/ExerciseStats.kt:45`; Einheit zwischen Zahl
  und `x` nicht erlaubt). „3x10“ wird als 3 kg × 10 gelesen.
- **UI-Undo eines gelöschten Workouts baut Sätze aus dem Text neu** statt die gespeicherten
  Sätze zurückzugeben (`ui/TrainingScreen.kt:183-189`, `MainViewModelTraining.kt:40-43`,
  `data/Repo.kt:326-334`).
- Klein: `duplicateRoutine` hängt immer „ 2“ an; RPE-Token aus Routine-Vorauswahl wird nicht
  entfernt; `MainViewModelTraining.kt:68-69`.

**Health / Health Connect / Erinnerungen / Widget**
- **Teil-Berechtigungen blockieren den ganzen Sync.** `sync/SyncManager.kt:25` und
  `sync/HealthConnectSource.kt:376-380` verlangen alle `REQUIRED`-Typen; wer einen Typ im
  HC-Dialog abwählt, bekommt gar keine Daten, obwohl die Quellen einzeln abgesichert sind.
  *Fix:* ab mindestens einem Kerntyp synchronisieren, Status „teilweise“ anzeigen.
- **In HC gelöschtes Körperfett/Gewicht bleibt für immer.** `sync/HealthConnectSource.kt:253-261`:
  `near?.percentage?.value ?: existing?.fatPct` trägt den alten Wert weiter, wenn der Fettwert in
  HC gelöscht wurde; symmetrisch beim Gewicht. *Fix:* bei erfolgreichem Read ohne Treffer `null`.
- **Workout-kcal enthält Ruheumsatz.** `sync/HealthConnectSource.kt:207-223` nutzt
  `TotalCaloriesBurnedRecord.ENERGY_TOTAL` (BMR + aktiv) für Sessions. *Fix:* aktive Kalorien
  (`ActiveCaloriesBurnedRecord`) für Workouts.
- **`hc.granted()` ungeschützt im Sync-Pfad.** `sync/SyncManager.kt:25`, `MainViewModel.kt:400-414`
  (`sync()` hat kein `catch`); wirft der HC-Provider, stürzt der Sync ab. *Fix:* `runCatching`,
  Fehlertext in `err_hc`.
- **„Heute überspringen“ wird durch App-Start aufgehoben.** `notify/Reminders.kt:201-211` plant
  auf morgen, speichert aber keinen Marker; jedes `reschedule()` (App-Start, Boot, Schalter) nimmt
  `nextDelay` → nächster Slot heute. *Fix:* Skip-Datum pro Slot speichern.
- **Selbstheilung erkennt gerissene Kette nicht.** `notify/Reminders.kt:93-99`: `isArmed` prüft
  nur, ob der PendingIntent existiert; der bleibt nach dem Feuern oft bestehen. *Fix:* nächste
  Feuerzeit pro Slot speichern und bei fehlend/überfällig neu planen.
- **Trainings-Erinnerung feuert auch nach bereits erledigtem Workout.** `notify/Reminders.kt:396-402`
  prüft nur die Wochentagsmaske, nicht ob heute schon ein Workout existiert.
- **Proaktive Hinweise umgehen Pause/Ruhezeiten/Tageslimit** (`notify/ProactiveNotify.kt:114-126`,
  `notify/ReminderControls.kt:44-46`) und werden auch bei blockiertem Kanal als „gesendet“ markiert.
- **Stündlicher Hintergrund-Sync liest viel.** `sync/HealthConnectSource.kt:161-180, 376-440`:
  jede Stunde Steps-Rohdaten über 30 Tage + 30 Aggregate + Aggregate pro Session, ohne Akku-Constraint.
- **Gewichts-Fortschrittsbalken 100 %, obwohl Ziel nicht erreicht** (`ui/HealthScreen.kt:761-768`:
  Start == Ziel → `done=1f`).
- **Schlaf-Hinweis nennt Readiness, obwohl die Karte bei altem Schlaf ausgeblendet ist**
  (`ui/HealthScreen.kt:552-559`).
- **Widget-Proteinziel bleibt nach Workout-Änderung veraltet.** `widget/HealthWidget.kt:64-66`
  rechnet Trainingsbonus, `Repo.addWorkout/updateWorkout/deleteWorkout` (`data/Repo.kt:298-323`)
  rufen `refreshWidget` nicht auf.
- **Fasten-Ziel nach Reboot/verpasstem Zeitpunkt:** `FastReminder.schedule` plant nichts, wenn
  das Ziel schon vorbei ist (kein Nachholen).

**Backup / Restore / Import**
- **Restore/Import-Replace nicht atomar.** `data/Backup.kt:459-608`: nach `wipeAll` laufen ~20
  Inserts und Token-Writes ohne Transaktion; ein Fehler dazwischen hinterlässt halbe Daten (der
  Sicherheits-Snapshot existiert, wird aber im Fehlerdialog nicht genannt). `data/HistoryImport.kt:310-349`
  löscht bestehende Zeilen vor dem Speichern der neuen. *Fix:* Room-Transaktion, Tokens erst nach
  DB-Erfolg; Snapshot nach Passwortprüfung.
- **„Merge“ überschreibt aktuelle Einstellungen, Ziele und Profil.** `data/Backup.kt:603-606`
  wendet Profil/Ziele/Settings unabhängig von `replace` an. *Fix:* Merge nur für Daten oder
  explizite Auswahl „auch Einstellungen“.
- **Cloud-Auto-Backup ohne Passwort ist ein unverschlüsseltes ZIP mit Fotos.**
  `data/AutoBackup.kt:219-222` → `Backup.archiveBytes(ctx)` ohne Key → `data/Backup.kt:106-119`
  packt ZIP ohne Verschlüsselung, wenn `backup_pw` leer ist. *Fix:* Passwort verlangen oder
  Geräteschlüssel nutzen und Text klarstellen.
- **Passwort ändern/entfernen verwaist bestehende Auto-/Sicherungsdateien** (jede Datei ist mit
  dem damaligen Passwort verschlüsselt; `MainViewModelBackup.kt:47-51` warnt nicht).
- **„Backup jetzt“ rechnet PBKDF2 (120k Runden) und Datei-I/O auf dem Haupt-Thread.**
  `MainViewModelBackup.kt:265-268` → `AutoBackup.run` → `runLocal` ohne `withContext(IO)`.
- **CSV-Export ist kein Rundlauf.** `data/Backup.kt:648-660` (Food) und `:728-740` (Workouts)
  ohne IDs/Sätze/Gerichte; Re-Import über die Importer vergibt neue IDs → Duplikate, Sätze gehen
  verloren (`FoodCsvImporter.idFor`, `CsvImporter.idFor`).
- **Archivgrenzen unpassend:** Export liest alles in den Speicher und base64-kodiert doppelt;
  Import max. 128 MB (`Backup.kt:71`), entpackt aber bis 250 MB (`BackupArchive.MAX_TOTAL_BYTES`).
- **Dateinamen-Kollision bei Anhängen:** `data/FileUtil.kt:131` `doc_<ms>.txt` ohne Zufallssuffix;
  zwei Texte in derselben Millisekunde überschreiben sich.
- **History-Import:** KI-gelesene Workouts immer `type = "WeightTraining"` (`data/HistoryImport.kt:227`);
  `SharedImport.fromJson` nimmt beliebiges JSON mit Name+Datum/Dauer als Workout (auch das eigene
  Backup-JSON); `LastImportUndo` ist ein Prozess-Singleton und wird bei Restore/Wipe nicht geleert.
- Klein: `importRecipesJson` zählt Rezepte zu `addedFoods` (`Backup.kt:731`); `adapt_until` fehlt
  in den Backup-Listen; `Backup.exportJson`/`restoreJson` sind toter Code; README-Drifts
  (Schema „v1 bis v16“ statt v17; „Fortschrittsfotos nur in verschlüsselten .hcb“, obwohl .hcb
  ohne Passwort ein Klartext-ZIP ist).

**Update**
- **Alte APK wird bei fehlender Größe wiederverwendet.** `data/AppUpdate.kt:75`: existiert
  `HealthCoach-update.apk` und ist `apkSize <= 0` in `version.json`, wird die alte Datei installiert.
  *Fix:* bei geänderter Version Code alte Datei löschen.
- **Keine Prüfung von Paketname/Version/Signatur/Hash der geladenen APK** — Fehler enden im
  nichtssagenden Installer-„App nicht installiert“. *Fix:* `sha256` in `version.json` + prüfen.
- **Download nicht abbrechbar:** blockierendes OkHttp in `AppUpdate.kt:105-145`; Coroutine-Abbruch
  beendet den Call nicht. Keine Größenanzeige, kein „nur WLAN“, Banner nicht schließbar,
  Prüfung nur in `MainActivity.onCreate:80`.
- **„Alle Daten löschen“ lässt den Update-Download liegen.** `data/Backup.kt:639-648` löscht
  `filesDir/updates` nicht (~117 MB APK + `.part`).

**Today / Settings / UI**
- **Today bleibt nach Mitternacht/Rückkehr auf gestern.** `ui/Dashboard.kt:134` nutzt
  `LocalDate.now()` in der Composition und sammelt `vm.todayKey` nicht; `refreshToday()`
  (`MainViewModel.kt:364-386`) löst ohne Datenänderung keine Neuzusammensetzung aus. Auch
  `LocalTime.now().hour` (`Dashboard.kt:146-151`) ist kein State → Abend-Snack/proaktive Karten
  wechseln nicht zur richtigen Stunde. *Fix:* `todayKey` und Stunde als State sammeln/aktualisieren.
- **„Später“ bei Zielanpassung versteckt die Karte 14 Tage** (`ui/Dashboard.kt:550-555`, gleicher
  Wert wie „Übernehmen“). *Fix:* kurze Snooze (1–3 Tage).
- **Ziele-Sheet ohne Validierung:** leeres/ungültiges Höhenfeld löscht die gespeicherte Größe
  (`ui/GoalsCard.kt:69-76`, `MainViewModel.saveHeight(null)`); ungültige Schritte/Schlaf/Workouts
  schließen ohne Speichern und ohne Meldung. *Fix:* Inline-Validierung, alten Wert behalten.
- **„Mehr für heute“/Berichte/Datencheck-Zustand geht bei Tab-Wechsel und Drehung verloren**
  (`ui/Dashboard.kt:120-123`, `remember` statt `rememberSaveable`).
- **Tote Fehlererkennung** `status.contains("expired")` (`ui/Dashboard.kt:163`) — Status enthält
  nie „expired“.
- **Teilen während Onboarding oder Sperre importiert ohne sichtbare Rückmeldung**
  (`ui/MainActivity.kt:126-142, 314-321`; kein SnackbarHost in diesen Zuständen).
- **Settings-Suche findet keine Umlaute/Mehrwortbegriffe.** `ui/SettingsScreen.kt:335`:
  `matches()` vergleicht roh; „Schlüssel“, „Rückgängig“, „Gedächtnis“, „ai key“ finden nichts.
  *Fix:* Normalisierung (ä→a, ö→o, ü→u, ß→ss) und UND-Verknüpfung der Wörter.
- **Onboarding zeigt Entwickler-Anleitung und erreicht Einstellungen nicht**
  (`ui/Onboarding.kt:99-107`, Strings `onb_ai_hint`/`onb_ai_inapp_hint`: „local.properties“ und
  „später in den Einstellungen“, obwohl Einstellungen erst nach Abschluss offen sind).

---

## Teil 3 — Empfohlene Änderungen und Features

### Paket 1 — „Sicherheit & Alltag“ (kleine Fixes, hoher Nutzen, zuerst)
1. Backup/Restore: Defaults nicht mehr auf 0 (B1.1), Restore atomar, Merge überschreibt keine
   Einstellungen, Cloud-Backup ohne Passwort warnen/verschlüsseln, „Backup jetzt“ im IO-Thread.
2. Portionsgenauigkeit (B1.2) und Gericht-Zutaten konsistent halten (Mahlzeit/Datum/Geplant).
3. App-Sperre stabilisieren (B1.3) und auf dem Handy prüfen.
4. KI: Bearbeiten/Neu generieren mit Tag/Mahlzeit, Thread-Race, Retry für unbeantwortete
   Nachricht, `<log_dish>` über Bestätigung, Anhangsbudget.
5. Live-Workout: Warnung bei nicht abgehakten Sätzen, Rest-Timer im Dialog, Verwerfen stoppt
   Timer, Rest-Zustand persistieren.
6. Erinnerungen: Skip dauerhaft, `isArmed` mit echter Feuerzeit, Trainings-Erinnerung nach
   erledigtem Workout aus, proaktive Hinweise unter Pause/Ruhezeiten.
7. Health Connect: Teil-Berechtigungen syncen, Körperfett-Löschung übernehmen, aktive Kalorien
   für Workouts, `granted()` absichern, Akku-Constraint.
8. Update: alte APK nur bei gleicher Version, Hash/Paketname prüfen, Abbrechen + Größe + „nur WLAN“,
   Banner schließbar, Prüfung bei Rückkehr in die App, Updates-Ordner beim Wipe löschen.
9. Today: Tag/Stunde reaktiv, „Später“ kurz, Ziele-Validierung, Settings-Suche mit Umlauten.

### Paket 2 — „Feinschliff der vorhandenen Features“
1. **Onboarding 2.0:** KI-Schlüssel direkt eintragen + „Verbindung testen“, Entwicklertexte nur
   in Debug-Builds, optionaler Schritt für Schlaf-/Schritt-/Trainingsziel, Fortschritt.
2. **Update-Zentrum:** Release Notes („Was ist neu“), Größe, „Diese Version überspringen“,
   Zeitpunkt der letzten Prüfung.
3. **Rezepte & Einkaufsliste:** strukturierter Rezept-Editor (Menge vor Name), Rezepte bearbeiten,
   Einkaufsliste per Tipp bearbeiten, Kategorien, Löschen mit Undo, „Woche füllen“ rotiert.
4. **Training:** „Letztes Workout wiederholen“, Datum im Bearbeiten änderbar, Sätze mit RPE/
   Aufwärm-Markierung, Übungsfortschritt über Monate, Muskelbalance korrigieren und erklären
   (welche Übungen zählen, einfache Wochen-Sollwerte).
5. **Health:** Readiness-Verlauf, aktive Kalorien vs. Grundumsatz klar getrennt, Sync-Status je
   Datentyp, Schalter für automatischen HC-Workout-Export, Erinnerung mit „+250 ml“-Aktion.
6. **Coach:** Aktionsquittung pro Antwort mit Undo, ältere Anhänge in Folgerunden nutzbar,
   Anhangs-Zähler, Quick-Command-Rückfrage bei mehrdeutigen Eingaben.
7. **App-Sperre:** Sperr-Verzögerung, „Jetzt sperren“.
8. **Berichte:** Arzt-Zusammenfassung als Bericht speichern; feste Fakten auch ohne KI anzeigen.

### Paket 3 — „Neue Features mit Bezug zur App“
1. **Tagesbegleiter auf dem Homescreen:** Widget mit „Essen eintragen“ (Auswahl statt Kamera),
   Wasser-Ring, Readiness oder nächster Erinnerung; Tile mit Fortschritt.
2. **Wochenplan-Komfort:** einzelne Mahlzeit/Tag kopieren, beliebige Lebensmittel aus Verlauf
   ins Plan-Raster, Reste-Flow mit Undo bei „Portion gegessen“.
3. **Körper & Schlaf:** Gewicht/Umfang überlagert, Muskelmasse-Chart, Vorher/Nachher-Fotos,
   Schlaf-Regelmäßigkeit (Einschlafzeit), Fasten-Ziel-Erinnerung nachholen.
4. **Backup-Komfort:** Status + letzter Fehler in der Diagnose, Backup-Vorschau mit geänderten
   Einstellungen, „nur Daten“-Merge, vollständiger CSV-Rundlauf (IDs + Sätze) oder Import-Review.
5. **Import:** Import-Verlauf (Datei + Zeitpunkt), Spaltenzuordnung für unbekannte CSV-Tabellen.
6. **Coaching:** proaktive Vorschläge ausblendbar („nicht mehr heute“), „Fokus der Woche“
   automatisch aus Daten vorschlagen.

---

## Vorschlag für die Reihenfolge

1. Paket 1 komplett (v. a. Backup/Restore, Portionen, App-Sperre, KI-Kontext, Live-Workout).
2. Danach Paket 2 nach Nutzerwunsch (z. B. Onboarding 2.0 + Update-Zentrum + Rezepte).
3. Paket 3 als größere Features, wenn der Alltag stabil ist.

Nichts davon ist umgesetzt. Die Datei ist nur die Arbeitsliste für die nächsten Runden.
