package com.uni.paylink.fees.service;

import com.uni.paylink.fees.dto.CreateFeeRuleRequest;
import com.uni.paylink.fees.dto.FeeRuleChangeView;
import com.uni.paylink.fees.dto.FeeRuleView;
import com.uni.paylink.fees.dto.UpdateFeeRuleRequest;
import com.uni.paylink.fees.entity.FeeChangeAction;
import com.uni.paylink.fees.entity.FeeRule;
import com.uni.paylink.fees.entity.FeeRuleChange;
import com.uni.paylink.fees.entity.FeeStrategyType;
import com.uni.paylink.fees.repository.FeeRuleChangeRepository;
import com.uni.paylink.fees.repository.FeeRuleRepository;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Admin side of the fees module (US-21): change a fee without a deployment, and keep a record of
 * every change. {@link FeeService} keeps quoting from the same {@code fee_rules} rows, so a change
 * applies to the next quote, i.e. to new payments.
 *
 * <p>The whole rule is validated in one place before it is written, mirroring the database CHECK:
 * a row has exactly one strategy and only that strategy's parameters.
 */
@Service
@Transactional
public class FeeAdminService {

    private static final ObjectMapper JSON = JsonMapper.builder().build();

    private final FeeRuleRepository rules;
    private final FeeRuleChangeRepository history;

    public FeeAdminService(FeeRuleRepository rules, FeeRuleChangeRepository history) {
        this.rules = rules;
        this.history = history;
    }

    @Transactional(readOnly = true)
    public List<FeeRuleView> allRules() {
        return rules.findAll(Sort.by("serviceCode")).stream().map(FeeRuleView::of).toList();
    }

    @Transactional(readOnly = true)
    public List<FeeRuleChangeView> changes(String serviceCode) {
        return history.findByServiceCodeOrderByChangedAtDesc(normalize(serviceCode)).stream()
                .map(change -> new FeeRuleChangeView(change.getId(), change.getFeeRuleId(),
                        change.getServiceCode(), change.getAction().name(),
                        read(change.getOldValues()), read(change.getNewValues()),
                        change.getChangedBy(), change.getChangedAt()))
                .toList();
    }

    public FeeRuleView create(CreateFeeRuleRequest request, UUID actorId) {
        String code = normalize(request.serviceCode());
        if (rules.findByServiceCode(code).isPresent()) {
            throw new InvalidFeeRuleException("A fee rule for " + code + " already exists");
        }
        FeeStrategyType strategy = strategyOf(request.strategy());
        Values values = new Values(request.fixedAmount(), request.percentage(), request.minFee(),
                request.thresholdAmount(), request.atOrBelowFee(), request.aboveFee());
        validate(strategy, values);

        FeeRule rule = FeeRule.create(code, strategy, values.fixedAmount(), values.percentage(),
                values.minFee(), values.thresholdAmount(), values.atOrBelowFee(), values.aboveFee());
        rules.save(rule);
        saveChange(rule, FeeChangeAction.CREATED, null, actorId);
        return FeeRuleView.of(rule);
    }

    public FeeRuleView update(String serviceCode, UpdateFeeRuleRequest request, UUID actorId) {
        String code = normalize(serviceCode);
        FeeRule rule = rules.findByServiceCode(code)
                .orElseThrow(() -> new UnknownServiceException(serviceCode));
        FeeStrategyType strategy = strategyOf(request.strategy());
        Values values = new Values(request.fixedAmount(), request.percentage(), request.minFee(),
                request.thresholdAmount(), request.atOrBelowFee(), request.aboveFee());
        validate(strategy, values);

        String before = snapshot(rule);
        rule.update(strategy, values.fixedAmount(), values.percentage(), values.minFee(),
                values.thresholdAmount(), values.atOrBelowFee(), values.aboveFee());
        saveChange(rule, FeeChangeAction.UPDATED, before, actorId);
        return FeeRuleView.of(rule);
    }

    private void saveChange(FeeRule rule, FeeChangeAction action, String oldValues, UUID actorId) {
        history.save(FeeRuleChange.of(rule.getId(), rule.getServiceCode(), action, oldValues,
                snapshot(rule), actorId));
    }

