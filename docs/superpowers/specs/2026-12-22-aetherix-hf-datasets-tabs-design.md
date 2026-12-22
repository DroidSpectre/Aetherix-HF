# Aetherix-HF Datasets Tabs — Design Spec

**Date:** 2026-12-22
**Repo:** DroidSpectre/Aetherix-HF (v0.3.12+15, `main`)
**Status:** Scoping — awaiting human approval. No code changes yet.

## Intent

Today Aetherix-HF searches and downloads Hugging Face **models only**. The user
wants one general search across Hugging Face with results split into a
**Models tab** and a **Datasets tab**, both tabs tucked **below the activity
readout (status) line** and below the search bar. Tapping a row in either tab
opens the existing file-picker; downloads use the existing `DownloadManager` +
optional-token flow. Datasets must actually download correctly, including
nested repo paths (e.g. `plain_text/train-00000-of-00001.parquet`).

## Current behavior (verified in code + live HF API)

- Search: `MainActivity.java:340-341` → `GET /api/models?search=…&sort=downloads&direction=-1&limit=25`.
- List parse: `MainActivity.java:362-387` reads `modelId`/`id`, `downloads`,
  `lastModified`, `pipeline_tag`, `library_name`, `likes`, `private`, `gated`,
  `tags[]` into `HuggingFaceModel`.
- Detail: `MainActivity.java:403` → `GET /api/models/<id>?blobs=true`; reads
  `siblings[].rfilename` + `size` into `FileInfo`.
- Download URL: `MainActivity.java:472` →
  `https://huggingface.co/<owner>/<repo>/resolve/main/<filename>`.
- Filename handling: `MainActivity.java:464-471` strips directories
  (`filename.substring(lastIndexOf('/')+1)`).
- Destination: `Downloads/hf-models/<owner>/<repo>/<file>`
  (`MainActivity.java:483-490`).
- UI: `activity_main.xml` = search row → `ProgressBar` → status `TextView` →
  single `ListView` (`@+id/modelsListView`). `model_list_item.xml` rows:
  name + pipeline badge, `"<downloads> downloads  ♥ <likes>"`, tags.
- State: `STATE_MODEL_*` keys persist model fields only across rotation.
- Build: no-Gradle pipeline (`build.json` + `build-apk.sh`); single vendored
  `org.json` jar; `minSdk 21`, `targetSdk 34`; version stamps must stay in sync
  across `app/module.toml`, `AndroidManifest.xml`, `build.json`.

Verified live against huggingface.co:

- `GET /api/datasets?search=…&sort=downloads&direction=-1&limit=25` returns
  `id, author, downloads, likes, gated, private, lastModified, tags`
  (tags include `task_categories:<x>`, `size_categories:<x>`,
  `format:<x>`, `language:<x>`, `license:<x>`). No `modelId`, `pipeline_tag`,
  or `library_name` (both null when present).
- `GET /api/datasets/<id>?blobs=true` returns the same `siblings[].rfilename/size`
  shape as models, including nested paths.
- Resolve: `huggingface.co/<owner>/<repo>/resolve/main/<file>` for a dataset
  id → **401**. `huggingface.co/datasets/<owner>/<repo>/resolve/main/<file>` → **200**.
- Nested examples: `rajpurkar/squad` →
  `plain_text/train-00000-of-00001.parquet`,
  `plain_text/validation-00000-of-00001.parquet`; `Skylion007/openwebtext`
  has 82 siblings mostly under `plain_text/`.
- All model/dataset ids in the top-100 lists are `owner/repo` (exactly one `/`),
  matching the app's existing id validation (`MainActivity.java:448-456`).

## Goals

1. One general search: a single query hits both `/api/models` and `/api/datasets`.
2. Two tabs below the status line: **Models** and **Datasets**, each showing
   only its own type's results, with live result counts in the tab titles.
3. Tapping a dataset row behaves exactly like tapping a model row today:
   file list → multi-select → `DownloadManager` (+ Bearer token if gated).
