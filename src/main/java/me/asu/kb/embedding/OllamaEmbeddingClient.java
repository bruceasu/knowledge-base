package me.asu.kb.embedding;

import java.io.IOException;
import java.util.Map;
import java.util.List;
import me.asu.json.OKJSON;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

public final class OllamaEmbeddingClient implements EmbeddingClient {

  private final HttpClient httpClient;
  private final String endpoint;
  private final String model;

  public OllamaEmbeddingClient(String endpoint, String model) {
    this.httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    this.endpoint = endpoint;
    this.model = model;
  }

  @Override
  public EmbeddingVector embed(String text) {
    try {
      String body = OKJSON.stringify(Map.of("model", model, "prompt", text), OKJSON.OPTIONS_STRICT_POLICY);
      HttpRequest request =
          HttpRequest.newBuilder(URI.create(endpoint))
              .timeout(Duration.ofSeconds(60))
              .header("Content-Type", "application/json")
              .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
              .build();
      HttpResponse<String> response =
          httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
      if (response.statusCode() >= 400) {
        throw new IOException(
            "Ollama embedding request failed: "
                + response.statusCode()
                + " "
                + response.body());
      }
      return new EmbeddingVector(model, parseEmbedding(response.body()));
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new RuntimeException(e);
    } catch (IOException e) {
      throw new RuntimeException(e);
    }
  }

  private float[] parseEmbedding(String json) {
    Map<String, Object> parsed = OKJSON.toMap(json, OKJSON.OPTIONS_STRICT_POLICY);
    if (parsed == null || !(parsed.get("embedding") instanceof List<?> values) || values.isEmpty()) {
      throw new IllegalArgumentException("Missing Ollama embedding");
    }
    float[] result = new float[values.size()];
    int i = 0;
    for (Object value : values) {
      if (!(value instanceof Number number) || !Float.isFinite(number.floatValue())) {
        throw new IllegalArgumentException("Invalid Ollama embedding value");
      }
      result[i++] = number.floatValue();
    }
    return result;
  }
}
