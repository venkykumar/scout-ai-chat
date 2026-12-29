package com.example.scout.agent;

import com.example.scout.model.Records.*;
import com.example.scout.model.Scenario;
import com.example.scout.rag.PolicyIndex;
import com.example.scout.rag.PolicyQuery;
import com.example.scout.client.ServiceClient;
import com.example.scout.model.ServiceApi;
import com.example.scout.model.ServiceApi.Read;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.concurrent.*;

import static com.example.scout.agent.ResponseAssembler.money;
import static com.example.scout.model.Records.Intent.*;

@Service
public class ScoutAgent {
    private final IntentRouter router;
    private final ServiceClient client;
    private final ModelGateway model;
    private final ResponseChecker checker;
    private final ResponseAssembler assembler;
    private final ExecutorService readers;

    public ScoutAgent(IntentRouter router, ServiceClient client, ModelGateway model,
                      ResponseChecker checker, ResponseAssembler assembler, ExecutorService readers) {
        this.router = router;
        this.client = client;
        this.model = model;
        this.checker = checker;
        this.assembler = assembler;
        this.readers = readers;
    }

    public Reply ask(String sessionId, Scenario scenario, String question, String previousCheck) {
        Run run = new Run(model.provider(), new RunBudget(readers, System::nanoTime),
                client.forSession(sessionId, scenario == Scenario.STALE));
        Route route = router.route(question, previousCheck != null);
        if (route.intent() == CHECK_AVAILABILITY && route.time() == null && previousCheck != null
                && !question.toLowerCase(Locale.US).contains("check") && !previousCheck.isEmpty()) {
            route = new Route(CHECK_AVAILABILITY, route.amount(), route.date(), previousCheck);
        }
        String detail = switch (route.intent()) {
            case CHECK_AVAILABILITY -> "Check identified. Match by amount and deposit date when supplied. "
                    + "The three reads are independent.";
            case POLICY -> "General policy question. Skip all account and deposit reads.";
            case WITHDRAWAL_ISSUE -> "Find the cause in the account summary before selecting more tools.";
            default -> "Rule-based routing. No model call required.";
        };
        run.step("Intent router", route.intent().name(), detail);
        try {
            return switch (route.intent()) {
                case POLICY -> generalPolicy(run, PolicyQuery.general(question));
                case SUPPORT -> run.handoff("Customer request", "Here’s a draft for support. This demo doesn’t send it.", false);
                case SECURITY -> run.handoff("Possible account takeover", "Contact account security directly. This simulator cannot contact them for you.", true);
                case REFUSE -> run.done("Blocked", "I can only explain your demo account. I can’t move funds or access other accounts.", "Talk to support");
                case CLARIFY -> run.done("Clarify", "Do you mean a check deposit or a withdrawal problem?",
                        "When will my check clear?", "Why can’t I withdraw?", "Talk to support");
                case BALANCE, WITHDRAWAL_ISSUE, CHECK_AVAILABILITY ->
                        investigate(run, route, question.toLowerCase(Locale.US).contains("why"));
            };
        } catch (RunBudget.Exhausted exhausted) {
            return run.handoff("Request budget reached", "I couldn’t finish the checks. Please contact support.", false);
        } catch (CompletionException failure) {
            var cause = failure.getCause();
            var api = cause instanceof ServiceClient.Failure f ? f : null;
            if (cause instanceof TimeoutException || api != null && api.status == 408) {
                return run.handoff("Lookup timed out", "I couldn’t verify all the records in time. Please contact support.", false);
            }
            if (api != null && (api.status == 401 || api.status == 403)) {
                return run.handoff("Access denied", "I can’t verify access to this account. Please contact support.", false);
            }
            if (api != null && api.route.equals(ServiceApi.POLICY)) {
                return run.handoff("Policy search unavailable", "I couldn’t verify the current policy. Please contact support.", false);
            }
            if (api != null && api.route.startsWith(ServiceApi.DEPOSITS)) {
                return run.handoff("Deposit lookup unavailable", "I couldn’t verify the deposit. Please contact support.", false);
            }
            if (api != null && !api.route.equals(ServiceApi.BALANCE)) {
                return run.handoff("Diagnostic lookup unavailable", "I couldn’t verify the reason. Please contact support.", false);
            }
            return run.handoff("Account lookup unavailable", "I couldn’t verify your account. Please try again or contact support.", false);
        }
    }

    private Reply generalPolicy(Run run, PolicyQuery query) {
        var result = run.budget.read("POLICY",
                () -> run.services.search(query)).join();
        if (result.isEmpty()) return run.handoff("No current policy",
                "I couldn’t verify a current policy for that question. Please contact support.", false);
        var match = result.get();
        run.policy(match);
        run.step("Policy search", match.passage().heading(), retrievalDetail(query, match), "P1");
        run.step("Response assembler", "General policy only", "Quote the approved passage without inferring any account status.");
        return run.done("Verified", "General policy — " + match.passage().text(),
                query == PolicyQuery.ESTIMATE ? "How do margin reserves work?" : "What is a release estimate?",
                "When will my check clear?");
    }

    private String retrievalDetail(PolicyQuery query, PolicyIndex.Match match) {
        return "Search terms “" + query.terms + "”. " + match.method() + " ranked " + match.candidates()
                + (match.candidates() == 1 ? " eligible passage. " : " eligible passages. ")
                + "Selected " + match.passage().id() + ". Similarity measures relevance only.";
    }

