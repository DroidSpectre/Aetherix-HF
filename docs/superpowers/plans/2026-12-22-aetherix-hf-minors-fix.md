# Aetherix-HF Deferred-Minors Fix Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Fix the 3 deferred minors from the datasets-tabs whole-branch review, rebuild `0.4.0+16`, and re-export the APK to device Downloads.

**Architecture:** Small defensive/consistency edits in `MainActivity.restoreInstanceState` (bounds-guarded sibling reads + dead null checks removed; pre-upgrade `hasSearched` inferred from restored model results) plus a one-line README correction. No behavior change for normally-saved state; no version bump (same `0.4.0+16` codeVersion, new bytes — dev rebuild via `--overwrite`).

**Tech Stack:** Java 8, framework-only Android APIs, no-Gradle pipeline (`build-apk.sh --config build.json --overwrite`), minSdk 21 / targetSdk 34.

**Spec:** Deferred-minor findings from the 2026-12-22 datasets-tabs whole-branch review (fresh reviewer `ses_d60aaf6a2ffe5JlX7SLpov9vZ7`); parent design: `docs/superpowers/specs/2026-12-22-aetherix-hf-datasets-tabs-design.md`, parent plan: `docs/superpowers/plans/2026-12-22-aetherix-hf-datasets-tabs.md`. Branch: `feat/datasets-tabs`, base `edf94cb`.

## Global Constraints

- No version bump: keep `0.4.0`/`16` in `module.toml` ↔ `AndroidManifest.xml` ↔ `build.json`. Rebuild is a dev rebuild (`--overwrite`); pipeline publishes to `/sdcard/Download/Aetherix-HF/releases/v0.4.0+16/`.
- Committed `build.json` signing fields stay empty (`storePass`/`keyPass` `""`); local creds injected only for the build, restored before commit. Keystore `aetherix-hf.keystore` stays gitignored.
- No new dependencies, no behavior change for bundles this app itself writes (equal-length arrays).
- Export target: `/sdcard/Download/Aetherix-HF-v0.4.0+16.apk` (device Downloads root), hash-verified against the built APK.

## Review Focus

1. Truncated/short sibling array in a saved bundle (e.g. `downloads` size 1, `ids` size 3) — expected: missing entries default (`0`/`""`/`false`), restore completes, no `IndexOutOfBoundsException`. Pinned by Task 1 static check + build.
2. Pre-upgrade bundle (model ids present, no `STATE_HAS_SEARCHED` key → `false`) — expected: `hasSearched` inferred `true`, tab titles show counts, Datasets tab switch shows per-type status. Pinned by Task 2 static check + code read.
3. Normal bundle (equal-length arrays, app-written) — expected: identical restore as before the fix (regression guard). Pinned by Task 3 full build + badging.
4. README components table after rename — expected: lists `HfRepo.java`, no `HuggingFaceModel.java` reference. Pinned by Task 3 grep.

---

### Task 1: Bounds-guard sibling arrays in restore + drop dead null checks

**Files:**
- Modify: `app/src/main/java/com/aetherix/hf/MainActivity.java` (model restore loop ~L268-282, dataset restore loop ~L303-317)

**Interfaces:**
- Consumes: `savedInstanceState` arrays (`STATE_MODEL_*`, `STATE_DATASET_*`), existing `HfRepo` constructor.
- Produces: restore reads via size-checked helpers — `downloads != null && i < downloads.size() ? downloads.get(i) : 0` (and analogues: `""` for strings, `false` for booleans via `i < list.size()`); `isPrivateList`/`isGatedList` are always non-null locals, so their `!= null` guards are removed (size guard only).

- [ ] **Step 1: Write the failing check**

Run: `grep -n "downloads != null ? downloads.get(i)" app/src/main/java/com/aetherix/hf/MainActivity.java`
Expected (RED): matches found (unguarded `.get(i)` present).

- [ ] **Step 2: Run it to verify RED**

Expected: 2 matches (model + dataset loops).

- [ ] **Step 3: Implement**

In both restore loops, replace each `X != null ? X.get(i) : default` with `X != null && i < X.size() ? X.get(i) : default`. For `isPrivateList`/`isGatedList` (and dataset analogues) replace `isPrivateList != null ? isPrivateList.get(i) : false` with `i < isPrivateList.size() ? isPrivateList.get(i) : false` (list is constructed non-null above; the size guard is the real protection).

- [ ] **Step 4: Run test to verify PASS**

