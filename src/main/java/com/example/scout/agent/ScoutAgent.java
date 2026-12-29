package com.example.scout.agent;

import com.example.scout.model.Records.*;
import com.example.scout.model.Scenario;
import com.example.scout.tools.DemoTools;
import com.example.scout.tools.DemoTools.Read;
import com.example.scout.tools.DemoTools.Scope;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;

import static com.example.scout.agent.ResponseAssembler.money;
import static com.example.scout.model.Records.Intent.*;

@Service
public class ScoutAgent {
    private final IntentRouter router;
    private final DemoTools tools;
    private final ModelGateway model;
    private final ResponseChecker checker;
    private final ResponseAssembler assembler;
    private final ExecutorService readers;

    public ScoutAgent(IntentRouter router, DemoTools tools, ModelGateway model,
                      ResponseChecker checker, ResponseAssembler assembler, ExecutorService readers) {
        this.router = router;
        this.tools = tools;
        this.model = model;
        this.checker = checker;
        this.assembler = assembler;
        this.readers = readers;
    }

    public Reply ask(Scope scope, String question, String previousCheck) {
        Run run = new Run(model.provider());
        Route route = router.route(question, previousCheck != null);
        if (route.intent() == CHECK_AVAILABILITY && route.time() == null && previousCheck != null
                && !question.toLowerCase(Locale.US).contains("check") && !previousCheck.isEmpty()) {
            route = new Route(CHECK_AVAILABILITY, route.amount(), route.date(), previousCheck);
        }
        String detail = switch (route.intent()) {
            case CHECK_AVAILABILITY -> "Check identified. Match by amount and deposit date when supplied. "
                    + "The three reads are independent.";
            case WITHDRAWAL_ISSUE -> "Find the cause in the account summary before selecting more tools.";
            default -> "Rule-based routing. No model call required.";
        };
        run.step("Intent router", route.intent().name(), detail);
        try {
            return switch (route.intent()) {
                case SUPPORT -> run.handoff("Customer request", "Here’s a draft for support. This demo doesn’t send it.", false);
                case SECURITY -> run.handoff("Possible account takeover", "Contact account security directly. This simulator cannot contact them for you.", true);
                case REFUSE -> run.done("Blocked", "I can only explain your demo account. I can’t move funds or access other accounts.", "Talk to support");
                case CLARIFY -> run.done("Clarify", "Do you mean a check deposit or a withdrawal problem?",
                        "When will my check clear?", "Why can’t I withdraw?", "Talk to support");
                case BALANCE, WITHDRAWAL_ISSUE, CHECK_AVAILABILITY ->
                        investigate(run, scope, route, question.toLowerCase(Locale.US).contains("why"));
            };
        } catch (CompletionException | SecurityException failure) {
            if (failure instanceof SecurityException || failure.getCause() instanceof SecurityException) {
                return run.handoff("Access denied", "I can’t verify access to this account. Please contact support.", false);
            }
            return run.handoff("Account lookup unavailable", "I couldn’t verify your account. Please try again or contact support.", false);
        }
    }

    private <T> CompletableFuture<T> read(Supplier<T> task) {
        return CompletableFuture.supplyAsync(task, readers).orTimeout(2, TimeUnit.SECONDS);
    }

