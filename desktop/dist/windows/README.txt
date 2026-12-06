chillfin PC prototype (plan step 3.1) for Windows x64
=====================================================

What it is: a window that plays a video with mpv and draws Compose controls (Play/Pause, a time
bar that seeks) on top of the video. It is an experiment, not the app.

Built on Linux and NOT yet tried on Windows. Everything below is what should work.

1. Java 21 (64-bit). For example Eclipse Temurin 21 JRE from https://adoptium.net
   (installer option "Set JAVA_HOME"). Check in a terminal: java -version

2. libmpv for Windows. Download "mpv-dev-x86_64-<date>-git-<hash>.7z" (not the -v3 variant if
   the CPU is older than about 2015) from
   https://sourceforge.net/projects/mpv-player-windows/files/libmpv/
   Unpack it (7-Zip) and copy libmpv-2.dll into this folder, next to chillfin-desktop.bat.
   Note: these builds contain GPL parts; that is fine for chillfin (GPL-2.0) for private use.

3. Start it from a terminal in this folder:

     chillfin-desktop.bat C:\path\to\video.mkv
     chillfin-desktop.bat C:\path\to\video.mkv --renderer=gl

   --renderer=sw   mpv's software renderer (default, no OpenGL needed)
   --renderer=gl   mpv's OpenGL renderer in a hidden window, faster with a real GPU
   --renderer=wid  mpv draws into the window by itself; the controls are then hidden (known
                   limit, only for comparison)
   --hwdec=auto-copy (default) uses the GPU for decoding; --hwdec=no turns it off
   Audio is muted on purpose (prototype).

   A Jellyfin stream also works as the video argument (direct stream URL with api_key); put it
   in double quotes because of the "&".

What to check and tell the agent:
- Does the video play, and are Play/Pause and the time bar visible ON the video?
- Does clicking the time bar jump there?
- The line at the top left: renderFps should be the frame rate of the video (24/25/30/60).
- Task Manager: CPU use of java.exe with --renderer=sw and with --renderer=gl.
- If it does not start: the text in the terminal window.
