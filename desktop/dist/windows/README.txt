ChiliFin for Windows x64 (PC app, plan step 3.3)
================================================

ChiliFin is a Jellyfin client: sign in to your Jellyfin server, browse, and play with mpv.

Built on Linux and NOT yet tried on Windows. Everything below is what should work.

1. Java 21 (64-bit). For example Eclipse Temurin 21 JRE from https://adoptium.net
   (installer option "Set JAVA_HOME"). Check in a terminal: java -version

2. libmpv for Windows. Download "mpv-dev-x86_64-<date>-git-<hash>.7z" (not the -v3 variant if
   the CPU is older than about 2015) from
   https://sourceforge.net/projects/mpv-player-windows/files/libmpv/
   Unpack it (7-Zip) and copy libmpv-2.dll into this folder, next to chillfin-desktop.bat.
   Note: these builds contain GPL parts; that is fine for ChiliFin (GPL-2.0) for private use.

3. Start: double-click chillfin-desktop.bat, or from a terminal in this folder:

     chillfin-desktop.bat
     chillfin-desktop.bat --lang=de
     chillfin-desktop.bat --help

   Sign in with the server address (e.g. 192.168.178.108:8096), then user name and password
   or Quick Connect. Settings and the sign-in are kept in %APPDATA%\chillfin, the image cache
   in %LOCALAPPDATA%\chillfin\cache.

   Player keys: Space play/pause, Left/Right 10 s, Up/Down volume, M mute, F or double-click
   fullscreen, Esc leaves fullscreen and then the player, N next episode, S skip intro.

   --renderer=auto (default) OpenGL in a hidden window, software if OpenGL is missing
   --renderer=sw   mpv's software renderer (no OpenGL needed, more CPU)
   --hwdec=auto-copy (default) uses the GPU for decoding; --hwdec=no turns it off
   --mute          no sound at all

What to check and tell the agent:
- Sign-in, home, a series with its episode list, a movie, search.
- Playback: does the video play with the controls ON the video, does the progress show up in
  Jellyfin (continue watching) after closing the player?
- --stats shows the renderer line; is it renderer=gl? CPU use of java.exe in the Task Manager.
- If it does not start: the text in the terminal window.