    private static FeeStrategyType strategyOf(String strategy) {
        try {
            return FeeStrategyType.valueOf(strategy.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException unknown) {
            throw new InvalidFeeRuleException("Unknown fee strategy: " + strategy);
        }
    }

    /** Mirrors ck_fee_rule_shape: only the parameters of the chosen strategy may be set. */
    private static void validate(FeeStrategyType strategy, Values values) {
        switch (strategy) {
            case FIXED -> {
                requirePositive(values.fixedAmount(), "fixedAmount");
                requireNull(values.percentage(), "percentage");
                requireNull(values.minFee(), "minFee");
                requireNull(values.thresholdAmount(), "thresholdAmount");
                requireNull(values.atOrBelowFee(), "atOrBelowFee");
                requireNull(values.aboveFee(), "aboveFee");
            }
            case PERCENTAGE -> {
                requirePositive(values.percentage(), "percentage");
                requireNonNegative(values.minFee(), "minFee");
                requireNull(values.fixedAmount(), "fixedAmount");
                requireNull(values.thresholdAmount(), "thresholdAmount");
                requireNull(values.atOrBelowFee(), "atOrBelowFee");
                requireNull(values.aboveFee(), "aboveFee");
            }
            case TIERED -> {
                requireNonNegative(values.thresholdAmount(), "thresholdAmount");
                requireNonNegative(values.atOrBelowFee(), "atOrBelowFee");
                requireNonNegative(values.aboveFee(), "aboveFee");
                requireNull(values.fixedAmount(), "fixedAmount");
                requireNull(values.percentage(), "percentage");
                requireNull(values.minFee(), "minFee");
            }
        }
    }

    private static void requirePositive(BigDecimal value, String field) {
        requireNonNegative(value, field);
        if (value.signum() == 0) {
            throw new InvalidFeeRuleException(field + " must be greater than 0");
        }
    }

    private static void requireNonNegative(BigDecimal value, String field) {
        Objects.requireNonNull(value, field);
        if (value.signum() < 0) {
            throw new InvalidFeeRuleException(field + " must not be negative");
        }
    }

    private static void requireNull(BigDecimal value, String field) {
        if (value != null) {
            throw new InvalidFeeRuleException(
                    field + " does not belong to this strategy; send only its parameters");
        }
    }

    private String snapshot(FeeRule rule) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("serviceCode", rule.getServiceCode());
        values.put("strategy", rule.getStrategy().name());
        values.put("fixedAmount", text(rule.getFixedAmount()));
        values.put("percentage", text(rule.getPercentage()));
        values.put("minFee", text(rule.getMinFee()));
        values.put("thresholdAmount", text(rule.getThresholdAmount()));
        values.put("atOrBelowFee", text(rule.getAtOrBelowFee()));
        values.put("aboveFee", text(rule.getAboveFee()));
        try {
            return JSON.writeValueAsString(values);
        } catch (JacksonException impossible) {
            throw new IllegalStateException("Cannot serialize a fee rule", impossible);
        }
    }

    private Map<String, Object> read(String values) {
        if (values == null) {
            return null;
        }
        try {
            return JSON.readValue(values, new TypeReference<Map<String, Object>>() {
            });
        } catch (JacksonException impossible) {
            throw new IllegalStateException("Stored fee snapshot is not valid JSON", impossible);
        }
    }

    /** Money is never a JSON number: a snapshot is read by people and must keep its two decimals. */
    private static String text(BigDecimal value) {
        return value == null ? null : value.toPlainString();
    }

    private static String normalize(String serviceCode) {
        Objects.requireNonNull(serviceCode, "serviceCode");
        return serviceCode.trim().toUpperCase(Locale.ROOT);
    }

    /** The nullable parameter set of one request, before it becomes part of a rule. */
    private record Values(BigDecimal fixedAmount, BigDecimal percentage, BigDecimal minFee,
            BigDecimal thresholdAmount, BigDecimal atOrBelowFee, BigDecimal aboveFee) {
    }
}
