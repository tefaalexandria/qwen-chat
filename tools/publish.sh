#!/bin/bash
# Publishes the app to GitHub. The token is read from a vault-written file inside this
# command and is never printed, echoed or written into git config.
set -u
cd /home/sandbox/qwenchat || exit 1

TOKEN_FILE="${1:?usage: publish.sh /path/to/token-file}"
if [ ! -r "$TOKEN_FILE" ]; then
  echo "token file not readable"
  exit 1
fi
export GH_TOKEN="$(cat "$TOKEN_FILE")"
export GIT_TERMINAL_PROMPT=0

echo "=== who am I ==="
gh api user --jq '.login' 2>&1 | head -3

echo "=== create repo (public) ==="
gh repo create tefaalexandria/qwen-chat \
  --public \
  --description "شات Qwen — تطبيق أندرويد خفيف للشات مع موديل Qwen، الرد بيكمل في الخلفية (foreground service)" \
  --source=. --remote=origin --push 2>&1 | tail -5

echo "=== branch and last commit ==="
git log --oneline -1
git ls-remote --heads origin 2>&1 | head -3

echo "=== release with the apk ==="
gh release create v1.1.1 build/qwenchat-1.1.1.apk \
  --repo tefaalexandria/qwen-chat \
  --title "v1.1.1 — أول إصدار" \
  --notes-file /home/sandbox/qwenchat/RELEASE_NOTES.md 2>&1 | tail -5

echo "=== verify ==="
gh release view v1.1.1 --repo tefaalexandria/qwen-chat --json url,assets 2>&1 | head -20