4. Nested dataset filenames download and store correctly (full relative path).
5. Models behavior unchanged: same URLs, same `hf-models/` destination,
   same default tab, same token/gated flow.

## Non-goals

- Spaces browsing/search.
- Dataset viewer / row preview / parquet inspection.
- Upload, repo creation, or any write to HF beyond download GETs.
- `cardData` rendering, per-tab filters/sort controls, pagination.
- androidx dependencies or a Gradle migration.

## Constraints

- Java 8, framework-only Android APIs (no new dependencies; keep the vendored
  `org.json` jar). `minSdk 21` must keep working.
- Styling must match the existing theme in both modes (HF yellow
  `@color/hf_yellow`, `Theme.App` parent) and must not regress the known
  night-mode title-contrast bug area (`MainActivity.java:82-100`).
- URL allowlist `isAllowedHfUrl` (https + `huggingface.co`) must still gate
  every request; dataset resolve URLs satisfy it unchanged.
- Owner/repo validation (`[A-Za-z0-9._-]`, exactly one `/`, no `.`/`..`) must
  apply identically to datasets. Filename segments get the same per-segment
  validation instead of the current flatten-and-strip.
- Version bump in lockstep: `module.toml` ↔ `AndroidManifest.xml` ↔
  `build.json` (`0.3.12`/`15` → `0.4.0`/`16`).

## Approaches considered

### A. Styled tab bar (recommended)

Two `Button`/`TextView` tabs in a horizontal `LinearLayout` inserted between
the status `TextView` and the `ListView`; two `ListView`s, one per type,
toggled `VISIBLE`/`GONE`. Selected tab uses `@color/hf_yellow` background +
`@color/hf_text_on_yellow` text; unselected uses transparent/secondary text.
Full light/night styling control, zero new deps, works with the no-Gradle
build, reuses the existing adapter pattern.

### B. Framework `TabHost`

Real Android tabs. Rejected: content-factory plumbing, styling fights the
Material parents in both modes (the repo already carries a night-mode
contrast fix), deprecated-era API.

### C. androidx TabLayout + ViewPager

Rejected: adds dependencies, breaks the vendored-jar/no-Gradle simplicity
that is a stated project virtue (README "dependency-light").

**Decision needed:** A (recommended) vs B. C is out regardless.

## Design

### Layout (`activity_main.xml`)

```
[ EditText searchEdit          ][ Button searchButton ]
[ ProgressBar loadingProgress ]            (gone unless loading)
[ TextView statusText ]                    "Found 18 models · 7 datasets"
[ LinearLayout tabBar ]
    [ Button tabModels  "Models (18)"  ]
    [ Button tabDatasets "Datasets (7)" ]
[ ListView modelsListView ]                (visible when Models tab selected)
[ ListView datasetsListView ]              (visible when Datasets tab selected)
```

Only layout change: insert the tab bar row after `statusText` and add the
second `ListView`. Both lists use `layout_weight=1` siblings sharing the
vertical space; the inactive one is `GONE`.

### Search fan-out

`performSearch()` runs `searchModels(query)` and `searchDatasets(query)`
on the existing fixed thread pool (`Executors.newFixedThreadPool(2)` — one
slot per endpoint). Each returns its own `SearchResult`-equivalent with
independent `rateLimited`/`errorMessage`. UI joins the two results:

- Both OK, non-empty: status `Found X models · Y datasets`;
  tab titles `Models (X)` / `Datasets (Y)`; lists populated.
- One OK, other empty/error: status names both (`Found 18 models · No datasets
  found for "x".` or the error text); errored tab shows its empty/error row
  text in `statusText` only when that tab is selected — the good tab still
  shows its results. (Detail: if the *selected* tab errored, status shows
  that tab's error; switching tabs re-renders status from stored per-type
  results.)
- Both error: status shows the models error (primary); datasets tab carries
  its own error text when opened.
- Switching tabs never re-fetches; both lists are held in memory.

