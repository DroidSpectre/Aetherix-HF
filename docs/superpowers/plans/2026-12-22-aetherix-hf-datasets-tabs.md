# Aetherix-HF Datasets Tabs Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** One general HF search whose results split into Models/Datasets tabs below the status line, with correct nested-path dataset downloads.

**Architecture:** Parameterize type (`MODEL`/`DATASET`) through the existing search → detail → DownloadManager pipeline; add a styled two-button tab bar + second `ListView` in `activity_main.xml`; generalize `HuggingFaceModel` to `HfRepo`; validate filename path segments instead of flattening; datasets resolve under `/datasets/` and download to `hf-datasets/`.

**Tech Stack:** Java 8, Android framework APIs only (`ListView`, `DownloadManager`, `HttpURLConnection`), vendored `org.json:20250517` jar, no-Gradle pipeline (`build-apk.sh --config build.json`), minSdk 21 / targetSdk 34.

**Spec:** `/root/docs/superpowers/specs/2026-12-22-aetherix-hf-datasets-tabs-design.md` (clone copy: `docs/superpowers/specs/2026-12-22-aetherix-hf-datasets-tabs-design.md` in the Aetherix-HF checkout)

## Global Constraints

- No new dependencies. No androidx. Keep `minSdk 21`, `targetSdk 34`.
- Version stamps in lockstep: `app/module.toml` ↔ `app/src/main/AndroidManifest.xml` ↔ `build.json`, all `0.4.0` / `16`.
- Every request passes `isAllowedHfUrl` (https + `huggingface.co`) — dataset URLs included.
- Owner/repo validation unchanged: exactly one `/`, segments match `[A-Za-z0-9._-]+`, never `.`/`..`. Filename segments: same rule per segment.
- Models destination unchanged: `Downloads/hf-models/<owner>/<repo>/<relpath>`. Datasets: `Downloads/hf-datasets/<owner>/<repo>/<relpath>`.
- Tokens only via existing `TokenStore` (AES-GCM Keystore); unchanged.

## Review Focus

1. A dataset file with a nested path (`plain_text/train-00000-of-00001.parquet`) — expected: downloads to `hf-datasets/<owner>/<repo>/plain_text/…`; today it would flatten + 401/404. Covered by Task 4 tests + manual step.
2. One endpoint failing (429/network) while the other succeeds — expected: good tab still shows results; failed tab shows its error; status line reflects both. Covered by Task 3 join logic (code-reviewed; no forced-error device test per spec).
3. Malicious/broken server filename (`../evil`, `/abs/path`, empty segments) — expected: rejected per-segment, file skipped with toast, never enqueued. Covered by Task 4 unit tests.
4. Rotation mid-results with Datasets tab selected — expected: both lists and selected tab restored; pre-upgrade saved state (no dataset keys) defaults to Models without crashing. Covered by Task 5.
5. Gated dataset without token — expected: same gated prompt as gated models; with token: Bearer header sent, downloads. Covered by Task 4 manual check (shared code path with models).

---

### Task 1: Generalize data model to HfRepo with RepoType + badgeTag

**Files:**
- Create: `app/src/main/java/com/aetherix/hf/HfRepo.java`
- Delete: `app/src/main/java/com/aetherix/hf/HuggingFaceModel.java`
- Modify: `app/src/main/java/com/aetherix/hf/ModelsAdapter.java`
- Modify: `app/src/main/java/com/aetherix/hf/MainActivity.java` (call sites only; full rewiring in Tasks 3–5)

**Interfaces:**
- Consumes: existing `HuggingFaceModel` fields (`id, downloads, lastModified, tags, pipelineTag, libraryName, likes, isPrivate, isGated`).
- Produces: `HfRepo` with `enum RepoType { MODEL, DATASET }`, constructor
  `HfRepo(String id, RepoType type, int downloads, String lastModified, String tags, String badgeTag, String libraryName, int likes, boolean isPrivate, boolean isGated)`,
  getters `getId/getType/getDownloads/getLastModified/getTags/getBadgeTag/getLibraryName/getLikes/isPrivate/isGated`, `hasBadgeTag()`, `getFormattedDownloads()`.
  `ModelsAdapter(List<HfRepo>)` with `getView` binding badge from `getBadgeTag()`.

- [ ] **Step 1: Write the failing test**

