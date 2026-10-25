# OTA updates and the project site

The Android app checks `https://ota.f1ndle.biz/api/app.json` once per day and
from the **Обновления** row. When a newer build exists it downloads the APK for
the device ABI, verifies its size, SHA-256, package name, signer and
`versionCode`, then opens the system installer.

## Endpoints

| Path | Purpose |
|------|---------|
| `/` | Project site (`site/` in the repository) |
| `/api/app.json` | Current release manifest read by the app |
| `/api/history.json` | Release history rendered on the site |
| `/latest/<abi>.apk` | Stable alias for the newest build of each ABI |
| `/releases/<version>/…` | Immutable per-release APK URLs |

`<abi>` is one of `universal`, `armeabi-v7a`, `arm64-v8a`, `x86_64`.

`versionCode` carries an ABI offset on top of the base value from
`Cargo.toml`: `0`, `1`, `2`, `3` in the order above. The updater compares the
base (`versionCode / 10`) so switching from a universal build to an ABI build of
the same release is not treated as an update.

## Publishing a release

1. Bump `package.version` and `package.metadata.android.version_code` in
   `Cargo.toml` and update the matching `tg-ws-proxy-rs` entry in
   `Cargo.lock`.
2. Add `docs/release-notes/<version>.md`. The first line must be
   `# v<version>`; the remaining text is shown in the update dialog and on the
   site.
3. Commit, push `main`, and create a stable tag: `git tag -a v<version>` and
   `git push origin v<version>`.
4. The `Release` workflow builds every platform asset, publishes the GitHub
   release and dispatches `Publish OTA`, which uploads the four APKs and writes
   both JSON manifests.
5. Check `https://ota.f1ndle.biz/api/app.json` and
   `https://ota.f1ndle.biz/latest/arm64-v8a.apk`.

`Publish OTA` refuses unsigned APKs and expects exactly the four APKs named
`tg-ws-proxy-rs-android-<version>-<abi>.apk`. It can also be run by hand:

```sh
gh workflow run publish-ota.yml --repo flowf9163/tgwspr -f tag=v3.6.0
```

Publishing a release with `GITHUB_TOKEN` does not fire the `release` event, so
`release.yml` dispatches the OTA workflow explicitly after a stable release.
For a beta tag the dispatch is skipped.

## Signing

The release keystore is permanent: Android accepts an update only when the
package name and signing certificate match the installed copy. The keystore and
its passwords live outside the repository; GitHub Actions receives them through
four repository secrets:

- `TG_ANDROID_KEYSTORE_BASE64`
- `TG_ANDROID_STORE_PASSWORD`
- `TG_ANDROID_KEY_ALIAS`
- `TG_ANDROID_KEY_PASSWORD`

The first build with OTA support must be installed manually. Replacing the key
later means uninstalling and reinstalling the app on every device.

## Deployment host

`ota.f1ndle.biz` points at the VPS. nginx serves the site from
`/srv/www/tgws/current` (a symlink to the newest snapshot) and aliases `/api/`,
`/releases/` and `/latest/` to `/srv/www/ota/`.

GitHub Actions connects as the `deploy` user with a key restricted to
`/usr/local/bin/tgws-deploy`, which accepts only:

- `publish-release <version>` (tar stream with `release.json` and APKs)
- `publish-site` (tar stream with the static site)
- `ping`

The deploy script verifies the version code, SHA-256 and size of every APK
before it replaces the manifest, keeps the last ten releases and five site
snapshots, and refuses symlinks or paths outside the payload directory.