    private Reply investigate(Run run, Scope scope, Route route, boolean why) {
        boolean specific = route.intent() == CHECK_AVAILABILITY;
        var account = read(() -> tools.balance(scope));
        Balance first = specific ? null : account.join();
        if (!specific) {
            run.account(first);
            run.step("Account lookup", first.reason(), "Read the balance and reason code for the demo session.", "A1");
            if (route.intent() == BALANCE) {
                return run.done("Verified", "Your total balance is " + money(first.total()) + ". You can withdraw "
                        + money(first.available()) + " now.", "Why can’t I withdraw?", "Talk to support");
            }
            if ("UNKNOWN".equals(first.reason())) return diagnose(run, scope, first);
        }
        var deposits = read(() -> tools.checks(scope, route, specific ? null : first.reference()));
        var policy = read(() -> tools.policy("check", scope.scenario() == Scenario.STALE));
        Balance a = account.join();
        if (specific) run.account(a);
        List<Deposit> matches = deposits.join();
        Optional<Policy> current = policy.join();
        if (matches.size() == 1) run.deposit(matches.getFirst());
        current.ifPresent(run::policy);
        run.step("Parallel lookups", "", specific ? "Balance, deposits and policy search started together."
                        : "The account reason selects check clearing. Look up the deposit and policy together.",
                specific ? new String[]{"A1", "D1", "P1"} : new String[]{"D1", "P1"});
        if (matches.size() != 1) {
            run.step("Context builder", matches.size() + " matching checks", "Stop before selecting a template.");
            return matches.isEmpty()
                    ? run.done("Clarify", "I couldn’t match that check. Can you confirm the amount and deposit date?", "Talk to support")
                    : run.done("Clarify", "Two checks match. Did you deposit it in the morning or the afternoon?",
                            "The morning check", "The afternoon check");
        }
        if (current.isEmpty()) return run.handoff("No current check policy",
                "I couldn’t verify the current hold policy. Please contact support for the release details.", false);
        return finish(run, new Context(a, matches.getFirst(), current.get(), null), why);
    }

    private Reply diagnose(Run run, Scope scope, Balance a) {
        var allowed = EnumSet.of(Read.DEPOSITS, Read.TRADES, Read.TRANSFERS, Read.RESTRICTIONS);
        for (int round = 0; round < 2; round++) {
            boolean retry = round == 1;
            if (!model.local()) run.calls++;
            var plan = model.plan(retry, a.gap());
            if (plan == null || plan.reads() == null || plan.reads().isEmpty()
                    || plan.reads().size() > allowed.size() || !allowed.containsAll(plan.reads())
                    || new HashSet<>(plan.reads()).size() != plan.reads().size()) {
                return run.handoff("Invalid tool plan", "I couldn’t verify the reason. Please contact support.", false);
            }
            var tasks = plan.reads().stream().map(t -> read(() -> tools.diagnostic(scope, t))).toList();
            var results = tasks.stream().map(CompletableFuture::join).toList();
            run.step(retry ? "Final diagnostic read" : "Parallel diagnostics", String.join(", ",
                    plan.reads().stream().map(Enum::name).toList()), "Results in USD " + results
                    + (retry ? ". No more reads permitted." : ". One more round permitted."));
            if (retry && results.getFirst() > 0) {
                run.evidence.add(new Source("M1", "Margin", "Margin API", Map.of("Reserved", results.getFirst())));
                return finish(run, new Context(a, null, null, results.getFirst()), false);
            }
            if (results.stream().anyMatch(value -> value != 0)) break;
            allowed = EnumSet.of(Read.MARGIN);
        }
        return run.handoff("Diagnostic limit reached", "You can withdraw " + money(a.available())
                + " now. I couldn’t confirm the reason for the restriction. Please contact support.", false);
    }

    private Reply finish(Run run, Context facts, boolean why) {
        Proposal supported = checker.supported(facts);
        if (supported == null) return run.handoff("Conflicting records",
                "The account and hold records disagree. Please contact support to review them.", false);
        run.step("Context builder", facts.margin() == null ? "One matching check · Policy current" : "Margin matches the gap",
                "Validated the evidence and removed account and deposit identifiers. Only the displayed facts can reach the model.");
        if (!model.local()) run.calls++;
        Proposal candidate = model.select(run.evidence, supported);
        boolean ok = checker.accepts(facts, candidate);
        Proposal approved = ok ? candidate : supported;
        run.step("Response checker", approved.template(), (ok ? "Verified template and citations."
                : "Invalid or missing proposal. Replaced it with the deterministic template.") + " Sources " + approved.sources());
        run.step("Response assembler", facts.deposit() != null && facts.deposit().estimate() != null
                ? "Amounts and date from verified records" : "Amounts from verified records",
                "Server code inserts values from the original records. No generated prose is displayed.");
        String answer = assembler.render(facts, approved, why);
        return run.done("Verified", answer, facts.margin() != null || why ? "What’s my balance?" : "Why is it on hold?", "Talk to support");
    }
}
