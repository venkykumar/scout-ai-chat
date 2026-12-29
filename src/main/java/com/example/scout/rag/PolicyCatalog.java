package com.example.scout.rag;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.*;
import java.util.regex.Pattern;

/** Only files explicitly approved by the application's versioned manifest may enter the index. */
public final class PolicyCatalog {
    private PolicyCatalog() {}

    public record Article(String file, String topic, String product, String region, String language,
                          String version, LocalDate effective, LocalDate expires, boolean approved) {
        public boolean applicable(LocalDate day) {
            return approved && "cash".equals(product) && "US".equals(region) && "en".equals(language)
                    && !effective.isAfter(day) && day.isBefore(expires);
        }
    }

    public record Passage(Article article, String heading, String text) {
        public String id() {
            return article.file() + "@" + article.version() + "#" + heading.toLowerCase(Locale.ROOT)
                    .replaceAll("[^a-z0-9]+", "-");
        }
    }

    private static final Pattern SECTION = Pattern.compile("(?m)^## +(.+)$");

    static List<Passage> split(Article article, String markdown) {
        var sections = SECTION.matcher(markdown).results().toList();
        if (sections.isEmpty()) throw new IllegalArgumentException("Missing sections in " + article.file());
        var result = new ArrayList<Passage>();
        for (int i = 0; i < sections.size(); i++) {
            var current = sections.get(i);
            int end = i + 1 < sections.size() ? sections.get(i + 1).start() : markdown.length();
            String body = markdown.substring(current.end(), end).strip().replaceAll("\\s+", " ");
            // Ask authors to split long rules explicitly so exceptions stay with the rule.
            if (body.isBlank() || body.length() > 1800) throw new IllegalArgumentException("Invalid section in " + article.file());
            result.add(new Passage(article, current.group(1).strip(), body));
        }
        return result;
    }

    public static List<Passage> load(ObjectMapper mapper) throws IOException {
        var passages = new ArrayList<Passage>();
        var ids = new HashSet<String>();
        try (var in = new ClassPathResource("policies/catalog.json").getInputStream()) {
            for (Article article : mapper.readValue(in, Article[].class)) {
                if (!article.approved()) continue;
                if (!article.file().matches("[a-z0-9-]+\\.md") || !article.expires().isAfter(article.effective())) {
                    throw new IllegalArgumentException("Invalid policy manifest entry");
                }
                String text = new ClassPathResource("policies/" + article.file()).getContentAsString(StandardCharsets.UTF_8);
                for (var passage : split(article, text)) {
                    if (!ids.add(passage.id())) throw new IllegalArgumentException("Duplicate passage " + passage.id());
                    passages.add(passage);
                }
            }
        }
        return List.copyOf(passages);
    }
}
