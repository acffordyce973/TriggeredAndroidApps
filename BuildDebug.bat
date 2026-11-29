@echo off
setlocal
set "batDir=%~dp0"
echo Building Triggered Device Actions and Triggered Live Wallpaper Debug APKs...
call "%batDir%gradlew.bat" :actions:assembleDebug :wallpaper:assembleDebug
if errorlevel 1 (
	echo [BuildDebug] Error executing Gradle assembleDebug - ProcessError: Execution exited with code %errorlevel% >&2
	exit /b %errorlevel%
)
echo.
echo ====================================================================
echo  Debug Builds Complete!
echo  Actions APK:   %batDir%actions\build\outputs\apk\debug\actions-debug.apk
echo  Wallpaper APK: %batDir%wallpaper\build\outputs\apk\debug\wallpaper-debug.apk
echo ====================================================================
echo.
endlocal