There is no unit-test harness in this repo (no-Gradle pipeline). The "test" for this task is compilation: add temporary references to the new API in `ModelsAdapter` first, then run the build (Step 2) to see it fail. Alternative if a harness appears: `javac` against `android.jar` + `org.json` jar.

- [ ] **Step 2: Run build to verify failure**

Run: `bash /root/Latchkey/docs/build-pipeline/build-apk.sh --config build.json` (from repo root)
Expected: FAIL — `HfRepo` / new getters not found.

- [ ] **Step 3: Implement**

In `HfRepo.java`: copy `HuggingFaceModel` verbatim, add `public enum RepoType { MODEL, DATASET }`, replace `pipelineTag` field/accessors with `badgeTag`/`getBadgeTag()`/`hasBadgeTag()`, add `type` field + constructor param (position as in Interfaces). Keep `getFormattedDownloads()` and `toString()` semantics (`id + " (" + formatted + " downloads)"`).
In `ModelsAdapter.java`: change list type to `List<HfRepo>`; bind `holder.pipelineBadge` from `hasBadgeTag()`/`getBadgeTag()`; rename `getPipelineColor` param usage only (keep the color map; unknown tags fall through to `#FFD21E`).
In `MainActivity.java`: rename type usages + `pipelineTag` reads (`optString("pipeline_tag")`) to `badgeTag`, pass `RepoType.MODEL` at model construction sites. Delete `HuggingFaceModel.java`.

- [ ] **Step 4: Run build to verify pass**

Run: same build command. Expected: `BUILD SUCCESSFUL` (or pipeline equivalent), APK at `build/nogradle/…`.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/aetherix/hf/HfRepo.java app/src/main/java/com/aetherix/hf/ModelsAdapter.java app/src/main/java/com/aetherix/hf/MainActivity.java
git rm app/src/main/java/com/aetherix/hf/HuggingFaceModel.java
git commit -m "refactor: generalize HuggingFaceModel to HfRepo with RepoType/badgeTag"
```

### Task 2: Tab bar layout + strings

**Files:**
- Modify: `app/src/main/res/layout/activity_main.xml`
- Modify: `app/src/main/res/values/strings.xml`

**Interfaces:**
- Consumes: existing `searchEdit`, `searchButton`, `loadingProgress`, `statusText`, `modelsListView` ids.
- Produces: new ids `@+id/tabBar` (LinearLayout, horizontal, below `statusText`), `@+id/tabModels`, `@+id/tabDatasets` (Buttons, `layout_weight=1` each), `@+id/datasetsListView` (ListView, `layout_weight=1`, `visibility=gone` initially). Strings: `tab_models="Models"`, `tab_datasets="Datasets"`, updated `search_hint="Search models & datasets (e.g., bert, squad, llama)"`, `status_default="Enter a search term to find models and datasets"`.

- [ ] **Step 1: Write the failing check**

Build-only repo: temporarily reference `@+id/tabModels` from Java? Simpler: this task is layout-only; the failing check is Step 2 build after referencing new ids in Task 3. For this task alone: verify ids absent via grep, then build passes with new layout (no Java refs yet).

- [ ] **Step 2: Run build to verify baseline**

Run: `bash /root/Latchkey/docs/build-pipeline/build-apk.sh --config build.json`
Expected: PASS (unchanged baseline).

- [ ] **Step 3: Implement layout**

Insert after `statusText` TextView, before `modelsListView`:

```xml
<LinearLayout
    android:id="@+id/tabBar"
    android:layout_width="match_parent"
    android:layout_height="wrap_content"
    android:orientation="horizontal"
    android:layout_marginBottom="8dp">

    <Button
        android:id="@+id/tabModels"
        android:layout_width="0dp"
        android:layout_height="wrap_content"
        android:layout_weight="1"
        android:text="@string/tab_models" />

    <Button
        android:id="@+id/tabDatasets"
        android:layout_width="0dp"
        android:layout_height="wrap_content"
        android:layout_weight="1"
        android:text="@string/tab_datasets"
        android:layout_marginLeft="8dp" />
