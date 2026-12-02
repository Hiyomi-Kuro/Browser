package com.kaori.browser.view;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.kaori.browser.R;
import com.kaori.browser.download.DownloadNotifications;
import com.kaori.browser.download.DownloadTask;

import java.util.ArrayList;
import java.util.List;

/** RecyclerView adapter for the embedded download list. */
public final class DownloadAdapter extends RecyclerView.Adapter<DownloadAdapter.Holder> {

    public interface Callback {
        void onOpen(DownloadTask task);

        void onPrimary(DownloadTask task);

        void onShare(DownloadTask task);

        void onDelete(DownloadTask task);
    }

    private final Context context;
    private final Callback callback;
    private final List<DownloadTask> items = new ArrayList<>();

    public DownloadAdapter(Context context, Callback callback) {
        this.context = context;
        this.callback = callback;
        setHasStableIds(true);
    }

    public void submit(List<DownloadTask> tasks) {
        items.clear();
        if (tasks != null) {
            items.addAll(tasks);
        }
        notifyDataSetChanged();
    }

    @Override
    public long getItemId(int position) {
        return items.get(position).id.hashCode();
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_download, parent, false);
        return new Holder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        DownloadTask task = items.get(position);
        holder.name.setText(task.fileName);
        holder.status.setText(statusText(task));

        bindProgress(holder.progress, task);
        bindPrimary(holder.primary, task);

        boolean completed = task.status == DownloadTask.Status.COMPLETED;
        holder.share.setVisibility(completed && task.contentUri != null ? View.VISIBLE : View.GONE);

        holder.itemView.setOnClickListener(v -> {
            if (task.status == DownloadTask.Status.COMPLETED) {
                callback.onOpen(task);
            }
        });
        holder.primary.setOnClickListener(v -> callback.onPrimary(task));
        holder.share.setOnClickListener(v -> callback.onShare(task));
        holder.delete.setOnClickListener(v -> callback.onDelete(task));
    }

    private String statusText(DownloadTask task) {
        long done = Math.max(0L, task.downloadedBytes);
        long total = task.totalBytes;
        switch (task.status) {
            case QUEUED:
                return context.getString(R.string.download_status_queued);
            case DOWNLOADING:
                if (total > 0L) {
                    return context.getString(R.string.download_status_downloading,
                            DownloadNotifications.formatBytes(done),
                            DownloadNotifications.formatBytes(total),
                            DownloadNotifications.formatSpeed(task.speedBps));
                }
                return context.getString(R.string.download_status_downloading_unknown,
                        DownloadNotifications.formatBytes(done),
                        DownloadNotifications.formatSpeed(task.speedBps));
            case PAUSED:
                if (total > 0L) {
                    return context.getString(R.string.download_status_paused,
                            DownloadNotifications.formatBytes(done),
                            DownloadNotifications.formatBytes(total));
                }
                return context.getString(R.string.download_status_paused_unknown,
                        DownloadNotifications.formatBytes(done));
            case COMPLETED:
                return context.getString(R.string.download_status_completed,
                        DownloadNotifications.formatBytes(total > 0L ? total : done));
            case FAILED:
                return context.getString(R.string.download_status_failed,
                        task.error == null || task.error.isEmpty() ? "?" : task.error);
            case CANCELED:
            default:
                return context.getString(R.string.download_status_canceled);
        }
    }

    private static void bindProgress(ProgressBar progress, DownloadTask task) {
        switch (task.status) {
            case COMPLETED:
                progress.setIndeterminate(false);
                progress.setProgress(100);
                break;
            case DOWNLOADING:
            case QUEUED:
                if (task.totalBytes > 0L) {
                    progress.setIndeterminate(false);
                    progress.setProgress(task.progressPercent());
                } else {
                    progress.setIndeterminate(true);
                }
                break;
            case PAUSED:
            case FAILED:
                progress.setIndeterminate(false);
                progress.setProgress(task.totalBytes > 0L ? task.progressPercent() : 0);
                break;
            case CANCELED:
            default:
                progress.setIndeterminate(false);
                progress.setProgress(0);
                break;
        }
    }

    private void bindPrimary(ImageButton button, DownloadTask task) {
        switch (task.status) {
            case DOWNLOADING:
            case QUEUED:
                button.setVisibility(View.VISIBLE);
                button.setImageResource(R.drawable.ic_pause);
                button.setContentDescription(context.getString(R.string.download_action_pause));
                break;
            case PAUSED:
            case FAILED:
            case CANCELED:
                button.setVisibility(View.VISIBLE);
                button.setImageResource(R.drawable.ic_play);
                button.setContentDescription(context.getString(R.string.download_action_resume));
                break;
            case COMPLETED:
            default:
                button.setVisibility(View.GONE);
                break;
        }
    }

    static final class Holder extends RecyclerView.ViewHolder {
        final TextView name;
        final TextView status;
        final ProgressBar progress;
        final ImageButton primary;
        final ImageButton share;
        final ImageButton delete;

        Holder(@NonNull View itemView) {
            super(itemView);
            name = itemView.findViewById(R.id.download_name);
            status = itemView.findViewById(R.id.download_status);
            progress = itemView.findViewById(R.id.download_progress);
            primary = itemView.findViewById(R.id.download_primary);
            share = itemView.findViewById(R.id.download_share);
            delete = itemView.findViewById(R.id.download_delete);
        }
    }
}
