package com.example.scout.rag;

import java.util.Locale;

/** A small, closed query vocabulary keeps raw questions and customer identifiers out of search. */
public enum PolicyQuery {
    CHECK("check", "check deposit availability hold clearing available withdraw"),
    ESTIMATE("check", "check release estimates date unknown"),
    MULTIPLE("check", "multiple matching checks same amount deposit time"),
    MARGIN("margin", "margin reserves cash collateral withdrawal"),
    WIRE("wire", "incoming wire transfer availability processing");

    public final String topic;
    public final String terms;

    PolicyQuery(String topic, String terms) {
        this.topic = topic;
        this.terms = terms;
    }

    public static PolicyQuery general(String question) {
        String q = question.toLowerCase(Locale.US);
        if (q.contains("wire")) return WIRE;
        if (q.contains("margin") || q.contains("collateral")) return MARGIN;
        if (q.contains("multiple") || q.contains("same amount") || q.contains("matching checks")) return MULTIPLE;
        if (q.contains("estimate") || q.contains("release date")) return ESTIMATE;
        return CHECK;
    }
}
