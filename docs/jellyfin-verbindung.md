# Wie die App mit Jellyfin spricht

Der Jellyfin-Server hält Medien, Konten, Gesehen-Stand und Intro-Marken. Die App ist nur
Oberfläche und Player. Alles läuft über die HTTP-API des Servers; im Code über das Kotlin-SDK
`org.jellyfin.sdk`, nicht von Hand.

Alle unten genannten Endpunkte sind am 2026-12-06 gegen die OpenAPI-Beschreibung des eigenen
Servers (Jellyfin 12.4.0, `/api-docs/openapi.json`) geprüft.

| Schritt | Was passiert | Endpunkte |
|---|---|---|
| Anmelden | Benutzername und Passwort oder Quick Connect; der Server gibt einen Zugangsschlüssel für genau dieses Gerät zurück | `POST /Users/AuthenticateByName`, `/QuickConnect/Initiate`, `/QuickConnect/Connect`, `/Users/AuthenticateWithQuickConnect` |
| Startseite | Bibliotheken, Weiterschauen, Nächste Folge, Neu hinzugefügt | `/UserViews`, `/UserItems/Resume`, `/Shows/NextUp`, `/Items/Latest` |
| Listen und Details | Filme, Serien, Folgen, Suche, Filter | `/Items` |
| Bilder | Cover, Hintergründe, Logos | `/Items/{itemId}/Images/{imageType}` |
| Abspielen vorbereiten | App meldet, welche Formate sie kann; Server entscheidet: Datei direkt schicken oder umwandeln | `POST /Items/{itemId}/PlaybackInfo` |
| Abspielen | Stream an den Player (Media3 bzw. mpv) | `/Videos/{itemId}/stream`, bei Umwandlung HLS-Adresse aus der PlaybackInfo-Antwort |
| Rückmeldung | Start, Position alle paar Sekunden, Ende; daraus entstehen Weiterschauen und Gesehen-Haken auf allen Geräten | `POST /Sessions/Playing`, `/Sessions/Playing/Progress`, `/Sessions/Playing/Stopped` |
| Intro/Abspann überspringen | Zeitmarken je Folge | `/MediaSegments/{itemId}` |
| Vorschau beim Spulen | Kachelbilder | `/Videos/{itemId}/Trickplay/{width}/{index}.jpg` |
| Live-Ereignisse, Fernsteuerung | dauerhafte WebSocket-Verbindung (nicht Teil der OpenAPI-Beschreibung) | `/socket` |

Jede Anfrage trägt einen `Authorization`-Kopf im Jellyfin-Format mit Client-Name, Gerätename,
Geräte-ID, Version und Zugangsschlüssel. Deshalb erscheint jedes Gerät einzeln im
Jellyfin-Dashboard und lässt sich dort abmelden.
