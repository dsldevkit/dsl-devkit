#!/bin/bash
# After a failed Maven Wrapper download, logs how Maven Central answers the same request on this runner, three times 20 s apart.
set -uo pipefail

url=$(sed -n 's/^distributionUrl=//p' .mvn/wrapper/maven-wrapper.properties | tr -d '\r')
name=$(basename "$url" -bin.zip)
if compgen -G "$HOME/.m2/wrapper/dists/$name/*/bin/mvn" > /dev/null; then
  exit 0
fi

for attempt in 1 2 3; do
  echo "Attempt $attempt at $(date -u +%H:%M:%S)"
  curl --silent --show-error --verbose --output /dev/null --max-time 60 "$url" 2>&1 | grep -E '^(\* (Trying|Connected)|< |curl: )' | grep -v -i '^< set-cookie'
  if [ "$attempt" -lt 3 ]; then
    sleep 20
  fi
done
exit 0
