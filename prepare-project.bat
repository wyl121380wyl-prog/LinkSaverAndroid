@echo off
setlocal
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\prepare-gradle.ps1"
if errorlevel 1 (
  echo.
  echo Project preparation failed. Read the message above.
  pause
  exit /b 1
)
echo.
echo Gradle Wrapper generated. Open this project in Android Studio now.
pause
