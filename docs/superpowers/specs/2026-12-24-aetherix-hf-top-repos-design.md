# Aetherix-HF Top Repos — Design Spec

**Date:** 2026-12-24
**Branch base:** `feat/progress-filters` @ `739f34c` (v0.4.14+30 shipped; docs-only HEAD)
**Status:** Scoping — awaiting human approval. No code changes yet.

## Intent

HF exposes more than trending: its list endpoints accept
`sort=downloads|likes|trendingScore|createdAt` (verified live 2026-12-24).
Today Aetherix-HF uses only `trendingScore` (tag dropdowns) and `downloads`
desc-with-query (search results). Add **"Model - Top" / "Dataset - Top"
dropdowns** listing the most-downloaded repos directly; tapping one opens
that repo's file picker (the existing `fetchModelFiles` path), no search-box
round-trip needed. Users discover proven repos without knowing a name.

## Current behavior (verified in code + live API)

- Trending tags: `fetchDailyTags()` → `fetchTrendingTags(false/true)` →
  `GET /api/{models,datasets}?sort=trendingScore&direction=-1&limit=100`,
  frequency-ranks `pipeline_tag` / first `task_categories:` → tag lists.
  `modelTrendingButton`/`datasetTrendingButton` open `showTrendingMenu`
  (PopupMenu of `List<String>`); tap → `searchEdit.setText(tag)` +
  `performSearch()`. Row `@+id/trendingRow` in `activity_main.xml` (GONE
  until data; per-button GONE when its list is empty).
- Search: `searchRepos(query, type)` →
  `GET /api/{path}?search=<q>&sort=downloads&direction=-1&limit=25`,
  parses shared fields into `HfRepo` (id via `modelId`→`id` fallback,
  downloads, likes, private/gated, tags, badge). 429 handled via
  `formatRateLimitMessage`. Results fill Models/Datasets tabs.
- Row tap: `fetchModelFiles(HfRepo)` → `getRepoFiles(repo)` (streaming
  JsonReader parse, 5,000-sibling cap, true `totalSiblings`) →
  `showFilesDialog`.
- Layout: `activity_main.xml` = search row → progress → status →
  `#trendingRow` (two 12sp buttons, 44dp) → `#tabBar` → lists.
  Strings: `trending_models`/`trending_datasets` in `strings.xml`.

Verified live 2026-12-24 (no-query sorts):
- `models?sort=downloads` top: `all-MiniLM-L6-v2` (137.6M dl), `chronos-2`, `whisperkit-coreml`
- `models?sort=likes` top: `Qwen3.8-27B` (21.6K♥), `LTX-2.5`, `FLUX.1-dev`
- `datasets?sort=downloads` top: `FineFineWeb` (5.5M), `AgiBotWorld2026`
- `datasets?sort=likes` top: `prompts.chat` (10K♥), `fineweb`
- Response shape identical to search results (same fields, `downloads`/`likes` populated).

## Goals

1. Two new dropdowns — **Model - Top ▾** / **Dataset - Top ▾** — in the
   existing trending row (now 4 buttons) or a second row (see Approaches).
2. Each menu lists the **top 25 repos by downloads** (limit matches
   `SEARCH_LIMIT`), most-downloaded first, label = repo id + downloads
   (e.g. `all-MiniLM-L6-v2 · 137.6M downloads` via existing
   `getFormattedDownloads()`).
3. Tap a menu item → open that repo's file picker directly
   (`fetchModelFiles(repo)`), skipping the search box entirely.
4. Fetch on launch alongside trending tags (same executor task), fail
   silently per-button (offline/429 → that button + row segment stays
   GONE/hidden, trending still works). Total added API load: 2 list calls.

## Non-goals

- Likes/createdAt sorts (downloads only — see Open Questions).
- `/api/trending` mixed feed or Collections.
- Changing search-result ordering, trending-tag behavior, or picker.
- Pagination beyond top-25 (menu is a shortcut, not a browser).

## Constraints

- Reuse `searchRepos`-identical parsing; do not fork the field mapping.
  Cleanest: generalize to `listRepos(queryOrNull, type, sort)` — empty
  query omits `search=` param. (Builder call; alternative below.)
- Menu item identity = index into the fetched `List<HfRepo>` (same pattern
  as `showTrendingMenu` with `List<String>`); `getItemId` unused beyond that.
- Buttons keep 44dp tap targets, 12sp, equal weights; row wraps or
  second-rows per Approaches. minSdk 21, framework-only, one vendored jar.
- Version bump in lockstep to `0.4.15`/`31` (`module.toml` ↔
  `AndroidManifest.xml` ↔ `build.json`); README "See what's trending"
  bullet updated; fresh bytes = fresh stamp, never reuse.

## Approaches considered

### A. Four buttons, one row (extend `#trendingRow`)

