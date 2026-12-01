# Signing keys

Android only installs an update over an existing app when both are signed
with the same key. Lose the release key and every installed copy has to be
uninstalled (losing its download history) before the next release installs.

| Channel | Package | Signed with | Where the key lives |
|---|---|---|---|
| Stable (tags `v*`) | `com.downnet` | release key (RSA 4096, PKCS12, alias `downnet`) | GitHub secrets + the owner's offline backup |
| Dev (every push to `main`) | `com.downnet.debug` | `app/debug.keystore` (checked in, carries no trust) | the repo |

## Release key

- Generated once with `keytool -genkeypair -storetype PKCS12 -keyalg RSA
  -keysize 4096 -validity 36500 -alias downnet`.
- Certificate SHA-256:
  `1C:F1:50:95:BE:D3:18:54:7C:8F:18:DC:9B:F0:BB:C0:F3:31:42:0D:2C:11:AE:9C:74:87:26:37:01:AA:35:6A`
  (also published as `signerSha256` in every `downnet-release.json`).
- Repository secrets used by `.github/workflows/release.yml`:
  `DOWNNET_KEYSTORE_BASE64` (the `.jks`, base64), `DOWNNET_KEYSTORE_PASSWORD`,
  `DOWNNET_KEY_ALIAS`, `DOWNNET_KEY_PASSWORD`.
- The owner keeps the original keystore and its password outside the repo.
  Keep two copies in different places (password manager attachment + an
  offline drive). Secrets cannot be read back out of GitHub.

## Restoring CI signing from the backup

```powershell
$b64 = [Convert]::ToBase64String([IO.File]::ReadAllBytes("downnet-release.jks"))
$b64 | gh secret set DOWNNET_KEYSTORE_BASE64 --repo awokeBIPRO/DownNet
"<password>" | gh secret set DOWNNET_KEYSTORE_PASSWORD --repo awokeBIPRO/DownNet
"downnet" | gh secret set DOWNNET_KEY_ALIAS --repo awokeBIPRO/DownNet
"<password>" | gh secret set DOWNNET_KEY_PASSWORD --repo awokeBIPRO/DownNet
```

## Local release builds

Not used (all builds happen in CI). If ever needed: put `keystore.properties`
(`storeFile`, `storePassword`, `keyAlias`, `keyPassword`) and the `.jks` at
the repo root — both are gitignored. Without them a release build comes out
unsigned instead of failing.