Per-type empty/error text lives in the list area (a `TextView` overlay or the
first row — simplest: a `TextView` shown when the visible list is empty).
Call: dedicated `emptyTextView` per tab visibility, or reuse `statusText`
for the visible tab. **Builder call:** reuse `statusText` (least layout
churn), set from stored per-type state on tab switch. Marked as my call;
override if you want an in-list empty row instead.

### Data model

Extend `HuggingFaceModel` into a general repo record rather than duplicating
classes. Options:

- **Rename to `HfRepo`** with `enum RepoType { MODEL, DATASET }` added;
  fields: `id, type, downloads, lastModified, tags, badgeTag, libraryName,
  likes, isPrivate, isGated`. `badgeTag` = `pipeline_tag` for models,
  `task_categories:<x>` value (prefix stripped) for datasets, `""` otherwise.
  `ModelsAdapter` already renders `badgeTag` generically via
  `hasPipelineTag()`/`getPipelineTag()` — rename those accessors, keep the
  color map for known task strings (dataset task categories overlap:
  `question-answering`, `text-generation`, …; unknown values fall through to
  the default yellow).
- Keep class name `HuggingFaceModel` and add `type` + `badgeTag` fields.
  **Builder call:** rename to `HfRepo` (cleaner; ~6 references) — my call,
  flag it if you'd rather keep the name.

Dataset list parse (`/api/datasets` items): `id` (no `modelId` key),
`downloads`, `likes`, `private`, `gated`, `lastModified`, `tags[]`;
`badgeTag` extracted from the first `task_categories:` tag if present.

### Detail + files

`getModelFiles(id)` → generalized `getRepoFiles(HfRepo)`: endpoint
`/api/models/<id>?blobs=true` or `/api/datasets/<id>?blobs=true` by type.
`siblings` parsing identical (`rfilename` fallback `filename`, `size`).
Gated handling identical (token prompt when `isGated && no token`).

### Download (URLs, nested paths, destinations)

- Resolve URL: models `https://huggingface.co/<id>/resolve/main/<path>`;
  datasets `https://huggingface.co/datasets/<id>/resolve/main/<path>`.
- **Nested filenames:** replace the strip-directories logic
  (`MainActivity.java:464-471`) with per-segment validation: split on `/`,
  every segment must match `[A-Za-z0-9._-]+` and not be `.`/`..`; reject the
  whole file on any bad segment (toast, skip). Valid paths keep their full
  relative form for both URL and destination. This fixes datasets and is
  also correct for any nested model files.
- Destinations: models keep `Downloads/hf-models/<owner>/<repo>/<relpath>`;
  datasets go to `Downloads/hf-datasets/<owner>/<repo>/<relpath>`.
  API 29+ via `setDestinationInExternalPublicDir` (sub-paths with `/` are
  supported); pre-29 keeps the legacy `file://` construction with the same
  relative path. **My call:** separate `hf-datasets/` root — override to a
  single root if you prefer everything under `hf-models/`.
- `DownloadManager` enqueue, Bearer header sanitization, status polling,
  URL allowlist: unchanged.

### Tabs behavior