`Model - Trending | Dataset - Trending | Model - Top | Dataset - Top`
each `weight=1`. Menu buttons are short ("Model - Top ▾") so 4-across at
12sp fits (~85dp each on a 360dp screen — tight but legible; verified
pattern with the 5-preset row). One row total added height: zero.
*Tradeoff: narrowest targets; four ▾ affordances in a row can blur.*

### B. Two rows (Trending row + Top row) — recommended

Keep `#trendingRow` as-is; add `#topRow` directly below it with
`Model - Top ▾ | Dataset - Top ▾` (full half-width each). Clearer grouping
(trending = topics, top = repos), comfortable tap targets, +~48dp height
only when data present. *Tradeoff: one more row of vertical space.*

### C. Segments inside existing buttons

Each trending button's menu gains a "Top repos" section header + repos.
*Rejected: mixed item types in one menu (tag tap = search, repo tap =
open) confuse the affordance; PopupMenu has no section styling.*

**Decision needed:** A (one row, denser) vs B (two rows, clearer).

## Design (Approach B shown; A differs only in layout placement)

### Layout

```
[ Search models & datasets........... ][SEARCH]
Found 25 models · 25 datasets
[ Model - Trending ▾ ][ Dataset - Trending ▾ ]   (existing)
[ Model - Top ▾      ][ Dataset - Top ▾      ]   (new, GONE until data)
[ MODELS (25)        ][ DATASETS (25)        ]
```

New ids: `@+id/topRow`, `@+id/modelTopButton`, `@+id/datasetTopButton`.
Strings: `top_models="Model - Top ▾"`, `top_datasets="Dataset - Top ▾"`.

### Fetch

In `fetchDailyTags()`'s executor task (rename or sibling `fetchTopRepos()` —
builder's call), additionally call the generalized list fetch with
`sort=downloads`, `limit=SEARCH_LIMIT (25)`, no query, per type. Store
`List<HfRepo> modelTopRepos`, `datasetTopRepos`. Any failure → empty list
(button stays GONE). 429 → same silent-hide (lists are decorative).

If generalizing `searchRepos` proves invasive, fallback: thin wrapper
`listTopRepos(type)` calling `searchRepos("", type)` after teaching it
to omit `search=` when query is empty (one-line condition). Either way
the parse branch stays single-sourced.

### Menu + tap

`showTopMenu(anchor, List<HfRepo>)`: PopupMenu, item title =
`repo.getId() + " · " + repo.getFormattedDownloads() + " downloads"`,
itemId = index. Tap → `fetchModelFiles(repos.get(index))` (existing
detail→picker path, gated prompt included). Empty list → no-op.
Labels must fit: long ids ellipsize at end in PopupMenu (framework
default; acceptable — downloads suffix may truncate on very long ids,
consider `id` alone if screenshots say otherwise).

### Visibility

`updateTrendingRowVisibility()` extends: row shows if either trending
list non-empty (unchanged); top row shows if either top list non-empty;
each button GONE iff its own list empty (unchanged pattern). Buttons
keep 44dp `minHeight` from `0.4.5`.

### Copy / version

- README "See what's trending" bullet gains Top mention.
- Bumps to `0.4.15`/`31` in all three stamps; rebuilt via canonical
  `Aetherix-BuildPipeline` (`build-apk.sh --config build.json`), exported,
  no push without Gate 4.

## Files touched

| File | Change |
|---|---|
| `app/src/main/res/layout/activity_main.xml` | `#topRow` + 2 buttons (Approach B) or 2 buttons in `#trendingRow` (A) |
| `app/src/main/res/values/strings.xml` | `top_models`, `top_datasets` |
| `app/src/main/java/com/aetherix/hf/MainActivity.java` | list-fetch generalization, top fetch on launch, `showTopMenu`, visibility wiring |
| `app/module.toml`, `AndroidManifest.xml`, `build.json` | `0.4.15`/`31` |
| `README.md` | trending/top bullet |

`HfRepo.java`, `ModelsAdapter.java`, `FileInfo.java`, `TokenStore.java`: unchanged.

## Verification (manual, on-device)

1. Build green via canonical pipeline; badging `0.4.15`/`31`.
2. Launch: both Trending menus unchanged; Top menus list 25 repos,
   downloads-descending, counts matching live API spot-check.
3. Tap a Top repo → file picker opens with correct files/sizes; gated
   top repo (if any in top-25) prompts for token as usual.
4. Airplane-mode launch → both rows GONE, search still works (lists fail
   silent, no crash/no error noise).
5. Rotate during results → unchanged behavior (menus re-fetch on launch;
   no state added).

## Open questions for the human

1. **Layout A (one 4-button row) vs B (second Top row, recommended)?**
2. **Sort: downloads only**, or also likes (would need 2 more buttons or a
   sort submenu — scope creep; downloads recommended)?
3. **Menu size:** top-25 (matches search limit) or top-10 (shorter menu)?

## Builder calls (made here, correctable)

- Downloads-desc only; top-25; repo-tap opens picker directly (no search fill).
- Fetch folded into the existing launch task (no extra executor threads).
- Menu labels `id · N downloads` using existing formatter.
