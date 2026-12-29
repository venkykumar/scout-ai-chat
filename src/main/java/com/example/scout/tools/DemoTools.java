package com.example.scout.tools;

import com.example.scout.model.Records.*;
import com.example.scout.model.Scenario;
import org.springframework.stereotype.Component;

import java.util.List;

import static com.example.scout.model.Records.TODAY;
import static com.example.scout.model.Scenario.*;

/** In-process, synthetic reads. No account identifier is accepted from the browser or model. */
@Component
public class DemoTools {
    public record Scope(String account, Scenario scenario) {
        void authorize() {
            if (!"demo".equals(account) || scenario == DENIED) throw new SecurityException();
        }
    }

    public Balance balance(Scope scope) {
        scope.authorize();
        return switch (scope.scenario()) {
            case OUTAGE -> throw new IllegalStateException("Accounts unavailable");
            case MARGIN, UNRESOLVED -> new Balance(1200, 200, "UNKNOWN", null);
            case MULTIPLE -> new Balance(2200, 200, "PENDING_CHECK", null);
            case NO_DATE -> new Balance(700, 200, "PENDING_CHECK", "CHK-47");
            default -> new Balance(1200, 200, "PENDING_CHECK", "CHK-47");
        };
    }

    public List<Deposit> checks(Scope scope, Route route, String reference) {
        scope.authorize();
        var day = TODAY.minusDays(1);
        List<Deposit> held = switch (scope.scenario()) {
            case MARGIN, UNRESOLVED -> List.of();
            case MULTIPLE -> List.of(new Deposit("CHK-47", 1000, day, "morning", TODAY.plusDays(2)),
                    new Deposit("CHK-48", 1000, day, "afternoon", TODAY.plusDays(3)));
            case NO_DATE -> List.of(new Deposit("CHK-47", 500, day, "morning", null));
            case CONFLICT -> List.of(new Deposit("CHK-47", 900, day, "morning", TODAY.plusDays(2)));
            default -> List.of(new Deposit("CHK-47", 1000, day, "morning", TODAY.plusDays(2)));
        };
        return held.stream()
                .filter(d -> reference == null || d.id().equals(reference))
                .filter(d -> route.amount() == null || route.amount() == d.amount())
                .filter(d -> route.date() == null || d.deposited().equals(route.date()))
                .filter(d -> route.time() == null || d.time().equals(route.time())).toList();
    }

    public enum Read { DEPOSITS, TRADES, TRANSFERS, RESTRICTIONS, MARGIN }

    public int diagnostic(Scope scope, Read tool) {
        scope.authorize();
        return switch (tool) {
            case DEPOSITS -> checks(scope, new Route(Intent.CHECK_AVAILABILITY, null, null, null), null)
                    .stream().mapToInt(Deposit::amount).sum();
            case TRADES, TRANSFERS, RESTRICTIONS -> 0;
            case MARGIN -> scope.scenario() == MARGIN ? 1000 : 0;
        };
    }
}
