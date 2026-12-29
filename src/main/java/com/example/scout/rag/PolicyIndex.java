package com.example.scout.rag;

import com.example.scout.rag.PolicyCatalog.Passage;
import org.springframework.ai.embedding.EmbeddingModel;

import java.time.LocalDate;
import java.util.*;

/** Exact cosine search. Rebuild the immutable index, including the finite query vocabulary, at startup. */
public final class PolicyIndex {
    private record Entry(Passage passage, float[] vector) {}
    private record Hit(Passage passage, double score) {}
    public record Match(Passage passage, double score, String method, int candidates) {}

    private final List<Entry> index = new ArrayList<>();
    private final Map<PolicyQuery, float[]> queries = new EnumMap<>(PolicyQuery.class);
    private final String method;

    public PolicyIndex(List<Passage> passages, Optional<EmbeddingModel> embeddings) {
        method = embeddings.isPresent() ? "Spring AI embeddings" : "Local TF-IDF";
        var inputs = new ArrayList<String>();
        for (var p : passages) inputs.add(p.heading() + "\n" + p.text());
        for (var query : PolicyQuery.values()) inputs.add(query.terms);
        List<float[]> vectors = embeddings.map(model -> model.embed(List.copyOf(inputs)))
                .orElseGet(() -> TermVectors.encode(inputs, passages.size()));
        if (vectors.size() != inputs.size()) throw new IllegalStateException("Incomplete embedding batch");
        int dimension = vectors.getFirst().length;
        for (float[] v : vectors) {
            if (v.length != dimension || dimension == 0) throw new IllegalStateException("Invalid vector size");
            for (float x : v) if (!Float.isFinite(x)) throw new IllegalStateException("Invalid vector value");
        }
        int i = 0;
        for (Passage passage : passages) index.add(new Entry(passage, vectors.get(i++)));
        for (var query : PolicyQuery.values()) queries.put(query, vectors.get(i++));
    }

    public Optional<Match> search(PolicyQuery query, LocalDate day, boolean archiveOnly) {
        var ranked = index.stream()
                .filter(entry -> entry.passage().article().topic().equals(query.topic))
                .filter(entry -> !archiveOnly || entry.passage().article().expires().isBefore(day))
                .filter(entry -> entry.passage().article().applicable(day))
                .map(entry -> new Hit(entry.passage(), cosine(queries.get(query), entry.vector())))
                .filter(hit -> hit.score() > 0)
                .sorted(Comparator.comparingDouble(Hit::score).reversed().thenComparing(h -> h.passage().id()))
                .limit(5).toList();
        return ranked.stream()
                // An estimate, however similar, cannot explain a clearing hold.
                .filter(hit -> query != PolicyQuery.CHECK || isClearingRule(hit.passage()))
                .findFirst().map(hit -> new Match(hit.passage(), hit.score(), method, ranked.size()));
    }

    public static boolean isClearingRule(Passage p) {
        return "check".equals(p.article().topic()) && "Check deposit availability".equals(p.heading());
    }

    static double cosine(float[] a, float[] b) {
        double dot = 0, aa = 0, bb = 0;
        for (int i = 0; i < a.length; i++) {
            dot += (double) a[i] * b[i];
            aa += (double) a[i] * a[i];
            bb += (double) b[i] * b[i];
        }
        return aa == 0 || bb == 0 ? 0 : dot / Math.sqrt(aa * bb);
    }
}
