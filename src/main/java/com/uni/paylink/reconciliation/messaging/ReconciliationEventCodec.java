package com.uni.paylink.reconciliation.messaging;

import com.uni.paylink.PaymentCompletedEvent;
import com.uni.paylink.PaymentEvent;
import com.uni.paylink.PaymentFailedEvent;
import java.util.Objects;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Codec for the shared payment-event JSON envelope (ADR-0004), kept inside the reconciliation
 * module so it does not import the notification transport classes.
 *
 * <p>The envelope is the same contract {@code PaymentEventCodec} writes: an explicit event type
 * ({@code PAYMENT_COMPLETED} or {@code PAYMENT_FAILED}) plus the event payload, with no reliance
 * on Java class names or broker type headers.
 */
@Component
public class ReconciliationEventCodec {

    static final String COMPLETED = "PAYMENT_COMPLETED";
    static final String FAILED = "PAYMENT_FAILED";

    private final JsonMapper json;

    public ReconciliationEventCodec(JsonMapper json) {
        this.json = Objects.requireNonNull(json, "json");
    }

    public byte[] encode(PaymentEvent event) {
        Objects.requireNonNull(event, "event must not be null");
        ObjectNode root = json.createObjectNode();
        if (event instanceof PaymentCompletedEvent completed) {
            root.put("eventType", COMPLETED);
            root.set("payload", json.valueToTree(completed));
        } else if (event instanceof PaymentFailedEvent failed) {
            root.put("eventType", FAILED);
            root.set("payload", json.valueToTree(failed));
        } else {
            throw new IllegalArgumentException(
                    "Unsupported payment event: " + event.getClass().getName());
        }
        try {
            return json.writeValueAsBytes(root);
        } catch (JacksonException ex) {
            throw new IllegalArgumentException("Cannot encode payment event", ex);
        }
    }

    public PaymentEvent decode(byte[] body) {
        Objects.requireNonNull(body, "body must not be null");
        try {
            JsonNode root = json.readTree(body);
            if (root == null || !root.hasNonNull("eventType") || !root.hasNonNull("payload")) {
                throw new IllegalArgumentException(
                        "Payment event message needs eventType and payload");
            }
            String eventType = root.get("eventType").asText();
            JsonNode payload = root.get("payload");
            return switch (eventType) {
                case COMPLETED -> json.treeToValue(payload, PaymentCompletedEvent.class);
                case FAILED -> json.treeToValue(payload, PaymentFailedEvent.class);
                default -> throw new IllegalArgumentException(
                        "Unknown payment event type: " + eventType);
            };
        } catch (JacksonException ex) {
            throw new IllegalArgumentException("Payment event message is not valid JSON", ex);
        }
    }
}
