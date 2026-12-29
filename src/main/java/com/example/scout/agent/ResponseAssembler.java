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
        if (context.hold() != null) {
            String reason = switch (approved.template()) {
                case "MARGIN_RESTRICTION" -> "is reserved for margin.";
                case "UNSETTLED_TRADE" -> "is from a trade that hasn’t settled yet.";
                case "PENDING_TRANSFER" -> "is reserved for a pending transfer.";
                case "ACCOUNT_RESTRICTION" -> "is subject to an account restriction. Contact support for details.";
                default -> throw new IllegalArgumentException("Unapproved template");
            };
            return available + " The other " + money(context.hold().amount()) + " " + reason;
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
