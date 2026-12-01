#!/usr/bin/env python3
"""Writes the update manifest the in-app updater polls.

One schema for both channels:
  stable  releases/latest/download/downnet-release.json  (tag-driven release.yml)
  dev     releases/download/dev/downnet-dev.json          (every green main push)

The app trusts nothing here blindly: it re-verifies sha256 after download and
checks the APK's signing certificate against the installed app before handing
it to PackageInstaller. `signerSha256` is informational (shown in the UI).
"""
import argparse
import datetime
import hashlib
import json
import os


def main():
    p = argparse.ArgumentParser()
    p.add_argument("--channel", required=True, choices=["stable", "dev"])
    p.add_argument("--apk", required=True)
    p.add_argument("--version-name", required=True)
    p.add_argument("--version-code", required=True, type=int)
    p.add_argument("--url", required=True)
    p.add_argument("--commit", required=True)
    p.add_argument("--release-url", required=True)
    p.add_argument("--changelog", required=True, help="markdown file")
    p.add_argument("--signer", default="", help="APK signer cert SHA-256")
    p.add_argument("--out", required=True)
    a = p.parse_args()

    digest = hashlib.sha256()
    with open(a.apk, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            digest.update(chunk)

    with open(a.changelog, encoding="utf-8") as f:
        changelog = f.read().strip()

    manifest = {
        "schema": 1,
        "channel": a.channel,
        "versionName": a.version_name,
        "versionCode": a.version_code,
        "minSdk": 29,
        "apk": {
            "name": os.path.basename(a.apk),
            "url": a.url,
            "size": os.path.getsize(a.apk),
            "sha256": digest.hexdigest(),
        },
        "signerSha256": a.signer.lower().replace(":", ""),
        "commit": a.commit,
        "publishedAt": datetime.datetime.now(datetime.timezone.utc).strftime(
            "%Y-%m-%dT%H:%M:%SZ"
        ),
        "releaseUrl": a.release_url,
        "changelog": changelog,
    }
    with open(a.out, "w", encoding="utf-8") as f:
        json.dump(manifest, f, indent=2, ensure_ascii=False)
        f.write("\n")
    print(json.dumps({k: manifest[k] for k in ("channel", "versionName", "versionCode")}))


if __name__ == "__main__":
    main()
