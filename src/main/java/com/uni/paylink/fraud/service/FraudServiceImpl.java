package com.uni.paylink.fraud.service;

import com.uni.paylink.FraudCheckService;
import com.uni.paylink.FraudCheckService.Command;
import com.uni.paylink.FraudCheckService.Decision;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Implements the synchronous fraud port called by Payment Processing before any money moves.
 *
 * <p>The transaction matters for the velocity rule: its ten-minute block must be saved even
 * though the payment that triggered it is rejected. The rest of the chain is read-only.
 */
@Service
public class FraudServiceImpl implements FraudCheckService {

    private final FraudChain chain;

    public FraudServiceImpl(FraudChain chain) {
        this.chain = Objects.requireNonNull(chain, "chain");
    }

    @Override
    @Transactional
    public Decision check(Command command) {
        Objects.requireNonNull(command, "command");
        return chain.validate(command);
    }
}
