package com.kaori.browser.ai.model;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** One chat message in the provider-neutral format. */
public final class AiMessage {

    public static final String ROLE_SYSTEM = "system";
    public static final String ROLE_USER = "user";
    public static final String ROLE_ASSISTANT = "assistant";
    public static final String ROLE_TOOL = "tool";

    private final String role;
    private final String content;
    private final String toolCallId;
    private final String imageDataUrl;

    public AiMessage(String role, String content) {
        this(role, content, null, null);
    }

    public AiMessage(String role, String content, String toolCallId) {
        this(role, content, toolCallId, null);
    }

    private AiMessage(String role, String content, String toolCallId, String imageDataUrl) {
        this.role = role == null ? ROLE_USER : role;
        this.content = content == null ? "" : content;
        this.toolCallId = toolCallId;
        this.imageDataUrl = imageDataUrl;
    }

    public static AiMessage system(String content) {
        return new AiMessage(ROLE_SYSTEM, content);
    }

    public static AiMessage user(String content) {
        return new AiMessage(ROLE_USER, content);
    }

    public static AiMessage userWithImage(String content, String imageDataUrl) {
        if (imageDataUrl == null || !imageDataUrl.startsWith("data:image/")) {
            return user(content);
        }
        return new AiMessage(ROLE_USER, content, null, imageDataUrl);
    }

    public static AiMessage assistant(String content) {
        return new AiMessage(ROLE_ASSISTANT, content);
    }

    public String getRole() {
        return role;
    }

    public String getContent() {
        return content;
    }

    public String getToolCallId() {
        return toolCallId;
    }

    public String getImageDataUrl() {
        return imageDataUrl;
    }

    public JSONObject toJson() throws JSONException {
        JSONObject object = new JSONObject();
        object.put("role", role);
        if (imageDataUrl == null || imageDataUrl.isEmpty()) {
            object.put("content", content);
        } else {
            JSONArray parts = new JSONArray();
            JSONObject textPart = new JSONObject();
            textPart.put("type", "text");
            textPart.put("text", content);
            parts.put(textPart);

            JSONObject imageUrl = new JSONObject();
            imageUrl.put("url", imageDataUrl);
            JSONObject imagePart = new JSONObject();
            imagePart.put("type", "image_url");
            imagePart.put("image_url", imageUrl);
            parts.put(imagePart);
            object.put("content", parts);
        }
        if (toolCallId != null && !toolCallId.isEmpty()) {
            object.put("tool_call_id", toolCallId);
        }
        return object;
    }
}
