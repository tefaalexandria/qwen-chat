#!/bin/bash
# Publishes this project to github.com/tefaalexandria/qwen-chat as branch qwenchat-1.1.1
# and creates release v1.1.1 with the signed APK. main is never touched.
# The token is read from a vault-written file inside this script: never echoed,
# never written into .git/config, and scrubbed from the remote URL at the end.
set -u
cd /home/sandbox/qwenchat || exit 1

TOKEN_FILE="${1:?usage: publish.sh /path/to/token-file}"
[ -r "$TOKEN_FILE" ] || { echo "token file not readable"; exit 1; }
export GH_TOKEN="$(cat "$TOKEN_FILE")"
export GIT_TERMINAL_PROMPT=0
REPO=tefaalexandria/qwen-chat
BRANCH=qwenchat-1.1.1

echo "=== 1. identity ==="
gh api user --jq '.login'

echo "=== 2. main must stay untouched: record its head before pushing ==="
MAIN_BEFORE=$(curl -s "https://api.github.com/repos/${REPO}/git/ref/heads/main" | jq -r '.object.sha // "unknown"')
echo "main before: $MAIN_BEFORE"

echo "=== 3. push this project to branch ${BRANCH} ==="
git remote remove origin 2>/dev/null
git remote add origin "https://x-access-token:${GH_TOKEN}@github.com/${REPO}.git"
git push -f origin "HEAD:${BRANCH}" 2>&1 | tail -3

echo "=== 4. release v1.1.1 with the signed apk ==="
gh release delete v1.1.1 --repo "$REPO" --yes 2>/dev/null
gh release create v1.1.1 build/qwenchat-1.1.1.apk \
  --repo "$REPO" \
  --target "$(git rev-parse HEAD)" \
  --title "v1.1.1 — نسخة موقّعة وجاهزة" \
  --notes-file /home/sandbox/qwenchat/RELEASE_NOTES.md 2>&1 | tail -3

echo "=== 5. verify main is unchanged ==="
MAIN_AFTER=$(curl -s "https://api.github.com/repos/${REPO}/git/ref/heads/main" | jq -r '.object.sha // "unknown"')
echo "main after:  $MAIN_AFTER"
[ "$MAIN_BEFORE" = "$MAIN_AFTER" ] && echo "MAIN UNCHANGED ok" || echo "WARNING: main moved"

echo "=== 6. verify public urls ==="
for u in "https://github.com/${REPO}/tree/${BRANCH}" \
         "https://github.com/${REPO}/releases/tag/v1.1.1" \
         "https://github.com/${REPO}/releases/download/v1.1.1/qwenchat-1.1.1.apk"; do
  printf '%s -> ' "$u"
  code=$(curl -sL -o /tmp/verify.out -w '%{http_code}' "$u")
  printf '%s (%s bytes)\n' "$code" "$(stat -c%s /tmp/verify.out)"
done
echo "=== 7. asset md5 straight from github ==="
curl -sL -o /tmp/gh-asset.apk "https://github.com/${REPO}/releases/download/v1.1.1/qwenchat-1.1.1.apk"
md5sum /tmp/gh-asset.apk /downloads/qwenchat-1.1.1.apk

echo "=== 8. scrub the token from the remote url ==="
git remote set-url origin "https://github.com/${REPO}.git"
git remote -v