</LinearLayout>
```

Add `datasetsListView` ListView mirroring `modelsListView` attributes (`height=0dp`, `weight=1`, divider) with `android:visibility="gone"`. In `strings.xml`: add the two tab strings; update `search_hint` and `status_default` to the exact copy in Interfaces.

- [ ] **Step 4: Run build to verify pass**

Run: same build. Expected: PASS (aapt2 links new ids/strings without error).

- [ ] **Step 5: Commit**

```bash
git add app/src/main/res/layout/activity_main.xml app/src/main/res/values/strings.xml
git commit -m "feat: add Models/Datasets tab bar layout below status line"
```

### Task 3: Dual search + tab wiring (search both endpoints, split lists, counts, per-tab status)

**Files:**
- Modify: `app/src/main/java/com/aetherix/hf/MainActivity.java`
- Modify: `app/src/main/java/com/aetherix/hf/ModelsAdapter.java` (only if construction signature needs a Context/type tweak — expected: none)

**Interfaces:**
- Consumes: `HfRepo`/`RepoType` (Task 1), tab ids (Task 2), existing `makeApiRequest`, `ExecutorService` (2 threads), `formatRateLimitMessage`.
- Produces:
  - `searchRepos(String query, RepoType type)` returning the existing `SearchResult` shape generalized to `List<HfRepo> repos` (rename `models` field).
  - Fields: `List<HfRepo> modelsList, datasetsList`; `ModelsAdapter modelsAdapter, datasetsAdapter`; `int selectedTab` (0=Models, 1=Datasets); per-type stored outcome strings `modelsStatus, datasetsStatus`.
  - `selectTab(int index)`: toggles list visibility, tab button styles (selected: bg `@color/hf_yellow`, text `@color/hf_text_on_yellow`; unselected: bg `@color/hf_card_background`, text `@color/hf_text_secondary`), sets `statusText` from stored per-type status, updates tab titles (`Models`/`Datasets` or with ` (n)` counts when a search has run).
  - `performSearch()` fans out `searchRepos(query, MODEL)` + `searchRepos(query, DATASET)` on the executor; joins results; pluralized status `Found X model(s) · Y dataset(s)` (exact: `Found 1 model · 0 datasets`); per-tab error/empty text stored and shown via `statusText` when that tab is selected. Models endpoint URL unchanged (`/api/models?search=…&sort=downloads&direction=-1&limit=25`); datasets uses `/api/datasets?…` same params; dataset parse reads `id` (fallback `modelId`), badge from first `task_categories:` tag stripped of prefix.
  - List click handler generalized: `fetchRepoFiles(HfRepo)` (full detail wiring in Task 4; this task may leave detail model-only behind the type branch).

- [ ] **Step 1: Write the failing check**

Build with new references (`tabModels`, `searchRepos`) before implementing bodies → compile errors. (Repo has no unit harness; build failure is the red state.)

- [ ] **Step 2: Run build to verify failure**

Run: build command. Expected: FAIL (missing methods/ids).

- [ ] **Step 3: Implement**

`searchModels` → `searchRepos(query, type)`: pick endpoint by type; parse list items; for datasets derive `badgeTag` from tags; set `type` on each repo.
`performSearch`: submit both searches (submit both Runnables before joining on main thread via handler, or sequential `executor.execute` ×2 with a latch/counter — builder's choice, but both must run concurrently on the 2-thread pool, not serialized); on completion populate both lists + adapters, set `selectedTab=0`, call `selectTab(0)`, set combined status.
Tab listeners: `tabModels.setOnClickListener → selectTab(0)`, `tabDatasets → selectTab(1)`; `selectTab` no-ops if already selected (except first call).
Status composition: combined line after search; on tab switch, `statusText` = stored status for that type (e.g. `No datasets found for "squad".` / its error text). Before any search, `selectTab` keeps `status_default`.
Empty-search guard and rate-limit handling unchanged per endpoint.

- [ ] **Step 4: Run build to verify pass**

Run: build. Expected: PASS.

- [ ] **Step 5: Manual check**

Install APK; search `squad`. Expected: Models tab lists squad models, Datasets tab lists `rajpurkar/squad`; status `Found X models · Y datasets`; tab titles show counts; switching tabs instant, correct lists; nonsense query → both tabs empty text, no crash.

- [ ] **Step 6: Commit**

```bash
git add app/src/main/java/com/aetherix/hf/MainActivity.java
git commit -m "feat: general search splits results into Models/Datasets tabs"
```

### Task 4: Per-type detail + download URLs, nested-path validation, hf-datasets root

**Files:**
- Modify: `app/src/main/java/com/aetherix/hf/MainActivity.java` (`getModelFiles`, `downloadModelFile`, `showFilesDialog`, `downloadFiles`)

**Interfaces:**
- Consumes: `HfRepo.getType()` (Task 1), `FileInfo(filename, size)` (unchanged), existing `isAllowedHfUrl`, `sanitizeBearer`, `DownloadManager` flow.
- Produces:
  - `getRepoFiles(HfRepo repo)`: URL `/api/models/<id>?blobs=true` (MODEL) or `/api/datasets/<id>?blobs=true` (DATASET); siblings parse unchanged.
  - `downloadRepoFile(HfRepo repo, String filename)`: resolve prefix `""` (MODEL) / `"datasets/"` (DATASET); per-segment filename validation (split `/`; each segment matches `[A-Za-z0-9._-]+`, not `.`/`..`, non-empty; reject whole file + toast on failure); destination root `hf-models` (MODEL) / `hf-datasets` (DATASET) + `<owner>/<repo>/<relpath>`; API≥29 `setDestinationInExternalPublicDir(DIRECTORY_DOWNLOADS, root + "/" + owner + "/" + repo + "/" + relpath)`, pre-29 legacy `file://` equivalent.
  - `showFilesDialog`/`downloadFiles` take `HfRepo`; gated prompt title `Gated repository`, shown when `repo.isGated() && token empty` (both types).

