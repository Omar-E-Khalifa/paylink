package com.uni.paylink.integration.service;

import com.uni.paylink.integration.dto.BillerResult;
import com.uni.paylink.integration.dto.BillerStatus;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Turns a TopUpNet callback into a BillerResult for Payment Processing (US-17). Duplicates are
 * passed on unchanged: Payment Processing ignores and logs a result for a payment that is
 * already final (design doc, hard case 6).
 */
@Component
public class TopUpNetCallbacks {

    private final JsonMapper json;

    public TopUpNetCallbacks(JsonMapper json) {
        this.json = json;
    }

    /**
     * @throws IllegalArgumentException if the body is not a TopUpNet callback; nothing is delivered
     */
    public void handle(String body, BillerCallbackHandler handler) {
        TopUpNetMessages.TopUpState state;
        try {
            state = json.readValue(body, TopUpNetMessages.TopUpState.class);
        } catch (JacksonException e) {
            throw new IllegalArgumentException("Callback is not valid JSON", e);
        }
        if (state == null || state.clientRef() == null || state.clientRef().isBlank()) {
            throw new IllegalArgumentException("Callback has no clientRef");
        }
        BillerResult result = TopUpNetMessages.toResult(state);
        if (result.status() == BillerStatus.PENDING) {
            throw new IllegalArgumentException("A callback must carry SUCCESS or FAILED");
        }
        handler.onBillerResult(state.clientRef(), result);
    }
}
