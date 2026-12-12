# How the app talks to Jellyfin

The Jellyfin server holds media, accounts, watched state and intro markers. The app is only the
interface and the player. Native clients use the official Kotlin SDK `org.jellyfin.sdk` to call
the server's HTTP API. The [browser client](browser.md) uses the official TypeScript SDK
`@jellyfin/sdk`.

All endpoints listed below were checked on 2026-12-06 against the OpenAPI description of the own
server (Jellyfin 12.4.0, `/api-docs/openapi.json`).

| Step | What happens | Endpoints |
|---|---|---|
| Sign in | Username and password or Quick Connect; the server returns an access token for exactly this device | `POST /Users/AuthenticateByName`, `/QuickConnect/Initiate`, `/QuickConnect/Connect`, `/Users/AuthenticateWithQuickConnect` |
| Home page | Libraries, Continue watching, Next Up, Recently added | `/UserViews`, `/UserItems/Resume`, `/Shows/NextUp`, `/Items/Latest` |
| Lists and details | Movies, series, episodes, search, filters | `/Items` |
| Images | Covers, backdrops, logos | `/Items/{itemId}/Images/{imageType}` |
| Prepare playback | App reports which formats it supports; server decides: send the file directly or transcode | `POST /Items/{itemId}/PlaybackInfo` |
| Playback | Stream to Media3, mpv or the browser media element | `/Videos/{itemId}/stream`, when transcoding the HLS URL from the PlaybackInfo response |
| Reporting back | Start, position every few seconds, end; this produces Continue watching and watched checkmarks on all devices | `POST /Sessions/Playing`, `/Sessions/Playing/Progress`, `/Sessions/Playing/Stopped` |
| Skip intro/credits | Time markers per episode | `/MediaSegments/{itemId}` |
| Preview while seeking | Tile images | `/Videos/{itemId}/Trickplay/{width}/{index}.jpg` |
| Live events, remote control | persistent WebSocket connection (not part of the OpenAPI description) | `/socket` |

SDK API requests carry an `Authorization` header in the Jellyfin format with client name, device
name, device ID, version and access token. That is why every device shows up separately in the
Jellyfin dashboard and can be signed out there.

Browser-managed media and WebSocket requests cannot set that header. The browser client uses
Jellyfin's token query parameter for these requests. HLS.js uses the header and restricts
requests to the configured server and path. See [browser setup and privacy](browser.md).
