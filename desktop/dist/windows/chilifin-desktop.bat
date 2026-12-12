@echo off
rem ChiliFin for the PC, start script for Windows x64.
rem Needs Java 21 and libmpv-2.dll in this folder (see README.txt).
rem Options: chilifin-desktop.bat --help
setlocal
set "HERE=%~dp0"
set "JAVA=java"
if defined JAVA_HOME set "JAVA=%JAVA_HOME%\bin\java.exe"
if defined CHILIFIN_JAVA set "JAVA=%CHILIFIN_JAVA%"
set "PATH=%HERE%;%PATH%"
rem jna.encoding: mpv expects UTF-8, JNA would otherwise use the ANSI code page.
"%JAVA%" -Xmx768m %CHILIFIN_JAVA_OPTS% -Djna.encoding=UTF-8 -Djna.library.path="%HERE%." -cp "%HERE%lib\chilifin-desktop.jar;%HERE%lib\*" app.chilifin.desktop.MainKt %*
rem Keep the window open after an error, so the message can be read after a double-click.
if errorlevel 1 pause