    private Reply investigate(Run run, Route route, boolean why) {
        boolean specific = route.intent() == CHECK_AVAILABILITY;
        var account = run.budget.read("ACCOUNT", run.services::balance);
        Balance first = specific ? null : account.join();
        if (!specific) {
            run.account(first);
            run.step("Account lookup", first.reason(), "Read the balance and reason code for the demo session.", "A1");
            if (route.intent() == BALANCE) {
                return run.done("Verified", "Your total balance is " + money(first.total()) + ". You can withdraw "
                        + money(first.available()) + " now.", "Why can’t I withdraw?", "Talk to support");
            }
            if ("UNKNOWN".equals(first.reason())) return diagnose(run, first);
        }
        var deposits = run.budget.read("DEPOSITS", () -> run.services.checks(route, specific ? null : first.reference()));
        var policy = run.budget.read("POLICY", () -> run.services.search(PolicyQuery.CHECK));
        // Let siblings finish for the trace, then check each result in evidence order.
        CompletableFuture.allOf(account, deposits, policy).handle((ignored, error) -> null).join();
        Balance a = account.join();
        if (specific) run.account(a);
        List<Deposit> matches = deposits.join();
        var current = policy.join();
        if (matches.size() == 1) run.deposit(matches.getFirst());
        current.ifPresent(run::policy);
        String detail = specific ? "Balance, deposits and policy search started together."
                : "The account reason selects check clearing. Look up the deposit and policy together.";
        run.step("Parallel lookups", "", detail + " " + current.map(m -> retrievalDetail(PolicyQuery.CHECK, m))
                        .orElse("No eligible check policy passed the filters."),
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
        return finish(run, new Context(a, matches.getFirst(), current.get().passage(), null), why);
    }

    private Reply diagnose(Run run, Balance a) {
        var allowed = EnumSet.of(Read.DEPOSITS, Read.TRADES, Read.TRANSFERS, Read.RESTRICTIONS);
        for (int round = 0; round < 2; round++) {
            boolean retry = round == 1;
            var plan = model.local() ? model.plan(retry, a.gap())
                    : run.budget.model(() -> model.plan(retry, a.gap()));
            if (plan == null || plan.reads() == null || plan.reads().isEmpty()
                    || plan.reads().size() > allowed.size() || !allowed.containsAll(plan.reads())
                    || new HashSet<>(plan.reads()).size() != plan.reads().size()) {
                return run.handoff("Invalid tool plan", "I couldn’t verify the reason. Please contact support.", false);
            }
            var tasks = plan.reads().stream().map(t -> run.budget.read(t.name(), () -> run.services.diagnostic(t))).toList();
            CompletableFuture.allOf(tasks.toArray(CompletableFuture[]::new)).join();
            var results = tasks.stream().map(CompletableFuture::join).toList();
            run.step(retry ? "Final diagnostic read" : "Parallel diagnostics", String.join(", ",
                    plan.reads().stream().map(Enum::name).toList()), "Results in USD " + results.stream().map(ServiceApi.Hold::amount).toList()
                    + (retry ? ". No more reads permitted." : ". One more round permitted."));
            var active = results.stream().filter(h -> h.amount() > 0).toList();
            if (active.size() == 1 && active.getFirst().kind() != Read.DEPOSITS) {
                var hold = active.getFirst();
                var kind = hold.kind();
                run.evidence.add(new Source(kind.source, kind.label, kind.label + " API",
                        Map.of("Reserved", hold.amount(), "Currency", hold.currency())));
                return finish(run, new Context(a, null, null, hold), false);
            }
            if (!active.isEmpty()) break;
            allowed = EnumSet.of(Read.MARGIN);
        }
        return run.handoff("Diagnostic limit reached", "You can withdraw " + money(a.available())
                + " now. I couldn’t confirm the reason for the restriction. Please contact support.", false);
    }

    private Reply finish(Run run, Context facts, boolean why) {
        Proposal supported = checker.supported(facts);
        if (supported == null) return run.handoff("Conflicting records",
                "The account and hold records disagree. Please contact support to review them.", false);
        run.step("Context builder", facts.hold() == null ? "One matching check · Policy current" : facts.hold().kind().label + " matches the gap",
                "Validated the evidence and removed account and deposit identifiers. Only the displayed facts can reach the model.");
        Proposal candidate = model.local() ? supported
                : run.budget.model(() -> model.select(run.evidence, supported));
        boolean ok = checker.accepts(facts, candidate);
        Proposal approved = ok ? candidate : supported;
        run.step("Response checker", approved.template(), (ok ? "Verified template and citations."
                : "Invalid or missing proposal. Replaced it with the deterministic template.") + " Sources " + approved.sources());
        run.step("Response assembler", facts.deposit() != null && facts.deposit().estimate() != null
                ? "Amounts and date from verified records" : "Amounts from verified records",
                "Server code inserts values from the original records. No generated prose is displayed.");
        String answer = assembler.render(facts, approved, why);
        return run.done("Verified", answer, facts.hold() != null || why ? "What’s my balance?" : "Why is it on hold?", "Talk to support");
    }
}
