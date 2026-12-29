package com.example.scout.config;

import com.example.scout.rag.PolicyCatalog;
import com.example.scout.rag.PolicyIndex;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.ai.document.MetadataMode;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.openai.OpenAiEmbeddingModel;
import org.springframework.ai.openai.OpenAiEmbeddingOptions;
import org.springframework.ai.openai.api.OpenAiApi;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.retry.support.RetryTemplate;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.util.Optional;

@Configuration
public class RetrievalConfig {
    @Bean
    PolicyIndex policyIndex(ObjectMapper mapper, @Value("${scout.retrieval}") String mode,
                            @Value("${scout.embedding-model}") String model) throws IOException {
        Optional<EmbeddingModel> embeddings = switch (mode) {
            case "local" -> Optional.empty();
            case "openai" -> Optional.of(openAi(model));
            default -> throw new IllegalArgumentException("Choose local or openai for SCOUT_RETRIEVAL");
        };
        return new PolicyIndex(PolicyCatalog.load(mapper), embeddings);
    }

    private EmbeddingModel openAi(String name) {
        String key = System.getenv("OPENAI_API_KEY");
        if (key == null || key.isBlank()) throw new IllegalArgumentException("Missing OPENAI_API_KEY for embeddings");
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(2000);
        factory.setReadTimeout(10000);
        var api = OpenAiApi.builder().apiKey(key).restClientBuilder(RestClient.builder().requestFactory(factory)).build();
        return new OpenAiEmbeddingModel(api, MetadataMode.NONE, OpenAiEmbeddingOptions.builder().model(name).build(),
                RetryTemplate.builder().maxAttempts(1).build());
    }
}
