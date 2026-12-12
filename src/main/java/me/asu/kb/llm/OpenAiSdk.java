package me.asu.kb.llm;

import com.openai.client.OpenAIClient;
import com.openai.client.okhttp.OpenAIOkHttpClient;
import java.net.URI;
import java.time.Duration;

/** The service accepts full operation URLs. The SDK appends the operation to its base URL. */
public final class OpenAiSdk {
  private OpenAiSdk() {}

  public static OpenAIClient client(String endpoint, String operation, String apiKey) {
    if (apiKey == null || apiKey.isBlank()) {
      throw new IllegalArgumentException("An explicit API key is required for " + operation);
    }
    return OpenAIOkHttpClient.builder()
        .baseUrl(baseUrl(endpoint, operation))
        .apiKey(apiKey)
        .timeout(Duration.ofSeconds("/embeddings".equals(operation) ? 5 : 60))
        .maxRetries(0)
        .build();
  }

  static String baseUrl(String endpoint, String operation) {
    URI uri;
    try {
      uri = URI.create(endpoint == null ? "" : endpoint.strip());
    } catch (IllegalArgumentException invalid) {
      throw new IllegalArgumentException("Invalid SDK endpoint for " + operation);
    }
    if (uri.getHost() == null || uri.getRawUserInfo() != null || uri.getQuery() != null
        || uri.getFragment() != null || !("https".equalsIgnoreCase(uri.getScheme())
        || "http".equalsIgnoreCase(uri.getScheme()))) {
      throw new IllegalArgumentException("Expected an HTTP(S) endpoint without credentials or query");
    }
    String url = uri.toString().replaceFirst("/+$", "");
    return url.endsWith(operation) ? url.substring(0, url.length() - operation.length()) : url;
  }
}
