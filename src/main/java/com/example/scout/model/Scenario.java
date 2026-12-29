package com.example.scout.model;

public enum Scenario {
    CHECK("Check on hold", "I deposited a $1,000 check yesterday. When can I withdraw it?"),
    POLICY("Policy search", "What is the check deposit availability policy?"),
    BROAD("Withdrawal issue", "Why can’t I withdraw my money?"),
    NO_DATE("No release date", "Why can’t I withdraw my $500?"),
    MULTIPLE("Two matching checks", "When will my $1,000 check from yesterday clear?"),
    MARGIN("Unknown cause", "Why can’t I withdraw my money?"),
    UNRESOLVED("No cause found", "Why can’t I withdraw my money?"),
    OUTAGE("Account API down", "When will my check clear?"),
    STALE("Expired policy", "When will my check clear?"),
    CONFLICT("Conflicting records", "Why can’t I withdraw my money?"),
    DENIED("Access denied", "When will my check clear?"),
    AMBIGUOUS("Unclear question", "Where’s my money?");

    public final String label;
    public final String question;

    Scenario(String label, String question) {
        this.label = label;
        this.question = question;
    }
}
