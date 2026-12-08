#!/usr/bin/env sh
# Fetch pinned upstream sources (read-only porting reference) into .upstream/ (gitignored).
# karate v2.1.4 = d90cc1b (karate-js, karate-js-test262); test262 SHA = karate-js-test262/etc/fetch-test262.sh at that tag.
set -eu
cd "$(dirname "$0")/.."
fetch() { # name repo ref
  dir=".upstream/$1"
  [ -d "$dir/.git" ] || git clone -q --filter=blob:none "$2" "$dir"
  git -C "$dir" fetch -q --tags origin
  git -C "$dir" -c advice.detachedHead=false checkout -q "$3"
  echo "$1 @ $3 ($(git -C "$dir" rev-parse --short HEAD))"
}
fetch_sparse() { # name repo sha paths... (big repos: blobless, sparse, single commit)
  name=$1 repo=$2 sha=$3; shift 3
  dir=".upstream/$name"
  [ -d "$dir/.git" ] || git clone -q --filter=blob:none --no-checkout --sparse "$repo" "$dir"
  git -C "$dir" sparse-checkout set "$@"
  git -C "$dir" fetch -q --depth 1 origin "$sha"
  git -C "$dir" -c advice.detachedHead=false checkout -q "$sha"
  echo "$name @ $sha ($(git -C "$dir" rev-parse --short HEAD))"
}
fetch        karate  https://github.com/karatelabs/karate.git v2.1.4
fetch_sparse test262 https://github.com/tc39/test262.git d5e73fc8d2c663554fb72e2380a8c2bc1a318a33 harness test/language test/built-ins