- Default selected tab on launch: **Models** (preserves today's behavior).
- Tab titles: `Models` / `Datasets` before first search; `Models (n)` /
  `Datasets (m)` after (count from stored results, `0` allowed).
- Selected styling: `@color/hf_yellow` bg + `@color/hf_text_on_yellow` text;
  unselected: `@color/hf_card_background` bg + `@color/hf_text_secondary`
  text (builder may use a selector drawable; colors pinned here).
- Clicking the already-selected tab: no-op.
- Tab switch only toggles list visibility + tab styles + status text
  (from stored per-type outcome). No network, no adapter re-creation.

### State persistence

Extend `onSaveInstanceState`/`restoreInstanceState`: persist both lists,
selected tab index, and per-type status strings. New keys:
`STATE_TAB_INDEX`, `STATE_DATASET_IDS`, … (mirror the existing
`STATE_MODEL_*` pattern one-for-one so rotation restores both tabs).
Old saved-state bundles (pre-upgrade) simply miss the new keys → treated as
"no datasets yet", Models tab default. No crash.

### Copy

- `search_hint`: `Search models & datasets (e.g., bert, squad, llama)`.
- `status_default`: `Enter a search term to find models and datasets`.
- Status after search: `Found X models · Y datasets` (singular forms:
  `Found 1 model · 0 datasets` — builder handles pluralization minimally:
  `1 model`/`1 dataset` else `models`/`datasets`).
- Confirm/gated dialogs: `Gated Model` → `Gated repository` (type-neutral);
  body mentions models/datasets generically.
- README: add datasets to "What it does" bullets; note `hf-datasets/`
  destination; version line `0.4.0+16`.

### Version bump

`0.3.12+15` → `0.4.0+16` in `module.toml`, `AndroidManifest.xml`,
`build.json` (README version line updated to match).

## Files touched

| File | Change |
|---|---|
| `app/src/main/res/layout/activity_main.xml` | Insert tab bar below `statusText`; add `datasetsListView`; ids `tabModels`, `tabDatasets`, `tabBar` |
| `app/src/main/res/values/strings.xml` | Hint/status copy; tab labels |
| `app/src/main/java/com/aetherix/hf/MainActivity.java` | Dual search, tab wiring/state, per-type detail/download URLs, nested-path validation, destination roots, expanded save/restore |
| `app/src/main/java/com/aetherix/hf/HuggingFaceModel.java` → `HfRepo.java` | Add `RepoType`, `badgeTag`; rename accessors (builder call) |
| `app/src/main/java/com/aetherix/hf/ModelsAdapter.java` | Type-aware badge (dataset task category falls back to default color); generic over `HfRepo` |
| `app/src/main/java/com/aetherix/hf/FileInfo.java` | Unchanged (filename may now contain `/`; `toString` already prints it verbatim) |
| `app/module.toml`, `AndroidManifest.xml`, `build.json` | Version `0.4.0`/`16` |
| `README.md` | Datasets in copy + destinations |

`TokenStore.java`: unchanged.

## Verification (manual, on-device/emulator)

1. Build: `bash <LatchKey>/docs/build-pipeline/build-apk.sh --config build.json`
   succeeds; `aapt2 dump badging` shows `0.4.0`.
2. Search `squad`: both tabs populate (`rajpurkar/squad` under Datasets;
   squad-finetuned models under Models); status reads
   `Found X models · Y datasets`; tab titles carry counts.
3. Switch tabs rapidly: no re-fetch (spinner never reappears), lists intact.
4. Download `plain_text/train-00000-of-00001.parquet` from `rajpurkar/squad`:
   file lands at `Downloads/hf-datasets/rajpurkar/squad/plain_text/train-00000-of-00001.parquet`
   (not flattened, not 401).
5. Download a multi-shard model file: lands under existing `hf-models/…`
   path as before.
6. Gated dataset with no token: gated prompt appears; with token: downloads.
7. Rotate during results: both lists + selected tab restored.
8. Search nonsense (`zzzznomatch123`): both tabs empty-text, no crash.
9. Force one endpoint error (e.g. airplane-mode toggle between? — simpler:
   temporary bogus dataset host in a debug build is out of scope; instead
   verify the code path by unit-inspecting the join logic). **My call:**
   skip forced-error device test; cover by code review of the join.

## Open questions for the human

1. Tab approach A (styled tab bar, recommended) vs B (framework TabHost)?
2. Separate `hf-datasets/` folder, or everything under `hf-models/`?
3. Tab titles with counts (`Models (18)`), or bare `Models`/`Datasets`?

## Builder calls (made here, correctable)

- Reuse `statusText` for per-tab empty/error text (no in-list empty row).
- Rename `HuggingFaceModel` → `HfRepo`.
- Separate `hf-datasets/` download root.
- Counts in tab titles.
- Skipping a forced-single-endpoint-error device test.
