package com.uni.paylink.integration.controller;

import com.uni.paylink.integration.service.BillerCallbackHandler;
import com.uni.paylink.integration.service.TopUpNetCallbacks;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Where TopUpNet posts the result of a top-up (US-17). The URL is the callbackUrl the adapter
 * sends with every top-up. Answers 503 while no Payment Processing handler exists yet, so
 * TopUpNet retries instead of the result being lost.
 */
@RestController
@RequestMapping("/api/integration/callbacks/topupnet")
public class TopUpNetCallbackController {

    private static final Logger LOG = LoggerFactory.getLogger(TopUpNetCallbackController.class);

    private final TopUpNetCallbacks callbacks;
    private final ObjectProvider<BillerCallbackHandler> handlers;

    public TopUpNetCallbackController(TopUpNetCallbacks callbacks, ObjectProvider<BillerCallbackHandler> handlers) {
        this.callbacks = callbacks;
        this.handlers = handlers;
    }

    @PostMapping
    public ResponseEntity<Void> receive(@RequestBody String body) {
        BillerCallbackHandler handler = handlers.getIfAvailable();
        if (handler == null) {
            LOG.warn("TopUpNet callback received but no BillerCallbackHandler is registered; asking TopUpNet to retry");
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
        }
        try {
            callbacks.handle(body, handler);
            return ResponseEntity.ok().build();
        } catch (IllegalArgumentException e) {
            LOG.warn("Rejected TopUpNet callback: {}", e.getMessage());
            return ResponseEntity.badRequest().build();
        }
    }
}
