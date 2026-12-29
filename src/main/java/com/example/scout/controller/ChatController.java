package com.example.scout.controller;

import com.example.scout.agent.ScoutAgent;
import com.example.scout.model.Records.*;
import com.example.scout.model.Scenario;
import com.example.scout.tools.DemoTools.Scope;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.Arrays;
import java.util.List;

@RestController
@RequestMapping("/api")
public class ChatController {
    private final ScoutAgent agent;

    public ChatController(ScoutAgent agent) { this.agent = agent; }

    record Example(Scenario id, String label, String question) {}
    record Message(Scenario scenario, String question, boolean reset) {}

    @GetMapping("/scenarios")
    List<Example> scenarios() {
        return Arrays.stream(Scenario.values()).map(s -> new Example(s, s.label, s.question)).toList();
    }

    @PostMapping(value = "/chat", consumes = "application/json")
    Reply chat(@RequestBody Message message, HttpSession session) {
        if (message.scenario() == null || message.question() == null || message.question().isBlank()
                || message.question().length() > 500) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        String question = message.question().strip().replaceAll("\\s+", " ");
        synchronized (session) {
            if (message.reset() || message.scenario() != session.getAttribute("scenario")) {
                session.removeAttribute("check");
                session.removeAttribute("previous");
                session.setAttribute("scenario", message.scenario());
            }
            var reply = agent.ask(new Scope("demo", message.scenario()), question, (String) session.getAttribute("check"));
            if ("SUPPORT".equals(reply.trace().getFirst().summary())
                    && session.getAttribute("previous") instanceof List<?> previous) {
                var sources = previous.stream().map(Source.class::cast).toList();
                var draft = new Handoff("Customer support", "Customer request",
                        "Review the confirmed records and verify the withdrawal restriction.",
                        sources.stream().map(Source::id).toList());
                return new Reply(reply.status(), reply.answer(), reply.suggestions(), reply.trace(), sources,
                        reply.modelCalls(), reply.provider(), draft);
            }
            session.removeAttribute("previous");
            if ("Verified".equals(reply.status()) || "Clarify".equals(reply.status())) {
                if ("Verified".equals(reply.status())) session.setAttribute("previous", reply.evidence());
                var deposit = reply.evidence().stream().filter(s -> "D1".equals(s.id())).findFirst();
                if (deposit.isPresent()) {
                    session.setAttribute("check", deposit.get().facts().get("Time"));
                } else if ("CHECK_AVAILABILITY".equals(reply.trace().getFirst().summary())) {
                    session.setAttribute("check", "");
                }
            }
            return reply;
        }
    }
}
