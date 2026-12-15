@echo off
rem Packs every LittleBigPlanet instrument plan (and all the files they need) from your own game
rem files into ONE .mod. Usage:
rem   pack-instruments.bat "D:\LBP3\extracted" "C:\Users\you\Desktop\LBP3-Instruments-all.mod"
rem Put this file next to the Toolkit jar (toolkit-atbr-windows-amd64.jar), or set TOOLKIT_JAR.
rem Extra options go after the output path, eg.:  --filter   --language en-us   --exclude "\.fsb$"
setlocal
if "%~1"=="" goto usage
if "%TOOLKIT_JAR%"=="" set TOOLKIT_JAR=%~dp0toolkit-atbr-windows-amd64.jar
if not exist "%TOOLKIT_JAR%" (
  echo Can't find the Toolkit jar: %TOOLKIT_JAR%
  echo Put toolkit-atbr-windows-amd64.jar next to this file or set TOOLKIT_JAR.
  exit /b 1
)
set GAME=%~1
set OUT=%~2
if "%OUT%"=="" set OUT=LBP3-Instruments-all.mod
shift
shift
java -Xmx4g -cp "%TOOLKIT_JAR%" executables.PackInstruments "%GAME%" -o "%OUT%" %1 %2 %3 %4 %5 %6 %7 %8
exit /b %errorlevel%
:usage
echo Usage: pack-instruments.bat "game files folder (or .map / .farc)" "output.mod" [options]
exit /b 1
