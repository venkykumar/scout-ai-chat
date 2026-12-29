package com.example.scout.agent;

import com.example.scout.model.Records.*;
import com.example.scout.rag.PolicyIndex;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.List;

import static com.example.scout.model.Records.TODAY;

@Component
public class ResponseChecker {
    public Proposal supported(Context context) {
        Balance a = context.account();
        if (a == null || a.available() < 0 || a.gap() <= 0) return null;
        var hold = context.hold();
        if (hold != null) {
            return "UNKNOWN".equals(a.reason()) && hold.amount() == a.gap()
                    && "USD".equals(hold.currency()) && hold.kind() != null && hold.kind().template != null
                    ? new Proposal(hold.kind().template, List.of("A1", hold.kind().source)) : null;
        }
        Deposit d = context.deposit();
        var p = context.policy();
        if (d == null || p == null || !PolicyIndex.isClearingRule(p) || !p.article().applicable(TODAY) || !"PENDING_CHECK".equals(a.reason())
                || d.amount() <= 0 || d.deposited().isAfter(TODAY)
                || (d.estimate() != null && d.estimate().isBefore(TODAY))) return null;
        if (a.reference() != null) {
            if (!a.reference().equals(d.id()) || a.gap() != d.amount()) return null;
        } else if (d.amount() > a.gap()) return null;
        return new Proposal(d.estimate() == null ? "CHECK_HOLD" : "CHECK_HOLD_WITH_ESTIMATE",
                List.of("A1", "D1", "P1"));
    }

    public boolean accepts(Context context, Proposal candidate) {
        var verified = supported(context);
        return verified != null && candidate != null && verified.template().equals(candidate.template())
                && candidate.sources() != null && candidate.sources().size() == verified.sources().size()
                && new HashSet<>(candidate.sources()).containsAll(verified.sources());
    }
}
