package com.uni.paylink.reconciliation.service;

import com.uni.paylink.Money;
import com.uni.paylink.payment.dto.PaymentView;
import com.uni.paylink.payment.service.PaymentService;
import com.uni.paylink.platform.service.AuditService;
import com.uni.paylink.reconciliation.dto.ReconciliationDiffView;
import com.uni.paylink.reconciliation.dto.ReconciliationReport;
import com.uni.paylink.reconciliation.dto.SettlementLine;
import com.uni.paylink.reconciliation.entity.ReconciliationDiff;
import com.uni.paylink.reconciliation.entity.ReconciliationRun;
import com.uni.paylink.reconciliation.entity.SettlementRecord;
import com.uni.paylink.reconciliation.enums.DiffType;
import com.uni.paylink.reconciliation.enums.MatchResult;
import com.uni.paylink.reconciliation.exception.InvalidReconciliationRequestException;
import com.uni.paylink.reconciliation.exception.ReconciliationRunNotFoundException;
import com.uni.paylink.reconciliation.repository.ReconciliationDiffRepository;
import com.uni.paylink.reconciliation.repository.ReconciliationRunRepository;
import com.uni.paylink.reconciliation.repository.SettlementRecordRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/**
 * US-25 / FR-26: compares a biller's settlement file with PayLink's payments.
 *
 * <p>The service calls Payment Processing only through its public service port (ADR-0002), so
 * it never reads the payments table and Payment Processing never imports reconciliation. A
 * settlement line that names a Failed payment is recorded as a discrepancy and the payment is
 * left untouched (HC-07); an Unknown payment in the file is captured, and one missing from the
 * file is failed and refunded through the same state machine.
 */
@Service
public class ReconciliationService {

    private static final Pattern BILLER_CODE = Pattern.compile("^[A-Z][A-Z0-9_]{1,29}$");

    private final ReconciliationRunRepository runs;
    private final SettlementRecordRepository records;
    private final ReconciliationDiffRepository diffs;
    private final SettlementCsvParser parser;
    private final PaymentService payments;
    private final AuditService audit;
    private final Clock clock;

    public ReconciliationService(ReconciliationRunRepository runs, SettlementRecordRepository records,
            ReconciliationDiffRepository diffs, SettlementCsvParser parser, PaymentService payments,
            AuditService audit, Clock clock) {
        this.runs = runs;
        this.records = records;
        this.diffs = diffs;
        this.parser = parser;
        this.payments = payments;
        this.audit = audit;
        this.clock = clock;
    }

    /** Parses the file, compares every line and resolves Unknown payments, then stores the report. */
    public ReconciliationReport run(String billerCode, String settlementCsv, UUID actorId) {
        Objects.requireNonNull(actorId, "actorId");
        String code = billerCode(billerCode);
        List<SettlementLine> lines = parser.parse(settlementCsv);
        ReconciliationRun run = runs.save(ReconciliationRun.start(code, Instant.now(clock)));
        int matched = 0;
        int discrepancies = 0;
        int captured = 0;
        int refunded = 0;
        try {
            Set<String> listed = new HashSet<>();
            for (SettlementLine line : lines) {
                listed.add(line.reference());
                MatchResult result = processLine(run.getId(), code, line);
                if (result == MatchResult.MATCHED) {
                    matched++;
                } else if (result == MatchResult.CAPTURED_UNKNOWN) {
                    matched++;
                    captured++;
                } else {
                    discrepancies++;
                }
            }
            for (PaymentView unknown : payments.unknownPaymentsForBiller(code)) {
                if (listed.contains(unknown.reference())) {
                    continue;
                }
                if (refundMissing(unknown, run.getId())) {
                    refunded++;
                } else {
                    discrepancies++;
                }
            }
            run.complete(lines.size(), matched, discrepancies, captured, refunded, Instant.now(clock));
            runs.save(run);
        } catch (RuntimeException unexpected) {
            run.fail(unexpected.getMessage(), Instant.now(clock));
            runs.save(run);
            throw unexpected;
        }
        Map<String, Object> auditDetails = new LinkedHashMap<>();
        auditDetails.put("settlementRecords", lines.size());
        auditDetails.put("matched", matched);
        auditDetails.put("discrepancies", discrepancies);
        auditDetails.put("capturedUnknown", captured);
        auditDetails.put("refundedUnknown", refunded);
        audit.record(actorId, "RECONCILIATION_RUN", "RECONCILIATION_RUN", run.getId().toString(),
                "Reconciled " + code + " settlement file", auditDetails);
        return report(run, diffs.findByRunIdOrderByCreatedAtAscIdAsc(run.getId()));
    }

    /** One stored run and its differences for support to review. */
    public ReconciliationReport find(UUID runId) {
        ReconciliationRun run = runs.findById(runId)
                .orElseThrow(() -> new ReconciliationRunNotFoundException(runId));
        return report(run, diffs.findByRunIdOrderByCreatedAtAscIdAsc(runId));
    }

