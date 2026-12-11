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

git remote get-url origin >nul 2>nul
if not errorlevel 1 goto push

where gh >nul 2>nul
if errorlevel 1 goto manual

gh auth status >nul 2>nul
if errorlevel 1 gh auth login

set REPO=telefon-app
set /p REPO=Repository name [telefon-app]:
gh repo create !REPO! --public --source=. --remote=origin --push
if errorlevel 1 goto fail
goto done

:manual
echo.
echo GitHub CLI is not installed, so do this once by hand:
echo 1. Open https://github.com/new
echo 2. Create an EMPTY public repository, no README
echo 3. Copy its URL, for example https://github.com/name/telefon-app.git
echo.
set /p URL=Paste the repository URL:
git remote add origin !URL!

:push
git push -u origin main
if not errorlevel 1 goto done
echo.
echo The GitHub repository is not empty - it has files that are not in this folder.
set /p FORCE=Overwrite them with this project? Type y to confirm: 
if /i not "!FORCE!"=="y" goto fail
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