Run: same grep. Expected (GREEN): 0 matches for the old unguarded pattern; `i < .*\.size()` guards present in both loops. Then full build (Task 3) must pass.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/aetherix/hf/MainActivity.java
git commit -m "fix: bounds-guard restore sibling arrays, drop dead null checks"
```

### Task 2: Infer hasSearched for pre-upgrade bundles

**Files:**
- Modify: `app/src/main/java/com/aetherix/hf/MainActivity.java` (`restoreInstanceState`, tab/status restore tail ~L321-333)

**Interfaces:**
- Consumes: restored `modelsList`/`datasetsList` contents, `STATE_HAS_SEARCHED` boolean.
- Produces: after `hasSearched = savedInstanceState.getBoolean(STATE_HAS_SEARCHED, false);`, add inference: if `!hasSearched && (!modelsList.isEmpty() || !datasetsList.isEmpty())` then `hasSearched = true;` (pre-upgrade bundles predate the key but carry results). No change when key present.

- [ ] **Step 1: Write the failing check**

Run: `sed -n '321,326p' app/src/main/java/com/aetherix/hf/MainActivity.java`
Expected (RED): no inference line after the `STATE_HAS_SEARCHED` read.

- [ ] **Step 2: Run it to verify RED**

Expected: grep for `modelsList.isEmpty` near the restore tail → absent.

- [ ] **Step 3: Implement**

Insert immediately after the `hasSearched = ...` line:

```java
        // Pre-upgrade bundles predate STATE_HAS_SEARCHED but carry model
        // results: infer searched=true so tab titles show counts and
        // per-tab status renders on switch.
        if (!hasSearched && (!modelsList.isEmpty() || !datasetsList.isEmpty())) {
            hasSearched = true;
        }
```

- [ ] **Step 4: Run test to verify PASS**

Run: same grep. Expected (GREEN): inference present. Full build in Task 3.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/aetherix/hf/MainActivity.java
git commit -m "fix: infer hasSearched for pre-upgrade restored results"
```

### Task 3: README HfRepo reference + rebuild + re-export

**Files:**
- Modify: `README.md:83`
- Test: pipeline build + `aapt2 dump badging` + Download export hash check

**Interfaces:**
- Consumes: Tasks 1–2 commits, local keystore (gitignored), `build.json` (version-only; signing injected locally for build, restored after).
- Produces: `build/nogradle/Aetherix-HF-v0.4.0+16.apk` (new bytes, same version), published copy under `/sdcard/Download/Aetherix-HF/releases/v0.4.0+16/`, exported copy `/sdcard/Download/Aetherix-HF-v0.4.0+16.apk` with matching SHA-256.

- [ ] **Step 1: Write the failing check**

Run: `grep -n "HuggingFaceModel" README.md`
Expected (RED): line 83 match.

- [ ] **Step 2: Run it to verify RED**

Expected: 1 match.

- [ ] **Step 3: Implement + build + export**

Fix line 83: `` `HuggingFaceModel.java` `` → `` `HfRepo.java` ``.
Build (inject signing locally, restore after):

```bash
python3 -c "import json,pathlib; p=pathlib.Path('build.json'); d=json.load(open(p)); d['signing']['storePass']='aetherixhf-local-dev'; d['signing']['keyPass']='aetherixhf-local-dev'; p.write_text(json.dumps(d,indent=2)+chr(10))"
ANDROID_HOME=/opt/android-sdk bash /root/Latchkey/docs/build-pipeline/build-apk.sh --config build.json --overwrite
# restore signing-empty build.json (version stays 0.4.0/16), then:
aapt2 dump badging build/nogradle/Aetherix-HF-v0.4.0+16.apk | head -1
cp build/nogradle/Aetherix-HF-v0.4.0+16.apk /sdcard/Download/Aetherix-HF-v0.4.0+16.apk
sha256sum build/nogradle/Aetherix-HF-v0.4.0+16.apk /sdcard/Download/Aetherix-HF-v0.4.0+16.apk
```

- [ ] **Step 4: Run test to verify PASS**

Run: README grep (0 matches), badging shows `versionCode='16' versionName='0.4.0'`, both SHA-256 hashes equal, pipeline exit 0.

- [ ] **Step 5: Commit**

```bash
git add README.md build.json
git commit -m "docs: components table lists HfRepo.java (post-rename)"
```

## Self-Review

- **Spec coverage:** Minor 1 (sibling size guard + dead null checks) → Task 1 ✓; Minor 2 (pre-upgrade hasSearched) → Task 2 ✓; Minor 3 (README stale ref) → Task 3 ✓; rebuild + re-export → Task 3 Steps 3–4 ✓.
- **Step scan:** every step has one action + checkable expected output; exact strings/greps pinned; no TBDs. Build/export commands spelled out because the signing-restore dance is the easy-to-botch part.
- **Type consistency:** `HfRepo` constructor/accessors unchanged; Task 1 guards use existing local names (`downloads`, `pipelineTags`, `isPrivateList`, `dDownloads`, …) as-is in the file.
- **Review Focus:** truncated bundle → Task 1 guard + Task 3 build; pre-upgrade inference → Task 2; normal-bundle regression → Task 3 badging/build; README → Task 3 grep. All four pinned.
- **Proportion:** plan ~130 lines for ~15 changed lines — justified by the rebuild/export runbook; no code bodies beyond the pinned one-liners.
