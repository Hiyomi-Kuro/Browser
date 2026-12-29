package com.kaori.browser.activity;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.MenuItem;
import android.view.View;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.kaori.browser.R;
import com.kaori.browser.Utils;
import com.kaori.browser.database.UserScript;
import com.kaori.browser.database.UserScriptResource;
import com.kaori.browser.unit.HelperUnit;
import com.kaori.browser.userscript.UserScriptDependencyManager;
import com.kaori.browser.userscript.UserScriptEngine;
import com.kaori.browser.userscript.UserScriptInstaller;
import com.kaori.browser.userscript.UserScriptLogManager;
import com.kaori.browser.userscript.UserScriptMatcher;
import com.kaori.browser.userscript.UserScriptParser;
import com.kaori.browser.userscript.UserScriptPermissionManager;
import com.kaori.browser.userscript.UserScriptRepository;
import com.kaori.browser.userscript.UserScriptUpdateManager;
import com.kaori.browser.view.NinjaToast;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Full detail, permission, dependency and maintenance screen for one userscript. */
public class UserScriptDetailActivity extends AppCompatActivity {

    public static final String EXTRA_SCRIPT_ID = "com.kaori.browser.extra.USERSCRIPT_ID";

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private UserScriptRepository repository;
    private int scriptId;
    private UserScript script;
    private LinearLayout container;
    private AlertDialog loadingDialog;
    private String pendingExportSource;

    private final ActivityResultLauncher<String> exportLauncher =
            registerForActivityResult(new ActivityResultContracts.CreateDocument("text/javascript"),
                    uri -> {
                        if (uri != null) {
                            writeExport(uri);
                        }
                    });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        HelperUnit.initTheme(this);
        setContentView(R.layout.activity_user_script_detail);
        Utils.setStatusBarAppearance(this);
        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        Objects.requireNonNull(getSupportActionBar()).setDisplayHomeAsUpEnabled(true);
        container = findViewById(R.id.detail_container);
        repository = new UserScriptRepository(this);
        scriptId = getIntent().getIntExtra(EXTRA_SCRIPT_ID, -1);
        if (scriptId <= 0) {
            finish();
            return;
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        reload();
    }

