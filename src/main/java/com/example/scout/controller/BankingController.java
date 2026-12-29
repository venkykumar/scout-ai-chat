package com.example.scout.controller;

import com.example.scout.model.Records.*;
import com.example.scout.model.Scenario;
import com.example.scout.model.ServiceApi;
import com.example.scout.model.ServiceApi.Hold;
import com.example.scout.model.ServiceApi.Read;
import com.example.scout.tools.DemoTools;
import com.example.scout.tools.DemoTools.Scope;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;

import static org.springframework.http.HttpStatus.*;

@RestController
public class BankingController {
    private final DemoTools bank;

    public BankingController(DemoTools bank) { this.bank = bank; }

    @ModelAttribute("scope")
    Scope scope(HttpServletRequest request, @SessionAttribute(name = "scenario", required = false) Scenario scenario) {
        if (scenario == null) throw new ResponseStatusException(UNAUTHORIZED);
        if (scenario == Scenario.DENIED) throw new ResponseStatusException(FORBIDDEN);
        var allowed = request.getRequestURI().equals(request.getContextPath() + ServiceApi.DEPOSITS)
                ? Set.of("type", "amount", "depositedOn", "time") : Set.<String>of();
        request.getParameterMap().forEach((key, values) -> {
            if (!allowed.contains(key) || values.length != 1) throw new ResponseStatusException(BAD_REQUEST);
        });
        return new Scope("demo", scenario);
    }

    @GetMapping(ServiceApi.BALANCE)
    public Balance balance(@ModelAttribute(value = "scope", binding = false) Scope scope) {
        if (scope.scenario() == Scenario.OUTAGE) throw new ResponseStatusException(SERVICE_UNAVAILABLE);
        return bank.balance(scope);
    }

    @GetMapping(ServiceApi.DEPOSITS)
    public List<Deposit> deposits(@ModelAttribute(value = "scope", binding = false) Scope scope,
                                  @RequestParam(defaultValue = "CHECK") String type,
                                  @RequestParam(required = false) Integer amount,
                                  @RequestParam(required = false) LocalDate depositedOn,
                                  @RequestParam(required = false) String time) {
        if (!type.equals("CHECK") || amount != null && amount <= 0
                || time != null && !Set.of("morning", "afternoon").contains(time)) {
            throw new ResponseStatusException(BAD_REQUEST);
        }
        return checks(scope, new Route(Intent.CHECK_AVAILABILITY, amount, depositedOn, time), null);
    }

    @GetMapping(ServiceApi.DEPOSIT)
    public Deposit deposit(@ModelAttribute(value = "scope", binding = false) Scope scope, @PathVariable String id) {
        return checks(scope, new Route(Intent.CHECK_AVAILABILITY, null, null, null), id)
                .stream().findFirst().orElseThrow(() -> new ResponseStatusException(NOT_FOUND));
    }

    private List<Deposit> checks(Scope scope, Route filters, String reference) {
        if (scope.scenario() == Scenario.DEPOSIT_OUTAGE) throw new ResponseStatusException(SERVICE_UNAVAILABLE);
        return bank.checks(scope, filters, reference);
    }

    @GetMapping(ServiceApi.TRADES)
    public Hold trades(@ModelAttribute(value = "scope", binding = false) Scope scope) {
        return bank.hold(scope, Read.TRADES);
    }

    @GetMapping(ServiceApi.TRANSFERS)
    public Hold transfers(@ModelAttribute(value = "scope", binding = false) Scope scope) {
        return bank.hold(scope, Read.TRANSFERS);
    }

    @GetMapping(ServiceApi.RESTRICTIONS)
    public Hold restrictions(@ModelAttribute(value = "scope", binding = false) Scope scope) {
        return bank.hold(scope, Read.RESTRICTIONS);
    }

    @GetMapping(ServiceApi.MARGIN)
    public Hold margin(@ModelAttribute(value = "scope", binding = false) Scope scope) {
        return bank.hold(scope, Read.MARGIN);
    }
}
