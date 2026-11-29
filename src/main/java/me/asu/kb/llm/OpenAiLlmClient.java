package me.asu.kb.llm;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import me.asu.json.OKJSON;

public final class OpenAiLlmClient implements LlmClient {

  private final HttpClient httpClient;
  private final String endpoint;
  private final String apiKey;
  private final String model;

  public OpenAiLlmClient(String endpoint, String apiKey, String model) {
    this.httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    this.endpoint = endpoint;
    this.apiKey = apiKey;
    this.model = model;
  }

  @Override
  public String generate(String prompt) {
    try {
      String body = OKJSON.stringify(
          Map.of("model", model, "messages", List.of(Map.of("role", "user", "content", prompt))),
          OKJSON.OPTIONS_STRICT_POLICY);
      HttpRequest.Builder builder =
          HttpRequest.newBuilder(URI.create(endpoint))
              .timeout(Duration.ofSeconds(60))
              .header("Content-Type", "application/json");
      if (apiKey != null && !apiKey.isBlank()) {
        builder.header("Authorization", "Bearer " + apiKey);
      }
      HttpResponse<String> response =
          httpClient.send(
              builder.POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8)).build(),
              HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
      ensureSuccess(response);
      return extractMessage(response.body());
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new RuntimeException(e);
    } catch (IOException e) {
      throw new RuntimeException(e);
    }
  }

  private void ensureSuccess(HttpResponse<String> response) throws IOException {
    if (response.statusCode() >= 400) {
      throw new IOException("Chat completions request failed: HTTP " + response.statusCode());
    }
  }

  private String extractMessage(String json) throws IOException {
    Map<String, Object> response;
    try {
      response = OKJSON.toMap(json, OKJSON.OPTIONS_STRICT_POLICY);
    } catch (RuntimeException invalid) {
      throw new IOException("Chat completions returned invalid JSON");
    }
    if (response != null
        && response.get("choices") instanceof List<?> choices
        && !choices.isEmpty()
        && choices.get(0) instanceof Map<?, ?> choice
        && choice.get("message") instanceof Map<?, ?> message
        && message.get("content") instanceof String content) {
      return content;
    }
    throw new IOException("Chat completions response has no assistant text");
  }
}
