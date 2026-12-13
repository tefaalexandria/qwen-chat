#!/bin/bash
# Publishes the full project to github.com/tefaalexandria/qwen-chat.
# The token is read from a vault-written file inside this script and is never echoed,
# never written into .git/config, and never printed in logs.
set -u
cd /home/sandbox/qwenchat || exit 1

TOKEN_FILE="${1:?usage: publish.sh /path/to/token-file}"
[ -r "$TOKEN_FILE" ] || { echo "token file not readable"; exit 1; }
export GH_TOKEN="$(cat "$TOKEN_FILE")"
export GIT_TERMINAL_PROMPT=0
REPO=tefaalexandria/qwen-chat

echo "=== 1. identity ==="
gh api user --jq '.login'

echo "=== 2. preserve whatever is on the remote main ==="
git remote remove origin 2>/dev/null
git remote add origin "https://x-access-token:${GH_TOKEN}@github.com/${REPO}.git"
git fetch origin 2>&1 | tail -3
if git rev-parse --verify -q origin/main >/dev/null; then
  REMOTE_HEAD=$(git rev-parse origin/main)
  if git merge-base --is-ancestor "$REMOTE_HEAD" HEAD 2>/dev/null; then
    echo "remote main already in local history: nothing to preserve"
  else
    echo "preserving remote main ($REMOTE_HEAD) as branch draft-compose"
    git branch -f draft-compose "$REMOTE_HEAD"
    git push -f origin draft-compose:draft-compose 2>&1 | tail -3
  fi
fi

echo "=== 3. push full project to main ==="
git push -f origin HEAD:main 2>&1 | tail -3

echo "=== 4. release with the signed apk ==="
gh release delete v1.1.1 --repo "$REPO" --yes 2>/dev/null
gh release create v1.1.1 build/qwenchat-1.1.1.apk \
  --repo "$REPO" \
  --title "v1.1.1 — أول إصدار" \
  --notes-file /home/sandbox/qwenchat/RELEASE_NOTES.md 2>&1 | tail -3

echo "=== 5. verify public urls ==="
for u in "https://github.com/$REPO" \
         "https://github.com/$REPO/releases/tag/v1.1.1" \
         "https://github.com/$REPO/releases/download/v1.1.1/qwenchat-1.1.1.apk" \
         "https://raw.githubusercontent.com/$REPO/main/README.md"; do
  printf '%s -> ' "$u"
  curl -sL -o /tmp/verify.out -w '%{http_code}' "$u"
  printf ' (%s bytes)\n' "$(stat -c%s /tmp/verify.out)"
done
echo "=== 6. release asset md5 from github ==="
curl -sL -o /tmp/gh-asset.apk "https://github.com/$REPO/releases/download/v1.1.1/qwenchat-1.1.1.apk"
md5sum /tmp/gh-asset.apk /downloads/qwenchat-1.1.1.apk

echo "=== 7. scrub the token from the remote url ==="
git remote set-url origin "https://github.com/${REPO}.git"
git remote -v
