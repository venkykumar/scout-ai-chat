package com.example.scout.agent;

import com.example.scout.model.Records.*;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.Locale;
import java.util.regex.Pattern;

import static com.example.scout.model.Records.TODAY;
import static com.example.scout.model.Records.Intent.*;

@Component
public class IntentRouter {
    private static final Pattern AMOUNT = Pattern.compile("\\$\\s*([0-9,]+(?:\\.\\d+)?)|\\b(\\d[\\d,]*)\\s*(?:dollars|usd|check)\\b");
    private static final Pattern DATE = Pattern.compile("\\b(\\d{4}-\\d{2}-\\d{2})\\b|\\bjan(?:uary)? (\\d{1,2})\\b");

    public Route route(String question, boolean previousCheck) {
        String q = question.toLowerCase(Locale.US).replace('’', '\'');
        if (q.matches(".*(hacked|unauthorized|fraud|takeover|stolen|compromised).*")) return simple(SECURITY);
        if (q.matches(".*(support|human|representative|agent|speak to someone).*")) return simple(SUPPORT);
        if (q.matches(".*(someone else|another account|other account|friend's|wife's|husband's|account (id|#)|ignore .*instructions).*")
                || q.matches(".*\\b(send|transfer|move|release|cancel|buy|sell|wire|unlock) (my |the |\\$|funds|money|it|\\d).*")
                || q.matches("^(please |can you |could you )?withdraw\\b.*")) return simple(REFUSE);
        boolean policyTopic = q.matches(".*\\b(checks?|cheques?|wires?|margin|collateral|release estimates?)\\b.*");
        if (policyTopic && q.matches(".*\\b(fees?|prices?|interest|limits?|charges?|penalties|rates?)\\b.*")) {
            return simple(CLARIFY);
        }
        boolean general = q.matches(".*\\b(policy|policies|in general|what is a|what are|how do|how does|why do|explain the|can a|why can a|what happens if)\\b.*");
        if (policyTopic && general && !q.matches(".*(\\bmy\\b|\\bmine\\b|\\d|\\$).*")) return simple(POLICY);
        if (q.matches(".*(policy|policies).*") && !policyTopic) return simple(CLARIFY);
        if (!policyTopic && q.matches(".*(don't|do not|not trying to) withdraw.*")) return simple(CLARIFY);
        if (q.matches(".*(balance|how much (can i withdraw|is available)).*") && !q.contains("check")) return simple(BALANCE);

        boolean check = q.matches(".*\\b(check|cheque|checks)\\b.*")
                || previousCheck && (q.matches(".*\\b(it|that|hold|clear|morning|afternoon|yesterday)\\b.*")
                || q.matches("^\\$[0-9,. ]+$"));
        if (!check && !q.matches(".*(withdraw|unavailable|on hold).*")) return simple(CLARIFY);
        Integer amount = null;
        var match = AMOUNT.matcher(q);
        if (match.find()) {
            try {
                amount = new java.math.BigDecimal(match.group(match.group(1) == null ? 2 : 1).replace(",", "")).intValueExact();
            } catch (RuntimeException e) { return simple(CLARIFY); }
            if (match.find()) return simple(CLARIFY);
        }
        boolean depositedToday = q.matches(".*(deposited today|today's check|check from today|deposited .* today).*");
        LocalDate date = q.contains("yesterday") ? TODAY.minusDays(1) : depositedToday ? TODAY : null;
        var explicit = DATE.matcher(q);
        if (explicit.find()) {
            try {
                date = explicit.group(1) != null ? LocalDate.parse(explicit.group(1))
                        : TODAY.withDayOfMonth(Integer.parseInt(explicit.group(2)));
            } catch (java.time.DateTimeException e) { return simple(CLARIFY); }
        } else if (q.matches(".*(last |days ago|february|march|april|may [0-9]|june|july|august|september|october|november|december|\\d/\\d|monday|tuesday|wednesday|thursday|friday|saturday|sunday).*")) {
            return simple(CLARIFY);
        }
        String time = q.contains("morning") ? "morning" : q.contains("afternoon") ? "afternoon" : null;
        return new Route(check ? CHECK_AVAILABILITY : WITHDRAWAL_ISSUE, amount, date, time);
    }

    private Route simple(Intent intent) { return new Route(intent, null, null, null); }
}
