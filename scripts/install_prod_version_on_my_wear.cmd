@echo off
setlocal
rem Builds the signed fullRelease APK of the AAPS wear app (with the local calculator-dose patch: the calc_dose view
rem of the AAPS (Custom) watch face) and installs it on the watch over the existing one (same key, so no data is lost).
rem Install the phone app too (scripts\install_prod_version_on_my_phone.cmd): the dose comes from the phone.
rem
rem Usage: scripts\install_prod_version_on_my_wear.cmd [<ip:port>]
rem   <ip:port>  only when the watch is not connected to adb yet: the "IP address and port" on the watch's
rem              Wireless debugging screen (the port changes every time Wireless debugging is turned on).
rem              The PC must have been paired with the watch once before ("adb pair <ip:pair-port> <code>").
rem   WATCH_SERIAL (environment variable, optional): the watch's serial from "adb devices". Needed when another
rem              device (e.g. the phone) is connected to adb too; all adb calls then go to the watch.
rem
rem Signing comes from the git-ignored local.properties (scripts\read_signing.cmd); never put it in this file.
rem The AAPS build refuses uncommitted changes: commit first (untracked files are fine).

cd /d "%~dp0.."
set "JAVA_HOME=%USERPROFILE%\.jdks\jbr-21.0.11"
set "APK=wear\build\outputs\apk\full\release\wear-full-release.apk"
if defined WATCH_SERIAL set "ANDROID_SERIAL=%WATCH_SERIAL%"

call "%~dp0read_signing.cmd" || exit /b 1

if not "%~1"=="" (
    echo Connecting to %~1 ...
    adb connect %~1
)

rem "adb connect" reports a failure as text with exit code 0, so check the result here.
adb get-state >nul 2>&1
if not errorlevel 1 goto :connected
adb get-state 2>&1 | findstr /i /c:"more than one" >nul
if not errorlevel 1 goto :manyDevices
echo No watch connected to adb. Check that the watch and this PC are on the same Wi-Fi network.
echo For the most stable connection, turn on "Always on display" on the watch.
echo On the watch turn on Wireless debugging, then:
echo   scripts\install_prod_version_on_my_wear.cmd ^<ip:port^>
exit /b 1

:manyDevices
echo More than one device is connected to adb ^(the phone too?^). Pick the watch:
adb devices
echo   set WATCH_SERIAL=^<the watch's serial from the list above^>
echo and run this script again.
exit /b 1

:connected
echo Building the signed fullRelease wear APK ...
rem Full path: NoDefaultCurrentDirectoryInExePath may be set, and then cmd does not run gradlew.bat by name.
call "%CD%\gradlew.bat" :wear:assembleFullRelease ^
    -Pandroid.injected.signing.store.file="%STORE_FILE%" ^
    -Pandroid.injected.signing.store.password="%STORE_PASSWORD%" ^
    -Pandroid.injected.signing.key.alias="%KEY_ALIAS%" ^
    -Pandroid.injected.signing.key.password="%KEY_PASSWORD%" || goto :error
echo Built: %CD%\%APK%

echo Installing ...
adb install -r "%APK%" || goto :error

echo.
echo Done: the new AAPS wear app is on the watch. The watch face keeps running; if the dose does not show,
echo pick the AAPS face again and load a watch face that has the calc_dose view.
exit /b 0

:error
echo.
echo FAILED (see the output above).
exit /b 1
