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
"%JAVA%" -Xmx768m %CHILIFIN_JAVA_OPTS% -Djna.library.path="%HERE%." -cp "%HERE%lib\*" app.chilifin.desktop.MainKt %*
