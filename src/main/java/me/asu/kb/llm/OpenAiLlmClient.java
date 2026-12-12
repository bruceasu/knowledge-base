package me.asu.kb.llm;

import com.openai.client.OpenAIClient;
import com.openai.models.chat.completions.ChatCompletionCreateParams;

/** OpenAI and DeepSeek share Chat Completions, with independent credentials. */
public final class OpenAiLlmClient implements LlmClient {
  private final OpenAIClient client;
  private final String model;

  public OpenAiLlmClient(String endpoint, String apiKey, String model) {
    this.client = OpenAiSdk.client(endpoint, "/chat/completions", apiKey);
    this.model = model;
  }

  @Override
  public String generate(String prompt) {
    try {
      var request = ChatCompletionCreateParams.builder().model(model).addUserMessage(prompt).build();
      var choices = client.chat().completions().create(request).choices();
      return choices.get(0).message().content().filter(value -> !value.isBlank()).orElseThrow();
    } catch (RuntimeException failure) {
      // Do not let a provider echo prompts, headers or the response body into logs.
      throw new IllegalStateException("Chat completions failed or returned no assistant text");
    }
  }

  @Override
  public void close() {
    client.close();
  }
}
