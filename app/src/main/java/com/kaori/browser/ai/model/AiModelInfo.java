package com.kaori.browser.ai.model;

/** Model metadata explicitly reported by the provider model catalog. */
public final class AiModelInfo {
    public final String id;
    public final boolean supportsImages;

    public AiModelInfo(String id, boolean supportsImages) {
        this.id = id == null ? "" : id.trim();
        this.supportsImages = supportsImages;
    }
}
