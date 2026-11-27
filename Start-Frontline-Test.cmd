@echo off
setlocal
set "FRONTLINE_WORKSPACE=%~dp0."
pushd "%FRONTLINE_WORKSPACE%" || exit /b 1
set "FRONTLINE_VERSION="
for /f "usebackq tokens=1,* delims==" %%A in ("gradle.properties") do if "%%A"=="minecraft_version" set "FRONTLINE_VERSION=%%B"
if not "%FRONTLINE_VERSION%"=="1.21.11" goto failed

:launch
powershell.exe -NoLogo -NoProfile -NonInteractive -ExecutionPolicy Bypass -File "%FRONTLINE_WORKSPACE%\scripts\start-war-acceptance.ps1" -Scenario Skirmish -Players B -Frontline %*
set "FRONTLINE_EXIT=%ERRORLEVEL%"
if "%FRONTLINE_EXIT%"=="75" goto launch
popd
exit /b %FRONTLINE_EXIT%

:failed
echo Frontline Training requires the Minecraft 1.21.11 development workspace.
popd
exit /b 1
