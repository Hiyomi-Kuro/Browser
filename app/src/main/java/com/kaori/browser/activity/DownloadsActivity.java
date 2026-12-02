package com.kaori.browser.activity;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.kaori.browser.R;
import com.kaori.browser.Utils;
import com.kaori.browser.download.DownloadCenter;
import com.kaori.browser.download.DownloadNames;
import com.kaori.browser.download.DownloadNotifications;
import com.kaori.browser.download.DownloadTask;
import com.kaori.browser.unit.HelperUnit;
import com.kaori.browser.view.DownloadAdapter;

import java.util.List;
import java.util.Objects;

/** Embedded download list: progress, pause/resume, open, share, delete. */
public final class DownloadsActivity extends AppCompatActivity implements DownloadAdapter.Callback {

    public static final String EXTRA_OPEN_TASK_ID = "com.kaori.browser.extra.OPEN_DOWNLOAD";

    private DownloadCenter center;
    private DownloadAdapter adapter;
    private RecyclerView list;
    private View empty;
    private String pendingOpenId;

    private final DownloadCenter.Listener listener = this::render;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        HelperUnit.initTheme(this);
        setContentView(R.layout.activity_downloads);
        Utils.setStatusBarAppearance(this);

        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        Objects.requireNonNull(getSupportActionBar()).setDisplayHomeAsUpEnabled(true);
        getSupportActionBar().setTitle(R.string.downloads_title);

        list = findViewById(R.id.download_list);
        empty = findViewById(R.id.download_empty);
        list.setLayoutManager(new LinearLayoutManager(this));
        adapter = new DownloadAdapter(this, this);
        list.setAdapter(adapter);

        center = DownloadCenter.get(this);
        center.init();
        center.addListener(listener);

        DownloadNotifications.requestPermissionIfNeeded(this);
        handleIntent(getIntent());
        render(center.snapshot());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
        render(center.snapshot());
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (center != null) {
            render(center.snapshot());
        }
    }

    @Override
    protected void onDestroy() {
        if (center != null) {
            center.removeListener(listener);
        }
        super.onDestroy();
    }

    private void handleIntent(Intent intent) {
        if (intent == null) {
            return;
        }
        String id = intent.getStringExtra(EXTRA_OPEN_TASK_ID);
        if (id != null && !id.isEmpty()) {
            pendingOpenId = id;
            intent.removeExtra(EXTRA_OPEN_TASK_ID);
        }
    }

    private void render(List<DownloadTask> tasks) {
        adapter.submit(tasks);
        empty.setVisibility(tasks.isEmpty() ? View.VISIBLE : View.GONE);
        invalidateOptionsMenu();

        if (pendingOpenId != null) {
            for (DownloadTask task : tasks) {
                if (task.id.equals(pendingOpenId)) {
                    if (task.status == DownloadTask.Status.COMPLETED) {
                        pendingOpenId = null;
                        open(task);
                    }
                    break;
                }
            }
        }
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.menu_downloads, menu);
        return true;
    }

    @Override
    public boolean onPrepareOptionsMenu(Menu menu) {
        MenuItem clear = menu.findItem(R.id.download_clear);
        if (clear != null) {
            clear.setVisible(hasFinished());
        }
        return super.onPrepareOptionsMenu(menu);
    }

    private boolean hasFinished() {
        for (DownloadTask task : center.snapshot()) {
            if (task.status == DownloadTask.Status.COMPLETED
                    || task.status == DownloadTask.Status.CANCELED) {
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            finish();
            return true;
        }
        if (item.getItemId() == R.id.download_clear) {
            int removed = center.clearCompleted();
            if (removed > 0) {
                Toast.makeText(this, getString(R.string.download_cleared, removed),
                        Toast.LENGTH_SHORT).show();
            }
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    @Override
    public void onOpen(DownloadTask task) {
        open(task);
    }

    @Override
    public void onPrimary(DownloadTask task) {
        switch (task.status) {
            case DOWNLOADING:
            case QUEUED:
                center.pause(task.id);
                break;
            case PAUSED:
            case FAILED:
            case CANCELED:
                center.resume(task.id);
                break;
            case COMPLETED:
                open(task);
                break;
            default:
                break;
        }
    }

    @Override
    public void onShare(DownloadTask task) {
        if (task.contentUri == null) {
            Toast.makeText(this, R.string.download_file_missing, Toast.LENGTH_SHORT).show();
            return;
        }
        Uri uri = Uri.parse(task.contentUri);
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType(mimeOf(task));
        send.putExtra(Intent.EXTRA_STREAM, uri);
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivity(Intent.createChooser(send, getString(R.string.download_action_share)));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, R.string.download_no_app, Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public void onDelete(DownloadTask task) {
        boolean active = task.status == DownloadTask.Status.DOWNLOADING
                || task.status == DownloadTask.Status.QUEUED;
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.download_delete_title)
                .setMessage(getString(active
                                ? R.string.download_delete_active_message
                                : R.string.download_delete_message,
                        task.fileName))
                .setPositiveButton(R.string.download_action_delete, (dialog, which) -> center.remove(task.id))
                .setNegativeButton(R.string.app_cancel, null)
                .show();
    }

    private void open(DownloadTask task) {
        if (task.contentUri == null) {
            Toast.makeText(this, R.string.download_file_missing, Toast.LENGTH_SHORT).show();
            return;
        }
        Uri uri = Uri.parse(task.contentUri);
        Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.setDataAndType(uri, mimeOf(task));
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, R.string.download_no_app, Toast.LENGTH_SHORT).show();
        }
    }

    private static String mimeOf(DownloadTask task) {
        if (task.mimeType != null && !task.mimeType.isEmpty()) {
            int semicolon = task.mimeType.indexOf(';');
            return semicolon >= 0 ? task.mimeType.substring(0, semicolon).trim() : task.mimeType;
        }
        return DownloadNames.guessMimeType(task.fileName);
    }
}
