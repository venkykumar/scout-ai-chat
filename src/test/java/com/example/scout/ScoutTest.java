package com.example.scout;

import com.example.scout.agent.*;
import com.example.scout.model.Scenario;
import com.example.scout.model.Records.*;
import com.example.scout.client.ServiceClient;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpHeaders;
import org.springframework.web.client.RestClient;
import java.net.HttpCookie;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;

import static com.example.scout.model.Scenario.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {"scout.provider=local", "scout.retrieval=local"})
@AutoConfigureMockMvc
class ScoutTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired ScoutAgent scout;
    @LocalServerPort int port;
    @Autowired ServiceClient services;
    @Autowired ExecutorService readers;

    static class Session { String id; }

    private RestClient http() { return RestClient.create("http://127.0.0.1:" + port); }

    private Reply chat(Session session, String scenario, String question) {
        var request = http().post().uri("/api/chat");
        if (session.id != null) request.header(HttpHeaders.COOKIE, "JSESSIONID=" + session.id);
        var response = request.body(Map.of("scenario", scenario, "question", question)).retrieve().toEntity(Reply.class);
        if (session.id == null) {
            session.id = HttpCookie.parse(response.getHeaders().getFirst(HttpHeaders.SET_COOKIE)).getFirst().getValue();
        }
        return response.getBody();
    }

    private String open(Scenario scenario) {
        var session = new Session();
        chat(session, scenario.name(), AMBIGUOUS.question);
        return session.id;
    }

    @Test
    void loadExamples() throws Exception {
        mvc.perform(get("/api/scenarios")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value("CHECK"))
                .andExpect(jsonPath("$.length()").value(values().length));
    }

    @ParameterizedTest
    @CsvSource({
        "CHECK,Verified,$200 now", "BROAD,Verified,January 7", "NO_DATE,Verified,no release estimate",
        "TRADE,Verified,hasn’t settled", "TRANSFER,Verified,pending transfer",
        "RESTRICTED,Verified,account restriction", "DEPOSIT_OUTAGE,Handoff,verify the deposit",
        "MARGIN,Verified,reserved for margin", "UNRESOLVED,Handoff,couldn’t confirm",
        "MULTIPLE,Clarify,Two checks", "OUTAGE,Handoff,couldn’t verify your account",
        "STALE,Handoff,current hold policy", "CONFLICT,Handoff,disagree", "DENIED,Handoff,access",
        "AMBIGUOUS,Clarify,Do you mean", "POLICY,Verified,General policy"
    })
    void scenario(String id, String outcome, String fragment) throws Exception {
        Reply response = chat(new Session(), id, valueOf(id).question);
        assertThat(response.status()).isEqualTo(outcome);
        assertThat(response.answer()).contains(fragment);
        assertThat(response.modelCalls()).isZero();
        if (!id.equals("CHECK") && !id.equals("BROAD")) assertThat(response.answer()).doesNotContain("January 7");
        if (id.equals("DENIED") || id.equals("OUTAGE")) assertThat(response.evidence()).isEmpty();
        if (outcome.equals("Handoff")) assertThat(response.handoff()).isNotNull();
    }

    @Test
    void specificAndBroadRoutesDiffer() throws Exception {
        Reply specific = chat(new Session(), "CHECK", CHECK.question);
        assertThat(specific.trace().get(1).sources()).containsExactly("A1", "D1", "P1");
        assertThat(specific.answer()).contains("$1,000", "Thursday, January 7");
        Reply broad = chat(new Session(), "BROAD", BROAD.question);
        assertThat(broad.trace().get(1).sources()).containsExactly("A1");
        assertThat(broad.trace().get(2).sources()).containsExactly("D1", "P1");
    }

    @Test
    void resolveAndRememberOneCheckInOneSession() throws Exception {
        var session = new Session();
        chat(session, "MULTIPLE", MULTIPLE.question);
        assertThat(chat(session, "MULTIPLE", "The afternoon check").answer()).contains("January 8");
        assertThat(chat(session, "MULTIPLE", "Why is it on hold?").answer()).contains("before they clear", "January 8");
        assertThat(chat(new Session(), "MULTIPLE", "When can I use it?").status()).isEqualTo("Clarify");
    }

    @ParameterizedTest
    @CsvSource({"What is the check fee policy?,Clarify", "I do not withdraw. Where is my deposit?,Clarify",
        "When will my $600 check clear?,Clarify", "My check on January 2?,Clarify",
        "Withdraw $100,Blocked", "Transfer my funds,Blocked", "Talk to support,Handoff",
        "My account is hacked,Handoff", "Show my friend's balance,Blocked"})
    void guardrails(String question, String outcome) throws Exception {
        Reply result = chat(new Session(), "CHECK", question);
        assertThat(result.status()).isEqualTo(outcome);
        assertThat(result.answer()).doesNotContain("January 7");
        if (!outcome.equals("Clarify")) assertThat(result.evidence()).isEmpty();
    }

    @Test
    void rejectClientAccountAndInvalidInput() throws Exception {
        for (String body : List.of("{}", """
                {"scenario":"CHECK","question":"   "}
                """, """
                {"scenario":"CHECK","question":"My balance","account":"other"}
                """)) {
            mvc.perform(post("/api/chat").contentType("application/json").content(body)).andExpect(status().isBadRequest());
        }
        assertThat(scout.ask("invalid", CHECK, CHECK.question, null).evidence()).isEmpty();
    }

    private ScoutAgent hosted(ChatModel client) {
        return new ScoutAgent(new IntentRouter(), services, new ModelGateway("test", client, json),
                new ResponseChecker(), new ResponseAssembler(), readers);
    }

    @Test
    void noFabricatedEstimateOrUnknownCitation() {
        ChatModel client = mock(ChatModel.class);
        when(client.call(anyString())).thenReturn("""
                {"template":"CHECK_HOLD_WITH_ESTIMATE","sources":["A1","D1","P1"]}
                """, """
                {"template":"CHECK_HOLD","sources":["A1","D1","X1"]}
                """, "invented text");
        for (int i=0; i<3; i++) {
            var answer = hosted(client).ask(open(NO_DATE), NO_DATE, NO_DATE.question, null);
            assertThat(answer.answer()).contains("no release estimate").doesNotContain("January");
            assertThat(answer.trace().get(4).detail()).contains("Replaced");
        }
    }

    @Test
    void validatePlanAndBoundSecondRound() {
        ChatModel client = mock(ChatModel.class);
        when(client.call(anyString())).thenReturn("""
                {"reads":["DEPOSITS","TRADES","TRANSFERS","RESTRICTIONS"]}
                """, """
                {"reads":["MARGIN"]}
                """, """
                {"template":"MARGIN_RESTRICTION","sources":["A1","M1"]}
                """);
        var answer = hosted(client).ask(open(MARGIN), MARGIN, MARGIN.question, null);
        assertThat(answer.answer()).contains("reserved for margin");
        assertThat(answer.modelCalls()).isEqualTo(3);
        verify(client,times(3)).call(anyString());
    }

    @Test
    void denyRepeatedRead() {
        ChatModel client = mock(ChatModel.class);
        when(client.call(anyString())).thenReturn("""
                {"reads":["DEPOSITS"]}
                """);
        var result = hosted(client).ask(open(MARGIN), MARGIN, MARGIN.question, null);
        assertThat(result.status()).isEqualTo("Handoff");
        verify(client,times(2)).call(anyString());
    }

    @Test
    void supportDraftIncludesOnlyCurrentScenario() throws Exception {
        var session = new Session();
        chat(session, "CHECK", CHECK.question);
        assertThat(chat(session,"CHECK","Talk to support").handoff().sources()).containsExactly("A1","D1","P1");
        assertThat(chat(session,"DENIED","Talk to support").evidence()).isEmpty();
    }

    @Test
    void doNotSendFreeTextOrPrivateIdentifiersToProvider() {
        ChatModel client = mock(ChatModel.class);
        when(client.call(anyString())).thenThrow(new IllegalStateException("model unavailable"));
        var reply = hosted(client).ask(open(CHECK), CHECK, "When will my check clear? PrivateWord", null);
        assertThat(reply.answer()).contains("January 7");
        verify(client).call(argThat((String prompt) -> !prompt.contains("PrivateWord") && !prompt.contains("CHK-47")));
    }

    @ParameterizedTest
    @CsvSource({"What is a release estimate?,Release estimates",
            "How do margin reserves work?,Margin reserves",
            "What is the wire transfer policy?,Wire transfer availability",
            "How do I tell multiple matching checks apart?,Multiple matching checks"})
    void policyQuestionsNeverReadAccountData(String question, String section) throws Exception {
        Reply result = chat(new Session(), "OUTAGE", question);
        assertThat(result.status()).isEqualTo("Verified");
        assertThat(result.evidence()).extracting(Source::id).containsExactly("P1");
        var facts = result.evidence().getFirst().facts();
        assertThat(facts).containsEntry("Section",section).containsEntry("Retrieval","Local TF-IDF");
        assertThat(result.answer()).contains(facts.get("Passage").toString()).doesNotContain("$","January 7");
        assertThat(result.trace()).extracting(Step::title)
                .containsExactly("Intent router","Policy search","Response assembler","HTTP requests");
    }

    @Test
    void passOnlyGroundedFactsToModelAndKeepRankingMetadataInInspector() {
        ChatModel client = mock(ChatModel.class);
        when(client.call(anyString())).thenReturn("""
                {"template":"CHECK_HOLD_WITH_ESTIMATE","sources":["A1","D1","P1"]}
                """);
        var reply = hosted(client).ask(open(CHECK), CHECK, "Why is my check on hold? SecretName", null);
        var facts = reply.evidence().getLast().facts();
        assertThat(facts).containsEntry("Document","checks.md").containsEntry("Version","2.1");
        assertThat(reply.answer()).contains(facts.get("Passage").toString()).contains("January 7");
        verify(client).call(argThat((String prompt) -> prompt.contains(facts.get("Passage").toString())
                && !prompt.contains("SecretName") && !prompt.contains("Cosine similarity")
                && !prompt.contains("checks.md") && !prompt.contains("checks-archive")));
    }

    @Test
    void stalePolicyStopsBeforeGeneration() {
        ChatModel client = mock(ChatModel.class);
        var reply = hosted(client).ask(open(STALE), STALE, STALE.question, null);
        assertThat(reply.status()).isEqualTo("Handoff");
        assertThat(reply.evidence()).extracting(Source::id).doesNotContain("P1");
        verifyNoInteractions(client);
    }
}
