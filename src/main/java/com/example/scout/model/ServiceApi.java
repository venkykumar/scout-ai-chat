package com.example.scout.model;

import com.example.scout.rag.PolicyIndex.Match;
import com.example.scout.rag.PolicyQuery;

/** Wire contracts shared by the in-app HTTP client and the service controllers. */
public final class ServiceApi {
    private ServiceApi() {}

    public static final String BALANCE = "/api/me/account/balance";
    public static final String DEPOSITS = "/api/me/deposits";
    public static final String DEPOSIT = DEPOSITS + "/{id}";
    public static final String TRADES = "/api/me/trades/unsettled";
    public static final String TRANSFERS = "/api/me/transfers/pending";
    public static final String RESTRICTIONS = "/api/me/restrictions";
    public static final String MARGIN = "/api/me/margin/requirements";
    public static final String POLICY = "/api/policies/search";

    public enum Read {
        DEPOSITS("D1", "Deposit", null),
        TRADES("T1", "Unsettled trade", "UNSETTLED_TRADE"),
        TRANSFERS("F1", "Pending transfer", "PENDING_TRANSFER"),
        RESTRICTIONS("R1", "Account restriction", "ACCOUNT_RESTRICTION"),
        MARGIN("M1", "Margin", "MARGIN_RESTRICTION");

        public final String source;
        public final String label;
        public final String template;

        Read(String source, String label, String template) {
            this.source = source;
            this.label = label;
            this.template = template;
        }
    }

    public record Hold(Read kind, int amount, String currency) {}
    public record Search(PolicyQuery query, boolean archiveOnly) {}
    public record SearchResult(Match match) {}
}
