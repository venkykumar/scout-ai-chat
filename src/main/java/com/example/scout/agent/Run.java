package com.example.scout.agent;

import com.example.scout.model.Records.*;
import com.example.scout.client.ServiceClient.Calls;
import com.example.scout.rag.PolicyIndex.Match;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/** Request-scoped, customer-visible trace. Never log questions or raw tool responses. */
final class Run {
    final List<Source> evidence = new ArrayList<>();
    final List<Step> trace = new ArrayList<>();
    final String provider;
    private static final Logger log = LoggerFactory.getLogger(Run.class);
    final RunBudget budget;
    final Calls services;
    private String policyId = "none";

    Run(String provider, RunBudget budget, Calls services) {
        this.services = services;
        this.provider = provider;
        this.budget = budget;
    }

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

    void policy(Match match) {
        var p = match.passage();
        var article = p.article();
        policyId = p.id();
        evidence.add(new Source("P1", "Policy", "Policy search", Map.of(
                "Passage", p.text(), "Section", p.heading(), "Document", article.file(),
                "Version", article.version(), "Effective", article.effective().toString(),
                "Expires", article.expires().toString(), "Retrieval", match.method(),
                "Cosine similarity", String.format(Locale.ROOT, "%.3f", match.score()))));
    }

    Reply done(String status, String answer, String... suggestions) {
        return complete(status, answer, List.of(suggestions), null);
    }

    private Reply complete(String status, String answer, List<String> suggestions, Handoff handoff) {
        var requests = services.trace();
        if (!requests.isEmpty()) {
            int position = handoff == null ? trace.size() : trace.size() - 1;
            trace.add(position, new Step("HTTP requests", requests.size() == 1 ? "1 call" : requests.size() + " calls",
                    String.join("\n", requests), List.of(), false));
        }
        log.debug("intent={} status={} reads={} chatCalls={} policy={} sources={} elapsedMs={}",
                trace.getFirst().summary(), status, budget.reads(), budget.calls(), policyId,
                evidence.stream().map(Source::id).toList(), TimeUnit.NANOSECONDS.toMillis(budget.elapsed()));
        return new Reply(status, answer, suggestions, trace, evidence, budget.calls(), provider, handoff);
    }

    Reply handoff(String reason, String answer, boolean security) {
        String team = security ? "Account security" : "Customer support";
        String action = security ? "Verify account ownership and review recent activity."
                : "Verify the account and review the withdrawal restriction.";
        var handoff = new Handoff(team, reason, action, evidence.stream().map(Source::id).toList());
        trace.add(new Step("Support handoff", reason, action, handoff.sources(), true));
        return complete("Handoff", answer, List.of(), handoff);
    }
}
