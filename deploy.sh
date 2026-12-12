#!/data/data/com.termux/files/usr/bin/bash
# Uploads this project to GitHub from Termux; GitHub then builds the APK.
cd "$(dirname "$0")" || exit 1

command -v git >/dev/null || pkg install -y git
command -v gh >/dev/null || pkg install -y gh

if ! gh auth status >/dev/null 2>&1; then
  echo "Sign in to GitHub: choose GitHub.com -> HTTPS -> Login with a web browser."
  echo "gh will show a code; open github.com/login/device in your browser and enter it."
  gh auth login -p https -w || exit 1
fi
gh auth setup-git

if [ -z "$(git config --global user.email)" ]; then
  read -r -p "Your email for git commits: " M
  read -r -p "Your name for git commits: " N
  git config --global user.email "$M"
  git config --global user.name "$N"
fi

[ -d .git ] || git init -b main >/dev/null
git config core.autocrlf false
git add -A
git commit -m "Telefon app" >/dev/null 2>&1
git branch -M main

if git remote get-url origin >/dev/null 2>&1; then
  if ! git push -u origin main; then
    read -r -p "GitHub repo is not empty. Overwrite it with this project? Type y: " F
    [ "$F" = "y" ] && git push -u origin main --force || exit 1
  fi
else
  read -r -p "Repository name [telefon-app]: " R
  R=${R:-telefon-app}
  if ! gh repo create "$R" --public --source=. --remote=origin --push; then
    LOGIN=$(gh api user -q .login)
    echo "Repository $LOGIN/$R may already exist, trying to use it."
    git remote add origin "https://github.com/$LOGIN/$R.git" 2>/dev/null
    if ! git push -u origin main; then
      read -r -p "Repo is not empty. Overwrite it? Type y: " F
      [ "$F" = "y" ] && git push -u origin main --force || exit 1
    fi
  fi
fi

URL=$(git remote get-url origin | sed 's/\.git$//')
echo
echo "Uploaded. GitHub is building the APK, wait 5-8 minutes."
echo "Progress:  $URL/actions"
echo "Download:  $URL/releases"
termux-open-url "$URL/actions" 2>/dev/null
