package com.example.scout.agent;

import com.example.scout.model.Records.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Request-scoped, customer-visible trace. Never log questions or raw tool responses. */
final class Run {
    final List<Source> evidence = new ArrayList<>();
    final List<Step> trace = new ArrayList<>();
    final String provider;
    int calls;

    Run(String provider) { this.provider = provider; }

    void step(String title, String summary, String detail, String... ids) {
        trace.add(new Step(title, summary, detail, List.of(ids), false));
    }

    void account(Balance a) {
        evidence.add(new Source("A1", "Account", "Accounts API", Map.of(
                "Total", a.total(), "Available", a.available(), "Reason", a.reason(), "Currency", "USD")));
    }

    void deposit(Deposit d) {
        evidence.add(new Source("D1", "Deposit", "Deposits API", Map.of("Amount", d.amount(),
                "Deposited", d.deposited().toString(), "Time", d.time(), "Status", "On hold · Clearing",
                "Estimated release", d.estimate() == null ? "Unavailable" : d.estimate().toString())));
    }

    void policy(Policy p) {
        evidence.add(new Source("P1", "Policy", "Policy search", Map.of("Passage", p.text(),
                "Version", p.version(), "Effective", p.effective().toString(), "Expires", p.expires().toString())));
    }

    Reply done(String status, String answer, String... suggestions) {
        return new Reply(status, answer, List.of(suggestions), trace, evidence, calls, provider, null);
    }

    Reply handoff(String reason, String answer, boolean security) {
        String team = security ? "Account security" : "Customer support";
        String action = security ? "Verify account ownership and review recent activity."
                : "Verify the account and review the withdrawal restriction.";
        var handoff = new Handoff(team, reason, action, evidence.stream().map(Source::id).toList());
        trace.add(new Step("Support handoff", reason, action, handoff.sources(), true));
        return new Reply("Handoff", answer, List.of(), trace, evidence, calls, provider, handoff);
    }
}
