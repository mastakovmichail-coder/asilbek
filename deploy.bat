@echo off
setlocal enabledelayedexpansion
cd /d "%~dp0"

where git >nul 2>nul
if errorlevel 1 (
  echo Git is not installed. Install it from https://git-scm.com/download/win and run this file again.
  pause
  exit /b 1
)

if not exist .git git init -b main >nul
git config core.autocrlf false

for /f "delims=" %%i in ('git config user.email') do set GITMAIL=%%i
if "!GITMAIL!"=="" (
  set /p GITMAIL=Your email for git commits:
  set /p GITNAME=Your name for git commits:
  git config user.email "!GITMAIL!"
  git config user.name "!GITNAME!"
)

git add -A
git commit -m "Telefon app" >nul 2>nul
git branch -M main

:: always upload to the asilbek repository
git remote get-url origin >nul 2>nul
if errorlevel 1 git remote add origin https://github.com/mastakovmichail-coder/asilbek.git
git push -u origin main --force
if errorlevel 1 goto fail

:done
for /f "delims=" %%i in ('git remote get-url origin') do set URL=%%i
set "URL=!URL:.git=!"
echo.
echo Uploaded. GitHub is now building the APK, wait 4-6 minutes.
echo When it is ready, open this page on your phone and download Telefon.apk:
echo !URL!/releases
start "" "!URL!/actions"
pause
exit /b 0

:fail
echo.
echo Something went wrong. Check the messages above.
pause
exit /b 1
