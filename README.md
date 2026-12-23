# Aetherix-HF

**A Hugging Face model & dataset downloader for Android — browse, search (general: models + datasets in tabs), and download files on-device.**

**For phone owners who want models (and datasets) on the phone:** Aetherix-HF finds
Hugging Face models and datasets and downloads the files you pick — all shards,
tokenizer, configs, parquet files — straight to your Downloads folder. Public repos
work with no account or token; add an optional token only for gated
repos that require it.

![Version](https://img.shields.io/badge/version-0.4.5%2B21-blue) ![License](https://img.shields.io/badge/license-Apache--2.0-green)

> **Current release:** [`v0.4.5+21`](https://github.com/DroidSpectre/Aetherix-HF/releases/tag/v0.4.5%2B21)
> — download `Aetherix-HF-v0.4.5+21.apk` from Releases, verify with `SHA256SUMS`, then follow [Install](#install).

Package: `com.aetherix.hf` · Version: `0.4.5` (`versionCode=21`)

## Why use it

- One general search across Hugging Face (models + datasets together, split into Models/Datasets tabs); trending-tag dropdown menus (Model - Trending / Dataset - Trending) above the tabs seed searches; browse downloads, tags, pipeline/task, library, and last-modified metadata.
- Inspect a model's files and download exactly the files you need — **multi-select** checkboxes enqueue many files at once (sharded models: every shard + config/tokenizer), via Android DownloadManager.
- Works with **no token** for public models; paste an optional `HF_TOKEN` in Settings only for gated/authenticated access.
- Single-activity, dependency-light app (one vendored `org.json` jar).

## Status

- Version: **0.4.5** (`versionCode=21`) — adds Datasets tab (general search across models + datasets, nested-path downloads to `hf-datasets/`), restore-hardening fixes, trending-tag dropdown menus, and tap-target/clear/select-all polish; see `module.toml` + `build.json`.
- Download: GitHub Release `v0.4.5+21` — `Aetherix-HF-v0.4.5+21.apk` and `Aetherix-HF-v0.4.5+21-source.tar.gz` (SHA-256 in the release `SHA256SUMS`). (`v0.4.0+16`/`v0.4.1+17`/`v0.4.2+18`/`v0.4.3+19`/`v0.4.4+20` were local pre-release builds, superseded.)
- Verified with `sha256sum -c SHA256SUMS` and `aapt2 dump badging`; APK signed with a local debug key (new signer — see Install note).
- Works on Android 5+ (API 21+) phones with internet; tested on current Samsung devices.

> **Signer change:** `v0.3.12+15` is signed with a newly generated debug key (previous `Aetherix-HF_v0.02.apk` used an unknown signer). Android will refuse an in-place update over `v0.02` — uninstall the old app first if upgrading.

## What it does

- Searches `huggingface.co/api/models?search=…` **and** `huggingface.co/api/datasets?search=…` in parallel and lists results in Models/Datasets tabs under the status line (`MainActivity` + `ModelsAdapter`).
- Opens a repo (`/api/models/<id>?blobs=true` or `/api/datasets/<id>?blobs=true`): shows files/sizes; gated/private repos prompt for a token.
- Downloads via `DownloadManager` to `Downloads/hf-models/<owner>/<repo>/<file>` for models and `Downloads/hf-datasets/<owner>/<repo>/<file>` for datasets (both nested, preserving repo-relative paths); the optional token is sent as `Authorization: Bearer …` on API and resolve/download requests.
- Settings dialog stores the token AES-256-GCM-encrypted via `TokenStore` (Android Keystore), never displayed after saving; empty Save keeps it, **Clear token** removes it. **Token storage caveat:** it is plaintext at rest (app-private sandbox only — no root/other-app access, but not Keystore-encrypted). Clear it in Settings when done; LatchKey-style Keystore wrapping is a possible future hardening. Never share a token with anyone, and never enter one you did not create for this app.

## Install

1. Download `Aetherix-HF-v0.4.5+21.apk` from the [v0.4.5+21 Release](https://github.com/DroidSpectre/Aetherix-HF/releases/tag/v0.4.5%2B21) and verify:

   ```sh
   sha256sum -c SHA256SUMS
   ```

2. Tap the APK in the file manager (allow installs from that source). If `v0.02` is installed, uninstall it first (signer changed).
3. Open Aetherix-HF, search a model, pick a file to download. Add an `HF_TOKEN` in Settings only if a model requires authentication.

Requires internet. No account needed for public models.

## For developers: building from source

Ported to the reusable no-Gradle pipeline (LatchKey `docs/build-pipeline/`):

```sh
git clone https://github.com/DroidSpectre/Aetherix-HF.git
cd Aetherix-HF
# fetch org.json into libs/ if missing (see NOTICE), create your own keystore:
#   curl -sL https://repo1.maven.org/maven2/org/json/json/20250517/json-20250517.jar -o libs/json-20250517.jar
keytool -genkeypair -keystore aetherix-hf.keystore -alias aetherix-hf -keyalg RSA -keysize 2048 -validity 10950 -dname "CN=Aetherix HF, O=Aetherix, C=US" -storepass <choose-one>
bash /path/to/Latchkey/docs/build-pipeline/build-apk.sh --config build.json
```

`build.json` carries versions/paths/signing; `app/module.toml` remains as the legacy CodeAssist config (keep stamps in sync: `module.toml` ↔ `AndroidManifest.xml` ↔ `build.json`). Toolchain (JDK 17, Android SDK 35+, build-tools) is fetched per the pipeline `fetch-tools.sh` guide, never bundled. `org.json:20250517` is vendored in `libs/` (SHA-256 pinned in `NOTICE` history; re-fetch verifies via Maven Central).

On-device publish defaults to `/sdcard/Download/Aetherix-HF/releases/<tag>/` when present.

## Verify

```sh
sha256sum -c SHA256SUMS   # inside the release directory
aapt2 dump badging Aetherix-HF-v0.4.5+21.apk | head -n 3
```

## Components

| Piece | Path | Purpose |
|---|---|---|
| UI/logic | `MainActivity.java` | Search, model detail, downloads, token settings |
| Models | `HfRepo.java`, `ModelsAdapter.java`, `FileInfo.java` | Metadata + list rendering |
| Legacy config | `app/module.toml` | CodeAssist module (kept in sync with `build.json`) |
| Build | `build.json` + reusable `build-apk.sh` | No-Gradle pipeline (see above) |

## Security model

- Token-optional design: anonymous by default; `Bearer` header only when you set a token.
- Token at rest AES-256-GCM encrypted with an Android-Keystore key (`TokenStore`, legacy plaintext migrated on first read); never pre-filled in the Settings dialog. No analytics, no third-party tracking, no server of our own — traffic goes only to `huggingface.co` (URL allowlist + `usesCleartextTraffic=false`; `allowBackup=false`).
- `allowBackup` defaults apply (check manifest before enabling backup of prefs); downloads land in shared storage via DownloadManager.
- Debug-key signing for manual installs; use a dedicated release key before wider distribution.

## Troubleshooting

| Symptom | Check |
|---|---|
| `401` / gated prompt | Repo needs auth — set `HF_TOKEN` in Settings (create one at huggingface.co → Settings → Access Tokens) |
| Download fails | Network permission + connectivity; pick a file, not the repo root; retry |
| Won't install over `v0.02` | Signer changed — uninstall old app first (see Status note) |
| Dataset file lands in wrong folder / 401 | Datasets resolve under `/datasets/` and download to `Downloads/hf-datasets/…` — update to v0.4.5+ if on an older build |
| GitHub push rejected | Load `github-guardrails` (LatchKey toolkit) — see LatchKey `docs/github-toolkit/07-troubleshooting.md` |

## License

Apache License 2.0 — see [`LICENSE`](LICENSE) and [`NOTICE`](NOTICE).
Copyright 2026 Droid Spectre and Aetherix-HF contributors; the `NOTICE`
carries the citation, human-contribution statement, and AI-assistance
disclosure. `org.json` keeps its upstream license (see `NOTICE`).