    @Override
    protected void onDestroy() {
        executor.shutdownNow();
        dismissLoading();
        super.onDestroy();
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            finish();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private void reload() {
        script = repository.getScript(scriptId);
        if (script == null) {
            finish();
            return;
        }
        if (getSupportActionBar() != null) {
            getSupportActionBar().setTitle(script.getName());
        }
        UserScriptParser.parse(script);
        render();
    }

    private void render() {
        container.removeAllViews();

        addHeader();

        // Status controls
        addSwitchRow(getString(R.string.userscript_enabled), script.isActive() && !script.isTempDisabled(),
                (buttonView, isChecked) -> {
                    script.setTempDisabled(false);
                    repository.setActive(script, isChecked);
                    reload();
                });
        addSwitchRow(getString(R.string.userscript_temp_disabled), script.isTempDisabled(),
                (buttonView, isChecked) -> {
                    script.setTempDisabled(isChecked);
                    if (isChecked) {
                        script.setActive(false);
                    }
                    repository.updateScriptQuietly(script);
                    reload();
                });
        addSwitchRow(getString(R.string.userscript_auto_update), script.isAutoUpdate(),
                (buttonView, isChecked) -> {
                    script.setAutoUpdate(isChecked);
                    repository.updateScriptQuietly(script);
                });

        if (!repository.isGlobalEnabled()) {
            addInfo(getString(R.string.userscript_global_off_notice), true);
        }
        addInfo(getString(R.string.userscript_env_notice,
                UserScriptEngine.injectionModeDescription()), false);
        addInfo(getString(R.string.userscript_running_script), false);

        addSection(getString(R.string.userscript_details_section));
        addKeyValue(getString(R.string.userscript_name), script.getName());
        addKeyValue(getString(R.string.userscript_version),
                script.getVersion().isEmpty() ? "-" : script.getVersion());
        addKeyValue(getString(R.string.userscript_namespace), script.getNameSpace());
        addKeyValue(getString(R.string.userscript_author), script.getAuthor());
        addKeyValue(getString(R.string.userscript_description), script.getDescription());
        addKeyValue("Icon", script.getIconUrl());
        addKeyValue(getString(R.string.userscript_source_url), script.getSourceUrl());
        addKeyValue(getString(R.string.userscript_update_url), script.getUpdateUrl());
        addKeyValue(getString(R.string.userscript_download_url), script.getDownloadUrl());
        addKeyValue(getString(R.string.userscript_run_at), script.getRunAt()
                + (script.isNoFrames() ? " · @noframes" : ""));
        addKeyValue(getString(R.string.userscript_installed_at), formatTime(script.getInstalledAt()));
        addKeyValue(getString(R.string.userscript_updated_at), formatTime(script.getUpdatedAt()));
        addKeyValue(getString(R.string.userscript_last_run),
                script.getLastRunAt() <= 0 ? getString(R.string.userscript_not_run)
                        : formatTime(script.getLastRunAt()));
        addKeyValue(getString(R.string.userscript_last_status),
                script.getLastRunStatus().isEmpty() ? "-" : script.getLastRunStatus());
        if (!script.getLastRunUrl().isEmpty()) {
            addKeyValue("Last URL", script.getLastRunUrl());
        }
        if (!script.getLastError().isEmpty()) {
            addKeyValue(getString(R.string.userscript_last_error), script.getLastError());
        }

        addSection(getString(R.string.userscript_matches));
        if (script.getMatchPatterns().isEmpty() && script.getIncludePatterns().isEmpty()) {
            addInfo(getString(R.string.userscript_no_match), true);
        }
        for (String pattern : script.getMatchPatterns()) {
            addBullet(pattern);
        }
        for (String include : script.getIncludePatterns()) {
            addBullet("include " + include);
        }
        if (!script.getExcludePatterns().isEmpty()) {
            addSection(getString(R.string.userscript_excludes));
            for (String exclude : script.getExcludePatterns()) {
                addBullet("exclude " + exclude);
            }
        }

        // Permissions with toggles
        addSection(getString(R.string.userscript_permissions));
        renderPermissions();

        // Disabled sites
        addSection(getString(R.string.userscript_site_disabled_list));
        renderDisabledHosts();

        // Dependencies
        addSection(getString(R.string.userscript_dependencies));
        renderDependencies();

        // Warnings / errors
        if (!script.getMetadataWarnings().isEmpty() || !script.getMetadataErrors().isEmpty()) {
            addSection(getString(R.string.userscript_warnings));
            for (String error : script.getMetadataErrors()) {
                addInfo(error, true);
            }
            for (String warning : script.getMetadataWarnings()) {
                addInfo(warning, false);
            }
        }

        // Actions
        addSection(getString(R.string.userscript_actions_section));
        addButton(getString(R.string.userscript_check_updates), this::checkUpdate);
        addButton(getString(R.string.userscript_edit_source), this::showEditSourceDialog);
        addButton(getString(R.string.userscript_export_script), () -> {
            pendingExportSource = script.getScript();
            String name = script.getName().replaceAll("[^A-Za-z0-9._-]", "_");
            if (name.isEmpty()) {
                name = "script_" + script.getId();
            }
            exportLauncher.launch(name + ".user.js");
        });
        addButton(getString(R.string.userscript_update_deps), this::updateDependencies);
        addButton(getString(R.string.userscript_manage_logs), () -> {
            Intent intent = new Intent(this, UserScriptLogsActivity.class);
            intent.putExtra(UserScriptLogsActivity.EXTRA_SCRIPT_ID, script.getId());
            startActivity(intent);
        });
        if (!script.getOriginalScript().trim().isEmpty()
                && !script.getOriginalScript().equals(script.getScript())) {
            addButton(getString(R.string.userscript_restore_original), () -> confirmRestore(true));
        }
        if (!script.getBackupScript().trim().isEmpty()) {
            addButton(getString(R.string.userscript_restore_backup), () -> confirmRestore(false));
        }
        addDangerButton(getString(R.string.userscript_delete), this::confirmDelete);
    }

    private void addHeader() {
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(0, 0, 0, 8);
        TextView title = new TextView(this);
        title.setText(script.getName());
        title.setTextSize(22);
        title.setTypeface(title.getTypeface(), android.graphics.Typeface.BOLD);
        header.addView(title);
        TextView sub = new TextView(this);
        String subText = "v" + (script.getVersion().isEmpty() ? "?" : script.getVersion());
        if (!script.getAuthor().isEmpty()) {
            subText += " · " + script.getAuthor();
        }
        sub.setText(subText);
        sub.setTextSize(14);
        sub.setAlpha(0.75f);
        header.addView(sub);
        if (!script.getDescription().isEmpty()) {
            TextView desc = new TextView(this);
            desc.setText(script.getDescription());
            desc.setTextSize(15);
            desc.setPadding(0, 8, 0, 0);
            header.addView(desc);
        }
        container.addView(header);
    }

    private void renderPermissions() {
        boolean any = false;
        for (String grant : script.getGrants()) {
            if ("none".equalsIgnoreCase(grant)) {
                any = true;
                addInfo(getString(R.string.userscript_no_grants), false);
                continue;
            }
            any = true;
            if (!UserScriptPermissionManager.isSupportedGrant(grant)) {
                addInfo(UserScriptPermissionManager.describeGrant(grant), true);
                continue;
            }
            Switch toggle = new Switch(this);
            toggle.setText(UserScriptPermissionManager.describeGrant(grant));
            toggle.setTextSize(13);
            boolean checked = script.getApprovedGrants().contains(grant);
            toggle.setChecked(checked);
            toggle.setOnCheckedChangeListener((buttonView, isChecked) -> {
                if (isChecked && UserScriptPermissionManager.isHighRisk(grant)) {
                    new MaterialAlertDialogBuilder(this)
                            .setTitle(R.string.userscript_allow_high_risk_title)
                            .setMessage(getString(R.string.userscript_allow_high_risk_message, grant))
                            .setPositiveButton(R.string.userscript_allow, (d, w) -> setGrant(grant, true))
                            .setNegativeButton(R.string.userscript_deny, (d, w) -> {
                                buttonView.setChecked(false);
                            })
                            .setOnCancelListener(d -> buttonView.setChecked(false))
                            .show();
                } else {
                    setGrant(grant, isChecked);
                }
            });
            container.addView(toggle);
        }
        if (!any) {
            addInfo(getString(R.string.userscript_no_grants), false);
        }
    }

    private void setGrant(String grant, boolean approved) {
        List<String> grants = new ArrayList<>(script.getApprovedGrants());
        if (approved) {
            if (!grants.contains(grant)) {
                grants.add(grant);
            }
        } else {
            grants.remove(grant);
        }
        script.setApprovedGrants(grants);
        repository.setApprovedGrants(script, grants);
        UserScriptLogManager.info(this, script, "permission",
                (approved ? "Approved " : "Revoked ") + grant);
        reload();
    }

    private void renderDisabledHosts() {
        if (script.getDisabledHosts().isEmpty()) {
            addInfo("-", false);
        }
        for (String host : new ArrayList<>(script.getDisabledHosts())) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            TextView text = new TextView(this);
            text.setText(host);
            text.setTextSize(14);
            text.setLayoutParams(new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(text);
            MaterialButton remove = new MaterialButton(this);
            remove.setText(R.string.userscript_remove);
            remove.setAllCaps(false);
            remove.setOnClickListener(v -> {
                List<String> hosts = new ArrayList<>(script.getDisabledHosts());
                hosts.remove(host);
                script.setDisabledHosts(hosts);
                repository.setDisabledHosts(script, hosts);
                reload();
            });
            row.addView(remove);
            container.addView(row);
        }
        addButton(getString(R.string.userscript_disable_site), this::showAddHostDialog);
    }

    private void showAddHostDialog() {
        EditText input = new EditText(this);
        input.setHint(R.string.userscript_site_hint);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        int pad = dp(20);
        LinearLayout wrapper = new LinearLayout(this);
        wrapper.setPadding(pad, pad / 2, pad, 0);
        wrapper.addView(input);
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.userscript_disable_site)
                .setView(wrapper)
                .setPositiveButton(R.string.userscript_save, (d, w) -> {
                    String value = input.getText().toString().trim().toLowerCase();
                    if (value.contains("://")) {
                        value = UserScriptMatcher.hostOf(value);
                    }
                    if (value.isEmpty()) {
                        return;
                    }
                    List<String> hosts = new ArrayList<>(script.getDisabledHosts());
                    if (!hosts.contains(value)) {
                        hosts.add(value);
                    }
                    script.setDisabledHosts(hosts);
                    repository.setDisabledHosts(script, hosts);
                    NinjaToast.show(this, R.string.userscript_add_site_success);
                    reload();
                })
                .setNegativeButton(R.string.userscript_cancel, null)
                .show();
    }

