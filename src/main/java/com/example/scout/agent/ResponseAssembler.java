package com.example.scout.agent;

import com.example.scout.model.Records.Context;
import com.example.scout.model.Records.Proposal;
import org.springframework.stereotype.Component;

import java.time.format.DateTimeFormatter;
import java.util.Locale;

@Component
public class ResponseAssembler {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("EEEE, MMMM d", Locale.US);

    public static String money(int usd) { return String.format(Locale.US, "$%,d", usd); }

    public String render(Context context, Proposal approved, boolean why) {
        String available = "You can withdraw " + money(context.account().available()) + " now.";
        if (approved.template().equals("MARGIN_RESTRICTION")) {
            return available + " The other " + money(context.margin()) + " is reserved for margin.";
        }
        var check = context.deposit();
        String reason = " Your " + money(check.amount()) + " check is on hold while it clears.";
        String date = switch (approved.template()) {
            case "CHECK_HOLD_WITH_ESTIMATE" -> " We expect those funds to be available on " + DATE.format(check.estimate()) + ".";
            case "CHECK_HOLD" -> " There’s no release estimate yet.";
            default -> throw new IllegalArgumentException("Unapproved template");
        };
        return (why ? context.policy().text() + " " : "") + available + reason + date;
    }
}
