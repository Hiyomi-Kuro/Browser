package com.kaori.browser.activity;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.text.method.LinkMovementMethod;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.card.MaterialCardView;
import com.kaori.browser.R;
import com.kaori.browser.ai.reader.ReadLaterStore;
import com.kaori.browser.ai.ui.MarkdownSpannable;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Offline reading library with full text search, saved progress and annotations. */
public final class ReadLaterActivity extends AppCompatActivity {
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private LinearLayout entriesView;
    private TextView emptyView;
    private EditText search;

    @Override
    protected void onCreate(@Nullable Bundle state) {
        super.onCreate(state);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        root.setPadding(pad, pad, pad, pad);
        TextView title = new TextView(this);
        title.setText(R.string.read_later_title);
        title.setTextSize(22);
        root.addView(title);
        search = new EditText(this);
        search.setSingleLine(true);
        search.setHint(R.string.read_later_search);
        root.addView(search);
        ScrollView listScroll = new ScrollView(this);
        entriesView = new LinearLayout(this);
        entriesView.setOrientation(LinearLayout.VERTICAL);
        listScroll.addView(entriesView);
        root.addView(listScroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        emptyView = new TextView(this);
        emptyView.setText(R.string.read_later_empty);
        emptyView.setPadding(0, dp(16), 0, dp(16));
        root.addView(emptyView);
        setContentView(root);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { reload(); }
            @Override public void afterTextChanged(Editable s) { }
        });
        reload();
    }

    @Override
    protected void onDestroy() {
        io.shutdownNow();
        super.onDestroy();
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private void reload() {
        String query = search == null ? "" : search.getText().toString();
        io.execute(() -> {
            List<ReadLaterStore.Entry> entries = ReadLaterStore.list(this, query);
            main.post(() -> render(entries));
        });
    }

    private void render(List<ReadLaterStore.Entry> entries) {
        entriesView.removeAllViews();
        emptyView.setVisibility(entries.isEmpty() ? View.VISIBLE : View.GONE);
        for (ReadLaterStore.Entry entry : entries) {
            MaterialCardView card = new MaterialCardView(this);
            card.setRadius(dp(12));
            card.setCardElevation(dp(2));
            LinearLayout body = new LinearLayout(this);
            body.setOrientation(LinearLayout.VERTICAL);
            body.setPadding(dp(14), dp(12), dp(14), dp(12));
            TextView name = new TextView(this);
            name.setText(entry.title);
            name.setTextSize(17);
            name.setMaxLines(2);
            TextView url = new TextView(this);
            url.setText(entry.url);
            url.setTextSize(12);
            url.setTextColor(0xFF777777);
            url.setMaxLines(1);
            TextView meta = new TextView(this);
            meta.setText(getString(R.string.read_later_progress, entry.progress)
                    + (entry.note.isEmpty() ? "" : " · " + getString(R.string.read_later_has_note)));
            meta.setTextSize(12);
            body.addView(name);
            body.addView(url);
            body.addView(meta);
            card.addView(body);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            params.bottomMargin = dp(10);
            entriesView.addView(card, params);
            card.setOnClickListener(v -> open(entry));
        }
    }

    private void open(ReadLaterStore.Entry entry) {
        ScrollView scroll = new ScrollView(this);
        TextView text = new TextView(this);
        int pad = dp(14);
        text.setPadding(pad, pad, pad, pad);
        text.setTextSize(16);
        text.setText(MarkdownSpannable.render(entry.markdown, text.getCurrentTextColor(),
                0xFF777777, 0xFF315BD6, 0xFF7D341A, 0xFFF2E8DF));
        text.setTextIsSelectable(true);
        text.setMovementMethod(LinkMovementMethod.getInstance());
        scroll.addView(text);
        final int[] latestProgress = {entry.progress};
        final boolean[] deleted = {false};
        scroll.setOnScrollChangeListener((View v, int x, int y, int oldX, int oldY) -> {
            int range = Math.max(0, scroll.getChildAt(0).getHeight() - scroll.getHeight());
            latestProgress[0] = range == 0 ? 100 : Math.round(100f * y / range);
        });
        AlertDialog dialog = new MaterialAlertDialogBuilder(this)
                .setTitle(entry.title)
                .setView(scroll)
                .setPositiveButton(R.string.app_ok, null)
                .setNeutralButton(R.string.read_later_annotate, (d, w) -> editNote(entry))
                .setNegativeButton(R.string.read_later_delete, (d, w) -> {
                    deleted[0] = true;
                    ReadLaterStore.delete(this, entry.id);
                    reload();
                })
                .create();
        dialog.setOnDismissListener(d -> {
            if (!deleted[0]) ReadLaterStore.update(this, entry.id, latestProgress[0], null);
        });
        dialog.show();
        scroll.post(() -> {
            int range = Math.max(0, scroll.getChildAt(0).getHeight() - scroll.getHeight());
            scroll.scrollTo(0, range * entry.progress / 100);
        });
    }

    private void editNote(ReadLaterStore.Entry entry) {
        EditText note = new EditText(this);
        note.setMinLines(3);
        note.setText(entry.note);
        int pad = dp(20);
        note.setPadding(pad, dp(8), pad, 0);
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.read_later_annotate)
                .setView(note)
                .setNegativeButton(R.string.app_cancel, null)
                .setPositiveButton(R.string.app_done, (d, w) -> {
                    ReadLaterStore.update(this, entry.id, -1, note.getText().toString());
                    reload();
                })
                .show();
    }
}