    private void renderDependencies() {
        if (script.getRequireUrls().isEmpty() && script.getResources().isEmpty()) {
            addInfo("-", false);
            return;
        }
        if (!script.getRequireUrls().isEmpty()) {
            addInfo(getString(R.string.userscript_deps_requires), true);
            for (String require : script.getRequireUrls()) {
                boolean cached = UserScriptDependencyManager.isCached(this, require);
                addBullet(require + " [" + getString(cached
                        ? R.string.userscript_deps_cached : R.string.userscript_deps_missing) + "]");
            }
        }
        if (!script.getResources().isEmpty()) {
            addInfo(getString(R.string.userscript_resources), true);
            for (UserScriptResource resource : script.getResources()) {
                boolean cached = UserScriptDependencyManager.isCached(this, resource.url);
                addBullet(resource.name + " · " + resource.url + " ["
                        + getString(cached ? R.string.userscript_deps_cached
                        : R.string.userscript_deps_missing) + "]");
            }
        }
    }

    // ------------------------------------------------------------------
    // Actions
    // ------------------------------------------------------------------

    private void checkUpdate() {
        showLoading(R.string.userscript_update_checking);
        executor.execute(() -> {
            UserScriptUpdateManager.CheckResult result =
                    UserScriptUpdateManager.checkForUpdate(this, script);
            UserScript fresh = repository.getScript(scriptId);
            runOnUiThread(() -> {
                dismissLoading();
                if (fresh == null) {
                    finish();
                    return;
                }
                Manage_UserScripts.showUpdateDialog(this, repository, fresh, result,
                        this::reload);
            });
        });
    }

