#!/usr/bin/env bash
# Says which release a build on GitHub becomes: the version tag it was started for, the version in Cargo.toml if
# that isn't released yet, or else the rolling `nightly` one. Only main makes new versions.
set -euo pipefail
cd "$(dirname "$0")/.."
VERSION=v$(sed -n 's/^version = "\(.*\)"/\1/p' Cargo.toml | head -n1)

if [ "$GITHUB_REF_TYPE" = tag ]; then
  echo "$GITHUB_REF_NAME"
elif [ "$GITHUB_REF" != refs/heads/main ]; then
  echo nightly
elif ANSWER=$(gh api "repos/$GITHUB_REPOSITORY/releases/tags/$VERSION" 2>&1); then
  echo nightly
elif [[ $ANSWER == *"HTTP 404"* ]]; then
  echo "$VERSION"
else
  echo "GitHub didn't say whether $VERSION is released: $ANSWER" >&2
  exit 1
fi
