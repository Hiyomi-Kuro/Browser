package com.kaori.browser.activity;

import static com.kaori.browser.database.UserScript.META_BEGIN;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.kaori.browser.R;
import com.kaori.browser.Utils;
import com.kaori.browser.database.UserScript;
import com.kaori.browser.database.UserScriptsHelper;
import com.kaori.browser.unit.HelperUnit;
import com.kaori.browser.userscript.BuiltInUserScripts;
import com.kaori.browser.userscript.UserScriptDependencyManager;
import com.kaori.browser.userscript.UserScriptEngine;
import com.kaori.browser.userscript.UserScriptInstaller;
import com.kaori.browser.userscript.UserScriptLogManager;
import com.kaori.browser.userscript.UserScriptPermissionManager;
import com.kaori.browser.userscript.UserScriptRepository;
import com.kaori.browser.userscript.UserScriptUpdateManager;
import com.kaori.browser.view.NinjaToast;
import com.kaori.browser.view.UserScriptAdapter;

import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public class Manage_UserScripts extends AppCompatActivity implements UserScriptAdapter.Callback {

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private UserScriptRepository repository;
    private UserScriptAdapter adapter;
    private RecyclerView recyclerView;
    private View emptyView;
    private TextView noticeView;
    private TextView batchCount;
    private LinearLayout batchBar;
    private EditText searchInput;
    private Spinner sortSpinner;
    private Spinner filterSpinner;
    private List<UserScript> allScripts = new ArrayList<>();
    private List<UserScript> displayedScripts = new ArrayList<>();
    private int sortMode = 0;
    private int filterMode = 0;
    private String query = "";
    private boolean batchMode;
    private boolean dragEnabled;
    private ItemTouchHelper touchHelper;
    private AlertDialog loadingDialog;

    private final ActivityResultLauncher<String[]> importLauncher =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), uri -> {
                if (uri != null) {
                    importFromUri(uri);
                }
            });

    private final ActivityResultLauncher<String> exportAllLauncher =
            registerForActivityResult(new ActivityResultContracts.CreateDocument("application/zip"),
                    uri -> {
                        if (uri != null) {
                            exportAllToUri(uri);
                        }
                    });

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        HelperUnit.initTheme(this);
        setContentView(R.layout.activity_manage_userscripts);
        Utils.setStatusBarAppearance(this);
        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        Objects.requireNonNull(getSupportActionBar()).setDisplayHomeAsUpEnabled(true);
        getSupportActionBar().setTitle(R.string.userscript_title);

        repository = new UserScriptRepository(this);
        UserScriptsHelper helper = new UserScriptsHelper(this);
        BuiltInUserScripts.ensureInstalled(this, helper);
        UserScriptEngine.notifyScriptsChanged();

        noticeView = findViewById(R.id.userscript_notice);
        batchBar = findViewById(R.id.userscript_batch_bar);
        batchCount = findViewById(R.id.userscript_batch_count);
        searchInput = findViewById(R.id.userscript_search);
        sortSpinner = findViewById(R.id.userscript_sort);
        filterSpinner = findViewById(R.id.userscript_filter);
        emptyView = findViewById(R.id.userscript_empty);
        recyclerView = findViewById(R.id.userscript_list);

        adapter = new UserScriptAdapter(this, this);
        recyclerView.setLayoutManager(new LinearLayoutManager(this));
        recyclerView.setAdapter(adapter);

        String[] sortLabels = {
                getString(R.string.userscript_sort_priority),
                getString(R.string.userscript_sort_name),
                getString(R.string.userscript_sort_updated)
        };
        ArrayAdapter<String> sortAdapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item, sortLabels);
        sortAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        sortSpinner.setAdapter(sortAdapter);

        String[] filterLabels = {
                getString(R.string.userscript_filter_all),
                getString(R.string.userscript_filter_enabled),
                getString(R.string.userscript_filter_disabled)
        };
        ArrayAdapter<String> filterAdapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item, filterLabels);
        filterAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        filterSpinner.setAdapter(filterAdapter);

        sortSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                sortMode = position;
                applyFilters();
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });
        filterSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                filterMode = position;
                applyFilters();
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });
        searchInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                query = s == null ? "" : s.toString().trim().toLowerCase(Locale.ROOT);
                applyFilters();
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });

        findViewById(R.id.userscript_batch_enable).setOnClickListener(v -> applyBatch(true));
        findViewById(R.id.userscript_batch_disable).setOnClickListener(v -> applyBatch(false));
        findViewById(R.id.userscript_batch_delete).setOnClickListener(v -> confirmBatchDelete());

        ItemTouchHelper.Callback callback = new ItemTouchHelper.Callback() {
            @Override
            public boolean isLongPressDragEnabled() {
                return dragEnabled;
            }

            @Override
            public boolean isItemViewSwipeEnabled() {
                return false;
            }

            @Override
            public int getMovementFlags(RecyclerView rv, RecyclerView.ViewHolder viewHolder) {
                int dragFlags = dragEnabled ? (ItemTouchHelper.UP | ItemTouchHelper.DOWN) : 0;
                return makeMovementFlags(dragFlags, 0);
            }

            @Override
            public boolean onMove(RecyclerView rv, RecyclerView.ViewHolder viewHolder,
                                  RecyclerView.ViewHolder target) {
                int from = viewHolder.getBindingAdapterPosition();
                int to = target.getBindingAdapterPosition();
                if (from == RecyclerView.NO_POSITION || to == RecyclerView.NO_POSITION) {
                    return false;
                }
                adapter.move(from, to);
                List<UserScript> ordered = adapter.items();
                repository.setRanks(ordered);
                allScripts = new ArrayList<>(ordered);
                displayedScripts = new ArrayList<>(ordered);
                return true;
            }

            @Override
            public void onSwiped(RecyclerView.ViewHolder viewHolder, int direction) {
            }
        };
        touchHelper = new ItemTouchHelper(callback);
        touchHelper.attachToRecyclerView(recyclerView);
    }

    @Override
    protected void onResume() {
        super.onResume();
        reloadScripts();
    }

    @Override
    protected void onDestroy() {
        if (loadingDialog != null && loadingDialog.isShowing()) {
            loadingDialog.dismiss();
        }
        executor.shutdownNow();
        super.onDestroy();
    }

    private void reloadScripts() {
        allScripts = repository.getAllScripts();
        applyFilters();
        updateNotice();
        invalidateOptionsMenu();
    }

    private void updateNotice() {
        StringBuilder notice = new StringBuilder();
        if (!repository.isGlobalEnabled()) {
            notice.append(getString(R.string.userscript_global_off_notice));
        }
        if (!UserScriptEngine.isDocumentStartSupported()) {
            if (notice.length() > 0) {
                notice.append("\n");
            }
            notice.append(getString(R.string.userscript_fallback_notice));
        }
        if (notice.length() == 0) {
            noticeView.setVisibility(View.GONE);
        } else {
            noticeView.setText(notice.toString());
            noticeView.setVisibility(View.VISIBLE);
        }
    }

    private void applyFilters() {
        List<UserScript> result = new ArrayList<>();
        for (UserScript script : allScripts) {
            if (filterMode == 1 && (!script.isActive() || script.isTempDisabled())) {
                continue;
            }
            if (filterMode == 2 && script.isActive() && !script.isTempDisabled()) {
                continue;
            }
            if (!query.isEmpty()) {
                String haystack = (script.getName() + " " + script.getNameSpace() + " "
                        + script.getDescription() + " " + script.getAuthor())
                        .toLowerCase(Locale.ROOT);
                if (!haystack.contains(query)) {
                    continue;
                }
            }
            result.add(script);
        }
        if (sortMode == 1) {
            Collections.sort(result, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        } else if (sortMode == 2) {
            Collections.sort(result, (a, b) -> Long.compare(b.getUpdatedAt(), a.getUpdatedAt()));
        } else {
            Collections.sort(result, Comparator.comparingInt(UserScript::getRank));
        }
        displayedScripts = result;
        adapter.submit(result);
        emptyView.setVisibility(result.isEmpty() ? View.VISIBLE : View.GONE);
        dragEnabled = sortMode == 0 && filterMode == 0 && query.isEmpty() && !batchMode;
    }

    private void applyBatch(boolean enable) {
        Set<Integer> selected = adapter.selectedIds();
        if (selected.isEmpty()) {
            NinjaToast.show(this, R.string.list_empty);
            return;
        }
        for (UserScript script : repository.getAllScripts()) {
            if (!selected.contains(script.getId())) {
                continue;
            }
            script.setTempDisabled(false);
            repository.setActive(script, enable);
        }
        adapter.clearSelection();
        reloadScripts();
        exitBatchMode();
    }

    private void confirmBatchDelete() {
        final Set<Integer> selected = adapter.selectedIds();
        if (selected.isEmpty()) {
            NinjaToast.show(this, R.string.list_empty);
            return;
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.userscript_delete_title)
                .setMessage(getString(R.string.userscript_delete_message,
                        getString(R.string.userscript_selected, selected.size())))
                .setPositiveButton(R.string.userscript_delete, (d, w) -> confirmBatchDeleteSecond(selected))
                .setNegativeButton(R.string.userscript_cancel, null)
                .show();
    }

    private void confirmBatchDeleteSecond(Set<Integer> selected) {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.userscript_delete_confirm)
                .setMessage(getString(R.string.userscript_delete_confirm_message,
                        getString(R.string.userscript_selected, selected.size())))
                .setPositiveButton(R.string.userscript_delete, (d, w) -> {
                    for (int id : selected) {
                        repository.deleteScript(id);
                    }
                    adapter.clearSelection();
                    exitBatchMode();
                    reloadScripts();
                    NinjaToast.show(this, getString(R.string.userscript_deleted,
                            getString(R.string.userscript_selected, selected.size())));
                })
                .setNegativeButton(R.string.userscript_cancel, null)
                .show();
    }

    private void exitBatchMode() {
        batchMode = false;
        adapter.setBatchMode(false);
        batchBar.setVisibility(View.GONE);
        applyFilters();
        invalidateOptionsMenu();
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.menu_manage_userscripts, menu);
        return super.onCreateOptionsMenu(menu);
    }

    @Override
    public boolean onPrepareOptionsMenu(Menu menu) {
        MenuItem batch = menu.findItem(R.id.userscript_batch);
        if (batch != null) {
            batch.setTitle(batchMode ? R.string.userscript_batch_done : R.string.userscript_batch);
        }
        MenuItem global = menu.findItem(R.id.userscript_global_toggle);
        if (global != null) {
            global.setTitle(repository.isGlobalEnabled()
                    ? R.string.userscript_global_disable : R.string.userscript_global_enable);
        }
        return super.onPrepareOptionsMenu(menu);
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        int id = item.getItemId();
        if (id == android.R.id.home) {
            finish();
            return true;
        }
        if (id == R.id.userscript_add) {
            showAddDialog();
            return true;
        }
        if (id == R.id.userscript_batch) {
            batchMode = !batchMode;
            adapter.setBatchMode(batchMode);
            batchBar.setVisibility(batchMode ? View.VISIBLE : View.GONE);
            batchCount.setText(getString(R.string.userscript_selected, 0));
            applyFilters();
            invalidateOptionsMenu();
            return true;
        }
        if (id == R.id.userscript_logs) {
            startActivity(new Intent(this, UserScriptLogsActivity.class));
            return true;
        }
        if (id == R.id.userscript_check_updates) {
            checkAllUpdates();
            return true;
        }
        if (id == R.id.userscript_global_toggle) {
            repository.setGlobalEnabled(!repository.isGlobalEnabled());
            updateNotice();
            invalidateOptionsMenu();
            return true;
        }
        if (id == R.id.userscript_export_all) {
            exportAllLauncher.launch("userscripts.zip");
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    // ------------------------------------------------------------------
    // Add / install
    // ------------------------------------------------------------------

    private void showAddDialog() {
        String[] options = {
                getString(R.string.userscript_add_url),
                getString(R.string.userscript_add_paste),
                getString(R.string.userscript_add_file)
        };
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.userscript_add)
                .setItems(options, (dialog, which) -> {
                    if (which == 0) {
                        showUrlDialog();
                    } else if (which == 1) {
                        showPasteDialog();
                    } else {
                        importLauncher.launch(new String[]{"*/*"});
                    }
                })
                .show();
    }

    private void showUrlDialog() {
        EditText input = new EditText(this);
        input.setHint(R.string.userscript_url_hint);
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        input.setSingleLine(true);
        int pad = dp(20);
        LinearLayout wrapper = new LinearLayout(this);
        wrapper.setPadding(pad, pad / 2, pad, 0);
        wrapper.addView(input);
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.userscript_add_url)
                .setView(wrapper)
                .setPositiveButton(R.string.userscript_install_confirm, (d, w) -> {
                    String url = input.getText().toString().trim();
                    fetchCandidateAsync(() -> UserScriptInstaller.fromUrl(url));
                })
                .setNegativeButton(R.string.userscript_cancel, null)
                .show();
    }

    private void showPasteDialog() {
        EditText input = new EditText(this);
        input.setHint(R.string.userscript_source_hint);
        input.setGravity(Gravity.TOP | Gravity.START);
        input.setMinLines(8);
        input.setMaxLines(14);
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        int pad = dp(16);
        ScrollView scroll = new ScrollView(this);
        scroll.setPadding(pad, pad / 2, pad, 0);
        scroll.addView(input);
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.userscript_add_paste)
                .setView(scroll)
                .setPositiveButton(R.string.userscript_install_confirm, (d, w) -> {
                    String source = input.getText().toString();
                    if (source.trim().isEmpty()) {
                        NinjaToast.show(this, R.string.userscript_empty_source);
                        return;
                    }
                    fetchCandidateAsync(() -> UserScriptInstaller.fromSource(source, "", "source"));
                })
                .setNegativeButton(R.string.userscript_cancel, null)
                .show();
    }

    private void importFromUri(Uri uri) {
        showLoading(R.string.userscript_loading);
        executor.execute(() -> {
            try {
                UserScriptInstaller.Candidate candidate =
                        UserScriptInstaller.fromLocalFile(this, uri);
                runOnUiThread(() -> {
                    dismissLoading();
                    handleCandidate(candidate);
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    dismissLoading();
                    NinjaToast.show(this, getString(R.string.userscript_install_failed,
                            e.getMessage() == null ? e.toString() : e.getMessage()));
                });
            }
        });
    }

    private interface CandidateLoader {
        UserScriptInstaller.Candidate load() throws Exception;
    }

    private void fetchCandidateAsync(CandidateLoader loader) {
        showLoading(R.string.userscript_loading);
        executor.execute(() -> {
            try {
                UserScriptInstaller.Candidate candidate = loader.load();
                runOnUiThread(() -> {
                    dismissLoading();
                    handleCandidate(candidate);
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    dismissLoading();
                    String message = e.getMessage() == null ? e.toString() : e.getMessage();
                    NinjaToast.show(this, getString(R.string.userscript_install_failed, message));
                });
            }
        });
    }

    private void handleCandidate(UserScriptInstaller.Candidate candidate) {
        UserScript existing = UserScriptInstaller.findDuplicate(repository.getAllScripts(), candidate);
        List<CheckBox> grantBoxes = new ArrayList<>();
        List<String> grants = new ArrayList<>();
        LinearLayout content = buildInstallPreview(candidate, grantBoxes, grants);

        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.userscript_install_preview)
                .setView(wrapScroll(content))
                .setPositiveButton(R.string.userscript_install_confirm, null)
                .setNegativeButton(R.string.userscript_cancel, null);
        AlertDialog dialog = builder.create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            List<String> approved = collectApproved(grants, grantBoxes);
            dialog.dismiss();
            if (existing == null) {
                installNew(candidate, approved);
            } else {
                showDuplicateDialog(existing, candidate, approved);
            }
        });
    }

    private LinearLayout buildInstallPreview(UserScriptInstaller.Candidate candidate,
                                             List<CheckBox> grantBoxes, List<String> grants) {
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(20);
        content.setPadding(pad, pad / 2, pad, pad / 2);
        UserScript script = candidate.script;
        addText(content, script.getName() + (script.getVersion().isEmpty()
                ? "" : "  v" + script.getVersion()), 18, true);
        if (!script.getAuthor().isEmpty()) {
            addText(content, getString(R.string.userscript_author) + ": " + script.getAuthor(), 14, false);
        }
        if (!script.getDescription().isEmpty()) {
            addText(content, script.getDescription(), 14, false);
        }
        addText(content, getString(R.string.userscript_matches) + ":", 14, true);
        for (String match : script.getMatchPatterns()) {
            addText(content, "  • " + match, 13, false);
        }
        for (String include : script.getIncludePatterns()) {
            addText(content, "  • include " + include, 13, false);
        }
        for (String exclude : script.getExcludePatterns()) {
            addText(content, "  • exclude " + exclude, 13, false);
        }
        if (script.getMatchPatterns().isEmpty() && script.getIncludePatterns().isEmpty()) {
            addText(content, getString(R.string.userscript_no_match), 13, false);
        }
        if (!script.getRequireUrls().isEmpty() || !script.getResources().isEmpty()) {
            addText(content, getString(R.string.userscript_dependencies) + ":", 14, true);
            for (String require : script.getRequireUrls()) {
                addText(content, "  • require " + require, 12, false);
            }
            for (com.kaori.browser.database.UserScriptResource resource : script.getResources()) {
                addText(content, "  • resource " + resource.name + " " + resource.url, 12, false);
            }
        }
        addText(content, getString(R.string.userscript_permissions) + ":", 14, true);
        boolean hasRealGrant = false;
        boolean hasHighRisk = false;
        for (String grant : script.getGrants()) {
            if ("none".equalsIgnoreCase(grant)) {
                continue;
            }
            if (!UserScriptPermissionManager.isSupportedGrant(grant)) {
                addText(content, "  • " + UserScriptPermissionManager.describeGrant(grant), 12, false);
                continue;
            }
            hasRealGrant = true;
            boolean risky = UserScriptPermissionManager.isHighRisk(grant);
            if (risky) {
                hasHighRisk = true;
            }
            CheckBox box = new CheckBox(this);
            box.setText(UserScriptPermissionManager.describeGrant(grant));
            box.setTextSize(13);
            box.setChecked(!risky);
            content.addView(box);
            grantBoxes.add(box);
            grants.add(grant);
        }
        if (!hasRealGrant) {
            addText(content, getString(R.string.userscript_no_grants), 13, false);
        } else {
            addText(content, getString(R.string.userscript_grant_required), 12, false);
        }
        if (hasHighRisk) {
            addText(content, getString(R.string.userscript_confirm_risk), 13, true);
        }
        if (!candidate.warnings.isEmpty()) {
            addText(content, getString(R.string.userscript_warnings) + ":\n"
                    + String.join("\n", candidate.warnings), 12, false);
        }
        return content;
    }

    private static List<String> collectApproved(List<String> grants, List<CheckBox> boxes) {
        List<String> approved = new ArrayList<>();
        for (int i = 0; i < grants.size(); i++) {
            if (boxes.get(i).isChecked()) {
                approved.add(grants.get(i));
            }
        }
        return approved;
    }

    private void showDuplicateDialog(UserScript existing, UserScriptInstaller.Candidate candidate,
                                     List<String> approved) {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.userscript_duplicate_title)
                .setMessage(getString(R.string.userscript_duplicate_message,
                        existing.getName(),
                        candidate.script.getVersion().isEmpty() ? "?" : candidate.script.getVersion(),
                        existing.getVersion().isEmpty() ? "?" : existing.getVersion()))
                .setPositiveButton(R.string.userscript_update_existing, (d, w) ->
                        overwriteAsync(existing, candidate, approved, true))
                .setNeutralButton(R.string.userscript_overwrite_existing, (d, w) ->
                        overwriteAsync(existing, candidate, approved, false))
                .setNegativeButton(R.string.userscript_cancel, null)
                .show();
    }

    private void installNew(UserScriptInstaller.Candidate candidate, List<String> approved) {
        showLoading(R.string.userscript_loading);
        executor.execute(() -> {
            UserScript script = UserScriptInstaller.install(this, repository, candidate, approved);
            runOnUiThread(() -> {
                dismissLoading();
                NinjaToast.show(this, getString(R.string.userscript_install_success, script.getName()));
                reloadScripts();
            });
        });
    }

    private void overwriteAsync(UserScript existing, UserScriptInstaller.Candidate candidate,
                                List<String> approved, boolean keepSiteRestrictions) {
        showLoading(R.string.userscript_loading);
        executor.execute(() -> {
            UserScript fresh = repository.getScript(existing.getId());
            if (fresh == null) {
                runOnUiThread(() -> {
                    dismissLoading();
                    NinjaToast.show(this, R.string.app_error);
                });
                return;
            }
            if (!keepSiteRestrictions) {
                fresh.setDisabledHosts(new ArrayList<>());
            }
            UserScriptInstaller.overwriteExisting(this, repository, fresh, candidate, approved);
            runOnUiThread(() -> {
                dismissLoading();
                NinjaToast.show(this, getString(R.string.userscript_install_success, fresh.getName()));
                reloadScripts();
            });
        });
    }

    // ------------------------------------------------------------------
    // Updates
    // ------------------------------------------------------------------

    private void checkAllUpdates() {
        List<UserScript> scripts = repository.getAllScripts();
        if (scripts.isEmpty()) {
            NinjaToast.show(this, R.string.userscript_update_none);
            return;
        }
        showLoading(R.string.userscript_update_checking);
        executor.execute(() -> {
            List<UserScriptUpdateManager.CheckResult> results = new ArrayList<>();
            List<String> errors = new ArrayList<>();
            for (UserScript script : scripts) {
                UserScriptUpdateManager.CheckResult result =
                        UserScriptUpdateManager.checkForUpdate(this, script);
                if (result.error) {
                    errors.add(script.getName() + ": " + result.errorMessage);
                } else if (result.updateAvailable) {
                    results.add(result);
                }
            }
            runOnUiThread(() -> {
                dismissLoading();
                if (results.isEmpty()) {
                    String message = getString(R.string.userscript_update_none);
                    if (!errors.isEmpty()) {
                        message += "\n" + String.join("\n", errors);
                    }
                    new MaterialAlertDialogBuilder(this)
                            .setTitle(R.string.userscript_update_check_complete)
                            .setMessage(message)
                            .setPositiveButton(R.string.app_ok, null)
                            .show();
                    return;
                }
                StringBuilder summary = new StringBuilder();
                for (UserScriptUpdateManager.CheckResult result : results) {
                    summary.append("• ").append(result.script.getName()).append(": ")
                            .append(result.oldVersion).append(" → ").append(result.newVersion)
                            .append("\n");
                }
                if (!errors.isEmpty()) {
                    summary.append("\n").append(String.join("\n", errors));
                }
                final int[] index = {0};
                new MaterialAlertDialogBuilder(this)
                        .setTitle(R.string.userscript_update_check_complete)
                        .setMessage(summary.toString().trim())
                        .setPositiveButton(R.string.userscript_update_apply, (d, w) -> {
                            index[0] = 0;
                            showNextUpdate(results, index);
                        })
                        .setNegativeButton(R.string.userscript_cancel, null)
                        .show();
            });
        });
    }

    private void showNextUpdate(List<UserScriptUpdateManager.CheckResult> results, int[] index) {
        if (index[0] >= results.size()) {
            reloadScripts();
            return;
        }
        UserScriptUpdateManager.CheckResult result = results.get(index[0]++);
        UserScript fresh = repository.getScript(result.script.getId());
        if (fresh == null) {
            showNextUpdate(results, index);
            return;
        }
        updateSingleScript(fresh, result, () -> showNextUpdate(results, index));
    }

    public static void showUpdateDialog(android.content.Context context,
                                        UserScriptRepository repository,
                                        UserScript script,
                                        UserScriptUpdateManager.CheckResult result,
                                        Runnable onDone) {
        if (result.error) {
            NinjaToast.show(context, context.getString(R.string.userscript_update_failed,
                    result.errorMessage));
            if (onDone != null) {
                onDone.run();
            }
            return;
        }
        if (!result.updateAvailable) {
            NinjaToast.show(context, context.getString(R.string.userscript_up_to_date,
                    script.getName()));
            if (onDone != null) {
                onDone.run();
            }
            return;
        }
        List<CheckBox> boxes = new ArrayList<>();
        List<String> grants = new ArrayList<>();
        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (20 * context.getResources().getDisplayMetrics().density);
        content.setPadding(pad, pad / 2, pad, pad / 2);
        addText(context, content, context.getString(R.string.userscript_update_available,
                result.oldVersion, result.newVersion), 17, true);
        if (!result.addedGrants.isEmpty()) {
            addText(context, content, context.getString(R.string.userscript_update_added_grants)
                    + ": " + String.join(", ", result.addedGrants), 14, true);
        }
        if (!result.removedGrants.isEmpty()) {
            addText(context, content, context.getString(R.string.userscript_update_removed_grants)
                    + ": " + String.join(", ", result.removedGrants), 14, false);
        }
        UserScript candidate = result.candidateScript;
        for (String grant : candidate.getGrants()) {
            if ("none".equalsIgnoreCase(grant)
                    || !UserScriptPermissionManager.isSupportedGrant(grant)) {
                continue;
            }
            CheckBox box = new CheckBox(context);
            box.setText(UserScriptPermissionManager.describeGrant(grant));
            box.setTextSize(13);
            boolean wasApproved = script.getApprovedGrants().contains(grant)
                    || result.addedGrants.contains(grant)
                    && !UserScriptPermissionManager.isHighRisk(grant);
            box.setChecked(wasApproved);
            content.addView(box);
            boxes.add(box);
            grants.add(grant);
        }
        if (!result.warnings.isEmpty()) {
            addText(context, content, context.getString(R.string.userscript_warnings) + ":\n"
                    + String.join("\n", result.warnings), 12, false);
        }
        ScrollView scroll = new ScrollView(context);
        scroll.addView(content);
        AlertDialog dialog = new MaterialAlertDialogBuilder(context)
                .setTitle(R.string.userscript_update_available)
                .setView(scroll)
                .setPositiveButton(R.string.userscript_update_apply, null)
                .setNegativeButton(R.string.userscript_cancel, (d, w) -> {
                    if (onDone != null) {
                        onDone.run();
                    }
                })
                .create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            List<String> approved = collectApproved(grants, boxes);
            dialog.dismiss();
            new Thread(() -> {
                UserScriptRepository repo = new UserScriptRepository(context);
                UserScript live = repo.getScript(script.getId());
                UserScriptUpdateManager.ApplyResult applied =
                        UserScriptUpdateManager.applyUpdate(context, repo, live, result, approved);
                if (context instanceof android.app.Activity) {
                    ((android.app.Activity) context).runOnUiThread(() -> {
                        if (applied.success) {
                            NinjaToast.show(context, context.getString(
                                    R.string.userscript_update_applied, result.newVersion));
                        } else {
                            NinjaToast.show(context, context.getString(
                                    R.string.userscript_update_failed, applied.message));
                        }
                        if (onDone != null) {
                            onDone.run();
                        }
                    });
                }
            }).start();
        });
    }

    private void updateSingleScript(UserScript script, UserScriptUpdateManager.CheckResult result,
                                    Runnable onDone) {
        showUpdateDialog(this, repository, script, result, onDone);
    }

    // ------------------------------------------------------------------
    // Export
    // ------------------------------------------------------------------

    private void exportAllToUri(Uri uri) {
        List<UserScript> scripts = repository.getAllScripts();
        showLoading(R.string.userscript_loading);
        executor.execute(() -> {
            try {
                OutputStream raw = getContentResolver().openOutputStream(uri);
                if (raw == null) {
                    throw new IOException("Unable to open output");
                }
                try (OutputStream out = raw; ZipOutputStream zip = new ZipOutputStream(out)) {
                    Set<String> usedNames = new HashSet<>();
                    for (UserScript script : scripts) {
                        String base = script.getName().replaceAll("[^A-Za-z0-9._-]", "_");
                        if (base.isEmpty()) {
                            base = "script_" + script.getId();
                        }
                        String entryName = base + ".user.js";
                        int suffix = 1;
                        while (!usedNames.add(entryName)) {
                            entryName = base + "_" + (suffix++) + ".user.js";
                        }
                        zip.putNextEntry(new ZipEntry(entryName));
                        zip.write(script.getScript().getBytes(java.nio.charset.StandardCharsets.UTF_8));
                        zip.closeEntry();
                    }
                }
                runOnUiThread(() -> {
                    dismissLoading();
                    NinjaToast.show(this, getString(R.string.userscript_exported, "userscripts.zip"));
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    dismissLoading();
                    NinjaToast.show(this, getString(R.string.userscript_export_failed,
                            e.getMessage() == null ? e.toString() : e.getMessage()));
                });
            }
        });
    }

    // ------------------------------------------------------------------
    // Adapter callbacks
    // ------------------------------------------------------------------

    @Override
    public void onOpen(UserScript script) {
        Intent intent = new Intent(this, UserScriptDetailActivity.class);
        intent.putExtra(UserScriptDetailActivity.EXTRA_SCRIPT_ID, script.getId());
        startActivity(intent);
    }

    @Override
    public void onToggle(UserScript script, boolean enabled) {
        script.setTempDisabled(false);
        repository.setActive(script, enabled);
        reloadScripts();
    }

    @Override
    public void onSelectionChanged() {
        batchCount.setText(getString(R.string.userscript_selected, adapter.selectedCount()));
    }

    // ------------------------------------------------------------------
    // Dialog helpers
    // ------------------------------------------------------------------

    private ScrollView wrapScroll(LinearLayout content) {
        ScrollView scroll = new ScrollView(this);
        scroll.addView(content);
        return scroll;
    }

    private void addText(LinearLayout parent, String text, int sp, boolean bold) {
        addText(this, parent, text, sp, bold);
    }

    private static void addText(android.content.Context context, LinearLayout parent,
                                String text, int sp, boolean bold) {
        TextView view = new TextView(context);
        view.setText(text);
        view.setTextSize(sp);
        if (bold) {
            view.setTypeface(view.getTypeface(), android.graphics.Typeface.BOLD);
        }
        view.setPadding(0, 4, 0, 4);
        parent.addView(view);
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density);
    }

    private void showLoading(int messageRes) {
        dismissLoading();
        loadingDialog = new MaterialAlertDialogBuilder(this)
                .setMessage(messageRes)
                .setCancelable(false)
                .create();
        loadingDialog.show();
    }

    private void dismissLoading() {
        if (loadingDialog != null && loadingDialog.isShowing()) {
            loadingDialog.dismiss();
        }
        loadingDialog = null;
    }

    // Keep the legacy constant referenced so old clipboard/paste flows remain explicit.
    @SuppressWarnings("unused")
    private static boolean looksLikeUserScript(String source) {
        return source != null && source.contains(META_BEGIN);
    }
}