- [ ] **Step 1: Write the failing check**

Unit-test the extracted validation if the builder factors it: `validateRepoPath(String rel) → boolean` — cases: `plain_text/train.parquet` PASS; `../evil` FAIL; `/abs` FAIL; `a//b` FAIL; `a/./b` FAIL; `a/../b` FAIL; `""` FAIL; `README.md` PASS. If not factored out, the check is: build green + manual nested download (Step 5), plus grep confirming the old strip logic (`lastIndexOf('/')` on filename) is gone.

- [ ] **Step 2: Run build/check to verify failure**

Run: build (for compile-red if factored) or grep for `substring(slash + 1)` (for strip-logic-present red). Expected: FAIL / present.

- [ ] **Step 3: Implement**

Replace `getModelFiles(String)` callers with `getRepoFiles(repo)`; endpoint by type.
In download: delete the flattening block; add segment validation producing `relpath`; build URL `https://huggingface.co/` + prefix + `modelId` (repo id) + `/resolve/main/` + relpath; destination root by type as in Interfaces (both API branches). Keep owner/repo split validation as-is. Keep `isAllowedHfUrl` check before enqueue. Update dialog title/copy; keep multi-select + polling unchanged.

- [ ] **Step 4: Run build to verify pass**

Run: build. Expected: PASS; grep: no filename-flattening remains.

- [ ] **Step 5: Manual checks**

(a) Download squad `plain_text/train-00000-of-00001.parquet` → lands at `Downloads/hf-datasets/rajpurkar/squad/plain_text/…`, SUCCESSFUL, no 401.
(b) Download a model shard → lands under `hf-models/…` as before.
(c) Gated dataset without token → prompt; set token → downloads.
(d) (Code review) confirm `../` segment can never reach `enqueue` (validation returns before URL construction).

- [ ] **Step 6: Commit**

```bash
git add app/src/main/java/com/aetherix/hf/MainActivity.java
git commit -m "feat: dataset resolve URLs, nested-path downloads to hf-datasets/"
```

### Task 5: State persistence for both tabs + version bump + README

**Files:**
- Modify: `app/src/main/java/com/aetherix/hf/MainActivity.java` (`onSaveInstanceState`, `restoreInstanceState`)
- Modify: `app/module.toml`, `app/src/main/AndroidManifest.xml`, `build.json`
- Modify: `README.md`

**Interfaces:**
- Consumes: `HfRepo` fields (Task 1), per-type lists/status/`selectedTab` (Task 3).
- Produces: new bundle keys `STATE_TAB_INDEX` (int), `STATE_DATASET_IDS/DOWNLOADS/LAST_MODIFIED/TAGS/BADGE_TAGS/LIBRARY_NAMES/LIKES/IS_PRIVATE/IS_GATED` mirroring `STATE_MODEL_*`; per-type status keys `STATE_MODELS_STATUS`, `STATE_DATASETS_STATUS`; restore defaults `selectedTab=0`, empty datasets when keys absent. Version `0.4.0`/`16` in all three stamps; README version line + datasets bullets + `hf-datasets/` note.

- [ ] **Step 1: Write the failing check**

