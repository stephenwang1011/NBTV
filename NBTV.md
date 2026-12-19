# NBTV

NBTV contains the IPTV service and the Android clients.

## Repository layout

- `app.js`, `utils/`, `web/` and `extractors/` contain the IPTV service.
- `LiveTV/` contains the Android phone and Android TV clients.
- `.github/workflows/build-apks-and-sources.yml` builds both release APKs and publishes source archives as GitHub Actions artifacts.

## GitHub Actions output

The workflow runs on pushes to `main`, pull requests and manual dispatches. It publishes these files in one artifact named `NBTV-<commit>`.

- `LiveTV-phone-<version>.apk`
- `LiveTV-tv-<version>.apk`
- `NBTV-android-source.zip`
- `NBTV-service-source.zip`
- `SHA256SUMS.txt`

When the repository secret `PGYER_API_KEY` is configured, the same workflow uploads both Release APKs to Pgyer and deletes older builds for each app, leaving only the newly uploaded build. Without that secret, the Android build and source archive steps still run, but Pgyer publishing fails by design.

The CI signing key is temporary and is only used to validate and package CI artifacts. It is not the local release key used for upgrade-compatible Android builds.

The service remains in direct-playback mode. Credentials and deployment tokens belong in local ignored files or platform secrets and are not part of this repository.
