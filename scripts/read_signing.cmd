@echo off
rem Sets STORE_FILE, STORE_PASSWORD, KEY_ALIAS and KEY_PASSWORD from the git-ignored local.properties for the
rem install scripts (no setlocal: the variables are for the caller). Run from the project root.
rem   aaps.signing.storeFile=C:/path/to/keystore.jks
rem   aaps.signing.storePassword=...
rem   aaps.signing.keyAlias=...
rem   aaps.signing.keyPassword=...

for /f "usebackq tokens=1,* delims==" %%a in ("local.properties") do (
    if "%%a"=="aaps.signing.storeFile" set "STORE_FILE=%%b"
    if "%%a"=="aaps.signing.storePassword" set "STORE_PASSWORD=%%b"
    if "%%a"=="aaps.signing.keyAlias" set "KEY_ALIAS=%%b"
    if "%%a"=="aaps.signing.keyPassword" set "KEY_PASSWORD=%%b"
)
if not defined STORE_FILE goto :missing
if not defined STORE_PASSWORD goto :missing
if not defined KEY_ALIAS goto :missing
if not defined KEY_PASSWORD goto :missing
if not exist "%STORE_FILE%" (
    echo Keystore not found: %STORE_FILE%
    exit /b 1
)
exit /b 0

:missing
echo Missing signing settings in local.properties: aaps.signing.storeFile, aaps.signing.storePassword,
echo aaps.signing.keyAlias, aaps.signing.keyPassword ^(see scripts\read_signing.cmd^).
exit /b 1