    private MatchResult processLine(UUID runId, String billerCode, SettlementLine line) {
        Instant now = Instant.now(clock);
        Optional<PaymentView> found;
        try {
            found = payments.findForReconciliation(line.reference());
        } catch (RuntimeException failure) {
            return recordDiscrepancy(runId, billerCode, line, null, null, DiffType.PROCESSING_ERROR,
                    "Could not read payment " + line.reference() + ": " + failure.getMessage(), now);
        }
        if (found.isEmpty()) {
            return recordDiscrepancy(runId, billerCode, line, null, null, DiffType.PAYMENT_NOT_FOUND,
                    "Settlement file lists " + line.reference() + " but PayLink has no such payment",
                    now);
        }
        PaymentView payment = found.get();
        if (!billerCode.equals(payment.billerCode())) {
            return recordDiscrepancy(runId, billerCode, line, payment, payment.status(),
                    DiffType.BILLER_MISMATCH, "Settlement file for " + billerCode
                            + " lists payment " + line.reference() + " of biller " + payment.billerCode(),
                    now);
        }
        if (payment.billAmount().compareTo(new Money(line.amount())) != 0) {
            return recordDiscrepancy(runId, billerCode, line, payment, payment.status(),
                    DiffType.AMOUNT_MISMATCH, "Settlement amount " + line.amount()
                            + " does not match bill amount " + payment.billAmount().amount() + " for "
                            + line.reference(), now);
        }
        return switch (payment.status()) {
            case "COMPLETED" -> {
                records.save(SettlementRecord.of(runId, billerCode, line, MatchResult.MATCHED, now));
                yield MatchResult.MATCHED;
            }
            case "UNKNOWN" -> reconcileUnknown(runId, billerCode, line, payment, now);
            case "FAILED", "REFUNDED" -> recordDiscrepancy(runId, billerCode, line, payment,
                    payment.status(), DiffType.SETTLED_BUT_FAILED, "Settlement file lists "
                            + line.reference() + " as received, but PayLink has it as "
                            + payment.status(), now);
            case "REJECTED" -> recordDiscrepancy(runId, billerCode, line, payment, payment.status(),
                    DiffType.SETTLED_BUT_REJECTED, "Settlement file lists " + line.reference()
                            + " as received, but PayLink rejected it", now);
            case "INITIATED", "FUNDS_HELD", "SENT_TO_BILLER" -> recordDiscrepancy(runId, billerCode,
                    line, payment, payment.status(), DiffType.SETTLED_BUT_IN_FLIGHT,
                    "Settlement file lists " + line.reference() + " as received while PayLink has it as "
                            + payment.status(), now);
            default -> recordDiscrepancy(runId, billerCode, line, payment, payment.status(),
                    DiffType.PROCESSING_ERROR, "Payment " + line.reference()
                            + " has an unexpected status " + payment.status(), now);
        };
    }

    private MatchResult reconcileUnknown(UUID runId, String billerCode, SettlementLine line,
            PaymentView payment, Instant now) {
        PaymentView resolved;
        try {
            resolved = payments.reconcileAsReceived(line.reference(), line.billerReference());
        } catch (RuntimeException failure) {
            return recordDiscrepancy(runId, billerCode, line, payment, payment.status(),
                    DiffType.PROCESSING_ERROR, "Could not capture Unknown payment " + line.reference()
                            + ": " + failure.getMessage(), now);
        }
        if (!"COMPLETED".equals(resolved.status())) {
            return recordDiscrepancy(runId, billerCode, line, payment, resolved.status(),
                    DiffType.SETTLED_BUT_FAILED, "Settlement file lists " + line.reference()
                            + " as received, but reconciliation left the payment as "
                            + resolved.status(), now);
        }
        records.save(SettlementRecord.of(runId, billerCode, line, MatchResult.CAPTURED_UNKNOWN, now));
        return MatchResult.CAPTURED_UNKNOWN;
    }

    /** Refunds an Unknown payment missing from the file; returns false when that step failed. */
    private boolean refundMissing(PaymentView unknown, UUID runId) {
        try {
            PaymentView resolved = payments.reconcileAsNotFound(unknown.reference());
            return "REFUNDED".equals(resolved.status()) || "FAILED".equals(resolved.status());
        } catch (RuntimeException failure) {
            diffs.save(ReconciliationDiff.of(runId, null, unknown.id(), unknown.reference(),
                    unknown.status(), DiffType.PROCESSING_ERROR, unknown.billAmount(), null,
                    "Could not refund Unknown payment " + unknown.reference() + ": "
                            + failure.getMessage(), Instant.now(clock)));
            return false;
        }
    }

    private MatchResult recordDiscrepancy(UUID runId, String billerCode, SettlementLine line,
            PaymentView payment, String paymentStatus, DiffType type, String details, Instant now) {
        SettlementRecord record = records.save(
                SettlementRecord.of(runId, billerCode, line, MatchResult.DISCREPANCY, now));
        diffs.save(ReconciliationDiff.of(runId, record.getId(),
                payment == null ? null : payment.id(), line.reference(), paymentStatus, type,
                payment == null ? null : payment.billAmount(), new Money(line.amount()),
                details, now));
        return MatchResult.DISCREPANCY;
    }

    private ReconciliationReport report(ReconciliationRun run, List<ReconciliationDiff> stored) {
        List<ReconciliationDiffView> views = stored.stream()
                .map(diff -> new ReconciliationDiffView(diff.getId(), diff.getDiffType().name(),
                        diff.getPaymentReference(), diff.getPaymentId(), diff.getPaymentStatus(),
                        moneyOrNull(diff.getPaymentAmount()), moneyOrNull(diff.getSettledAmount()),
                        diff.getDetails(), diff.getCreatedAt()))
                .toList();
        return new ReconciliationReport(run.getId(), run.getBillerCode(), run.getStatus().name(),
                run.getStartedAt(), run.getFinishedAt(), run.getSettlementRecords(), run.getMatched(),
                run.getDiscrepancies(), run.getCapturedUnknown(), run.getRefundedUnknown(),
                run.getError(), views);
    }

    private static Money moneyOrNull(BigDecimal amount) {
        return amount == null ? null : new Money(amount);
    }

    private static String billerCode(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new InvalidReconciliationRequestException("billerCode is required");
        }
        String code = raw.trim().toUpperCase(Locale.ROOT);
        if (!BILLER_CODE.matcher(code).matches()) {
            throw new InvalidReconciliationRequestException(
                    "billerCode must start with a letter and contain only A-Z, 0-9 and _");
        }
        return code;
    }
}
