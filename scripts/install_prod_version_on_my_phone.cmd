@echo off
setlocal EnableDelayedExpansion
rem Builds the signed fullRelease APK of AAPS (with the local calculator-dose patch), installs it on the phone over
rem the existing AAPS (same key, so no data is lost) and starts it.
rem
rem Usage: scripts\install_prod_version_on_my_phone.cmd [<ip:port>]
rem   <ip:port>  only for Wi-Fi when the phone is not connected to adb yet: the "IP address and port" on the phone's
rem              Wireless debugging screen (the port changes every time Wireless debugging is turned on).
rem              Not needed over USB.
rem   PHONE_SERIAL (environment variable, optional): the phone's serial from "adb devices". Needed when another
rem              device (e.g. the watch) is connected to adb too; all adb calls then go to the phone.
rem
rem Signing comes from the git-ignored local.properties (never put it in this file):
rem   aaps.signing.storeFile=C:/path/to/keystore.jks
rem   aaps.signing.storePassword=...
rem   aaps.signing.keyAlias=...
rem   aaps.signing.keyPassword=...
rem The AAPS build refuses uncommitted changes: commit first (untracked files are fine).

cd /d "%~dp0.."
set "JAVA_HOME=%USERPROFILE%\.jdks\jbr-21.0.11"
set "APK=app\build\outputs\apk\full\release\app-full-release.apk"
if defined PHONE_SERIAL set "ANDROID_SERIAL=%PHONE_SERIAL%"

for /f "usebackq tokens=1,* delims==" %%a in ("local.properties") do (
    if "%%a"=="aaps.signing.storeFile" set "STORE_FILE=%%b"
    if "%%a"=="aaps.signing.storePassword" set "STORE_PASSWORD=%%b"
    if "%%a"=="aaps.signing.keyAlias" set "KEY_ALIAS=%%b"
    if "%%a"=="aaps.signing.keyPassword" set "KEY_PASSWORD=%%b"
)
if not defined STORE_FILE goto :noSigning
if not defined STORE_PASSWORD goto :noSigning
if not defined KEY_ALIAS goto :noSigning
if not defined KEY_PASSWORD goto :noSigning
if not exist "%STORE_FILE%" (
    echo Keystore not found: %STORE_FILE%
    exit /b 1
)

if not "%~1"=="" (
    echo Connecting to %~1 ...
    adb connect %~1
)

rem "adb connect" reports a failure as text with exit code 0, so check the result here.
adb get-state >nul 2>&1
if not errorlevel 1 goto :connected
adb get-state 2>&1 | findstr /i /c:"more than one" >nul
if not errorlevel 1 goto :manyDevices
echo No phone connected to adb. Connect it by USB ^(USB debugging on^), or over Wi-Fi: the phone and this PC
echo must be on the same Wi-Fi network. On the phone turn on Wireless debugging, then:
echo   scripts\install_prod_version_on_my_phone.cmd ^<ip:port^>
exit /b 1

:manyDevices
echo More than one device is connected to adb ^(the watch too?^). Pick the phone:
adb devices
echo   set PHONE_SERIAL=^<the phone's serial from the list above^>
echo and run this script again.
exit /b 1

:connected
echo Building the signed fullRelease APK ...
rem Full path: NoDefaultCurrentDirectoryInExePath may be set, and then cmd does not run gradlew.bat by name.
call "%CD%\gradlew.bat" :app:assembleFullRelease ^
    -Pandroid.injected.signing.store.file="%STORE_FILE%" ^
    -Pandroid.injected.signing.store.password="%STORE_PASSWORD%" ^
    -Pandroid.injected.signing.key.alias="%KEY_ALIAS%" ^
    -Pandroid.injected.signing.key.password="%KEY_PASSWORD%" || goto :error
echo Built: %CD%\%APK%

echo Installing ...
adb install -r "%APK%" || goto :error

adb shell monkey -p info.nightscout.androidaps -c android.intent.category.LAUNCHER 1 >nul || goto :error

echo.
echo Done: the new AAPS is running on the phone.
exit /b 0

:noSigning
echo Missing signing settings in local.properties: aaps.signing.storeFile, aaps.signing.storePassword,
echo aaps.signing.keyAlias, aaps.signing.keyPassword ^(see the top of this script^).
exit /b 1

:error
echo.
echo FAILED (see the output above).
exit /b 1
