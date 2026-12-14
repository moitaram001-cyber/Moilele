@echo off
setlocal
where gradle >nul 2>nul
if errorlevel 1 (
  echo ERROR: Gradle is not installed or not on PATH.
  echo Install JDK 21 and Gradle, then run this file again.
  pause
  exit /b 1
)
gradle --no-daemon clean build
if errorlevel 1 (
  echo.
  echo BUILD FAILED. Copy the full error output and send it for fixing.
  pause
  exit /b 1
)
echo.
echo BUILD SUCCESS. JAR files are in build\libs\
pause