Grep: dataset state keys absent → red. Build green is expected before and after (persistence is additive); red = keys missing.

- [ ] **Step 2: Verify red**

Run: `grep -c STATE_DATASET app/src/main/java/com/aetherix/hf/MainActivity.java` → `0`.

- [ ] **Step 3: Implement**

Save both lists (parameterize the existing loop over `(list, prefix)` or duplicate — builder's choice, keep symmetric), `selectedTab`, both status strings. Restore both lists + adapters; `selectTab(restored)`; null/absent keys → empty list / tab 0 (pre-upgrade bundles must not crash — `getStringArrayList` null-checked as today).
Bump stamps: `module.toml` versionCode/Name, `AndroidManifest.xml` versionCode/Name, `build.json` versionName/versionCode → `0.4.0`/`16`.
README: title line gains datasets (`browse, search, and download model and dataset files`); "What it does" gains a datasets bullet (tabs, `hf-datasets/` destination, nested paths preserved); version/status lines updated to `0.4.0+16`.

- [ ] **Step 4: Run build to verify pass**

Run: build; `aapt2 dump badging <apk>` shows `versionCode='16' versionName='0.4.0'`. Grep confirms all three stamps agree.

- [ ] **Step 5: Manual check**

Search `squad`, switch to Datasets tab, rotate. Expected: Datasets tab still selected with squad dataset(s) listed. Cold-start fresh search still defaults to Models tab.

- [ ] **Step 6: Commit**

```bash
git add app/src/main/java/com/aetherix/hf/MainActivity.java app/module.toml app/src/main/AndroidManifest.xml build.json README.md
git commit -m "feat: persist both tabs across rotation; bump 0.4.0+16"
```

### Task 6: Final verification pass

**Files:** none (verification only)

**Interfaces:**
- Consumes: Tasks 1–5 complete.
- Produces: evidence checklist run-through.

- [ ] **Step 1: Full build + badging**

Run: build; `aapt2 dump badging`. Expected: PASS, `0.4.0`/`16`.

- [ ] **Step 2: Device checklist (spec §Verification 2–8)**

Search `squad` both tabs; tab switch no-refetch; nested parquet path correct; model shard path unchanged; gated prompt both types; rotation restore; nonsense query empty states. Record pass/fail per item.

- [ ] **Step 3: Code-review the join + validation paths**

Confirm: single-endpoint failure leaves other tab usable (Task 3 join); no path from untrusted filename to `enqueue` without segment validation (Task 4); `isAllowedHfUrl` still guards every request.

- [ ] **Step 4: Commit (if any fixups)**

```bash
git add -A
git commit -m "fix: verification fixups for datasets tabs"
```

## Self-Review

- **Spec coverage:** tabs below status line (Task 2 layout order: search → progress → status → tabBar → lists) ✓; general search both endpoints (Task 3) ✓; Models/Datasets tab contents (Tasks 3–4) ✓; counts in titles (Task 3 `selectTab`) ✓; dataset badge from `task_categories:` (Tasks 1+3) ✓; detail/resolve per type (Task 4) ✓; nested paths + `hf-datasets/` (Task 4) ✓; rotation both tabs (Task 5) ✓; version/copy/README (Task 5) ✓; verification list (Task 6) ✓. Open questions (A vs B, folder root, counts) are decided in-spec defaults with overrides flagged — implementation proceeds on spec defaults unless human overrides before Task 2/3.
- **Step scan:** every step names one action + checkable result; signatures/URLs/copy pinned in Interfaces; bodies left to implementer where the spec doesn't fix copy/algorithms. No TBDs.
- **Type consistency:** `HfRepo(String, RepoType, int, String, String, String, String, int, boolean, boolean)`, `searchRepos(String, RepoType)`, `getRepoFiles(HfRepo)`, `downloadRepoFile(HfRepo, String)`, `selectTab(int)` used consistently Tasks 1–5. `SearchResult.repos` rename noted in Task 3.
- **Review Focus:** each of the 5 lines maps to a task test/check (nested download Task 4 Step 5a; one-endpoint failure Task 3 + Task 6 Step 3; malicious filename Task 4 Step 1/5d; rotation/pre-upgrade state Task 5 Step 5; gated dataset Task 4 Step 5c).
- **Proportion:** plan length ≈ spec length; code blocks limited to XML/copy/commands whose exact values matter.
