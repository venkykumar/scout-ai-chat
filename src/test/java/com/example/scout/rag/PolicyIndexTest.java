package com.example.scout.rag;

import com.example.scout.rag.PolicyCatalog.Article;
import com.example.scout.rag.PolicyCatalog.Passage;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.ai.embedding.EmbeddingModel;

import java.util.List;
import java.util.Optional;

import static com.example.scout.model.Records.TODAY;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class PolicyIndexTest {
    private static final Article ARTICLE = new Article("checks.md", "check", "cash", "US", "en",
            "2.1", TODAY.minusDays(1), TODAY.plusDays(1), true);
    private static final String TITLE = "Check deposit availability";

    @ParameterizedTest
    @CsvSource({"CHECK,Check deposit availability","ESTIMATE,Release estimates","MULTIPLE,Multiple matching checks",
            "MARGIN,Margin reserves","WIRE,Wire transfer availability"})
    void rankApprovedPassages(PolicyQuery query, String expected) throws Exception {
        var index = new PolicyIndex(PolicyCatalog.load(new ObjectMapper().findAndRegisterModules()), Optional.empty());
        var hit = index.search(query, TODAY, false).orElseThrow();
        assertThat(hit.passage().heading()).isEqualTo(expected);
        assertThat(hit.passage().article().applicable(TODAY)).isTrue();
        assertThat(hit.score()).isBetween(0.0, 1.0);
        assertThat(index.search(query, TODAY, true)).isEmpty();
    }

    @Test
    void keepExceptionsWithTheRule() {
        var chunks = PolicyCatalog.split(ARTICLE, "# Checks\n## Rule\nA rule.\n\nAn exception.\n## Next\nA different rule.");
        assertThat(chunks).hasSize(2);
        assertThat(chunks.getFirst().text()).isEqualTo("A rule. An exception.");
        assertThat(chunks.getLast().id()).isEqualTo("checks.md@2.1#next");
        assertThatThrownBy(() -> PolicyCatalog.split(ARTICLE, "## Empty\n")).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @CsvSource({"other,US,en,true", "cash,CA,en,true", "cash,US,fr,true", "cash,US,en,false"})
    void filterBeforeRankingEvenWithAnExactMatch(String product, String region, String language, boolean approved) {
        var article = new Article("checks.md","check",product,region,language,"3.1",TODAY,TODAY.plusDays(1),approved);
        var index = new PolicyIndex(List.of(new Passage(article,TITLE,PolicyQuery.CHECK.terms)), Optional.empty());
        assertThat(index.search(PolicyQuery.CHECK,TODAY,false)).isEmpty();
    }

    @Test
    void effectiveIsInclusiveAndExpirationIsExclusive() {
        var index = new PolicyIndex(List.of(new Passage(ARTICLE,TITLE,"A check hold.")),Optional.empty());
        assertThat(index.search(PolicyQuery.CHECK, ARTICLE.effective().minusDays(1),false)).isEmpty();
        assertThat(index.search(PolicyQuery.CHECK, ARTICLE.effective(),false)).isPresent();
        assertThat(index.search(PolicyQuery.CHECK, ARTICLE.expires(),false)).isEmpty();
    }

    @Test
    void embeddingBackendUsesOneBatchAndSkipsIrrelevantTopHit() {
        var encoder = mock(EmbeddingModel.class);
        when(encoder.embed(anyList())).thenAnswer(call -> {
            List<String> inputs = call.getArgument(0);
            return inputs.stream().map(s -> s.startsWith(TITLE) ? new float[]{3,4} : new float[]{4,3}).toList();
        });
        var index = new PolicyIndex(List.of(new Passage(ARTICLE, "Release estimates","Higher cosine, wrong rule."),
                new Passage(ARTICLE,TITLE,"Approved text.")),Optional.of(encoder));
        var hit = index.search(PolicyQuery.CHECK,TODAY,false).orElseThrow();
        assertThat(hit.passage().text()).isEqualTo("Approved text.");
        assertThat(hit.score()).isCloseTo(0.96, within(0.0001));
        assertThat(hit.candidates()).isEqualTo(2);
        verify(encoder).embed(anyList());
    }

    @Test
    void rebuiltIndexReplacesTheOldArticle() {
        var old = new PolicyIndex(PolicyCatalog.split(ARTICLE, "## " + TITLE + "\nOriginal rule."), Optional.empty());
        var updated = new PolicyIndex(PolicyCatalog.split(ARTICLE, "## " + TITLE + "\nRevised rule."), Optional.empty());
        assertThat(old.search(PolicyQuery.CHECK, TODAY, false).orElseThrow().passage().text()).isEqualTo("Original rule.");
        assertThat(updated.search(PolicyQuery.CHECK, TODAY, false).orElseThrow().passage().text()).isEqualTo("Revised rule.");
    }

    @Test
    void noUsableVectorMeansNoMatch() {
        assertThat(PolicyIndex.cosine(new float[]{0,0}, new float[]{2,3})).isZero();
        var index = new PolicyIndex(List.of(new Passage(ARTICLE, "Details","Unrelated.")), Optional.empty());
        assertThat(index.search(PolicyQuery.ESTIMATE, TODAY,false)).isEmpty();
    }
}
