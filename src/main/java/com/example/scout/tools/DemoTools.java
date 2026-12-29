package com.example.scout.tools;

import com.example.scout.model.Records.*;
import com.example.scout.model.Scenario;
import com.example.scout.model.ServiceApi.Hold;
import com.example.scout.model.ServiceApi.Read;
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
            case TRADE, TRANSFER, RESTRICTED, MARGIN, UNRESOLVED -> new Balance(1200, 200, "UNKNOWN", null);
            case MULTIPLE -> new Balance(2200, 200, "PENDING_CHECK", null);
            case NO_DATE -> new Balance(700, 200, "PENDING_CHECK", "CHK-47");
            default -> new Balance(1200, 200, "PENDING_CHECK", "CHK-47");
        };
    }

    public List<Deposit> checks(Scope scope, Route route, String reference) {
        scope.authorize();
        var day = TODAY.minusDays(1);
        List<Deposit> held = switch (scope.scenario()) {
            case TRADE, TRANSFER, RESTRICTED, MARGIN, UNRESOLVED -> List.of();
            case MULTIPLE -> List.of(new Deposit("CHK-47", 1000, day, "morning", TODAY.plusDays(2)),
                    new Deposit("CHK-48", 1000, day, "afternoon", TODAY.plusDays(3)));
            case NO_DATE -> List.of(new Deposit("CHK-47", 500, day, "morning", null));
            case CONFLICT -> List.of(new Deposit("CHK-47", 900, day, "morning", TODAY.plusDays(2)));
            default -> List.of(new Deposit("CHK-47", 1000, day, "morning", TODAY.plusDays(2)));
        };
        return held.stream()
                .filter(d -> reference == null || d.id().equals(reference))
                .filter(d -> d.matches(route)).toList();
    }

    public Hold hold(Scope scope, Read tool) {
        scope.authorize();
        boolean active = switch (tool) {
            case TRADES -> scope.scenario() == TRADE;
            case TRANSFERS -> scope.scenario() == TRANSFER;
            case RESTRICTIONS -> scope.scenario() == RESTRICTED;
            case MARGIN -> scope.scenario() == MARGIN;
            case DEPOSITS -> throw new IllegalArgumentException("Use the deposits resource");
        };
        return new Hold(tool, active ? 1000 : 0, "USD");
    }
}
