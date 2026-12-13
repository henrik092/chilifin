ChiliFin for Windows x64 (PC app, plan step 3.3)
================================================

ChiliFin is a Jellyfin client: sign in to your Jellyfin server, browse, and play with mpv.

The ZIP contains the app and its Java libraries. Install Java and add libmpv separately.
In a Windows 11 VM, local video playback, seeking, minimizing from fullscreen and
restoring the player worked with software rendering. Windows hardware decoding
and sound still need testing.

1. Java 21 (64-bit). For example Eclipse Temurin 21 JRE from https://adoptium.net
   (installer option "Set JAVA_HOME"). Check in a terminal: java -version

2. Download "mpv-dev-x86_64-<date>-git-<hash>.7z" from the Windows builds by shinchiro
   listed at https://mpv.io/installation/
   https://github.com/shinchiro/mpv-winbuild-cmake/releases
   Choose the regular x86_64 build for wide CPU compatibility. Unpack it with 7-Zip
   and copy libmpv-2.dll into this folder, next to chilifin-desktop.bat.

3. Start: double-click chilifin-desktop.bat, or from a terminal in this folder:

     chilifin-desktop.bat
     chilifin-desktop.bat --lang=de
     chilifin-desktop.bat --help

   Sign in with the server address (e.g. https://jellyfin.example.org), then user name and password
   or Quick Connect. Settings and the sign-in are kept in %APPDATA%\chilifin, the image cache
   in %LOCALAPPDATA%\chilifin\cache.

   Player keys: Space/K play/pause, Left/J back 10 s, Right/L forward 30 s, Up/Down volume,
   M mute, F or double-click fullscreen, Ctrl+M minimize, Esc leaves fullscreen and then
   the player, N next episode, S skip intro. Set each jump to 5–60 s in Account > Playback.

   --renderer=auto (default) OpenGL in a hidden window, software if OpenGL is missing
   --renderer=sw   mpv's software renderer (no OpenGL needed, more CPU)
   --hwdec=auto-copy (default) uses the GPU for decoding; --hwdec=no turns it off
   --mute          no sound at all

Checks on a Windows PC
- Sign-in, home, a series with its episode list, a movie, search.
- Playback: does the video play with the controls ON the video, does the progress show up in
  Jellyfin (continue watching) after closing the player?
- --stats shows the renderer line; is it renderer=gl? CPU use of java.exe in the Task Manager.
- If startup fails, check the terminal message. Remove tokens, server URLs and personal
  details before sharing an error report.
