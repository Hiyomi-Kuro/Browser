package com.kaori.browser.ai.ui;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.text.method.LinkMovementMethod;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.kaori.browser.R;
import com.kaori.browser.ai.chat.ChatMessage;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Renders the chat, agent steps, tool results and reports in one list. */
public final class AiMessageAdapter extends RecyclerView.Adapter<AiMessageAdapter.Holder> {

    private static final int COLOR_ERROR = 0xFFF29B96;
    private static final int COLOR_WARNING = 0xFFF3DA9B;
    private static final int COLOR_ACCENT = 0xFFA2BCFF;
    private static final int COLOR_MUTED = 0xFF8F8F8F;
    private static final int COLOR_TEXT = 0xFFF0F0F0;
    private static final int COLOR_BASE = 0xFFB0B0B0;
    private static final int COLOR_CODE_BG = 0xFF1A1A1A;

    private final Context context;
    private final List<ChatMessage> items = new ArrayList<>();

    public AiMessageAdapter(Context context) {
        this.context = context;
    }

    public void add(ChatMessage message) {
        if (message == null) {
            return;
        }
        items.add(message);
        notifyItemInserted(items.size() - 1);
    }

    public boolean updateLast(ChatMessage message) {
        if (items.isEmpty()) {
            return false;
        }
        items.set(items.size() - 1, message);
        notifyItemChanged(items.size() - 1);
        return true;
    }

    /** Replaces the item at {@code index}; progress messages may be appended after it. */
    public boolean updateAt(int index, ChatMessage message) {
        if (index < 0 || index >= items.size()) {
            return false;
        }
        items.set(index, message);
        notifyItemChanged(index);
        return true;
    }

    public ChatMessage last() {
        return items.isEmpty() ? null : items.get(items.size() - 1);
    }

    public boolean isEmpty() {
        return items.isEmpty();
    }
    public List<ChatMessage> items() {
        return Collections.unmodifiableList(items);
    }

    public void clear() {
        items.clear();
        notifyDataSetChanged();
    }

    public String lastText() {
        for (int i = items.size() - 1; i >= 0; i--) {
            ChatMessage message = items.get(i);
            if (message.getKind() == ChatMessage.Kind.ASSISTANT
                    || message.getKind() == ChatMessage.Kind.REPORT) {
                return message.getText();
            }
        }
        return "";
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_ai_message, parent, false);
        return new Holder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        ChatMessage message = items.get(position);
        holder.header.setText(headerFor(message));
        holder.header.setTextColor(headerColorFor(message));
        int bodyColor = bodyColorFor(message);
        holder.body.setTextColor(bodyColor);
        String body = message.getText();
        holder.body.setText(MarkdownSpannable.render(
                body == null || body.isEmpty() ? "…" : body,
                bodyColor, COLOR_MUTED, COLOR_ACCENT, COLOR_WARNING, COLOR_CODE_BG));
        holder.body.setTextIsSelectable(
                message.getKind() == ChatMessage.Kind.ASSISTANT
                        || message.getKind() == ChatMessage.Kind.REPORT
                        || message.getKind() == ChatMessage.Kind.TOOL);
        holder.body.setLinksClickable(true);
        holder.body.setMovementMethod(LinkMovementMethod.getInstance());
    }

    private String headerFor(ChatMessage message) {
        switch (message.getKind()) {
            case USER:
                return context.getString(R.string.ai_label_you);
            case ASSISTANT:
                return tagged(context.getString(R.string.ai_label_ai), message.getTag());
            case PAGE:
                return tagged(context.getString(R.string.ai_label_page), message.getTag());
            case STEP:
                return stepLabel(message.getTag());
            case TOOL:
                return tagged(context.getString(R.string.ai_label_tool), message.getTag());
            case ERROR:
                return context.getString(R.string.ai_label_error);
            case REPORT:
                return context.getString(R.string.ai_label_report);
            case CONFIRM:
                return context.getString(R.string.ai_label_confirm);
            case SYSTEM:
            default:
                return context.getString(R.string.ai_label_ai);
        }
    }

    private String stepLabel(String tag) {
        try {
            return context.getString(R.string.ai_label_step, Integer.parseInt(tag.trim()));
        } catch (Exception e) {
            return context.getString(R.string.ai_label_step, 0);
        }
    }

    private static String tagged(String base, String tag) {
        return tag == null || tag.trim().isEmpty() ? base : base + " · " + tag;
    }

    private int headerColorFor(ChatMessage message) {
        switch (message.getKind()) {
            case USER:
                return COLOR_ACCENT;
            case ERROR:
                return COLOR_ERROR;
            case STEP:
            case CONFIRM:
                return COLOR_WARNING;
            default:
                return COLOR_MUTED;
        }
    }

    private int bodyColorFor(ChatMessage message) {
        switch (message.getKind()) {
            case USER:
            case ASSISTANT:
            case REPORT:
                return COLOR_TEXT;
            case ERROR:
                return COLOR_ERROR;
            case STEP:
            case CONFIRM:
            case SYSTEM:
                return COLOR_MUTED;
            case PAGE:
            case TOOL:
            default:
                return COLOR_BASE;
        }
    }

    static final class Holder extends RecyclerView.ViewHolder {
        final TextView header;
        final TextView body;

        Holder(View itemView) {
            super(itemView);
            header = itemView.findViewById(R.id.ai_item_header);
            body = itemView.findViewById(R.id.ai_item_body);
        }
    }
}
