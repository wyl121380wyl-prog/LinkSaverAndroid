@echo off
setlocal
if not exist "%~dp0gradlew.bat" (
  echo Gradle Wrapper is missing. Run prepare-project.bat first.
  pause
  exit /b 1
)
call "%~dp0gradlew.bat" assembleDebug
if errorlevel 1 (
  echo.
  echo APK build failed. Check Android SDK Platform 36 and JDK 17 in Android Studio.
  pause
  exit /b 1
)
echo.
echo APK created: app\build\outputs\apk\debug\app-debug.apk
pause
