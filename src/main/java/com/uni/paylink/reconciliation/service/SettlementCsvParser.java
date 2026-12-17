package com.uni.paylink.reconciliation.service;

import com.uni.paylink.reconciliation.dto.SettlementLine;
import com.uni.paylink.reconciliation.exception.InvalidSettlementFileException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Parses the biller settlement CSV file (header: {@code reference,biller_reference,account,amount,
 * paid_at}) into settlement lines. Every problem is reported as a 400 with the line number, before
 * any reconciliation run is stored.
 */
@Component
public class SettlementCsvParser {

    private static final List<String> REQUIRED = List.of(
            "reference", "biller_reference", "account", "amount", "paid_at");

    public List<SettlementLine> parse(String csv) {
        if (csv == null || csv.isBlank()) {
            throw new InvalidSettlementFileException("settlement file is empty");
        }
        String content = csv.startsWith("\uFEFF") ? csv.substring(1) : csv;
        String[] rawLines = content.split("\\r?\\n", -1);
        int headerIndex = -1;
        for (int i = 0; i < rawLines.length; i++) {
            if (!rawLines[i].isBlank()) {
                headerIndex = i;
                break;
            }
        }
        if (headerIndex < 0) {
            throw new InvalidSettlementFileException("settlement file is empty");
        }
        Map<String, Integer> columns = header(rawLines[headerIndex], headerIndex + 1);
        List<SettlementLine> lines = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (int i = headerIndex + 1; i < rawLines.length; i++) {
            if (rawLines[i].isBlank()) {
                continue;
            }
            int lineNumber = i + 1;
            List<String> fields = split(rawLines[i], lineNumber);
            if (fields.size() != columns.size()) {
                throw new InvalidSettlementFileException("line " + lineNumber + " has " + fields.size()
                        + " fields but the header has " + columns.size());
            }
            String reference = value(fields, columns, "reference", lineNumber);
            if (reference.isEmpty()) {
                throw new InvalidSettlementFileException("line " + lineNumber + " has a blank reference");
            }
            if (!seen.add(reference)) {
                throw new InvalidSettlementFileException("line " + lineNumber
                        + " repeats reference " + reference);
            }
            String billerReference = value(fields, columns, "biller_reference", lineNumber);
            String account = value(fields, columns, "account", lineNumber);
            if (account.isEmpty()) {
                throw new InvalidSettlementFileException("line " + lineNumber + " has a blank account");
            }
            BigDecimal amount = amount(value(fields, columns, "amount", lineNumber), lineNumber);
            Instant paidAt = instant(value(fields, columns, "paid_at", lineNumber), lineNumber);
            lines.add(new SettlementLine(reference, billerReference.isEmpty() ? null : billerReference,
                    account, amount, paidAt));
        }
        return List.copyOf(lines);
    }

    private static Map<String, Integer> header(String raw, int lineNumber) {
        List<String> names = split(raw, lineNumber);
        Map<String, Integer> columns = new HashMap<>();
        for (int i = 0; i < names.size(); i++) {
            String name = names.get(i).trim().toLowerCase(Locale.ROOT);
            if (name.isEmpty()) {
                throw new InvalidSettlementFileException("line " + lineNumber + " has a blank column name");
            }
            if (columns.putIfAbsent(name, i) != null) {
                throw new InvalidSettlementFileException("line " + lineNumber
                        + " repeats column " + name);
            }
        }
        for (String required : REQUIRED) {
            if (!columns.containsKey(required)) {
                throw new InvalidSettlementFileException("header is missing column " + required);
            }
        }
        return columns;
    }

    private static String value(List<String> fields, Map<String, Integer> columns, String name,
            int lineNumber) {
        Integer index = columns.get(name);
        if (index == null || index >= fields.size()) {
            throw new InvalidSettlementFileException("line " + lineNumber + " is missing column " + name);
        }
        return fields.get(index).trim();
    }

    private static BigDecimal amount(String raw, int lineNumber) {
        if (raw.isEmpty()) {
            throw new InvalidSettlementFileException("line " + lineNumber + " has a blank amount");
        }
        try {
            BigDecimal amount = new BigDecimal(raw);
            if (amount.signum() <= 0) {
                throw new InvalidSettlementFileException("line " + lineNumber + " amount must be > 0");
            }
            return amount.setScale(2, RoundingMode.UNNECESSARY);
        } catch (NumberFormatException | ArithmeticException invalid) {
            throw new InvalidSettlementFileException("line " + lineNumber + " has an invalid amount: " + raw);
        }
    }

    private static Instant instant(String raw, int lineNumber) {
        if (raw.isEmpty()) {
            throw new InvalidSettlementFileException("line " + lineNumber + " has a blank paid_at");
        }
        try {
            return Instant.parse(raw);
        } catch (DateTimeParseException invalid) {
            throw new InvalidSettlementFileException("line " + lineNumber + " has an invalid paid_at: " + raw);
        }
    }

    /** Splits one CSV row, accepting double-quoted fields and doubled quotes inside them. */
    private static List<String> split(String row, int lineNumber) {
        List<String> fields = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < row.length(); i++) {
            char c = row.charAt(i);
            if (quoted) {
                if (c == '"') {
                    if (i + 1 < row.length() && row.charAt(i + 1) == '"') {
                        field.append('"');
                        i++;
                    } else {
                        quoted = false;
                    }
                } else {
                    field.append(c);
                }
            } else if (c == ',') {
                fields.add(field.toString());
                field.setLength(0);
            } else if (c == '"') {
                quoted = true;
            } else {
                field.append(c);
            }
        }
        if (quoted) {
            throw new InvalidSettlementFileException("line " + lineNumber + " has an unterminated quote");
        }
        fields.add(field.toString());
        return fields;
    }
}
