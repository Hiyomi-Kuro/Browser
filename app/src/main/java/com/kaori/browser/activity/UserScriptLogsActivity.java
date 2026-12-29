package com.kaori.browser.activity;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.kaori.browser.R;
import com.kaori.browser.Utils;
import com.kaori.browser.database.UserScript;
import com.kaori.browser.database.UserScriptsHelper;
import com.kaori.browser.unit.HelperUnit;
import com.kaori.browser.userscript.UserScriptLogManager;
import com.kaori.browser.userscript.UserScriptRepository;
import com.kaori.browser.view.NinjaToast;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Runtime log viewer with per-script filtering and error stacks. */
public class UserScriptLogsActivity extends AppCompatActivity {

    public static final String EXTRA_SCRIPT_ID = "com.kaori.browser.extra.USERSCRIPT_LOG_ID";

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private Spinner filterSpinner;
    private RecyclerView listView;
    private TextView emptyView;
    private LogAdapter adapter;
    private List<UserScript> scripts = new ArrayList<>();
    private Integer selectedScriptId = null;
    private boolean spinnerReady;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        HelperUnit.initTheme(this);
        setContentView(R.layout.activity_user_script_logs);
        Utils.setStatusBarAppearance(this);
        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        Objects.requireNonNull(getSupportActionBar()).setDisplayHomeAsUpEnabled(true);
        getSupportActionBar().setTitle(R.string.userscript_logs_title);

        filterSpinner = findViewById(R.id.userscript_log_filter);
        listView = findViewById(R.id.userscript_log_list);
        emptyView = findViewById(R.id.userscript_log_empty);
        listView.setLayoutManager(new LinearLayoutManager(this));
        adapter = new LogAdapter();
        listView.setAdapter(adapter);

        int initial = getIntent().getIntExtra(EXTRA_SCRIPT_ID, -1);
        if (initial > 0) {
            selectedScriptId = initial;
        }
        setupFilter();
    }

    private void setupFilter() {
        scripts = new UserScriptRepository(this).getAllScripts();
        List<String> labels = new ArrayList<>();
        labels.add(getString(R.string.userscript_filter_all));
        int selectedIndex = 0;
        for (int i = 0; i < scripts.size(); i++) {
            UserScript script = scripts.get(i);
            labels.add(script.getName());
            if (selectedScriptId != null && selectedScriptId == script.getId()) {
                selectedIndex = i + 1;
            }
        }
        ArrayAdapter<String> spinnerAdapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item, labels);
        spinnerAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        filterSpinner.setAdapter(spinnerAdapter);
        filterSpinner.setSelection(selectedIndex);
        filterSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (position == 0) {
                    selectedScriptId = null;
                } else if (position - 1 < scripts.size()) {
                    selectedScriptId = scripts.get(position - 1).getId();
                }
                spinnerReady = true;
                loadLogs();
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (spinnerReady) {
            loadLogs();
        }
    }

    @Override
    protected void onDestroy() {
        executor.shutdownNow();
        super.onDestroy();
    }

    private void loadLogs() {
        final Integer filter = selectedScriptId;
        executor.execute(() -> {
            List<UserScriptsHelper.LogEntry> entries =
                    UserScriptLogManager.query(this, filter, UserScriptsHelper.MAX_LOG_ROWS);
            runOnUiThread(() -> {
                adapter.submit(entries);
                emptyView.setVisibility(entries.isEmpty() ? View.VISIBLE : View.GONE);
            });
        });
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.menu_user_script_logs, menu);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            finish();
            return true;
        }
        if (item.getItemId() == R.id.userscript_logs_clear) {
            new MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.userscript_logs_clear)
                    .setMessage(R.string.userscript_logs_clear_confirm)
                    .setPositiveButton(R.string.userscript_delete, (d, w) -> {
                        executor.execute(() -> {
                            UserScriptLogManager.clear(this);
                            runOnUiThread(() -> {
                                loadLogs();
                                NinjaToast.show(this, R.string.app_done);
                            });
                        });
                    })
                    .setNegativeButton(R.string.userscript_cancel, null)
                    .show();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private void showDetail(UserScriptsHelper.LogEntry entry) {
        StringBuilder message = new StringBuilder();
        message.append("Script: ").append(entry.scriptName == null || entry.scriptName.isEmpty()
                ? "-" : entry.scriptName).append("\n");
        message.append("Event: ").append(entry.event).append("\n");
        if (entry.url != null && !entry.url.isEmpty()) {
            message.append("URL: ").append(entry.url).append("\n");
        }
        message.append("\n").append(entry.message);
        if (entry.stack != null && !entry.stack.isEmpty()) {
            message.append("\n\n").append(entry.stack);
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.userscript_logs_title)
                .setMessage(message.toString())
                .setPositiveButton(R.string.app_ok, null)
                .show();
    }

    private class LogAdapter extends RecyclerView.Adapter<LogHolder> {
        private final List<UserScriptsHelper.LogEntry> entries = new ArrayList<>();

        void submit(List<UserScriptsHelper.LogEntry> newEntries) {
            entries.clear();
            entries.addAll(newEntries);
            notifyDataSetChanged();
        }

        @NonNull
        @Override
        public LogHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View view = LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.item_script_log, parent, false);
            return new LogHolder(view);
        }

        @Override
        public void onBindViewHolder(@NonNull LogHolder holder, int position) {
            UserScriptsHelper.LogEntry entry = entries.get(position);
            holder.level.setText(entry.level);
            int color = 0;
            if (UserScriptLogManager.LEVEL_ERROR.equals(entry.level)) {
                color = 0xFFB3261E;
            } else if (UserScriptLogManager.LEVEL_WARN.equals(entry.level)) {
                color = 0xFF9A6700;
            }
            if (color != 0) {
                holder.level.setTextColor(color);
            } else {
                holder.level.setTextColor(holder.itemView.getContext()
                        .getColor(android.R.color.darker_gray));
            }
            holder.script.setText(entry.scriptName == null || entry.scriptName.isEmpty()
                    ? "-" : entry.scriptName);
            holder.time.setText(DateFormat.getTimeInstance(DateFormat.MEDIUM)
                    .format(new Date(entry.time)));
            holder.event.setText(entry.event);
            holder.message.setText(entry.message);
            holder.itemView.setOnClickListener(v -> showDetail(entry));
        }

        @Override
        public int getItemCount() {
            return entries.size();
        }
    }

    static class LogHolder extends RecyclerView.ViewHolder {
        final TextView level;
        final TextView script;
        final TextView time;
        final TextView event;
        final TextView message;

        LogHolder(@NonNull View itemView) {
            super(itemView);
            level = itemView.findViewById(R.id.log_level);
            script = itemView.findViewById(R.id.log_script);
            time = itemView.findViewById(R.id.log_time);
            event = itemView.findViewById(R.id.log_event);
            message = itemView.findViewById(R.id.log_message);
        }
    }
}
