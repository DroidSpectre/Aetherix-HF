# Aetherix-HF

**Download AI models and datasets straight to your phone — no computer, no command line, no account needed.**

![Version](https://img.shields.io/badge/version-0.4.15%2B31-blue) ![License](https://img.shields.io/badge/license-Apache--2.0-green)

> **Get it:** download `Aetherix-HF-v0.4.15+31.apk` from the [v0.4.15+31 Release](https://github.com/DroidSpectre/Aetherix-HF/releases/tag/v0.4.15%2B31), then tap the file to install. (Verify first with `sha256sum -c SHA256SUMS` if you like — harmless, takes a second.)

Package: `com.aetherix.hf` · Version: `0.4.15` (`versionCode=31`) · Works on Android 5.0+ phones with internet.

## Why you'd want this

Hugging Face is where the world's AI models and training datasets live — but getting them onto your phone usually means a computer, a terminal, and a lot of fiddling. Aetherix-HF skips all of that:

- **Search once, see both.** Type a word like `squad` or `llama` and get matching **models and datasets** side by side in two tabs.
- **Pick exactly the files you need.** Tap a result to see its files with sizes, check the ones you want (or hit **Select all**, which also shows the total download size), and they download in the background — sharded models, tokenizers, configs, dataset parquet files, all of it. Preset buttons (**Weights / Data / Configs / Images**) filter the view to one file type (tap again to show all; your checks survive filtering), files are paged 250 at a time with explicit counts (title lines, pager, and the Select-page label each state their scope), and the status line shows live progress and speed while downloading. Very large repos show the first 5,000 files with a banner stating the true total and how to fetch the rest.
- **See what's trending — and what's proven.** Two dropdowns (**Model - Trending** / **Dataset - Trending**) list the day's trending topics (tap one and it searches for you), and two more (**Model - Top** / **Dataset - Top**) list the most-downloaded repos — tap one and its files open right away.
- **No account for most things.** Public models and datasets download with no sign-in at all. Only gated/private repos need a free Hugging Face token, which you can add in Settings (stored encrypted on your device).
- **Files land where you'd expect.** Models go to `Downloads/hf-models/…`, datasets to `Downloads/hf-datasets/…`, keeping their folder structure (nested dataset files stay nested — nothing gets flattened or mixed up).

That's it. Search, tap, check, download. Your phone does the rest.

## See it in action

| Search both tabs at once | Pick files, see sizes |
|---|---|
| ![Models search results](docs/screenshots/01-models-search.jpg) | ![File picker with sizes and filter presets](docs/screenshots/06-model-file-picker.jpg) |

| Datasets alongside models | Filter by file type |
|---|---|
| ![Datasets search results](docs/screenshots/02-datasets-search.jpg) | ![Dataset file picker, paged parquet files](docs/screenshots/05-dataset-file-picker.jpg) |

| Trending topics on tap | Optional token for gated repos |
|---|---|
| ![Model trending menu](docs/screenshots/03-model-trending-menu.jpg) ![Dataset trending menu](docs/screenshots/04-dataset-trending-menu.jpg) | ![Settings token dialog](docs/screenshots/07-settings-token.jpg) |

| Top downloads, one tap away | |
|---|---|
| ![Top buttons row](docs/screenshots/08-top-buttons.jpg) | |


## Quick start

1. Download the APK from Releases (link above) and verify it if you wish: `sha256sum -c SHA256SUMS`.
2. Tap the APK to install (allow installs from your file manager/browser if asked). If an older `v0.02` build is installed, uninstall it first — the signer changed, so Android won't upgrade it in place.
3. Open Aetherix-HF, type a search, tap a result, check files, tap **Download selected**.
4. Find your files in **Downloads → `hf-models/`** (models) or **`hf-datasets/`** (datasets). Add a token in Settings only if a download asks for one.

## Good to know

- **Large downloads use your data plan.** Files download via Android's built-in DownloadManager (with progress notifications). If a download is interrupted, Android resumes it automatically when you retry — and the status line shows progress and speed while it runs.
- **Gated repos need a token.** If you see a “Gated repository” prompt, create a free token at huggingface.co → Settings → Access Tokens, paste it in Aetherix-HF Settings once, and you're set. Clear it there any time.
- **Nothing leaves your phone except to Hugging Face.** No analytics, no tracking, no third-party servers. The app only talks to `huggingface.co`.
- **It doesn't run models.** Aetherix-HF fetches files; other apps (llama.cpp wrappers, etc.) run them.

## Troubleshooting

| Problem | Fix |
|---|---|
| “Gated repository” / `401` | That repo needs a token — add one in Settings (see above) |
| Download failed | Check your connection, then re-tap the file. “Insufficient space” means free up storage first |
| Won't install over an old build | Uninstall the old app first (signer changed back in `v0.02`) |
| Nothing found for a search | Try a shorter or different word — e.g. `bert` instead of a full repo name |

## For developers

Aetherix-HF is a small, dependency-light Android app (single activity, one vendored `org.json` jar, no Gradle). It searches `huggingface.co/api/models` and `/api/datasets`, streams repo details via `?blobs=true` (`JsonReader`, capped at 5,000 siblings with true totals), and downloads selected files through `DownloadManager` (with live byte/progress polling) with optional Bearer-token auth. The token is stored AES-256-GCM-encrypted via the Android Keystore (`TokenStore`).

Build with the reusable no-Gradle pipeline (see `build.json`):

```sh
git clone https://github.com/DroidSpectre/Aetherix-HF.git
git clone https://github.com/DroidSpectre/Aetherix-BuildPipeline.git
cd Aetherix-HF
curl -sL https://repo1.maven.org/maven2/org/json/json/20250517/json-20250517.jar -o libs/json-20250517.jar
keytool -genkeypair -keystore aetherix-hf.keystore -alias aetherix-hf -keyalg RSA -keysize 2048 -validity 10950 -dname "CN=Aetherix HF, O=Aetherix, C=US" -storepass <choose-one>
bash ../Aetherix-BuildPipeline/build-apk.sh --config build.json
```

The builder itself lives in [Aetherix-BuildPipeline](https://github.com/DroidSpectre/Aetherix-BuildPipeline) (shared by the Aetherix-family apps; tools are fetched per its `fetch-tools.sh`, never bundled).

Keep version stamps in sync (`app/module.toml` ↔ `AndroidManifest.xml` ↔ `build.json`) and bump them for every new set of bytes — never reuse a published version.

## Components

| Piece | Path | Purpose |
|---|---|---|
| UI/logic | `MainActivity.java` | Search (models + datasets), tabs, trending menus, file picker, downloads, settings |
| Data | `HfRepo.java`, `ModelsAdapter.java`, `FileInfo.java` | Repo metadata + list rendering |
| Token storage | `TokenStore.java` | AES-256-GCM Keystore-encrypted token |
| Build | `build.json` + [Aetherix-BuildPipeline](https://github.com/DroidSpectre/Aetherix-BuildPipeline) | Shared no-Gradle pipeline (JDK 17, SDK 35+ fetched, never bundled) |

## License

Apache License 2.0 — see [`LICENSE`](LICENSE) and [`NOTICE`](NOTICE). Copyright 2026 Droid Spectre and Aetherix-HF contributors; `NOTICE` carries the citation and AI-assistance disclosure. The vendored `org.json` jar keeps its upstream license (see `NOTICE`).
