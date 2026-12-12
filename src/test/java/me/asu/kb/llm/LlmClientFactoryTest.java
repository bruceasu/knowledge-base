package me.asu.kb.llm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

class LlmClientFactoryTest {
  private final LlmClientFactory factory = new LlmClientFactory();

  @Test
  void localDefaultsDoNotConstructAPaidProvider() {
    assertInstanceOf(DisabledLlmClient.class, factory.create(null));
    assertInstanceOf(EchoLlmClient.class, factory.create(new TestSettings("echo", List.of())));
    assertThrows(IllegalArgumentException.class, () -> factory.create(new TestSettings("unknown", List.of())));
  }

  @Test
  void createsOpenAiAndDeepSeekClientsWithIndependentKeys() {
    for (String provider : List.of("openai", "deepseek")) {
      try (var client = factory.create(new TestSettings(provider, List.of()))) {
        assertInstanceOf(OpenAiLlmClient.class, client);
      }
    }
    assertEquals("https://api.deepseek.com", OpenAiSdk.baseUrl(
        LlmClientFactory.DEFAULT_DEEPSEEK_ENDPOINT, "/chat/completions"));
    assertEquals("https://example.com/v1", OpenAiSdk.baseUrl(
        "https://example.com/v1/", "/chat/completions"));
    assertThrows(IllegalArgumentException.class, () -> factory.create(new ModelConfig("deepseek", ""), null));
  }

  @Test
  void codexRequiresAnExplicitExecutableAndSupportsFailover() {
    assertThrows(IllegalArgumentException.class, () -> factory.create(new ModelConfig("codex", ""), null));
    var settings = new TestSettings("codex-app-server", List.of());
    assertInstanceOf(CodexAppServerLlmClient.class, factory.create(settings));
    assertInstanceOf(FailoverLlmClient.class, factory.create(new TestSettings("disabled",
        List.of(new ModelConfig("codex", "custom"), new ModelConfig("echo", "")))));
  }

  private record TestSettings(String provider, List<ModelConfig> llmModels) implements LlmProviderSettings {
    public String model() { return null; }
    public String codexExecutable() { return Path.of("codex").toAbsolutePath().toString(); }
    public String openAiEndpoint() { return null; }
    public String openAiApiKey() { return provider.equals("openai") ? "test-openai" : null; }
    public String openAiModel() { return null; }
    public String deepSeekApiKey() { return provider.equals("deepseek") ? "test-deepseek" : null; }
  }
}
