@echo off
rem chillfin PC prototype (plan step 3.1), start script for Windows x64.
rem Needs Java 21 and libmpv-2.dll in this folder (see README.txt).
rem Example: chillfin-desktop.bat C:\Videos\test.mp4 --renderer=sw
setlocal
set "HERE=%~dp0"
set "JAVA=java"
if defined JAVA_HOME set "JAVA=%JAVA_HOME%\bin\java.exe"
if defined CHILLFIN_JAVA set "JAVA=%CHILLFIN_JAVA%"
set "PATH=%HERE%;%PATH%"
"%JAVA%" -Xmx512m -Djna.library.path="%HERE%." -cp "%HERE%lib\*" app.chillfin.desktop.MainKt %*
