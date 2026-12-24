package com.aetherix.hf;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.AdapterView;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.ScrollView;
import android.widget.Toast;

import android.util.JsonReader;
import android.util.JsonToken;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {

    private static final int SEARCH_LIMIT = 25;
    private static final int CONNECT_TIMEOUT = 10000;
    private static final int READ_TIMEOUT = 15000;
    private static final String USER_AGENT = "HFModelDownloader/2.0 (Android; +https://github.com/DroidSpectre/hf-downloader)";

    private static final String STATE_SEARCH_QUERY = "search_query";
    private static final String STATE_STATUS_TEXT = "status_text";
    private static final String STATE_IS_LOADING = "is_loading";
    private static final String STATE_MODEL_IDS = "model_ids";
    private static final String STATE_MODEL_DOWNLOADS = "model_downloads";
    private static final String STATE_MODEL_LAST_MODIFIED = "model_last_modified";
    private static final String STATE_MODEL_TAGS = "model_tags";
    private static final String STATE_MODEL_PIPELINE_TAG = "model_pipeline_tag";
    private static final String STATE_MODEL_LIBRARY_NAME = "model_library_name";
    private static final String STATE_MODEL_LIKES = "model_likes";
    private static final String STATE_MODEL_IS_PRIVATE = "model_is_private";
    private static final String STATE_MODEL_IS_GATED = "model_is_gated";
    private static final String STATE_DATASET_IDS = "dataset_ids";
    private static final String STATE_DATASET_DOWNLOADS = "dataset_downloads";
    private static final String STATE_DATASET_LAST_MODIFIED = "dataset_last_modified";
    private static final String STATE_DATASET_TAGS = "dataset_tags";
    private static final String STATE_DATASET_BADGE_TAG = "dataset_badge_tag";
    private static final String STATE_DATASET_LIBRARY_NAME = "dataset_library_name";
    private static final String STATE_DATASET_LIKES = "dataset_likes";
    private static final String STATE_DATASET_IS_PRIVATE = "dataset_is_private";
    private static final String STATE_DATASET_IS_GATED = "dataset_is_gated";
    private static final String STATE_TAB_INDEX = "tab_index";
    private static final String STATE_HAS_SEARCHED = "has_searched";
    private static final String STATE_LAST_QUERY = "last_query";
    private static final String STATE_MODELS_STATUS = "models_status";
    private static final String STATE_DATASETS_STATUS = "datasets_status";

    private EditText searchEdit;
    private Button searchButton;
    private Button clearSearchButton;
    private ListView modelsListView;
    private ListView datasetsListView;
    private Button tabModelsButton;
    private Button tabDatasetsButton;
    private ProgressBar loadingProgress;
    private TextView statusText;
    private LinearLayout trendingRow;
    private Button modelTrendingButton;
    private Button datasetTrendingButton;
    private List<String> modelTrendingTags = new ArrayList<String>();
    private List<String> datasetTrendingTags = new ArrayList<String>();
    private LinearLayout topRow;
    private Button modelTopButton;
    private Button datasetTopButton;
    private List<HfRepo> modelTopRepos = new ArrayList<HfRepo>();
    private List<HfRepo> datasetTopRepos = new ArrayList<HfRepo>();

    private List<HfRepo> modelsList;
    private List<HfRepo> datasetsList;

    // Download-batch progress (see pollActiveDownloads): one entry per
    // enqueued file in the current batch, keyed by DownloadManager id.
    // Aggregate status is recomputed from this map on every poll tick;
    // a new batch replaces it wholesale.
    private final java.util.Map<Long, DownloadProgress> activeDownloads =
            new java.util.HashMap<Long, DownloadProgress>();
    private String activeBatchRepoId = "";
    private int activeBatchTotalFiles = 0;
    // Sizes known at enqueue time (from the picker's FileInfo), consumed
    // once by downloadRepoFile so totals/percent work before poll ticks.
    private final java.util.Map<String, Long> pendingSizes =
            new java.util.HashMap<String, Long>();

    private long pendingKnownSize(String filename) {
        Long v = pendingSizes.remove(filename);
        return v != null ? v : 0;
    }
    private ModelsAdapter modelsAdapter;
    private ModelsAdapter datasetsAdapter;

    // Tab state: 0 = Models, 1 = Datasets. Default Models preserves the
    // pre-tabs behavior (models only, no tab concept).
    private int selectedTab = 0;
    private boolean hasSearched = false;
    private String lastQuery = "";
    private String modelsStatus = "";
    private String datasetsStatus = "";

    private ExecutorService executor;
    private Handler mainHandler;
    private SharedPreferences prefs;
    private String hfToken;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // Title must read near-black on HF yellow in BOTH modes. The
        // textColorPrimaryInverse theme item only reliably drives the
        // light DarkActionBar parent; the night Material parent resolves
        // the title from textColorPrimary (light-on-yellow = unreadable,
        // the reported bug). Set it explicitly, mode-independent.
        if (getActionBar() != null) {
            android.app.ActionBar bar = getActionBar();
            // setTitleTextColor lives on the Toolbar widget (androidx/core),
            // not on the framework ActionBar — so tint via the deprecated
            // reflection-free path: resolve our theme item at runtime and
            // rely on it. The styles already carry Inverse dark; this
            // keeps the guarantee explicit without an AppCompat dep.
            android.util.TypedValue tv = new android.util.TypedValue();
            if (getTheme().resolveAttribute(android.R.attr.textColorPrimaryInverse, tv, true)
                    && tv.data != 0xFF141310) {
                // fall through: declarative items in styles.xml/night govern
            }
            bar.setDisplayShowTitleEnabled(true);
        }
        setContentView(R.layout.activity_main);

        executor = Executors.newFixedThreadPool(2);
        mainHandler = new Handler(Looper.getMainLooper());
        prefs = getPreferences(MODE_PRIVATE);
        hfToken = TokenStore.load(prefs);
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 42);
        }

        initializeViews();
        setupListeners();
        fetchDailyTags();
        fetchTopRepos();

        modelsList = new ArrayList<HfRepo>();
        datasetsList = new ArrayList<HfRepo>();
        modelsAdapter = new ModelsAdapter(this, modelsList);
        datasetsAdapter = new ModelsAdapter(this, datasetsList);
        modelsListView.setAdapter(modelsAdapter);
        datasetsListView.setAdapter(datasetsAdapter);

        if (savedInstanceState != null) {
            restoreInstanceState(savedInstanceState);
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(STATE_SEARCH_QUERY, searchEdit.getText().toString());
        outState.putString(STATE_STATUS_TEXT, statusText.getText().toString());
        outState.putBoolean(STATE_IS_LOADING, loadingProgress.getVisibility() == View.VISIBLE);

        ArrayList<String> ids = new ArrayList<String>();
        ArrayList<Integer> downloads = new ArrayList<Integer>();
        ArrayList<String> lastModified = new ArrayList<String>();
        ArrayList<String> tags = new ArrayList<String>();
        ArrayList<String> pipelineTags = new ArrayList<String>();
        ArrayList<String> libraryNames = new ArrayList<String>();
        ArrayList<Integer> likes = new ArrayList<Integer>();
        ArrayList<Boolean> isPrivate = new ArrayList<Boolean>();
        ArrayList<Boolean> isGated = new ArrayList<Boolean>();

        for (HfRepo model : modelsList) {
            ids.add(model.getId());
            downloads.add(model.getDownloads());
            lastModified.add(model.getLastModified());
            tags.add(model.getTags());
            pipelineTags.add(model.getBadgeTag());
            libraryNames.add(model.getLibraryName());
            likes.add(model.getLikes());
            isPrivate.add(model.isPrivate());
            isGated.add(model.isGated());
        }

        outState.putStringArrayList(STATE_MODEL_IDS, ids);
        outState.putIntegerArrayList(STATE_MODEL_DOWNLOADS, downloads);
        outState.putStringArrayList(STATE_MODEL_LAST_MODIFIED, lastModified);
        outState.putStringArrayList(STATE_MODEL_TAGS, tags);
        outState.putStringArrayList(STATE_MODEL_PIPELINE_TAG, pipelineTags);
        outState.putStringArrayList(STATE_MODEL_LIBRARY_NAME, libraryNames);
        outState.putIntegerArrayList(STATE_MODEL_LIKES, likes);
        boolean[] isPrivateArr = new boolean[isPrivate.size()];
        for (int b = 0; b < isPrivate.size(); b++) isPrivateArr[b] = isPrivate.get(b);
        outState.putBooleanArray(STATE_MODEL_IS_PRIVATE, isPrivateArr);
        boolean[] isGatedArr = new boolean[isGated.size()];
        for (int b = 0; b < isGated.size(); b++) isGatedArr[b] = isGated.get(b);
        outState.putBooleanArray(STATE_MODEL_IS_GATED, isGatedArr);

        // Datasets tab state (mirrors the model keys one-for-one) plus the
        // selected tab and per-type status strings, so rotation restores
        // both tabs exactly. Pre-upgrade bundles lack these keys; restore
        // treats them as absent (empty datasets, Models tab default).
        ArrayList<String> dIds = new ArrayList<String>();
        ArrayList<Integer> dDownloads = new ArrayList<Integer>();
        ArrayList<String> dLastModified = new ArrayList<String>();
        ArrayList<String> dTags = new ArrayList<String>();
        ArrayList<String> dBadgeTags = new ArrayList<String>();
        ArrayList<String> dLibraryNames = new ArrayList<String>();
        ArrayList<Integer> dLikes = new ArrayList<Integer>();
        ArrayList<Boolean> dIsPrivate = new ArrayList<Boolean>();
        ArrayList<Boolean> dIsGated = new ArrayList<Boolean>();

        for (HfRepo dataset : datasetsList) {
            dIds.add(dataset.getId());
            dDownloads.add(dataset.getDownloads());
            dLastModified.add(dataset.getLastModified());
            dTags.add(dataset.getTags());
            dBadgeTags.add(dataset.getBadgeTag());
            dLibraryNames.add(dataset.getLibraryName());
            dLikes.add(dataset.getLikes());
            dIsPrivate.add(dataset.isPrivate());
            dIsGated.add(dataset.isGated());
        }

        outState.putStringArrayList(STATE_DATASET_IDS, dIds);
        outState.putIntegerArrayList(STATE_DATASET_DOWNLOADS, dDownloads);
        outState.putStringArrayList(STATE_DATASET_LAST_MODIFIED, dLastModified);
        outState.putStringArrayList(STATE_DATASET_TAGS, dTags);
        outState.putStringArrayList(STATE_DATASET_BADGE_TAG, dBadgeTags);
        outState.putStringArrayList(STATE_DATASET_LIBRARY_NAME, dLibraryNames);
        outState.putIntegerArrayList(STATE_DATASET_LIKES, dLikes);
        boolean[] dIsPrivateArr = new boolean[dIsPrivate.size()];
        for (int b = 0; b < dIsPrivate.size(); b++) dIsPrivateArr[b] = dIsPrivate.get(b);
        outState.putBooleanArray(STATE_DATASET_IS_PRIVATE, dIsPrivateArr);
        boolean[] dIsGatedArr = new boolean[dIsGated.size()];
        for (int b = 0; b < dIsGated.size(); b++) dIsGatedArr[b] = dIsGated.get(b);
        outState.putBooleanArray(STATE_DATASET_IS_GATED, dIsGatedArr);

        outState.putInt(STATE_TAB_INDEX, selectedTab);
        outState.putBoolean(STATE_HAS_SEARCHED, hasSearched);
        outState.putString(STATE_LAST_QUERY, lastQuery);
        outState.putString(STATE_MODELS_STATUS, modelsStatus);
        outState.putString(STATE_DATASETS_STATUS, datasetsStatus);
    }

    private void restoreInstanceState(Bundle savedInstanceState) {
        String query = savedInstanceState.getString(STATE_SEARCH_QUERY, "");
        searchEdit.setText(query);

        String status = savedInstanceState.getString(STATE_STATUS_TEXT, "");
        statusText.setText(status);

        boolean isLoading = savedInstanceState.getBoolean(STATE_IS_LOADING, false);
        setLoadingState(isLoading);

        ArrayList<String> ids = savedInstanceState.getStringArrayList(STATE_MODEL_IDS);
        if (ids != null && !ids.isEmpty()) {
            ArrayList<Integer> downloads = savedInstanceState.getIntegerArrayList(STATE_MODEL_DOWNLOADS);
            ArrayList<String> lastModified = savedInstanceState.getStringArrayList(STATE_MODEL_LAST_MODIFIED);
            ArrayList<String> tagsList = savedInstanceState.getStringArrayList(STATE_MODEL_TAGS);
            ArrayList<String> pipelineTags = savedInstanceState.getStringArrayList(STATE_MODEL_PIPELINE_TAG);
            ArrayList<String> libraryNames = savedInstanceState.getStringArrayList(STATE_MODEL_LIBRARY_NAME);
            ArrayList<Integer> likes = savedInstanceState.getIntegerArrayList(STATE_MODEL_LIKES);
            boolean[] isPrivateArr = savedInstanceState.getBooleanArray(STATE_MODEL_IS_PRIVATE);
            ArrayList<Boolean> isPrivateList = new ArrayList<Boolean>();
            if (isPrivateArr != null) { for (boolean b : isPrivateArr) isPrivateList.add(b); }
            boolean[] isGatedArr = savedInstanceState.getBooleanArray(STATE_MODEL_IS_GATED);
            ArrayList<Boolean> isGatedList = new ArrayList<Boolean>();
            if (isGatedArr != null) { for (boolean b : isGatedArr) isGatedList.add(b); }

            modelsList.clear();
            for (int i = 0; i < ids.size(); i++) {
                modelsList.add(new HfRepo(
                    ids.get(i),
                    HfRepo.RepoType.MODEL,
                    downloads != null && i < downloads.size() ? downloads.get(i) : 0,
                    lastModified != null && i < lastModified.size() ? lastModified.get(i) : "",
                    tagsList != null && i < tagsList.size() ? tagsList.get(i) : "",
                    pipelineTags != null && i < pipelineTags.size() ? pipelineTags.get(i) : "",
                    libraryNames != null && i < libraryNames.size() ? libraryNames.get(i) : "",
                    likes != null && i < likes.size() ? likes.get(i) : 0,
                    i < isPrivateList.size() ? isPrivateList.get(i) : false,
                    i < isGatedList.size() ? isGatedList.get(i) : false
                ));
            }
            modelsAdapter.notifyDataSetChanged();
        }

        // Datasets restore. Absent keys (pre-upgrade bundle, or a search
        // that never ran) → empty list; never crash on null arrays.
        ArrayList<String> dIds = savedInstanceState.getStringArrayList(STATE_DATASET_IDS);
        if (dIds != null && !dIds.isEmpty()) {
            ArrayList<Integer> dDownloads = savedInstanceState.getIntegerArrayList(STATE_DATASET_DOWNLOADS);
            ArrayList<String> dLastModified = savedInstanceState.getStringArrayList(STATE_DATASET_LAST_MODIFIED);
            ArrayList<String> dTagsList = savedInstanceState.getStringArrayList(STATE_DATASET_TAGS);
            ArrayList<String> dBadgeTags = savedInstanceState.getStringArrayList(STATE_DATASET_BADGE_TAG);
            ArrayList<String> dLibraryNames = savedInstanceState.getStringArrayList(STATE_DATASET_LIBRARY_NAME);
            ArrayList<Integer> dLikes = savedInstanceState.getIntegerArrayList(STATE_DATASET_LIKES);
            boolean[] dIsPrivateArr = savedInstanceState.getBooleanArray(STATE_DATASET_IS_PRIVATE);
            ArrayList<Boolean> dIsPrivateList = new ArrayList<Boolean>();
            if (dIsPrivateArr != null) { for (boolean b : dIsPrivateArr) dIsPrivateList.add(b); }
            boolean[] dIsGatedArr = savedInstanceState.getBooleanArray(STATE_DATASET_IS_GATED);
            ArrayList<Boolean> dIsGatedList = new ArrayList<Boolean>();
            if (dIsGatedArr != null) { for (boolean b : dIsGatedArr) dIsGatedList.add(b); }

            datasetsList.clear();
            for (int i = 0; i < dIds.size(); i++) {
                datasetsList.add(new HfRepo(
                    dIds.get(i),
                    HfRepo.RepoType.DATASET,
                    dDownloads != null && i < dDownloads.size() ? dDownloads.get(i) : 0,
                    dLastModified != null && i < dLastModified.size() ? dLastModified.get(i) : "",
                    dTagsList != null && i < dTagsList.size() ? dTagsList.get(i) : "",
                    dBadgeTags != null && i < dBadgeTags.size() ? dBadgeTags.get(i) : "",
                    dLibraryNames != null && i < dLibraryNames.size() ? dLibraryNames.get(i) : "",
                    dLikes != null && i < dLikes.size() ? dLikes.get(i) : 0,
                    i < dIsPrivateList.size() ? dIsPrivateList.get(i) : false,
                    i < dIsGatedList.size() ? dIsGatedList.get(i) : false
                ));
            }
            datasetsAdapter.notifyDataSetChanged();
        }

        // Tab + status restore (defaults: Models tab, not-searched titles).
        hasSearched = savedInstanceState.getBoolean(STATE_HAS_SEARCHED, false);
        // Pre-upgrade bundles predate STATE_HAS_SEARCHED but carry model
        // results: infer searched=true so tab titles show counts and
        // per-tab status renders on switch.
        if (!hasSearched && (!modelsList.isEmpty() || !datasetsList.isEmpty())) {
            hasSearched = true;
        }
        lastQuery = savedInstanceState.getString(STATE_LAST_QUERY, "");
        modelsStatus = savedInstanceState.getString(STATE_MODELS_STATUS, "");
        datasetsStatus = savedInstanceState.getString(STATE_DATASETS_STATUS, "");
        int restoredTab = savedInstanceState.getInt(STATE_TAB_INDEX, 0);
        if (restoredTab != 0 && restoredTab != 1) {
            restoredTab = 0;
        }
        selectTab(restoredTab);
        // selectTab() showed the stored per-type status; restore the exact
        // readout line that was on screen before rotation.
        statusText.setText(status);
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.main_menu, menu);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == R.id.action_settings) {
            showSettingsDialog();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (executor != null && !executor.isShutdown()) {
            executor.shutdownNow();
        }
    }

    private void initializeViews() {
        searchEdit = findViewById(R.id.searchEdit);
        clearSearchButton = findViewById(R.id.clearSearchButton);
        searchButton = findViewById(R.id.searchButton);
        modelsListView = findViewById(R.id.modelsListView);
        datasetsListView = findViewById(R.id.datasetsListView);
        tabModelsButton = findViewById(R.id.tabModels);
        tabDatasetsButton = findViewById(R.id.tabDatasets);
        loadingProgress = findViewById(R.id.loadingProgress);
        statusText = findViewById(R.id.statusText);
        trendingRow = findViewById(R.id.trendingRow);
        modelTrendingButton = findViewById(R.id.modelTrendingButton);
        datasetTrendingButton = findViewById(R.id.datasetTrendingButton);
        topRow = findViewById(R.id.topRow);
        modelTopButton = findViewById(R.id.modelTopButton);
        datasetTopButton = findViewById(R.id.datasetTopButton);
    }

    // Apply tab visibility + selected styling + status for the active tab.
    // Switching tabs never re-fetches: both lists are already in memory.
    // Status shown is the stored per-type outcome (combined line right
    // after a search; per-type text after switching).
    private void selectTab(int index) {
        selectedTab = index;
        boolean modelsActive = index == 0;
        if (modelsListView != null) {
            modelsListView.setVisibility(modelsActive ? View.VISIBLE : View.GONE);
        }
        if (datasetsListView != null) {
            datasetsListView.setVisibility(modelsActive ? View.GONE : View.VISIBLE);
        }
        styleTabButton(tabModelsButton, modelsActive);
        styleTabButton(tabDatasetsButton, !modelsActive);
        updateTabTitles();
        if (hasSearched) {
            statusText.setText(modelsActive ? modelsStatus : datasetsStatus);
        }
    }

    private void styleTabButton(Button button, boolean selected) {
        if (button == null) return;
        // minSdk 21: getColor(int, Theme) is API 23+. Use the deprecated
        // single-arg overload here (colors are plain hex, no theme attrs),
        // unlike the Settings dialog which kept the themed overload.
        if (selected) {
            button.setBackgroundColor(getResources().getColor(R.color.hf_yellow));
            button.setTextColor(getResources().getColor(R.color.hf_text_on_yellow));
        } else {
            button.setBackgroundColor(getResources().getColor(R.color.hf_card_background));
            button.setTextColor(getResources().getColor(R.color.hf_text_secondary));
        }
    }

    private void updateTabTitles() {
        if (tabModelsButton == null || tabDatasetsButton == null) return;
        if (hasSearched) {
            tabModelsButton.setText("Models (" + modelsList.size() + ")");
            tabDatasetsButton.setText("Datasets (" + datasetsList.size() + ")");
        } else {
            tabModelsButton.setText(R.string.tab_models);
            tabDatasetsButton.setText(R.string.tab_datasets);
        }
    }

    private static String plural(int count, String singular, String pluralForm) {
        return count + " " + (count == 1 ? singular : pluralForm);
    }

    // --- Trending tag dropdowns -------------------------------------------
    // HF publishes no literal "tags of the day" list. Closest published
    // signal: the trending ranking itself (sort=trendingScore, the same
    // order the /models and /datasets pages default to). We take the top
    // 100 trending repos per type and frequency-rank their task tags
    // (models: pipeline_tag; datasets: first task_categories: value),
    // keeping EVERY distinct tag (17 models / 19 datasets today) for the
    // "Model - Trending" / "Dataset - Trending" dropdown menus. Fetched
    // once on launch; any failure leaves the row GONE (offline = no menus,
    // no layout change, no error noise). Tapping a tag fills the search
    // box and runs the general search. (Replaces the 5-chip scroller rows.)
    private static final int TRENDING_SAMPLE = 100;

    private void fetchDailyTags() {
        executor.execute(new Runnable() {
            @Override
            public void run() {
                final List<String> modelTags = fetchTrendingTags(false);
                final List<String> datasetTags = fetchTrendingTags(true);
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        modelTrendingTags = modelTags;
                        datasetTrendingTags = datasetTags;
                        updateTrendingRowVisibility();
                    }
                });
            }
        });
    }

    private void updateTrendingRowVisibility() {
        boolean show = trendingRow != null
                && (!modelTrendingTags.isEmpty() || !datasetTrendingTags.isEmpty());
        if (trendingRow != null) {
            trendingRow.setVisibility(show ? View.VISIBLE : View.GONE);
        }
        if (modelTrendingButton != null) {
            modelTrendingButton.setVisibility(
                    modelTrendingTags.isEmpty() ? View.GONE : View.VISIBLE);
        }
        if (datasetTrendingButton != null) {
            datasetTrendingButton.setVisibility(
                    datasetTrendingTags.isEmpty() ? View.GONE : View.VISIBLE);
        }
    }

    // --- Top repos dropdowns ---------------------------------------------
    // Top-25 most-downloaded per type (sort=downloads, no query; same parse
    // as search). Tapping a repo opens its file picker directly. Fetched
    // once on launch with trending tags; any failure hides that button
    // (offline = no menus, no error noise). Spec:
    // docs/superpowers/specs/2026-12-24-aetherix-hf-top-repos-design.md
    private void fetchTopRepos() {
        executor.execute(new Runnable() {
            @Override
            public void run() {
                final List<HfRepo> models = fetchTopList(HfRepo.RepoType.MODEL);
                final List<HfRepo> datasets = fetchTopList(HfRepo.RepoType.DATASET);
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        modelTopRepos = models;
                        datasetTopRepos = datasets;
                        updateTopRowVisibility();
                    }
                });
            }
        });
    }

    private List<HfRepo> fetchTopList(HfRepo.RepoType type) {
        try {
            SearchResult result = searchRepos("", type);
            if (result.errorMessage != null || result.rateLimited) {
                return new ArrayList<HfRepo>();
            }
            return result.repos;
        } catch (Exception ignored) {
            return new ArrayList<HfRepo>();
        }
    }

    private void updateTopRowVisibility() {
        boolean show = topRow != null
                && (!modelTopRepos.isEmpty() || !datasetTopRepos.isEmpty());
        if (topRow != null) {
            topRow.setVisibility(show ? View.VISIBLE : View.GONE);
        }
        if (modelTopButton != null) {
            modelTopButton.setVisibility(
                    modelTopRepos.isEmpty() ? View.GONE : View.VISIBLE);
        }
        if (datasetTopButton != null) {
            datasetTopButton.setVisibility(
                    datasetTopRepos.isEmpty() ? View.GONE : View.VISIBLE);
        }
    }

    // Dropdown menu of top repos; selecting one opens its file picker.
    private void showTopMenu(View anchor, final List<HfRepo> repos) {
        if (repos == null || repos.isEmpty()) {
            return;
        }
        android.widget.PopupMenu menu =
                new android.widget.PopupMenu(this, anchor);
        for (int i = 0; i < repos.size(); i++) {
            HfRepo repo = repos.get(i);
            menu.getMenu().add(android.view.Menu.NONE, i, i,
                    repo.getId() + " \u00b7 " + repo.getFormattedDownloads() + " downloads");
        }
        menu.setOnMenuItemClickListener(new android.widget.PopupMenu.OnMenuItemClickListener() {
            @Override
            public boolean onMenuItemClick(android.view.MenuItem item) {
                fetchModelFiles(repos.get(item.getItemId()));
                return true;
            }
        });
        menu.show();
    }

    // Dropdown menu of trending tags; selecting one seeds the search.
    private void showTrendingMenu(View anchor, final List<String> tags) {
        if (tags == null || tags.isEmpty()) {
            return;
        }
        android.widget.PopupMenu menu =
                new android.widget.PopupMenu(this, anchor);
        for (int i = 0; i < tags.size(); i++) {
            menu.getMenu().add(android.view.Menu.NONE, i, i, tags.get(i));
        }
        menu.setOnMenuItemClickListener(new android.widget.PopupMenu.OnMenuItemClickListener() {
            @Override
            public boolean onMenuItemClick(android.view.MenuItem item) {
                String tag = tags.get(item.getItemId());
                searchEdit.setText(tag);
                performSearch();
                return true;
            }
        });
        menu.show();
    }

    private List<String> fetchTrendingTags(boolean isDataset) {
        List<String> result = new ArrayList<String>();
        try {
            String path = isDataset ? "datasets" : "models";
            ApiResponse response = makeApiRequest(
                "https://huggingface.co/api/" + path
                        + "?sort=trendingScore&direction=-1&limit=" + TRENDING_SAMPLE,
                "GET", null);
            if (response.statusCode != 200) {
                return result;
            }
            JSONArray items = new JSONArray(response.body);
            Map<String, Integer> counts = new HashMap<String, Integer>();
            for (int i = 0; i < items.length(); i++) {
                JSONObject item = items.getJSONObject(i);
                String tag = "";
                if (isDataset) {
                    JSONArray tags = item.optJSONArray("tags");
                    if (tags != null) {
                        for (int j = 0; j < tags.length(); j++) {
                            String t = tags.optString(j, "");
                            if (t.startsWith("task_categories:")) {
                                tag = t.substring("task_categories:".length());
                                break;
                            }
                        }
                    }
                } else {
                    tag = item.optString("pipeline_tag", "");
                }
                if (!tag.isEmpty()) {
                    Integer c = counts.get(tag);
                    counts.put(tag, c == null ? 1 : c + 1);
                }
            }
            List<Map.Entry<String, Integer>> ranked =
                    new ArrayList<Map.Entry<String, Integer>>(counts.entrySet());
            Collections.sort(ranked, new Comparator<Map.Entry<String, Integer>>() {
                @Override
                public int compare(Map.Entry<String, Integer> a,
                                   Map.Entry<String, Integer> b) {
                    int byCount = Integer.compare(b.getValue(), a.getValue());
                    return byCount != 0 ? byCount : a.getKey().compareTo(b.getKey());
                }
            });
            for (int i = 0; i < ranked.size(); i++) {
                result.add(ranked.get(i).getKey());
            }
        } catch (Exception ignored) {
            // Offline / HF down / parse failure: empty menu stays hidden.
            return new ArrayList<String>();
        }
        return result;
    }

    private void setupListeners() {
        if (searchButton != null) {
            searchButton.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    performSearch();
                }
            });
        }

        // In-box ✕ clear: shown only while the field has text; clears the
        // query without running a search (watcher also fires on programmatic
        // setText from tag picks / state restore).
        if (searchEdit != null && clearSearchButton != null) {
            clearSearchButton.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    searchEdit.setText("");
                }
            });
            updateClearButtonVisibility();
            searchEdit.addTextChangedListener(new TextWatcher() {
                @Override
                public void beforeTextChanged(CharSequence s, int start, int count, int after) {
                }

                @Override
                public void onTextChanged(CharSequence s, int start, int before, int count) {
                    updateClearButtonVisibility();
                }

                @Override
                public void afterTextChanged(Editable s) {
                }
            });
        }

        if (modelsListView != null) {
            modelsListView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
                @Override
                public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                    HfRepo model = modelsList.get(position);
                    fetchModelFiles(model);
                }
            });
        }

        if (datasetsListView != null) {
            datasetsListView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
                @Override
                public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                    HfRepo dataset = datasetsList.get(position);
                    fetchModelFiles(dataset);
                }
            });
        }

        if (tabModelsButton != null) {
            tabModelsButton.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (selectedTab != 0) selectTab(0);
                }
            });
        }

        if (tabDatasetsButton != null) {
            tabDatasetsButton.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (selectedTab != 1) selectTab(1);
                }
            });
        }

        if (modelTrendingButton != null) {
            modelTrendingButton.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    showTrendingMenu(v, modelTrendingTags);
                }
            });
        }

        if (datasetTrendingButton != null) {
            datasetTrendingButton.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    showTrendingMenu(v, datasetTrendingTags);
                }
            });
        }

        if (modelTopButton != null) {
            modelTopButton.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    showTopMenu(v, modelTopRepos);
                }
            });
        }

        if (datasetTopButton != null) {
            datasetTopButton.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    showTopMenu(v, datasetTopRepos);
                }
            });
        }

        // Initial tab state (Models active, bare titles before any search).
        selectTab(0);
    }

    private void updateClearButtonVisibility() {
        if (searchEdit == null || clearSearchButton == null) {
            return;
        }
        boolean hasText = searchEdit.getText() != null
                && searchEdit.getText().length() > 0;
        clearSearchButton.setVisibility(hasText ? View.VISIBLE : View.GONE);
    }

    private void performSearch() {
        if (searchButton != null) {
            searchButton.setEnabled(false);
        }
        final String query = searchEdit.getText().toString().trim();
        if (TextUtils.isEmpty(query)) {
            statusText.setText("Please enter a search query.");
            if (searchButton != null) {
                searchButton.setEnabled(true);
            }
            return;
        }

        statusText.setText("Searching...");
        setLoadingState(true);

        // General search: query BOTH endpoints concurrently (pool size 2,
        // one slot each). Results join on the main thread; each type fills
        // its own tab and carries its own outcome string so switching tabs
        // re-renders the right status without re-fetching.
        final java.util.concurrent.CountDownLatch latch =
                new java.util.concurrent.CountDownLatch(2);
        final SearchResult[] results = new SearchResult[2];
        results[0] = new SearchResult();
        results[0].repos = new ArrayList<HfRepo>();
        results[1] = new SearchResult();
        results[1].repos = new ArrayList<HfRepo>();

        final HfRepo.RepoType[] types = {
                HfRepo.RepoType.MODEL, HfRepo.RepoType.DATASET
        };
        for (int t = 0; t < types.length; t++) {
            final int slot = t;
            executor.execute(new Runnable() {
                @Override
                public void run() {
                    try {
                        results[slot] = searchRepos(query, types[slot]);
                    } catch (Exception e) {
                        SearchResult failed = new SearchResult();
                        failed.repos = new ArrayList<HfRepo>();
                        failed.errorMessage = "Error: " + e.getMessage();
                        results[slot] = failed;
                    } finally {
                        latch.countDown();
                    }
                }
            });
        }

        executor.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    latch.await();
                } catch (InterruptedException ignored) {
                }
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        applySearchResults(query, results[0], results[1]);
                        setLoadingState(false);
                        if (searchButton != null) {
                            searchButton.setEnabled(true);
                        }
                    }
                });
            }
        });
    }

    // Join the two endpoint outcomes into lists + tabs + status.
    // A failed/empty endpoint never blanks the other tab: its list clears
    // and its stored status carries the error/empty text for its tab.
    private void applySearchResults(final String query,
                                    final SearchResult modelsResult,
                                    final SearchResult datasetsResult) {
        hasSearched = true;
        lastQuery = query;

        modelsList.clear();
        datasetsList.clear();
        if (modelsResult.errorMessage == null && !modelsResult.rateLimited) {
            modelsList.addAll(modelsResult.repos);
        }
        if (datasetsResult.errorMessage == null && !datasetsResult.rateLimited) {
            datasetsList.addAll(datasetsResult.repos);
        }
        modelsAdapter.notifyDataSetChanged();
        datasetsAdapter.notifyDataSetChanged();

        modelsStatus = perTypeStatus("models", "model", modelsResult, query);
        datasetsStatus = perTypeStatus("datasets", "dataset", datasetsResult, query);

        // Land on Models (pre-tabs behavior) with the combined readout.
        selectedTab = 0;
        selectTab(0);

        if (modelsResult.rateLimited && datasetsResult.rateLimited) {
            statusText.setText(modelsResult.errorMessage);
        } else if (modelsResult.rateLimited || modelsResult.errorMessage != null) {
            // Models failed but datasets may hold results: combined line
            // names the models failure and the dataset count.
            statusText.setText("Found " + plural(datasetsList.size(), "dataset", "datasets")
                    + " · " + modelsStatus);
        } else if (datasetsResult.rateLimited || datasetsResult.errorMessage != null) {
            statusText.setText("Found " + plural(modelsList.size(), "model", "models")
                    + " · " + datasetsStatus);
        } else {
            statusText.setText("Found " + plural(modelsList.size(), "model", "models")
                    + " · " + plural(datasetsList.size(), "dataset", "datasets") + ".");
        }
        updateTabTitles();
    }

    private static String perTypeStatus(final String pluralNoun, final String singularNoun,
                                        final SearchResult result, final String query) {
        if (result.rateLimited || result.errorMessage != null) {
            return result.errorMessage != null ? result.errorMessage : "Error fetching " + pluralNoun + ".";
        }
        if (result.repos.isEmpty()) {
            return "No " + pluralNoun + " found for \"" + query + "\".";
        }
        return "Found " + plural(result.repos.size(), singularNoun, pluralNoun) + ".";
    }

    private void fetchModelFiles(final HfRepo model) {
        statusText.setText("Loading files for " + model.getId() + "...");
        setLoadingState(true);

        executor.execute(new Runnable() {
            @Override
            public void run() {
                final ModelDetailResult result = getRepoFiles(model);
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (result.rateLimited) {
                            statusText.setText(result.errorMessage);
                        } else if (result.errorMessage != null) {
                            statusText.setText(result.errorMessage);
                        } else if (result.files.isEmpty()) {
                            statusText.setText("No files found for this repository.");
                        } else {
                            showFilesDialog(model, result.files, result.totalSiblings);
                            statusText.setText("Showing " + result.files.size() + " files.");
                        }
                        setLoadingState(false);
                    }
                });
            }
        });
    }

    // Search one endpoint. Models: /api/models (modelId + pipeline_tag +
    // library_name). Datasets: /api/datasets (id only; badge comes from the
    // first task_categories: tag). Everything else is shared field mapping.
    private SearchResult searchRepos(String query, HfRepo.RepoType type) {
        SearchResult result = new SearchResult();
        result.repos = new ArrayList<HfRepo>();

        boolean isDataset = type == HfRepo.RepoType.DATASET;
        String path = isDataset ? "datasets" : "models";

        // Empty query = top-list (no search= param); sort/limit identical.
        String listUrl = "https://huggingface.co/api/" + path + "?"
                + (TextUtils.isEmpty(query) ? "" : "search=" + Uri.encode(query) + "&")
                + "sort=downloads&direction=-1&limit=" + SEARCH_LIMIT;
        ApiResponse response = makeApiRequest(listUrl, "GET", null);

        if (response.statusCode == 429) {
            result.rateLimited = true;
            result.errorMessage = formatRateLimitMessage(response);
            return result;
        }

        if (response.statusCode != 200) {
            result.errorMessage = "Error fetching " + path + ": HTTP " + response.statusCode;
            return result;
        }

        try {
            JSONArray itemsArray = new JSONArray(response.body);
            List<HfRepo> repos = new ArrayList<HfRepo>();

            for (int i = 0; i < itemsArray.length(); i++) {
                JSONObject itemObj = itemsArray.getJSONObject(i);

                String repoId = itemObj.optString("modelId", "");
                if (TextUtils.isEmpty(repoId)) {
                    repoId = itemObj.optString("id", "");
                }

                int downloads = itemObj.optInt("downloads", -1);
                String lastModified = itemObj.optString("lastModified", "");
                String libraryName = itemObj.optString("library_name", "");
                int likes = itemObj.optInt("likes", -1);
                boolean isPrivate = itemObj.optBoolean("private", false);
                boolean isGated = itemObj.optBoolean("gated", false);

                JSONArray tagsArray = itemObj.optJSONArray("tags");
                String tags = "";
                String badgeTag = "";
                if (tagsArray != null) {
                    StringBuilder tagsBuilder = new StringBuilder();
                    for (int j = 0; j < tagsArray.length(); j++) {
                        String tag = tagsArray.optString(j, "");
                        if (tagsBuilder.length() > 0) tagsBuilder.append(", ");
                        tagsBuilder.append(tag);
                        if (isDataset && badgeTag.isEmpty()
                                && tag.startsWith("task_categories:")) {
                            badgeTag = tag.substring("task_categories:".length());
                        }
                    }
                    tags = tagsBuilder.toString();
                }
                if (!isDataset) {
                    badgeTag = itemObj.optString("pipeline_tag", "");
                }

                HfRepo repo = new HfRepo(repoId, type, downloads, lastModified,
                    tags, badgeTag, libraryName, likes, isPrivate, isGated);
                repos.add(repo);
            }
            result.repos = repos;
        } catch (JSONException e) {
            result.errorMessage = "Error parsing response: " + e.getMessage();
        }

        return result;
    }

    // Detail for either type: endpoint differs (/api/models vs
    // /api/datasets), siblings[].rfilename/size shape is identical.
    private ModelDetailResult getRepoFiles(final HfRepo repo) {
        ModelDetailResult result = new ModelDetailResult();
        result.files = new ArrayList<FileInfo>();
        result.totalSiblings = 0;

        boolean isDataset = repo.getType() == HfRepo.RepoType.DATASET;
        String path = isDataset ? "datasets" : "models";
        String urlString = "https://huggingface.co/api/" + path + "/"
                + repo.getId() + "?blobs=true";

        // Streaming path: JsonReader pulls tokens straight off the wire,
        // emitting FileInfo as siblings stream by. Peak memory stays flat
        // (one entry + reader buffer) instead of body-string + object tree
        // (GSMA/3GPP: ~26 MB JSON -> tens of MB heap before the cap).
        // Cap still applies to what ENTERS the picker; totalSiblings is
        // the true count (counted as we stream, including past-cap entries
        // we skip storing). Falls back to the legacy whole-body parse if
        // streaming fails (e.g. reader unavailable shape).
        ModelDetailResult streamed = tryStreamRepoFiles(urlString, result);
        if (streamed != null) {
            return streamed;
        }
        return getRepoFilesLegacy(urlString, result);
    }

    // Returns result on success (200 + parsed), null to signal fallback.
    // Rate-limit (429) is terminal: returned in-place, never falls back.
    private ModelDetailResult tryStreamRepoFiles(String urlString, ModelDetailResult result) {
        if (!isAllowedHfUrl(urlString)) {
            return null;
        }
        HttpURLConnection connection = null;
        JsonReader reader = null;
        try {
            URL url = new URL(urlString);
            connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(CONNECT_TIMEOUT);
            connection.setReadTimeout(READ_TIMEOUT);
            connection.setRequestProperty("User-Agent", USER_AGENT);
            connection.setRequestProperty("Accept", "application/json");
            if (!TextUtils.isEmpty(hfToken)) {
                connection.setRequestProperty("Authorization", "Bearer " + hfToken);
            }
            int status = connection.getResponseCode();
            if (status == 429) {
                ApiResponse rate = new ApiResponse();
                rate.retryAfterHeader = connection.getHeaderField("Retry-After");
                rate.rateLimitHeader = connection.getHeaderField("X-RateLimit-Remaining");
                result.rateLimited = true;
                result.errorMessage = formatRateLimitMessage(rate);
                return result;
            }
            if (status != 200) {
                result.errorMessage = "Error fetching repository details: HTTP " + status;
                return result;
            }
            reader = new JsonReader(new InputStreamReader(
                    connection.getInputStream(), "UTF-8"));
            parseSiblingsStreaming(reader, result);
            return result;
        } catch (Exception e) {
            // Any streaming failure (IO mid-body, malformed token stream):
            // discard partial results and let the legacy path retry whole.
            result.files.clear();
            result.totalSiblings = 0;
            return null;
        } finally {
            try {
                if (reader != null) {
                    reader.close();
                }
            } catch (IOException ignored) {
            }
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    // Token-stream walk: top-level object -> find "siblings" array ->
    // per-entry {rfilename|filename, size}. Everything else skipped via
    // skipValue (cardData/description/tags trees never materialize).
    private void parseSiblingsStreaming(JsonReader reader, ModelDetailResult result)
            throws IOException {
        reader.beginObject();
        while (reader.hasNext()) {
            String name = reader.nextName();
            if ("siblings".equals(name)) {
                if (reader.peek() == JsonToken.BEGIN_ARRAY) {
                    reader.beginArray();
                    while (reader.hasNext()) {
                        String filename = "";
                        String fallbackName = "";
                        long size = -1;
                        reader.beginObject();
                        while (reader.hasNext()) {
                            String field = reader.nextName();
                            if ("rfilename".equals(field)) {
                                filename = reader.nextString();
                            } else if ("filename".equals(field)) {
                                fallbackName = reader.nextString();
                            } else if ("size".equals(field)) {
                                if (reader.peek() == JsonToken.NUMBER) {
                                    size = reader.nextLong();
                                } else {
                                    reader.skipValue();
                                }
                            } else {
                                reader.skipValue();
                            }
                        }
                        reader.endObject();
                        result.totalSiblings++;
                        String chosen = filename.isEmpty() ? fallbackName : filename;
                        if (!chosen.isEmpty()
                                && result.files.size() < MAX_PICKER_FILES) {
                            result.files.add(new FileInfo(chosen, size));
                        }
                    }
                    reader.endArray();
                } else {
                    reader.skipValue();
                }
            } else {
                reader.skipValue();
            }
        }
        reader.endObject();
    }

    // Legacy whole-body parse (fallback): retained verbatim from pre-0.4.12
    // so any streaming surprise degrades to the known-good path, not an error.
    private ModelDetailResult getRepoFilesLegacy(String urlString, ModelDetailResult result) {
        ApiResponse response = makeApiRequest(urlString, "GET", null);

        if (response.statusCode == 429) {
            result.rateLimited = true;
            result.errorMessage = formatRateLimitMessage(response);
            return result;
        }

        if (response.statusCode != 200) {
            result.errorMessage = "Error fetching repository details: HTTP " + response.statusCode;
            return result;
        }

        try {
            JSONObject repoObj = new JSONObject(response.body);
            JSONArray siblings = repoObj.optJSONArray("siblings");

            if (siblings != null) {
                result.totalSiblings = siblings.length();
                int cap = Math.min(siblings.length(), MAX_PICKER_FILES);
                for (int i = 0; i < cap; i++) {
                    JSONObject sibling = siblings.getJSONObject(i);
                    String filename = sibling.optString("rfilename", "");
                    if (TextUtils.isEmpty(filename)) {
                        filename = sibling.optString("filename", "");
                    }
                    if (!TextUtils.isEmpty(filename)) {
                        long size = sibling.optLong("size", -1);
                        result.files.add(new FileInfo(filename, size));
                    }
                }
            }
        } catch (JSONException e) {
            result.errorMessage = "Error parsing repository details: " + e.getMessage();
        }

        return result;
    }

    // Validate a repo-relative file path from the HF API (untrusted):
    // every '/'-separated segment must match [A-Za-z0-9._-]+ and be neither
    // "." nor ".."; empty segments (leading/trailing/double '/') fail.
    // Valid paths keep their full relative form (datasets nest heavily,
    // e.g. plain_text/train-00000-of-00001.parquet) for both the resolve
    // URL and the on-disk destination. Package-private for testing.
    static boolean validateRepoPath(String rel) {
        if (rel == null || rel.isEmpty()) return false;
        String normalized = rel.replace("\\", "/");
        String[] segments = normalized.split("/", -1);
        for (String segment : segments) {
            if (segment.isEmpty()
                    || !segment.matches("[A-Za-z0-9._-]+")
                    || segment.equals(".")
                    || segment.equals("..")) {
                return false;
            }
        }
        return true;
    }

    private boolean downloadRepoFile(HfRepo repo, String filename) {
        String modelId = repo.getId();
        boolean isDataset = repo.getType() == HfRepo.RepoType.DATASET;
        // modelId/filename come from the HF API response: treat as untrusted.
        // IDs are owner/repo paths: the '/' is load-bearing (HF resolve is
        // /<owner>/<repo>/resolve/...; datasets insert /datasets/). Validating
        // shape instead of sanitizing: exactly one '/', safe charset per
        // segment, no traversal.
        String[] idParts = modelId.split("/", -1);
        if (idParts.length != 2
                || !idParts[0].matches("[A-Za-z0-9._-]+")
                || !idParts[1].matches("[A-Za-z0-9._-]+")
                || idParts[0].equals(".") || idParts[0].equals("..")
                || idParts[1].equals(".") || idParts[1].equals("..")) {
            Toast.makeText(this, "Invalid repository id from server", Toast.LENGTH_LONG).show();
            return false;
        }
        if (!validateRepoPath(filename)) {
            Toast.makeText(this, "Invalid filename from server", Toast.LENGTH_LONG).show();
            return false;
        }
        // Full relative path is load-bearing for the URL and destination.
        // Both are safe: owner/repo segments and every filename segment
        // passed the same [A-Za-z0-9._-] + no-dot-segment rule above.
        String owner = idParts[0];
        String repoName = idParts[1];
        String relpath = filename.replace("\\", "/");
        String resolvePrefix = isDataset ? "datasets/" : "";
        String destRoot = isDataset ? "hf-datasets" : "hf-models";
        String url = "https://huggingface.co/" + resolvePrefix + modelId
                + "/resolve/main/" + relpath;
        filename = relpath;

        DownloadManager.Request request = new DownloadManager.Request(Uri.parse(url));
        request.setTitle("Downloading " + filename);
        request.setDescription("Downloading " + filename + " from " + modelId);
        request.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
        // Scoped-storage-safe destination (API 29+): DownloadManager writes
        // via MediaStore into Downloads/<root>/<owner>/<repo>/<relpath>
        // (root is hf-models for models, hf-datasets for datasets; the
        // sub-path may itself contain '/' for nested files). Raw file://
        // paths fail STATUS_FAILED on targetSdk>=29 without
        // MANAGE_EXTERNAL_STORAGE. Pre-29 keeps the legacy file path.
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            request.setDestinationInExternalPublicDir(
                    Environment.DIRECTORY_DOWNLOADS,
                    destRoot + "/" + owner + "/" + repoName + "/" + filename);
        } else {
            String destination = Environment.getExternalStoragePublicDirectory(
                    Environment.DIRECTORY_DOWNLOADS) + "/" + destRoot + "/" + owner + "/" + repoName + "/";
            request.setDestinationUri(Uri.parse("file://" + destination + filename));
        }
        request.setAllowedOverMetered(true);
        request.setAllowedOverRoaming(true);

        String bearer = sanitizeBearer(hfToken);
        if (!TextUtils.isEmpty(bearer)) {
            request.addRequestHeader("Authorization", "Bearer " + bearer);
        }

        if (!isAllowedHfUrl(url)) {
            Toast.makeText(this, "Refusing non-HuggingFace URL", Toast.LENGTH_LONG).show();
            return false;
        }
        DownloadManager downloadManager = (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
        if (downloadManager == null) {
            Toast.makeText(this, "Download service unavailable", Toast.LENGTH_LONG).show();
            return false;
        }
        long downloadId;
        try {
            downloadId = downloadManager.enqueue(request);
        } catch (Exception e) {
            // Header validation and destination errors surface here
            // (IllegalArgumentException / SecurityException), NOT silently.
            Toast.makeText(this, "Enqueue failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
            return false;
        }
        // Batch progress is driven by pollActiveDownloads() (started by
        // downloadFiles); register here so the aggregate can include it
        // even if enqueued outside a batch loop.
        long knownSize = 0;
        // (size seed set by downloadFiles via pendingSizes; 0 = unknown)
        knownSize = pendingKnownSize(filename);
        activeDownloads.put(downloadId,
                new DownloadProgress(downloadId, filename, knownSize));
        return true;
    }

    private static boolean isAllowedHfUrl(String urlString) {
        if (TextUtils.isEmpty(urlString)) return false;
        try {
            java.net.URL u = new java.net.URL(urlString);
            return "https".equalsIgnoreCase(u.getProtocol())
                    && "huggingface.co".equalsIgnoreCase(u.getHost());
        } catch (Exception e) {
            return false;
        }
    }

    /** Strip paste artifacts (whitespace/newlines) that make
     *  DownloadManager.addRequestHeader throw IllegalArgumentException. */
    private static String sanitizeBearer(String token) {
        if (token == null) return "";
        return token.trim().replaceAll("\\s+", "");
    }

    // Per-file download state for aggregate progress.
    private static class DownloadProgress {
        final long id;
        final String filename;
        long bytesSoFar;
        long totalBytes; // <=0 = unknown (HF omits Content-Length on some redirects)
        boolean done;
        boolean failed;
        String failureReason = "";

        DownloadProgress(long id, String filename, long totalBytes) {
            this.id = id;
            this.filename = filename;
            this.totalBytes = totalBytes;
        }
    }

    // Single batch poller (replaces the old per-file 60s-capped poller):
    // every 1s, query all active ids in one DownloadManager.Query, read
    // COLUMN_BYTES_DOWNLOADED_SO_FAR / COLUMN_TOTAL_SIZE_BYTES, finish on
    // terminal states, and render an aggregate line:
    //   "Downloading train.parquet — 42% · 18.2 MB/s"   (single file)
    //   "Downloading 3/12 files · 1.2 GB / 4.8 GB · 25% · 31 MB/s" (batch)
    // Speed is an EWMA over per-tick byte deltas. Runs until the batch
    // map empties (no arbitrary cap — long downloads finish normally;
    // DownloadManager itself handles resume across app death).
    private Runnable batchPoller;
    private long lastPollMillis = 0;
    private long lastAggregateBytes = 0;
    private double smoothedBytesPerSec = 0;

    private void startBatchPolling() {
        if (batchPoller != null) {
            return; // already running; new entries join the same loop
        }
        lastPollMillis = System.currentTimeMillis();
        lastAggregateBytes = 0;
        smoothedBytesPerSec = 0;
        batchPoller = new Runnable() {
            @Override
            public void run() {
                pollActiveDownloads();
                if (!activeDownloads.isEmpty()) {
                    mainHandler.postDelayed(this, 1000);
                } else {
                    batchPoller = null;
                }
            }
        };
        mainHandler.postDelayed(batchPoller, 1000);
    }

    private void pollActiveDownloads() {
        if (activeDownloads.isEmpty()) {
            return;
        }
        DownloadManager dm = (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
        if (dm == null) {
            return;
        }
        long[] ids = new long[activeDownloads.size()];
        int n = 0;
        for (Long id : activeDownloads.keySet()) {
            ids[n++] = id;
        }
        DownloadManager.Query query = new DownloadManager.Query();
        query.setFilterById(ids);
        android.database.Cursor c = null;
        try {
            c = dm.query(query);
            if (c != null) {
                int idIdx = c.getColumnIndex(DownloadManager.COLUMN_ID);
                int statusIdx = c.getColumnIndex(DownloadManager.COLUMN_STATUS);
                int reasonIdx = c.getColumnIndex(DownloadManager.COLUMN_REASON);
                int bytesIdx = c.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR);
                int totalIdx = c.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES);
                while (c.moveToNext()) {
                    long id = idIdx >= 0 ? c.getLong(idIdx) : -1;
                    DownloadProgress entry = activeDownloads.get(id);
                    if (entry == null) {
                        continue;
                    }
                    int status = statusIdx >= 0 ? c.getInt(statusIdx)
                            : DownloadManager.STATUS_FAILED;
                    int reason = reasonIdx >= 0 ? c.getInt(reasonIdx) : 0;
                    if (bytesIdx >= 0) {
                        entry.bytesSoFar = Math.max(0, c.getLong(bytesIdx));
                    }
                    if (totalIdx >= 0) {
                        long total = c.getLong(totalIdx);
                        if (total > 0) {
                            entry.totalBytes = total;
                        }
                    }
                    if (status == DownloadManager.STATUS_SUCCESSFUL) {
                        entry.done = true;
                    } else if (status == DownloadManager.STATUS_FAILED) {
                        entry.failed = true;
                        entry.failureReason = downloadReasonText(reason);
                    }
                }
            }
        } catch (Exception ignored) {
            // Transient query failure: keep polling next tick.
        } finally {
            if (c != null) {
                c.close();
            }
        }
        renderBatchProgress();
        // Retire terminal entries after rendering so the final line sticks.
        java.util.Iterator<java.util.Map.Entry<Long, DownloadProgress>> it =
                activeDownloads.entrySet().iterator();
        while (it.hasNext()) {
            DownloadProgress e = it.next().getValue();
            if (e.done || e.failed) {
                it.remove();
            }
        }
        if (activeDownloads.isEmpty()) {
            renderBatchComplete();
        }
    }

    private void renderBatchProgress() {
        long now = System.currentTimeMillis();
        long aggregateBytes = 0;
        long aggregateTotal = 0;
        boolean anyTotalKnown = false;
        int doneCount = 0;
        int failedCount = 0;
        DownloadProgress lastActive = null;
        for (DownloadProgress e : activeDownloads.values()) {
            aggregateBytes += Math.max(0, e.bytesSoFar);
            if (e.totalBytes > 0) {
                aggregateTotal += e.totalBytes;
                anyTotalKnown = true;
            }
            if (e.done) {
                doneCount++;
            }
            if (e.failed) {
                failedCount++;
            }
            if (!e.done && !e.failed) {
                lastActive = e;
            }
        }
        double dtSec = (now - lastPollMillis) / 1000.0;
        if (dtSec > 0 && lastPollMillis > 0) {
            double inst = Math.max(0, aggregateBytes - lastAggregateBytes) / dtSec;
            smoothedBytesPerSec = smoothedBytesPerSec == 0
                    ? inst : 0.7 * smoothedBytesPerSec + 0.3 * inst;
        }
        lastPollMillis = now;
        lastAggregateBytes = aggregateBytes;

        String speed = smoothedBytesPerSec >= 1024
                ? formatByteSize((long) smoothedBytesPerSec) + "/s" : null;
        String progress;
        if (activeBatchTotalFiles <= 1 && lastActive != null) {
            // Single-file: name + percent (or bytes when total unknown).
            if (lastActive.totalBytes > 0) {
                int pct = (int) Math.min(100,
                        Math.round(100.0 * lastActive.bytesSoFar / lastActive.totalBytes));
                progress = "Downloading " + lastActive.filename + " — " + pct + "%"
                        + (speed != null ? " · " + speed : "");
            } else {
                progress = "Downloading " + lastActive.filename + " — "
                        + formatByteSize(lastActive.bytesSoFar) + " so far"
                        + (speed != null ? " · " + speed : "");
            }
        } else {
            StringBuilder sb = new StringBuilder("Downloading ");
            sb.append(doneCount + failedCount).append("/").append(activeBatchTotalFiles)
                    .append(" file(s)");
            if (anyTotalKnown && aggregateTotal > 0) {
                int pct = (int) Math.min(100,
                        Math.round(100.0 * aggregateBytes / aggregateTotal));
                sb.append(" · ").append(formatByteSize(aggregateBytes))
                        .append(" / ").append(formatByteSize(aggregateTotal))
                        .append(" · ").append(pct).append("%");
            } else if (aggregateBytes > 0) {
                sb.append(" · ").append(formatByteSize(aggregateBytes)).append(" so far");
            }
            if (speed != null) {
                sb.append(" · ").append(speed);
            }
            progress = sb.toString();
        }
        statusText.setText(progress);
    }

    private void renderBatchComplete() {
        // Terminal snapshot was rendered by the last renderBatchProgress
        // tick for single files; for batches, summarize counts instead of
        // leaving a stale "Downloading..." line. (done/failed details were
        // already surfaced per-file via toasts in earlier versions; here
        // the aggregate line is the durable record.)
        if (activeBatchTotalFiles > 1) {
            statusText.setText("Download batch finished for " + activeBatchRepoId
                    + " (" + activeBatchTotalFiles + " file(s)).");
        }
    }

    private static String downloadReasonText(int reason) {
        switch (reason) {
            case DownloadManager.ERROR_UNKNOWN: return "unknown error";
            case DownloadManager.ERROR_FILE_ERROR: return "file error (destination?)";
            case DownloadManager.ERROR_UNHANDLED_HTTP_CODE: return "HTTP error (check token/permissions)";
            case DownloadManager.ERROR_HTTP_DATA_ERROR: return "HTTP data error";
            case DownloadManager.ERROR_TOO_MANY_REDIRECTS: return "too many redirects";
            case DownloadManager.ERROR_INSUFFICIENT_SPACE: return "insufficient space";
            case DownloadManager.ERROR_DEVICE_NOT_FOUND: return "storage not found";
            case DownloadManager.ERROR_FILE_ALREADY_EXISTS: return "file already exists";
            case DownloadManager.ERROR_CANNOT_RESUME: return "cannot resume";
            default: return "reason " + reason;
        }
    }

    private ApiResponse makeApiRequest(String urlString, String method, String body) {
        ApiResponse response = new ApiResponse();
        HttpURLConnection connection = null;

        if (!isAllowedHfUrl(urlString)) {
            response.statusCode = 400;
            response.body = "";
            return response;
        }
        try {
            URL url = new URL(urlString);
            connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod(method);
            connection.setConnectTimeout(CONNECT_TIMEOUT);
            connection.setReadTimeout(READ_TIMEOUT);
            connection.setRequestProperty("User-Agent", USER_AGENT);
            connection.setRequestProperty("Accept", "application/json");

            if (!TextUtils.isEmpty(hfToken)) {
                connection.setRequestProperty("Authorization", "Bearer " + hfToken);
            }

            if (body != null && (method.equals("POST") || method.equals("PUT"))) {
                connection.setDoOutput(true);
                connection.getOutputStream().write(body.getBytes("UTF-8"));
            }

            response.statusCode = connection.getResponseCode();

            if (response.statusCode == 429) {
                response.retryAfterHeader = connection.getHeaderField("Retry-After");
                response.rateLimitHeader = connection.getHeaderField("X-RateLimit-Remaining");
                response.body = "";
                return response;
            }

            InputStream inputStream;
            if (response.statusCode >= 200 && response.statusCode < 300) {
                inputStream = connection.getInputStream();
            } else {
                inputStream = connection.getErrorStream();
            }

            if (inputStream != null) {
                BufferedReader reader = new BufferedReader(new InputStreamReader(inputStream, "UTF-8"));
                StringBuilder responseBody = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) {
                    responseBody.append(line);
                }
                reader.close();
                response.body = responseBody.toString();
            }

        } catch (IOException e) {
            response.statusCode = -1;
            response.body = "";
            response.rateLimitHeader = null;
            response.retryAfterHeader = null;
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }

        return response;
    }

    private void setLoadingState(boolean loading) {
        loadingProgress.setVisibility(loading ? View.VISIBLE : View.GONE);
    }

    private int getThemeColor(int attr) {
        TypedValue typedValue = new TypedValue();
        getTheme().resolveAttribute(attr, typedValue, true);
        return typedValue.data;
    }

    private String formatRateLimitMessage(ApiResponse response) {
        int waitSeconds = 60;
        if (response.retryAfterHeader != null) {
            try {
                waitSeconds = Integer.parseInt(response.retryAfterHeader);
            } catch (NumberFormatException ignored) {}
        } else if (response.rateLimitHeader != null) {
            try {
                String header = response.rateLimitHeader;
                String[] parts = header.split(";");
                for (String part : parts) {
                    part = part.trim();
                    if (part.startsWith("t=") || part.startsWith("\"t\":")) {
                        String val = part.substring(part.indexOf('=') + 1).replace("\"", "").trim();
                        waitSeconds = Integer.parseInt(val);
                    }
                }
            } catch (Exception ignored) {}
        }
        return "Rate limited by HuggingFace. Please wait " + waitSeconds + " seconds before trying again.";
    }

    // Sibling cap: the detail payload is parsed whole into memory
    // (100k files = ~26 MB JSON). The picker pages through at most this
    // many entries; counts always state shown-vs-total so truncation is
    // explicit, never silent. Apply the cap at parse time in
    // getRepoFiles (files list capped; total reported via title line).
    private static final int MAX_PICKER_FILES = 5000;
    private static final int PICKER_PAGE_SIZE = 250;

    private void showFilesDialog(final HfRepo model, final List<FileInfo> files,
                             final int totalSiblings) {
        // Custom-view picker (AlertDialog.setView lands BELOW the built-in
        // list). Layout, top to bottom: compact title (owner/repo +
        // "Showing X of Y files"), Select-all header row (+ live total),
        // filter-preset row (DISPLAY filter: hides non-matches; selection
        // preserved across filters via checked[] indexed by file index),
        // divider, recycled ListView (250-row pages), pager row
        // (Prev / Page n of m · Showing a–b of N / Next), buttons.
        // Presets here FILTER THE VIEW, they no longer select: checks made
        // under one filter survive switching to another (display ≠ select).
        // Honest counts: files = loaded (capped) slice; repoTotal = true
        // sibling count. When capped, a banner (below) flags truncation
        // + retrieval guidance; title/pager never present 5,000 as all.
        final int totalFiles = files.size();
        final int repoTotal = totalSiblings > 0 ? totalSiblings : totalFiles;
        final boolean truncated = repoTotal > totalFiles;
        final boolean[] checked = new boolean[totalFiles];

        // Display state (dialog-scoped): filtered file indices in order,
        // current page, active preset (0=All).
        final String[] presetLabels = {"All", "Weights", "Data", "Configs", "Images"};
        final java.util.List<Integer> visibleIndices = new ArrayList<Integer>();
        final int[] currentPage = {0};
        final int[] activePreset = {0};
        final Runnable rebuildVisible = new Runnable() {
            @Override
            public void run() {
                visibleIndices.clear();
                for (int i = 0; i < totalFiles; i++) {
                    if (activePreset[0] == 0
                            || filePresetBucket(files.get(i).getFilename()) == activePreset[0] - 1) {
                        visibleIndices.add(i);
                    }
                }
                int pages = visibleIndices.isEmpty() ? 1
                        : (visibleIndices.size() + PICKER_PAGE_SIZE - 1) / PICKER_PAGE_SIZE;
                if (currentPage[0] >= pages) {
                    currentPage[0] = pages - 1;
                }
                if (currentPage[0] < 0) {
                    currentPage[0] = 0;
                }
            }
        };
        rebuildVisible.run();

        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);

        final TextView titleView = new TextView(this);
        titleView.setText(model.getId());
        titleView.setTextSize(16);
        titleView.setSingleLine(true);
        titleView.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        titleView.setTextColor(getResources().getColor(R.color.hf_text_primary));
        titleView.setPadding(dpPx(16), dpPx(12), dpPx(16), dpPx(2));
        container.addView(titleView);

        // Counts on their OWN line (never crammed onto the title line,
        // where single-line ellipsis smushed them into garbage).
        final TextView countsView = new TextView(this);
        countsView.setTextSize(13);
        countsView.setSingleLine(true);
        countsView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        countsView.setTextColor(getResources().getColor(R.color.hf_text_secondary));
        countsView.setPadding(dpPx(16), 0, dpPx(16), dpPx(4));
        container.addView(countsView);

        // Loaded-vs-repo line: own line, visible ONLY when truncated
        // (normal repos fit counts on one line; giant ones split).
        final TextView loadedView = new TextView(this);
        loadedView.setTextSize(13);
        loadedView.setSingleLine(true);
        loadedView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        loadedView.setTextColor(getResources().getColor(R.color.hf_text_secondary));
        loadedView.setPadding(dpPx(16), 0, dpPx(16), dpPx(4));
        loadedView.setVisibility(truncated ? View.VISIBLE : View.GONE);
        container.addView(loadedView);

        // Header row: Select-all checkbox + live total of selected sizes
        // on the same line (e.g. "Select all (63)  ·  12.4 GB"). Select-all
        // checks the CURRENT PAGE's visible files (label states it on big
        // repos); the total covers every checked file repo-wide.
        LinearLayout headerRow = new LinearLayout(this);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setPadding(dpPx(12), dpPx(4), dpPx(16), dpPx(8));

        final CheckBox selectAllBox = new CheckBox(this);
        selectAllBox.setText("Select all");
        selectAllBox.setTextSize(14);
        selectAllBox.setChecked(false);
        selectAllBox.setPadding(0, 0, 0, 0);
        headerRow.addView(selectAllBox);

        final TextView selectedTotalView = new TextView(this);
        selectedTotalView.setTextSize(14);
        selectedTotalView.setTextColor(getResources().getColor(R.color.hf_text_secondary));
        selectedTotalView.setSingleLine(true);
        selectedTotalView.setPadding(dpPx(8), 0, 0, 0);
        selectedTotalView.setVisibility(View.GONE);
        headerRow.addView(selectedTotalView);
        container.addView(headerRow);

        // Page-slice + header/total refresh, shared by every state change.
        final java.util.List<Integer>[] pageSliceRef = new java.util.List[1];
        final Runnable[] updatePagerRef = new Runnable[1];
        final Runnable refreshPicker = new Runnable() {
            @Override
            public void run() {
                int from = currentPage[0] * PICKER_PAGE_SIZE;
                int to = Math.min(visibleIndices.size(), from + PICKER_PAGE_SIZE);
                pageSliceRef[0] = new ArrayList<Integer>(
                        visibleIndices.subList(from, to));
                // Header label reflects the FILTER + PAGE actually acted on:
                // unfiltered single-page = "Select all (N)"; otherwise
                // "Select page (n of m matching)" so scope is never implicit.
                if (activePreset[0] == 0 && visibleIndices.size() <= PICKER_PAGE_SIZE) {
                    selectAllBox.setText("Select all (" + totalFiles + ")");
                } else {
                    selectAllBox.setText("Select page (" + pageSliceRef[0].size()
                            + " of " + visibleIndices.size() + " matching)");
                }
                boolean pageAllChecked = !pageSliceRef[0].isEmpty();
                for (Integer idx : pageSliceRef[0]) {
                    if (!checked[idx]) {
                        pageAllChecked = false;
                        break;
                    }
                }
                if (selectAllBox.isChecked() != pageAllChecked) {
                    // Direct set without firing listener feedback loops:
                    // listener recomputes from checked[]; guard via tag.
                    selectAllBox.setTag("syncing");
                    selectAllBox.setChecked(pageAllChecked);
                    selectAllBox.setTag(null);
                }
                long total = 0;
                int selectedCount = 0;
                for (int i = 0; i < totalFiles; i++) {
                    if (checked[i]) {
                        selectedCount++;
                        long size = files.get(i).getSizeBytes();
                        if (size > 0) {
                            total += size;
                        }
                    }
                }
                if (selectedCount == 0) {
                    selectedTotalView.setVisibility(View.GONE);
                } else {
                    selectedTotalView.setText("·  " + selectedCount + " selected · "
                            + formatByteSize(total));
                    selectedTotalView.setVisibility(View.VISIBLE);
                }
                int shownFrom = visibleIndices.isEmpty() ? 0
                        : currentPage[0] * PICKER_PAGE_SIZE + 1;
                int shownTo = Math.min(visibleIndices.size(),
                        (currentPage[0] + 1) * PICKER_PAGE_SIZE);
                countsView.setText((activePreset[0] == 0 ? "" : presetLabels[activePreset[0]] + ": ")
                        + "showing " + shownFrom + "\u2013" + shownTo
                        + " of " + visibleIndices.size() + " matching"
                        + (truncated ? "" : " \u00b7 " + totalFiles + " loaded"));
                loadedView.setText(truncated
                        ? totalFiles + " loaded of " + repoTotal + " in repo" : "");
                if (pickerAdapterRef != null) {
                    pickerAdapterRef.notifyDataSetChanged();
                }
            }
        };

        selectAllBox.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(android.widget.CompoundButton buttonView, boolean isChecked) {
                if ("syncing".equals(buttonView.getTag())) {
                    return;
                }
                java.util.List<Integer> slice = pageSliceRef[0];
                if (slice == null) {
                    return;
                }
                for (Integer idx : slice) {
                    checked[idx] = isChecked;
                }
                refreshPicker.run();
            }
        });

        // Filter presets (DISPLAY filter): tap to show only that bucket;
        // re-tap active bucket (or All) to show everything again. Selection
        // is never touched by filtering.
        LinearLayout presetRow = new LinearLayout(this);
        presetRow.setOrientation(LinearLayout.HORIZONTAL);
        presetRow.setPadding(dpPx(12), 0, dpPx(12), dpPx(6));
        final Button[] presetButtons = new Button[presetLabels.length];
        for (int i = 0; i < presetLabels.length; i++) {
            final int presetIndex = i;
            Button preset = new Button(this);
            preset.setText(presetLabels[i]);
            preset.setTextSize(12);
            preset.setAllCaps(false);
            preset.setSingleLine(true);
            preset.setMinHeight(0);
            preset.setMinimumHeight(0);
            preset.setPadding(dpPx(8), dpPx(3), dpPx(8), dpPx(3));
            // Equal weights: wrap-content overflow squeezes the LAST button
            // to one letter per line (0.4.8 bug). 0dp+weight shares evenly.
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            plp.setMargins(0, 0, i < presetLabels.length - 1 ? dpPx(4) : 0, 0);
            preset.setLayoutParams(plp);
            stylePresetButton(preset, i == 0);
            preset.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    activePreset[0] = (presetIndex != 0 && activePreset[0] == presetIndex)
                            ? 0 : presetIndex;
                    for (int b = 0; b < presetButtons.length; b++) {
                        stylePresetButton(presetButtons[b], b == activePreset[0]);
                    }
                    currentPage[0] = 0;
                    rebuildVisible.run();
                    refreshPicker.run();
                    if (updatePagerRef[0] != null) {
                        updatePagerRef[0].run();
                    }
                }
            });
            presetButtons[i] = preset;
            presetRow.addView(preset);
        }
        container.addView(presetRow);

        View divider = new View(this);
        divider.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dpPx(1)));
        divider.setBackgroundColor(getResources().getColor(R.color.hf_divider));
        container.addView(divider);

        // Recycled ListView over the current page slice only (≤250 rows
        // bound total; adapter maps slice position -> file index).
        final ListView fileListView = new ListView(this);
        fileListView.setDividerHeight(dpPx(1));
        fileListView.setDivider(getResources().getDrawable(android.R.drawable.divider_horizontal_bright, getTheme()));
        final FilePickerAdapter fileAdapter = new FilePickerAdapter(
                files, checked, pageSliceRef,
                new Runnable() {
                    @Override
                    public void run() {
                        refreshPicker.run();
                    }
                });
        fileListView.setAdapter(fileAdapter);
        pickerAdapterRef = fileAdapter;
        LinearLayout.LayoutParams listParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        listParams.height = dpPx(320);
        fileListView.setLayoutParams(listParams);
        container.addView(fileListView);

        // Pager: info line on its OWN row above the buttons (Prev | Next).
        // The info text squeezed between the buttons ellipsized into
        // garbage ("Page 1 of 19...50"); full-width line never truncates.
        // Hidden entirely when everything fits on one page.
        final LinearLayout pagerInfoRow = new LinearLayout(this);
        pagerInfoRow.setOrientation(LinearLayout.VERTICAL);
        pagerInfoRow.setPadding(dpPx(12), dpPx(4), dpPx(12), 0);
        final TextView pageInfoView = new TextView(this);
        pageInfoView.setTextSize(12);
        pageInfoView.setSingleLine(true);
        pageInfoView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        pageInfoView.setTextColor(getResources().getColor(R.color.hf_text_secondary));
        pageInfoView.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
        pagerInfoRow.addView(pageInfoView);
        container.addView(pagerInfoRow);

        final LinearLayout pagerRow = new LinearLayout(this);
        pagerRow.setOrientation(LinearLayout.HORIZONTAL);
        pagerRow.setPadding(dpPx(12), dpPx(2), dpPx(12), dpPx(6));
        final Button prevButton = new Button(this);
        prevButton.setText("\u2039 Prev");
        prevButton.setTextSize(12);
        prevButton.setAllCaps(false);
        prevButton.setSingleLine(true);
        prevButton.setMinHeight(0);
        prevButton.setMinimumHeight(0);
        prevButton.setPadding(dpPx(10), dpPx(4), dpPx(10), dpPx(4));
        final Button nextButton = new Button(this);
        nextButton.setText("Next \u203a");
        nextButton.setTextSize(12);
        nextButton.setAllCaps(false);
        nextButton.setSingleLine(true);
        nextButton.setMinHeight(0);
        nextButton.setMinimumHeight(0);
        nextButton.setPadding(dpPx(10), dpPx(4), dpPx(10), dpPx(4));
        LinearLayout.LayoutParams prevLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        LinearLayout.LayoutParams nextLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        prevLp.setMargins(0, 0, dpPx(4), 0);
        nextLp.setMargins(dpPx(4), 0, 0, 0);
        prevButton.setLayoutParams(prevLp);
        nextButton.setLayoutParams(nextLp);
        pagerRow.addView(prevButton);
        pagerRow.addView(nextButton);
        container.addView(pagerRow);

        final Runnable updatePager = new Runnable() {
            @Override
            public void run() {
                int totalVisible = visibleIndices.size();
                int pages = totalVisible == 0 ? 1
                        : (totalVisible + PICKER_PAGE_SIZE - 1) / PICKER_PAGE_SIZE;
                boolean multiPage = pages > 1;
                pagerRow.setVisibility(multiPage ? View.VISIBLE : View.GONE);
                pagerInfoRow.setVisibility(multiPage ? View.VISIBLE : View.GONE);
                prevButton.setEnabled(currentPage[0] > 0);
                nextButton.setEnabled(currentPage[0] < pages - 1);
                int from = totalVisible == 0 ? 0 : currentPage[0] * PICKER_PAGE_SIZE + 1;
                int to = Math.min(totalVisible, (currentPage[0] + 1) * PICKER_PAGE_SIZE);
                pageInfoView.setText("Page " + (currentPage[0] + 1) + " of " + pages
                        + " · " + from + "–" + to + " of " + totalVisible);
            }
        };
        // Chain pager refresh into the shared refresh path.
        final Runnable chainedRefresh = new Runnable() {
            @Override
            public void run() {
                refreshPicker.run();
                updatePager.run();
            }
        };
        prevButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (currentPage[0] > 0) {
                    currentPage[0]--;
                    chainedRefresh.run();
                    fileListView.smoothScrollToPosition(0);
                }
            }
        });
        nextButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                int pages = (visibleIndices.size() + PICKER_PAGE_SIZE - 1) / PICKER_PAGE_SIZE;
                if (currentPage[0] < pages - 1) {
                    currentPage[0]++;
                    chainedRefresh.run();
                    fileListView.smoothScrollToPosition(0);
                }
            }
        });
        updatePagerRef[0] = updatePager;
        // Row toggles + select-all go through refreshPicker; route them
        // through the chained version so the pager stays accurate.
        // (refreshPicker already notifies the adapter; updatePager is
        // invoked here once for the initial state.)

        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setView(container);
        builder.setPositiveButton("Download selected", new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface dialog, int which) {
                final List<FileInfo> selected = new ArrayList<FileInfo>();
                for (int i = 0; i < totalFiles; i++) {
                    if (checked[i]) selected.add(files.get(i));
                }
                if (selected.isEmpty()) {
                    Toast.makeText(MainActivity.this,
                            "No files selected", Toast.LENGTH_SHORT).show();
                    return;
                }
                if (model.isGated() && TextUtils.isEmpty(hfToken)) {
                    AlertDialog.Builder tokenWarn = new AlertDialog.Builder(MainActivity.this);
                    tokenWarn.setTitle("Gated repository");
                    tokenWarn.setMessage("This repository requires authentication. Set your HuggingFace token in Settings.");
                    tokenWarn.setPositiveButton("Open Settings", new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface d, int w) {
                            showSettingsDialog();
                        }
                    });
                    tokenWarn.setNegativeButton("Download Anyway", new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface d, int w) {
                            downloadFiles(model, selected);
                        }
                    });
                    tokenWarn.show();
                } else {
                    downloadFiles(model, selected);
                }
            }
        });
        builder.setNegativeButton("Cancel", null);
        final AlertDialog filesDialog = builder.create();
        filesDialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(DialogInterface dialog) {
                if (pickerAdapterRef == fileAdapter) {
                    pickerAdapterRef = null;
                }
            }
        });
        filesDialog.show();
        refreshPicker.run();
        updatePager.run();
    }

    // Same thresholds as FileInfo.getFormattedSize (negative/unknown = 0 B).
    private static String formatByteSize(long sizeBytes) {
        long size = Math.max(0, sizeBytes);
        if (size < 1024) {
            return size + " B";
        } else if (size < 1024 * 1024) {
            return String.format("%.1f KB", size / 1024.0);
        } else if (size < 1024L * 1024 * 1024) {
            return String.format("%.1f MB", size / (1024.0 * 1024.0));
        } else {
            return String.format("%.1f GB", size / (1024.0 * 1024.0 * 1024.0));
        }
    }

    // 0=Weights (.safetensors/.bin/.gguf/.pt/.pth/.ckpt/.onnx),
    // 1=Data (.parquet/.csv/.jsonl/.arrow/.avro/.tsv),
    // 2=Configs (.json/.txt/.md/.yaml/.yml/.toml/.py),
    // 3=Images (.jpg/.jpeg/.png/.gif/.webp/.bmp/.svg)
    private static int filePresetBucket(String filename) {
        String lower = filename.toLowerCase(java.util.Locale.ROOT);
        int slash = Math.max(lower.lastIndexOf('/'), lower.lastIndexOf('\\'));
        String base = slash >= 0 ? lower.substring(slash + 1) : lower;
        if (hasAnyExtension(base, ".safetensors", ".bin", ".gguf", ".pt", ".pth", ".ckpt", ".onnx")) {
            return 0;
        }
        if (hasAnyExtension(base, ".parquet", ".csv", ".jsonl", ".arrow", ".avro", ".tsv")) {
            return 1;
        }
        if (hasAnyExtension(base, ".json", ".txt", ".md", ".yaml", ".yml", ".toml", ".py")) {
            return 2;
        }
        if (hasAnyExtension(base, ".jpg", ".jpeg", ".png", ".gif", ".webp", ".bmp", ".svg")) {
            return 3;
        }
        return -1;
    }

    private static boolean hasAnyExtension(String base, String... exts) {
        for (String ext : exts) {
            if (base.endsWith(ext)) {
                return true;
            }
        }
        return false;
    }

    private void stylePresetButton(Button button, boolean selected) {
        if (selected) {
            button.setBackgroundColor(getResources().getColor(R.color.hf_yellow));
            button.setTextColor(getResources().getColor(R.color.hf_text_on_yellow));
        } else {
            button.setBackgroundColor(getResources().getColor(R.color.hf_card_background));
            button.setTextColor(getResources().getColor(R.color.hf_text_primary));
        }
    }



    // Presets/select-all mutate checked[] directly; the picker adapter
    // (held in fileAdapterRef while the dialog shows) rebinds visible
    // rows from checked[] on notifyDataSetChanged().
    private FilePickerAdapter pickerAdapterRef;

    private void notifyFileAdapter() {
        if (pickerAdapterRef != null) {
            pickerAdapterRef.notifyDataSetChanged();
        }
    }

    private int dpPx(int value) {
        float scale = getResources().getDisplayMetrics().density;
        return Math.round(value * scale);
    }

    private void downloadFiles(HfRepo repo, List<FileInfo> selected) {
        activeBatchRepoId = repo.getId();
        activeBatchTotalFiles = selected.size();
        for (FileInfo f : selected) {
            long size = f.getSizeBytes();
            pendingSizes.put(f.getFilename(), size > 0 ? size : 0L);
        }
        int queued = 0;
        for (FileInfo f : selected) {
            if (downloadRepoFile(repo, f.getFilename())) queued++;
        }
        pendingSizes.clear();
        if (queued > 0) {
            startBatchPolling();
        }
        statusText.setText("Queued " + queued + " of " + selected.size()
                + " file(s) for " + repo.getId() + ".");
        Toast.makeText(this, "Queued " + queued + " download(s)", Toast.LENGTH_SHORT).show();
    }

    private void showSettingsDialog() {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle("Settings");

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(24, 16, 24, 16);

        TextView tokenLabel = new TextView(this);
        tokenLabel.setText("HuggingFace Token");
        tokenLabel.setTextSize(14);
        tokenLabel.setTextColor(getThemeColor(android.R.attr.textColorSecondary));
        layout.addView(tokenLabel);

        // Status line: tells the user whether a token is already saved so
        // an empty field never reads as "key lost". The token itself is
        // never displayed; only a masked hint (length + first/last chars
        // suppressed entirely — just "set" + length) is safe to show.
        final boolean hasToken = !TextUtils.isEmpty(hfToken);
        TextView tokenStatus = new TextView(this);
        tokenStatus.setTextSize(13);
        tokenStatus.setTextColor(getThemeColor(android.R.attr.textColorSecondary));
        tokenStatus.setText(hasToken
                ? "Status: token saved (" + hfToken.length() + " chars) — leave blank to keep it."
                : "Status: no token saved — paste one to enable gated models.");
        layout.addView(tokenStatus);

        final EditText tokenInput = new EditText(this);
        tokenInput.setTextColor(getResources().getColor(R.color.hf_text_primary, getTheme()));
        tokenInput.setHintTextColor(getResources().getColor(R.color.hf_text_secondary, getTheme()));
        tokenInput.setHint(hasToken
                ? "New token (leave blank to keep current)"
                : "hf_xxx... (optional, for gated models / higher limits)");
        tokenInput.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        layout.addView(tokenInput);

        builder.setView(layout);

        builder.setPositiveButton(hasToken ? "Update token" : "Save token",
                new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface dialog, int which) {
                String token = tokenInput.getText().toString().trim();
                if (TextUtils.isEmpty(token)) {
                    // Empty save KEEPS the existing token (field is never
                    // pre-filled, so empty must not mean "delete").
                    Toast.makeText(MainActivity.this,
                            hasToken ? "Token kept (unchanged)" : "No token set",
                            Toast.LENGTH_SHORT).show();
                    return;
                }
                // save() commits synchronously and verifies by decrypting
                // what it just wrote; only then do we trust hfToken.
                boolean saved = TokenStore.save(prefs, token);
                hfToken = saved ? token : hfToken;
                Toast.makeText(MainActivity.this,
                        saved ? "Token saved" : "Token save failed — old token kept, try again",
                        Toast.LENGTH_SHORT).show();
            }
        });
        if (hasToken) {
            builder.setNeutralButton("Clear token", new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface dialog, int which) {
                    TokenStore.save(prefs, "");
                    hfToken = "";
                    Toast.makeText(MainActivity.this, "Token cleared", Toast.LENGTH_SHORT).show();
                }
            });
        }

        builder.setNegativeButton("Cancel", null);
        builder.show();
    }

    // Recycled-row picker adapter: binds only visible rows, so opening a
    // repo with hundreds/thousands of files stays responsive (the old
    // one-View-per-file picker froze/crashed on large datasets).
    // checked[] (owned by the dialog) is the source of truth; rows are
    // rebound from it in getView, including after select-all/presets.
    private class FilePickerAdapter extends android.widget.BaseAdapter {
        private final List<FileInfo> files;
        private final boolean[] checked;
        private final java.util.List<Integer>[] pageSliceRef;
        private final Runnable onRowToggled;

        FilePickerAdapter(List<FileInfo> files, boolean[] checked,
                          java.util.List<Integer>[] pageSliceRef,
                          Runnable onRowToggled) {
            this.files = files;
            this.checked = checked;
            this.pageSliceRef = pageSliceRef;
            this.onRowToggled = onRowToggled;
        }

        private java.util.List<Integer> slice() {
            java.util.List<Integer> s = pageSliceRef[0];
            return s != null ? s : java.util.Collections.<Integer>emptyList();
        }

        @Override
        public int getCount() {
            return slice().size();
        }

        @Override
        public Object getItem(int position) {
            return files.get(slice().get(position));
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(final int position, View convertView, ViewGroup parent) {
            CheckBox box;
            if (convertView instanceof CheckBox) {
                box = (CheckBox) convertView;
            } else {
                box = new CheckBox(MainActivity.this);
                box.setTextSize(14);
                box.setSingleLine(true);
                box.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
                box.setPadding(dpPx(12), dpPx(4), dpPx(16), dpPx(4));
            }
            final int index = slice().get(position);
            box.setText(files.get(index).toString());
            // Detach listener while rebinding from checked[] to avoid
            // feedback loops; reattach for user toggles.
            box.setOnCheckedChangeListener(null);
            box.setChecked(checked[index]);
            box.setTag(index);
            box.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
                @Override
                public void onCheckedChanged(android.widget.CompoundButton buttonView, boolean isChecked) {
                    checked[index] = isChecked;
                    if (onRowToggled != null) {
                        onRowToggled.run();
                    }
                }
            });
            return box;
        }
    }

    private static class SearchResult {
        List<HfRepo> repos;
        String errorMessage;
        boolean rateLimited;
    }

    private static class ModelDetailResult {
        List<FileInfo> files;
        int totalSiblings; // true repo file count (may exceed files.size() when capped)
        String errorMessage;
        boolean rateLimited;
    }

    private static class ApiResponse {
        int statusCode;
        String body;
        String rateLimitHeader;
        String retryAfterHeader;
    }
}