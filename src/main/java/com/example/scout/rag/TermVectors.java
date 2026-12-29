package com.example.scout.rag;

import java.util.*;
import java.util.stream.Stream;

/** Small offline baseline. Fit the vocabulary and document frequencies on passages only. */
final class TermVectors {
    private TermVectors() {}

    private static Stream<String> tokens(String text) {
        return Arrays.stream(text.toLowerCase(Locale.ROOT).split("[^a-z]+")).filter(t -> t.length() > 2);
    }

    static List<float[]> encode(List<String> inputs, int documentCount) {
        Map<String, Integer> df = new TreeMap<>();
        inputs.subList(0, documentCount).forEach(doc ->
                tokens(doc).distinct().forEach(word -> df.merge(word, 1, Integer::sum)));
        var vocabulary = List.copyOf(df.keySet());
        return inputs.stream().map(text -> {
            Map<String, Integer> counts = new HashMap<>();
            tokens(text).forEach(word -> counts.merge(word, 1, Integer::sum));
            var vector = new float[vocabulary.size()];
            for (int i = 0; i < vocabulary.size(); i++) {
                String word = vocabulary.get(i);
                double idf = 1 + Math.log((1.0 + documentCount) / (1.0 + df.get(word)));
                vector[i] = (float) (counts.getOrDefault(word, 0) * idf);
            }
            return vector;
        }).toList();
    }
}
