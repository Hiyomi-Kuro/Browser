package com.kaori.browser.view;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.kaori.browser.R;
import com.kaori.browser.database.UserScript;
import com.kaori.browser.userscript.UserScriptPermissionManager;
import com.kaori.browser.userscript.UserScriptRepository;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Card list adapter for the userscript manager. */
public class UserScriptAdapter extends RecyclerView.Adapter<UserScriptAdapter.Holder> {

    public interface Callback {
        void onOpen(UserScript script);

        void onToggle(UserScript script, boolean enabled);

        void onSelectionChanged();
    }

    private final Context context;
    private final Callback callback;
    private final UserScriptRepository repository;
    private final List<UserScript> items = new ArrayList<>();
    private final Set<Integer> selected = new HashSet<>();
    private boolean batchMode;

    public UserScriptAdapter(Context context, Callback callback) {
        this.context = context;
        this.callback = callback;
        this.repository = new UserScriptRepository(context);
    }

    public void submit(List<UserScript> scripts) {
        items.clear();
        items.addAll(scripts);
        Set<Integer> validIds = new HashSet<>();
        for (UserScript script : scripts) {
            validIds.add(script.getId());
        }
        selected.retainAll(validIds);
        notifyDataSetChanged();
    }

    public List<UserScript> items() {
        return new ArrayList<>(items);
    }

    public void setBatchMode(boolean enabled) {
        batchMode = enabled;
        if (!batchMode) {
            selected.clear();
        }
        notifyDataSetChanged();
    }

    public boolean isBatchMode() {
        return batchMode;
    }

    public int selectedCount() {
        return selected.size();
    }

    public Set<Integer> selectedIds() {
        return new HashSet<>(selected);
    }

    public Boolean toggleSelection(int scriptId) {
        if (selected.contains(scriptId)) {
            selected.remove(scriptId);
            return false;
        }
        selected.add(scriptId);
        return true;
    }

    public void clearSelection() {
        selected.clear();
        notifyDataSetChanged();
        callback.onSelectionChanged();
    }

    public void move(int from, int to) {
        if (from < 0 || to < 0 || from >= items.size() || to >= items.size()) {
            return;
        }
        UserScript moved = items.remove(from);
        items.add(to, moved);
        notifyItemMoved(from, to);
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_user_script, parent, false);
        return new Holder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        UserScript script = items.get(position);
        holder.name.setText(script.getName());
        String version = script.getVersion();
        holder.version.setText(version.isEmpty() ? "" : "v" + version);
        String description = script.getDescription();
        holder.description.setText(description);
        holder.description.setVisibility(description.isEmpty() ? View.GONE : View.VISIBLE);

        int matches = script.getMatchPatterns().size() + script.getIncludePatterns().size();
        StringBuilder meta = new StringBuilder();
        meta.append(matches).append(" site").append(matches == 1 ? "" : "s");
        meta.append(" · ").append(script.getRunAt());
        if (script.isNoFrames()) {
            meta.append(" · noframes");
        }
        if (script.isTempDisabled()) {
            meta.append(" · ").append(context.getString(R.string.userscript_temp_disabled));
        } else if (!script.isActive()) {
            meta.append(" · ").append(context.getString(R.string.userscript_disabled));
        }
        int granted = script.getApprovedGrants().size();
        if (granted > 0) {
            meta.append(" · ").append(granted).append(" grant").append(granted == 1 ? "" : "s");
        }
        holder.meta.setText(meta.toString());

        holder.check.setVisibility(batchMode ? View.VISIBLE : View.GONE);
        if (batchMode) {
            holder.check.setOnCheckedChangeListener(null);
            holder.check.setChecked(selected.contains(script.getId()));
            holder.check.setOnCheckedChangeListener((buttonView, isChecked) -> {
                if (isChecked) {
                    selected.add(script.getId());
                } else {
                    selected.remove(script.getId());
                }
                callback.onSelectionChanged();
            });
        } else {
            holder.check.setOnCheckedChangeListener(null);
        }

        holder.switchButton.setOnCheckedChangeListener(null);
        holder.switchButton.setChecked(script.isActive() && !script.isTempDisabled());
        holder.switchButton.setVisibility(batchMode ? View.GONE : View.VISIBLE);
        holder.switchButton.setOnCheckedChangeListener((buttonView, isChecked) -> {
            int pos = holder.getBindingAdapterPosition();
            if (pos != RecyclerView.NO_POSITION && pos < items.size()) {
                UserScript target = items.get(pos);
                callback.onToggle(target, isChecked);
            }
        });

        holder.itemView.setOnClickListener(v -> {
            int pos = holder.getBindingAdapterPosition();
            if (pos == RecyclerView.NO_POSITION || pos >= items.size()) {
                return;
            }
            UserScript target = items.get(pos);
            if (batchMode) {
                boolean nowSelected = toggleSelection(target.getId());
                holder.check.setChecked(nowSelected);
            } else {
                callback.onOpen(target);
            }
        });
        holder.itemView.setOnLongClickListener(v -> {
            if (!batchMode) {
                return false;
            }
            int pos = holder.getBindingAdapterPosition();
            if (pos == RecyclerView.NO_POSITION || pos >= items.size()) {
                return false;
            }
            UserScript target = items.get(pos);
            boolean nowSelected = toggleSelection(target.getId());
            holder.check.setChecked(nowSelected);
            return true;
        });
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class Holder extends RecyclerView.ViewHolder {
        final CheckBox check;
        final ImageView icon;
        final TextView name;
        final TextView version;
        final TextView description;
        final TextView meta;
        final CompoundButton switchButton;

        Holder(@NonNull View itemView) {
            super(itemView);
            check = itemView.findViewById(R.id.userscript_check);
            icon = itemView.findViewById(R.id.userscript_icon);
            name = itemView.findViewById(R.id.userscript_name);
            version = itemView.findViewById(R.id.userscript_version);
            description = itemView.findViewById(R.id.userscript_description);
            meta = itemView.findViewById(R.id.userscript_meta);
            switchButton = itemView.findViewById(R.id.userscript_switch);
        }
    }
}
