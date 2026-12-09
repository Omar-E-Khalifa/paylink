package com.uni.paylink.mock.common;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** Every payment the biller received, served as the nightly settlement file (CSV). */
public final class Settlement {

    public record Line(String reference, String billerReference, String account,
                       BigDecimal amount, Instant paidAt) {
    }

    private final List<Line> lines = new CopyOnWriteArrayList<>();

    public void add(Line line) {
        lines.add(line);
    }

    public void clear() {
        lines.clear();
    }

    public int size() {
        return lines.size();
    }

    public String csv() {
        StringBuilder sb = new StringBuilder("reference,biller_reference,account,amount,paid_at\n");
        for (Line l : lines) {
            sb.append(l.reference()).append(',').append(l.billerReference()).append(',')
                    .append(l.account()).append(',').append(l.amount().toPlainString()).append(',')
                    .append(l.paidAt()).append('\n');
        }
        return sb.toString();
    }
}
