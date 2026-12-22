# Health Coach – Privacy / Datenschutz

Short version: Health Coach stores your health data on your phone only. There is no Health Coach server, no account and no analytics.

Kurzfassung: Health Coach speichert deine Gesundheitsdaten nur auf deinem Handy. Es gibt keinen Health-Coach-Server, kein Konto und keine Auswertung durch Dritte.

## English

- **Local storage.** Food diary, water, workouts, body data, sleep steps, chats, recipes, meal plan and settings are stored in a local database and encrypted preferences on the device. Android cloud backup is disabled (`allowBackup="false"`).
- **Health Connect.** Sleep, heart rate, steps, calories, workouts, weight, body fat, HRV, oxygen saturation, breathing rate and resting heart rate are read on the device only when you grant the permissions. The app can write meals, water and (optionally) workouts back to Health Connect. Health Connect data is never sent to Health Coach servers.
- **AI features (optional).** Chat messages, food photos, nutrition labels, recipe texts and reports are sent to the AI provider you configure (default: Google Gemini via its OpenAI-compatible endpoint) with your own API key, stored encrypted on the phone and never included in backups. Without a key, no data leaves the phone for AI features.
- **Product lookup.** When you log food through the AI, the app sends the product name to Open Food Facts and, if needed, a web search (DuckDuckGo) and Swiss retailer pages (e.g. Coop, Migros) to read nutrition values. Only the product search terms are sent, not your personal data.
- **Backups.** Manual and automatic backups are written only to the location you choose (local folder, SD card or a cloud folder via Android's document picker). Backups are plain JSON/ZIP unless you set a backup password (PBKDF2 + AES-256-GCM); with a password the whole archive, including chat photos, is encrypted. Backups include chat photos, body measurements and saved recipes. The backup password and the AI key are never part of a backup.
- **No tracking.** No analytics, no advertising, no crash reporting SDK.
- **Delete all data.** Settings → "Delete all data" removes the database, settings, local photos and the automatic backups in the app's external storage folder. Files you exported to a folder you chose yourself and Android's share targets are not touched.
- **Not a medical device.** The app gives general wellness information and is not a substitute for medical advice.

- **Co-pilot, memory and action history.** Proactive suggestions on Today are computed locally on the phone (no network call). The coach memory ("What the coach knows about me") and the AI action history/undo stack are stored locally in the encrypted settings store and are included in your backups. The AI action history is a local audit log; it is not sent anywhere.
- **Web lookup switch.** Web product lookup (retailer/nutrition pages) can be disabled in Settings; then only Open Food Facts, your history and local estimates are used.
- **Backup retention.** Automatic backups keep the number of files you choose (default 7) in your selected folder; older automatic backups are deleted by the app.

## Deutsch

- **Lokale Speicherung.** Tagebuch, Wasser, Training, Körperdaten, Schlaf und Schritte, Chats, Rezepte, Wochenplan und Einstellungen liegen in einer lokalen Datenbank und verschlüsselten Einstellungen auf dem Gerät. Androids Cloud-Backup ist deaktiviert (`allowBackup="false"`).
- **Health Connect.** Schlaf, Herzfrequenz, Schritte, Kalorien, Training, Gewicht, Körperfett, HRV, Sauerstoffsättigung, Atemfrequenz und Ruhepuls werden nur auf dem Gerät gelesen, wenn du die Berechtigungen erteilst. Die App kann Mahlzeiten, Wasser und (optional) Training nach Health Connect schreiben. Health-Connect-Daten gehen nie an Health-Coach-Server.
- **KI-Funktionen (optional).** Chatnachrichten, Essensfotos, Nährwert-Etiketten, Rezepttexte und Berichte werden an den von dir eingetragenen KI-Anbieter gesendet (Standard: Google Gemini über die OpenAI-kompatible Schnittstelle), mit deinem eigenen Schlüssel. Der Schlüssel liegt verschlüsselt auf dem Handy und ist nie Teil eines Backups. Ohne Schlüssel verlassen keine Daten für KI-Funktionen das Handy.
- **Produktsuche.** Wenn du Essen über die KI einträgst, sendet die App den Produktnamen an Open Food Facts und bei Bedarf an eine Websuche (DuckDuckGo) und Schweizer Händlerseiten (z. B. Coop, Migros), um Nährwerte zu lesen. Dabei werden nur die Suchbegriffe gesendet, keine persönlichen Daten.
- **Backups.** Manuelle und automatische Backups schreibt die App nur an den von dir gewählten Ort (lokaler Ordner, SD-Karte oder Cloud-Ordner über die Android-Dateiauswahl). Backups sind einfaches JSON/ZIP, außer du setzt ein Backup-Passwort (PBKDF2 + AES-256-GCM); mit Passwort wird das ganze Archiv inklusive Chat-Fotos verschlüsselt. Backups enthalten Chat-Fotos, Körpermaße und gespeicherte Rezepte. Backup-Passwort und KI-Schlüssel sind nie Teil eines Backups.
- **Kein Tracking.** Keine Analyse-, Werbe- oder Absturzberichts-Dienste.
- **Alle Daten löschen.** Einstellungen → „Alle Daten löschen“ entfernt Datenbank, Einstellungen, lokale Fotos und die automatischen Backups im externen App-Ordner. Selbst exportierte Dateien in einem gewählten Ordner und Android-Teilen-Ziele bleiben erhalten.
- **Kein Medizinprodukt.** Die App gibt allgemeine Wellness-Hinweise und ersetzt keine ärztliche Beratung.

- **Co-Pilot, Gedächtnis und Aktionsverlauf.** Proaktive Vorschläge im Heute-Tab werden lokal auf dem Handy berechnet (kein Netzwerkaufruf). Das Coach-Gedächtnis („Was der Coach über mich weiß") und der KI-Aktionsverlauf/Undo-Stapel liegen lokal im verschlüsselten Einstellungsspeicher und sind in deinen Backups enthalten. Der KI-Aktionsverlauf ist ein lokales Protokoll; er wird nirgendwohin gesendet.
- **Websuche-Schalter.** Die Web-Produktsuche (Händler-/Nährwertseiten) lässt sich in den Einstellungen ausschalten; dann werden nur Open Food Facts, dein Verlauf und lokale Schätzungen genutzt.
- **Backup-Aufbewahrung.** Automatische Backups behalten die gewählte Anzahl Dateien (Standard 7) in deinem Ordner; ältere automatische Backups löscht die App.
