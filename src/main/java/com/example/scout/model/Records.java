package com.example.scout.model;

import com.example.scout.rag.PolicyCatalog.Passage;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

public final class Records {
    private Records() {}
    public static final LocalDate TODAY = LocalDate.of(2027, 1, 5);

    public enum Intent { CHECK_AVAILABILITY, WITHDRAWAL_ISSUE, BALANCE, POLICY, CLARIFY, SUPPORT, SECURITY, REFUSE }
    public record Route(Intent intent, Integer amount, LocalDate date, String time) {}
    public record Balance(int total, int available, String reason, String reference) {
        public int gap() { return total - available; }
    }
    public record Deposit(String id, int amount, LocalDate deposited, String time, LocalDate estimate) {
        public boolean matches(Route route) {
            return (route.amount() == null || route.amount() == amount)
                    && (route.date() == null || deposited.equals(route.date()))
                    && (route.time() == null || time.equals(route.time()));
        }
    }
    public record Context(Balance account, Deposit deposit, Passage policy, ServiceApi.Hold hold) {}
    public record Proposal(String template, List<String> sources) {}
    public record Source(String id, String name, String tool, Map<String, Object> facts) {}
    public record Step(String title, String summary, String detail, List<String> sources, boolean stopped) {}
    public record Handoff(String team, String reason, String nextAction, List<String> sources) {}
    public record Reply(String status, String answer, List<String> suggestions, List<Step> trace,
                        List<Source> evidence, int modelCalls, String provider, Handoff handoff) {}
}
