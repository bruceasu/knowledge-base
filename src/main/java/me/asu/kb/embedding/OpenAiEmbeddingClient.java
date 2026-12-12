package me.asu.kb.embedding;

import com.openai.client.OpenAIClient;
import com.openai.models.embeddings.EmbeddingCreateParams;
import me.asu.kb.llm.OpenAiSdk;

public final class OpenAiEmbeddingClient implements EmbeddingClient {
  public static final String DEFAULT_URL = "https://api.openai.com/v1/embeddings";

  private final OpenAIClient client;
  private final String model;

  public OpenAiEmbeddingClient(String endpoint, String apiKey, String model) {
    if (model == null || model.isBlank()) throw new IllegalArgumentException("Missing embedding model");
    this.client = OpenAiSdk.client(endpoint, "/embeddings", apiKey);
    this.model = model;
  }

  @Override
  public EmbeddingVector embed(String text) {
    try {
      var request = EmbeddingCreateParams.builder().model(model).input(text)
          .encodingFormat(EmbeddingCreateParams.EncodingFormat.FLOAT).build();
      var data = client.embeddings().create(request).data();
      if (data.size() != 1 || data.get(0).index() != 0) throw new IllegalStateException();
      // The SDK convenience getter also decodes arbitrary base64 strings. We requested JSON floats.
      var raw = data.get(0).embeddingValue();
      if (!raw.isFloats()) throw new IllegalStateException();
      var values = raw.asFloats();
      float[] vector = new float[values.size()];
      double norm = 0;
      for (int i = 0; i < values.size(); i++) {
        float value = values.get(i);
        vector[i] = value;
        norm += (double) value * value;
      }
      if (!Double.isFinite(norm) || norm == 0) throw new IllegalStateException();
      return new EmbeddingVector(model, vector);
    } catch (RuntimeException failure) {
      // Provider errors may contain the original text or secrets.
      throw new IllegalStateException("Embedding request failed or returned an invalid vector");
    }
  }

  @Override
  public void close() {
    client.close();
  }
}
