package com.example.scout.config;

import com.example.scout.agent.ModelGateway;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.ai.anthropic.AnthropicChatModel;
import org.springframework.ai.anthropic.AnthropicChatOptions;
import org.springframework.ai.anthropic.api.AnthropicApi;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.api.OpenAiApi;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.retry.support.RetryTemplate;
import org.springframework.web.client.RestClient;

import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;

@Configuration
public class ModelConfig {
    @Bean(destroyMethod = "close")
    ExecutorService readers() {
        return Executors.newVirtualThreadPerTaskExecutor();
    }

    @Bean
    ModelGateway gateway(@Value("${scout.provider}") String provider, @Value("${scout.model}") String model,
                         ObjectMapper mapper) {
        if ("local".equals(provider)) return new ModelGateway(provider, null, mapper);
        if (model.isBlank()) throw new IllegalArgumentException("Set APP_AI_MODEL for hosted mode");
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(2000);
        factory.setReadTimeout(5000);
        var http = RestClient.builder().requestFactory(factory);
        var once = RetryTemplate.builder().maxAttempts(1).build();
        ChatModel client = switch (provider) {
            case "openai" -> OpenAiChatModel.builder()
                    .openAiApi(OpenAiApi.builder().apiKey(key("OPENAI_API_KEY")).restClientBuilder(http).build())
                    .defaultOptions(OpenAiChatOptions.builder().model(model).build()).retryTemplate(once).build();
            case "anthropic" -> AnthropicChatModel.builder()
                    .anthropicApi(AnthropicApi.builder().apiKey(key("ANTHROPIC_API_KEY")).restClientBuilder(http).build())
                    .defaultOptions(AnthropicChatOptions.builder().model(model).maxTokens(256).build())
                    .retryTemplate(once).build();
            default -> throw new IllegalArgumentException("Choose local, openai or anthropic");
        };
        return new ModelGateway(provider, client, mapper);
    }

    private String key(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) throw new IllegalArgumentException("Missing " + name);
        return value;
    }
}
