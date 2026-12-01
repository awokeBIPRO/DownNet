#!/usr/bin/env bash
# Publishes a CI debug build to the rolling "dev" pre-release, the feed that
# installed dev builds (com.downnet.debug) poll for in-app updates.
#
#   publish-dev.sh <path/to/app-debug.apk>
#
# Ordering matters: the APK goes up under a unique name first, the manifest
# second, so a client never reads a manifest pointing at a missing file.
# Pre-releases are invisible to releases/latest, so the stable channel never
# sees any of this.
set -euo pipefail

APK_IN=$1
REPO=${GITHUB_REPOSITORY:?}
SHA=${GITHUB_SHA:?}
TAG=dev
WORK=$(mktemp -d)

BT=$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1)
badging=$("$BT/aapt2" dump badging "$APK_IN" | head -1)
CODE=$(sed -n "s/.*versionCode='\([0-9]*\)'.*/\1/p" <<<"$badging")
NAME=$(sed -n "s/.*versionName='\([^']*\)'.*/\1/p" <<<"$badging")
[ -n "$CODE" ] && [ -n "$NAME" ] || { echo "could not read version from $APK_IN" >&2; exit 1; }
SIGNER=$("$BT/apksigner" verify --print-certs "$APK_IN" | sed -n 's/.*SHA-256 digest: //p' | head -1)

APK_NAME="downnet-dev-${CODE}.apk"
cp "$APK_IN" "$WORK/$APK_NAME"

if ! gh release view "$TAG" --repo "$REPO" >/dev/null 2>&1; then
    gh release create "$TAG" --repo "$REPO" --prerelease --target "$SHA" \
        --title "Dev build" --notes "Rolling dev channel."
fi

# Changelog = commits since the build the previous manifest describes.
prev=""
if gh release download "$TAG" --repo "$REPO" --pattern downnet-dev.json \
    --dir "$WORK/prev" >/dev/null 2>&1; then
    prev=$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1])).get("commit",""))' \
        "$WORK/prev/downnet-dev.json")
fi
if [ -n "$prev" ] && [ "$prev" != "$SHA" ] && git cat-file -e "$prev^{commit}" 2>/dev/null; then
    python3 .github/scripts/changelog.py "$prev..$SHA" --flat >"$WORK/changelog.md"
else
    git log --no-merges --format='- %s' -n 10 "$SHA" >"$WORK/changelog.md"
fi

URL="https://github.com/$REPO/releases/download/$TAG/$APK_NAME"
python3 .github/scripts/make-manifest.py \
    --channel dev --apk "$WORK/$APK_NAME" \
    --version-name "$NAME" --version-code "$CODE" --url "$URL" \
    --commit "$SHA" --release-url "https://github.com/$REPO/releases/tag/$TAG" \
    --changelog "$WORK/changelog.md" --signer "$SIGNER" \
    --out "$WORK/downnet-dev.json"

gh release upload "$TAG" "$WORK/$APK_NAME" --repo "$REPO" --clobber
gh release upload "$TAG" "$WORK/downnet-dev.json" --repo "$REPO" --clobber

# Point the tag at this commit so the release page matches the build.
gh api -X PATCH "repos/$REPO/git/refs/tags/$TAG" -f sha="$SHA" -F force=true >/dev/null

{
    echo "**$NAME** — rolling dev channel, built from \`${SHA:0:7}\`."
    echo
    echo "Installs as **DownNet Dev** (\`com.downnet.debug\`) next to the stable app and updates itself in-app."
    echo
    echo "#### Changes since the previous dev build"
    cat "$WORK/changelog.md"
} >"$WORK/notes.md"
gh release edit "$TAG" --repo "$REPO" --prerelease --title "Dev build $NAME" \
    --notes-file "$WORK/notes.md" >/dev/null

# Keep the three newest APKs: a device may still be mid-download of the last one.
gh release view "$TAG" --repo "$REPO" --json assets --jq '.assets[].name' |
    grep -E '^downnet-dev-[0-9]+\.apk$' |
    sort -t- -k3 -n -r | tail -n +4 |
    while read -r old; do
        gh release delete-asset "$TAG" "$old" --repo "$REPO" --yes
    done

echo "Published $NAME ($APK_NAME) to $TAG"
