# FastenTracker

Eine schlanke, datenschutzfreundliche **Intervallfasten-App für Android**, gebaut mit React Native (Expo) und TypeScript. Alle Daten bleiben lokal auf dem Gerät – keine Cloud, keine Konten, keine Werbung, kein Tracking.

> **Hinweis:** Dies ist ein privates Hobby-Projekt, das für den persönlichen Gebrauch entwickelt wurde. Es wird ohne Gewähr und ohne Support-Versprechen veröffentlicht (siehe [Lizenz](#lizenz)).

---

## Funktionen

- **Fasten-Timer** mit frei wählbarem Ziel (z. B. 16:8, 18:6) und Anzeige der aktuellen Fasten-Phase (Verdauung → Glykogen-Abbau → Fettverbrennung → Ketose → Autophagie)
- **Serien-System (Streak):** Jeder erfolgreiche Fastentag verlängert deine Serie
- **Joker-System:** Verdiene Joker durch konstantes Fasten und setze sie ein, um deine Serie an einem Ausnahmetag zu retten
  - Basis: +1 Joker pro 7 gefastete Tage
  - Bonus-Joker für besondere Leistungen (4 Wochen am Stück, Überstunden-Wochen, perfekte Wochen, persönliche Rekorde, App-Jahrestag)
  - Joker verfallen abhängig von der Streak-Länge – langfristiges Fasten wird belohnt
- **Gnadenfrist:** Einmal pro Woche zählt ein knapp verfehltes Ziel trotzdem als Erfolg
- **Urlaubsmodus:** Pausiere das Fasten geschützt (max. 3× / 6 Wochen pro Jahr), ohne die Serie zu verlieren
- **Ausführliche Statistiken:** Trefferquote, Median-Dauer, Konsistenz-Score, Wochentag-Analyse, Monats- und Trend-Auswertungen, persönlicher Fasten-Coach
- **CSV-Export** der Fastenhistorie für externe Analyse (z. B. mit einem KI-Modell)
- **Mehrsprachig:** Automatische Erkennung der Gerätesprache (Deutsch / Englisch)
- **Lokale Erinnerungen** für Fasten-Start/-Ende

---

## Technischer Stack

- **React Native** mit **Expo** (SDK 53/54)
- **TypeScript**
- **AsyncStorage** für lokale Persistenz
- **expo-notifications** für lokale Benachrichtigungen
- **i18n-js** + **expo-localization** für die Mehrsprachigkeit
- Plattform: **Android** (entwickelt und getestet auf Pixel 9 / Android 16)

---

## Lokales Setup

```bash
# Repository klonen
git clone https://github.com/RogerF81/fastentracker.git
cd fastentracker

# Abhängigkeiten installieren
npm install

# Entwicklungsserver starten
npx expo start
```

Für einen lokalen Android-Build wird Android Studio mit einem konfigurierten SDK benötigt. Das Projekt nutzt einen lokalen Keystore zum Signieren der Release-APK; dieser ist aus Sicherheitsgründen **nicht** Teil des Repositorys (siehe `.gitignore`).

---

## Projektstruktur

| Datei              | Beschreibung                                            |
| ------------------ | ------------------------------------------------------- |
| `index.tsx`        | Hauptkomponente – gesamte App-Logik und UI              |
| `translations.js`  | i18n-Übersetzungstabelle (Deutsch / Englisch)           |

---

## Datenschutz

FastenTracker speichert **alle Daten ausschließlich lokal** auf dem Gerät. Es gibt keine Server-Kommunikation, keine Analyse-Tools und keine Weitergabe an Dritte. Der CSV-Export erfolgt manuell und bleibt vollständig unter deiner Kontrolle.

---

## Lizenz

Veröffentlicht unter der **MIT-Lizenz** – siehe [LICENSE](LICENSE).

Das bedeutet: Du darfst den Code frei nutzen, verändern und weitergeben, solange der Copyright-Hinweis erhalten bleibt. Die Software wird ohne jegliche Gewährleistung bereitgestellt.
