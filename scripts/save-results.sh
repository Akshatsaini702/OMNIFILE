#!/bin/bash
# save-results.sh <part> <status>: copies out/ to the ci-output branch of this repository.
mkdir -p out; for f in $(find out -name '*.png' -path '*shots*') out/first*.png; do [ -f "$f" ] && convert "$f" -quality 82 "${f%.png}.jpg" && rm "$f"; done
URL=https://x-access-token:$TOKEN@github.com/$GITHUB_REPOSITORY
for i in 1 2 3 4 5; do
  git fetch -q origin ci-output; rm -rf /tmp/ci; git worktree prune; git worktree add -q -f /tmp/ci origin/ci-output
  rm -rf /tmp/ci/$1; mkdir -p /tmp/ci/$1; cp -r out/. /tmp/ci/$1/; echo "$GITHUB_SHA $2" > /tmp/ci/$1-status.txt
  (cd /tmp/ci; git add -A; git -c user.name=omnifile-ci -c user.email=ci@users.noreply.github.com commit -qm "$1 $2 $GITHUB_SHA"; git push -q "$URL" HEAD:ci-output) && break; sleep 4
done