    private void showEditSourceDialog() {
        EditText input = new EditText(this);
        input.setHint(R.string.userscript_edit_hint);
        input.setGravity(Gravity.TOP | Gravity.START);
        input.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setText(script.getScript());
        input.setSelection(0);
        ScrollView scroll = new ScrollView(this);
        int pad = dp(14);
        scroll.setPadding(pad, pad / 2, pad, 0);
        scroll.addView(input);
        AlertDialog dialog = new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.userscript_source_edit_title)
                .setView(scroll)
                .setPositiveButton(R.string.userscript_save, null)
                .setNegativeButton(R.string.userscript_cancel, null)
                .create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String source = input.getText().toString();
            if (source.trim().isEmpty()) {
                NinjaToast.show(this, R.string.userscript_empty_source);
                return;
            }
            try {
                final UserScriptInstaller.Candidate candidate =
                        UserScriptInstaller.fromSource(source, script.getSourceUrl(),
                                script.getSourceKind());
                dialog.dismiss();
                saveEditedSource(candidate);
            } catch (UserScriptInstaller.InstallException e) {
                NinjaToast.show(this, getString(R.string.userscript_edit_invalid, e.getMessage()));
            }
        });
    }

    private void saveEditedSource(UserScriptInstaller.Candidate candidate) {
        showLoading(R.string.userscript_loading);
        executor.execute(() -> {
            UserScript fresh = repository.getScript(scriptId);
            if (fresh == null) {
                runOnUiThread(() -> {
                    dismissLoading();
                    finish();
                });
                return;
            }
            String previousSource = fresh.getScript();
            String previousVersion = fresh.getVersion();
            if (!previousSource.equals(candidate.script.getScript())) {
                fresh.setBackupScript(previousSource);
                fresh.setBackupVersion(previousVersion);
            }
            UserScriptInstaller.copyMetadata(fresh, candidate.script);
            List<String> approved = new ArrayList<>();
            for (String grant : fresh.getApprovedGrants()) {
                if (fresh.getGrants().contains(grant)) {
                    approved.add(grant);
                }
            }
            fresh.setApprovedGrants(approved);
            fresh.setUpdatedAt(System.currentTimeMillis());
            UserScriptDependencyManager.ensureDependencies(this, fresh, false);
            UserScriptDependencyManager.cleanupUnused(this, repository.getAllScripts());
            repository.updateScriptQuietly(fresh);
            UserScriptLogManager.info(this, fresh, "edit", "Source edited in manager");
            runOnUiThread(() -> {
                dismissLoading();
                NinjaToast.show(this, R.string.userscript_edit_saved);
                reload();
            });
        });
    }

    private void updateDependencies() {
        showLoading(R.string.userscript_loading);
        executor.execute(() -> {
            UserScript fresh = repository.getScript(scriptId);
            if (fresh == null) {
                runOnUiThread(() -> {
                    dismissLoading();
                    finish();
                });
                return;
            }
            UserScriptDependencyManager.Bundle bundle =
                    UserScriptDependencyManager.ensureDependencies(this, fresh, true);
            UserScriptDependencyManager.cleanupUnused(this, repository.getAllScripts());
            UserScriptEngine.notifyScriptsChanged();
            runOnUiThread(() -> {
                dismissLoading();
                if (bundle.failures.isEmpty()) {
                    NinjaToast.show(this, R.string.userscript_deps_updated);
                } else {
                    NinjaToast.show(this, getString(R.string.userscript_deps_warnings,
                            String.join("; ", bundle.failures)));
                }
                reload();
            });
        });
    }

    private void confirmRestore(boolean original) {
        String source = original ? script.getOriginalScript() : script.getBackupScript();
        if (source.trim().isEmpty()) {
            NinjaToast.show(this, R.string.userscript_no_backup);
            return;
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(original ? R.string.userscript_restore_original
                        : R.string.userscript_restore_backup)
                .setMessage(R.string.userscript_restore_confirm)
                .setPositiveButton(R.string.app_ok, (d, w) -> {
                    showLoading(R.string.userscript_loading);
                    executor.execute(() -> {
                        UserScript fresh = repository.getScript(scriptId);
                        boolean ok = fresh != null && (original
                                ? UserScriptUpdateManager.restoreOriginal(this, repository, fresh)
                                : UserScriptUpdateManager.restoreBackup(this, repository, fresh));
                        UserScript updated = repository.getScript(scriptId);
                        runOnUiThread(() -> {
                            dismissLoading();
                            if (ok && updated != null) {
                                NinjaToast.show(this, getString(R.string.userscript_restored,
                                        updated.getVersion()));
                            } else {
                                NinjaToast.show(this, R.string.userscript_no_backup);
                            }
                            reload();
                        });
                    });
                })
                .setNegativeButton(R.string.userscript_cancel, null)
                .show();
    }

    private void confirmDelete() {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.userscript_delete_title)
                .setMessage(getString(R.string.userscript_delete_message, script.getName()))
                .setPositiveButton(R.string.userscript_delete, (d, w) -> confirmDeleteSecond())
                .setNegativeButton(R.string.userscript_cancel, null)
                .show();
    }

    private void confirmDeleteSecond() {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.userscript_delete_confirm)
                .setMessage(getString(R.string.userscript_delete_confirm_message, script.getName()))
                .setPositiveButton(R.string.userscript_delete, (d, w) -> {
                    String name = script.getName();
                    repository.deleteScript(scriptId);
                    UserScriptLogManager.log(this, -1, "", UserScriptLogManager.LEVEL_INFO,
                            "delete", "Deleted script " + name, null, null);
                    NinjaToast.show(this, getString(R.string.userscript_deleted, name));
                    finish();
                })
                .setNegativeButton(R.string.userscript_cancel, null)
                .show();
    }

    private void writeExport(Uri uri) {
        String source = pendingExportSource;
        if (source == null) {
            return;
        }
        executor.execute(() -> {
            try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                if (out == null) {
                    throw new IOException("Unable to open output");
                }
                out.write(source.getBytes(StandardCharsets.UTF_8));
                runOnUiThread(() -> NinjaToast.show(this,
                        getString(R.string.userscript_exported, script.getName())));
            } catch (Exception e) {
                runOnUiThread(() -> NinjaToast.show(this, getString(R.string.userscript_export_failed,
                        e.getMessage() == null ? e.toString() : e.getMessage())));
            }
        });
    }

    // ------------------------------------------------------------------
    // View builders
    // ------------------------------------------------------------------

    private void addSection(String title) {
        TextView view = new TextView(this);
        view.setText(title);
        view.setTextSize(16);
        view.setTypeface(view.getTypeface(), android.graphics.Typeface.BOLD);
        view.setPadding(0, dp(16), 0, dp(4));
        container.addView(view);
    }

    private void addInfo(String text, boolean emphasize) {
        TextView view = new TextView(this);
        view.setText(text == null || text.isEmpty() ? "-" : text);
        view.setTextSize(13);
        view.setPadding(0, dp(3), 0, dp(3));
        if (emphasize) {
            view.setTextColor(0xFFB3261E);
        }
        container.addView(view);
    }

    private void addBullet(String text) {
        TextView view = new TextView(this);
        view.setText("• " + text);
        view.setTextSize(13);
        view.setPadding(dp(8), dp(2), 0, dp(2));
        container.addView(view);
    }

    private void addKeyValue(String key, String value) {
        if (value == null || value.isEmpty()) {
            return;
        }
        TextView view = new TextView(this);
        view.setText(key + ": " + value);
        view.setTextSize(13);
        view.setPadding(0, dp(2), 0, dp(2));
        container.addView(view);
    }

    private void addSwitchRow(String label, boolean checked, CompoundButton.OnCheckedChangeListener listener) {
        Switch toggle = new Switch(this);
        toggle.setText(label);
        toggle.setTextSize(14);
        toggle.setChecked(checked);
        toggle.setOnCheckedChangeListener(listener);
        toggle.setPadding(0, dp(6), 0, dp(6));
        container.addView(toggle);
    }

    private void addButton(String label, Runnable action) {
        MaterialButton button = new MaterialButton(this);
        button.setText(label);
        button.setAllCaps(false);
        button.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        button.setOnClickListener(v -> action.run());
        container.addView(button);
    }

    private void addDangerButton(String label, Runnable action) {
        MaterialButton button = new MaterialButton(this);
        button.setText(label);
        button.setAllCaps(false);
        button.setTextColor(0xFFB3261E);
        button.setOnClickListener(v -> action.run());
        container.addView(button);
    }

    private String formatTime(long time) {
        if (time <= 0) {
            return "-";
        }
        return DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                .format(new Date(time));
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
}
