# SchneeTrack – native Android-App

Nimmt GPS im Hintergrund auf (Bildschirm aus, Handy in der Tasche), misst die
Höhe über den Luftdrucksensor und wertet die Saison aus.

---

## Schritt 1: Projekt zu GitHub hochladen

1. Auf **github.com** anmelden → **New repository** → Name z.B. `schneetrack-app`
   → **Public** → *Add a README file* NICHT ankreuzen → **Create repository**.
2. Auf der leeren Repo-Seite: **uploading an existing file**.
3. Dieses ZIP vorher entpacken und **den gesamten Inhalt** hochladen –
   der Ordner `app`, der Ordner `.github` sowie die vier Dateien
   `build.gradle.kts`, `settings.gradle.kts`, `gradle.properties`, `.gitignore`.
   Am einfachsten am PC: alle Dateien markieren und ins Browserfenster ziehen.
   Die Ordnerstruktur muss erhalten bleiben.
4. **Commit changes**.

> Falls GitHub den Ordner `.github` beim Hochladen schluckt (versteckte Ordner):
> Repo-Seite → **Add file → Create new file** → als Dateinamen
> `.github/workflows/build.yml` eintippen, den Inhalt aus dem ZIP hineinkopieren,
> committen.

## Schritt 2: APK bauen lassen

1. Reiter **Actions** → der Lauf „APK bauen" startet automatisch nach dem Upload.
   Falls nicht: Workflow auswählen → **Run workflow**.
2. Dauer: etwa 3–6 Minuten.
3. Danach unter **Releases** (rechts auf der Repo-Startseite) liegt
   **SchneeTrack.apk** als direkter Download.

Wenn der Lauf rot wird: im Log auf den fehlgeschlagenen Schritt klicken,
die Fehlermeldung kopieren und mir schicken.

## Schritt 3: Auf dem S26 Ultra installieren

1. Den Release-Link in Chrome öffnen, **SchneeTrack.apk** herunterladen.
2. Beim Antippen fragt Android nach der Erlaubnis
   „Unbekannte Apps installieren" für Chrome → erlauben → **Installieren**.
3. Beim ersten Start: **Standortzugriff** und **Benachrichtigungen** erlauben.
4. In der App auf **Akku-Optimierung prüfen** tippen → unter *Akku*
   auf **Uneingeschränkt** stellen. Ohne das kann Samsung die App nach
   längerer Zeit im Hintergrund abwürgen.

Die App ist mit einem Debug-Schlüssel signiert. Das ist für den Eigengebrauch
völlig in Ordnung; sie lässt sich nur nicht im Play Store veröffentlichen.

---

## Benutzung

**Aufnahme:** Starten, Handy einstecken, fahren. Die Benachrichtigung zeigt
laufend Tiefenmeter, Abfahrten und Spitzengeschwindigkeit und hat Knöpfe für
Pause und Stopp. Beim Stoppen wird der Tag gespeichert.

**Saison:** Totale über alle Tage, Balken der letzten zehn Tage, Liste aller Tage.

**Tag:** Karte mit Geschwindigkeitsfarben, Höhenprofil, Geschwindigkeitskurve,
Tabelle aller Abfahrten, GPX-Export nach `Downloads/SchneeTrack/`.

## Wie gemessen wird

- **Höhe:** Sobald der Luftdrucksensor läuft und einmal am GPS geeicht ist,
  kommt die Höhe vom Barometer. Das ist für Tiefenmeter deutlich genauer als
  GPS. Die Eichung zieht langsam nach, damit Wetterwechsel nicht stören.
- **Abfahrt:** Höhenverlauf wird über ±6 Punkte geglättet, Richtungswechsel
  zählen erst ab 3 m. Als Abfahrt gilt ein Abschnitt ab 40 Tiefenmetern –
  Liftfahrten und Herumstehen fallen damit raus.
- **Geschwindigkeit:** aus den Positionen, über 5 Punkte geglättet, damit
  einzelne GPS-Ausreisser keinen falschen Spitzenwert erzeugen.
  Werte über 162 km/h werden verworfen.
- **Fahrzeit:** nur Abschnitte über 0.8 m/s, also ohne Pausen.

## Grenzen

- Punkte werden höchstens einmal pro Sekunde gespeichert, Fixes mit mehr als
  40 m Ungenauigkeit verworfen.
- Ohne Luftdrucksensor im Gerät fällt die Höhe automatisch auf GPS zurück,
  dann sind die Tiefenmeter ungenauer.
- Daten liegen im App-Speicher. Deinstallieren löscht sie – wichtige Tage
  also als GPX exportieren.
