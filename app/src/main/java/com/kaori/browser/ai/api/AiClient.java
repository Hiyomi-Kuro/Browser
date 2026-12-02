package com.kaori.browser.ai.api;

import com.kaori.browser.ai.model.ChatRequest;
import com.kaori.browser.ai.model.AiModelInfo;
import com.kaori.browser.ai.model.ChatResponse;

import java.util.ArrayList;
import java.util.List;

/**
 * Replaceable provider interface. Nothing above this layer may depend on a specific
 * vendor, so adding another endpoint only requires a new implementation.
 */
public interface AiClient {

    interface StreamListener {
        void onTextDelta(String text);

        void onReasoningDelta(String text);
    }

    ChatResponse chat(ChatRequest request, CancelToken token, StreamListener listener)
            throws AiException;

    List<String> listModels(CancelToken token) throws AiException;

    /**
     * Returns model IDs with only the image-input capabilities explicitly advertised by
     * the provider. Implementations that expose IDs only remain text-only by default.
     */
    default List<AiModelInfo> listModelCatalog(CancelToken token) throws AiException {
        List<String> ids = listModels(token);
        List<AiModelInfo> catalog = new ArrayList<>(ids.size());
        for (String id : ids) {
            catalog.add(new AiModelInfo(id, false));
        }
        return catalog;
    }

    ChatResponse testConnection(CancelToken token) throws AiException;
}
