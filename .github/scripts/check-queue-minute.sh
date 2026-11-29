#!/bin/bash
# Fails when a merge-queue commit has the committer minute of its base: both would give a feature the same qualifier.
set -euo pipefail

base=$1
head=$2

minute() {
  TZ=UTC git log -1 --format=%cd --date=format-local:%Y%m%d-%H%M "$1"
}

first=$(git rev-list --reverse "$base..$head" | head -n 1)
if [ -z "$first" ]; then
  exit 0
fi

if [ "$(minute "$first")" = "$(minute "$base")" ]; then
  echo "::error::$first was committed in the same minute ($(minute "$base") UTC) as its base $base, so both could give a feature the same qualifier. Add the pull request to the merge queue again."
  exit 1
fi
echo "$first is committed in a later minute than its base $base."
