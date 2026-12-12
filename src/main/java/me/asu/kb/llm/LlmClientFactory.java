package me.asu.kb.llm;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class LlmClientFactory {
  public static final String DEFAULT_PROVIDER = "disabled";
  public static final String DEFAULT_OPENAI_ENDPOINT = "https://api.openai.com/v1/chat/completions";
  public static final String DEFAULT_OPENAI_MODEL = "gpt-4o-mini";
  public static final String DEFAULT_DEEPSEEK_ENDPOINT = "https://api.deepseek.com/chat/completions";
  public static final String DEFAULT_DEEPSEEK_MODEL = "deepseek-flash";

  public LlmClient create(LlmProviderSettings settings) {
    List<ModelConfig> models = settings == null ? null : settings.llmModels();
    if (models == null || models.isEmpty()) {
      return create(new ModelConfig(settings == null ? null : settings.provider(), null), settings);
    }
    List<LlmClient> clients = new ArrayList<>();
    try {
      for (ModelConfig model : models) clients.add(create(model, settings));
      return new FailoverLlmClient(clients, settings.llmCooldown());
    } catch (RuntimeException error) {
      clients.forEach(LlmClient::close);
      throw error;
    }
  }

  public LlmClient create(ModelConfig config, LlmProviderSettings settings) {
    String provider = first(config.getProvider(), DEFAULT_PROVIDER).toLowerCase(Locale.ROOT);
    String model = first(config.getModel(), settings == null ? null : settings.model());
    return switch (provider) {
      case "disabled" -> new DisabledLlmClient();
      case "echo" -> new EchoLlmClient();
      case "openai" -> new OpenAiLlmClient(
          first(config.getEndpoint(), settings == null ? null : settings.openAiEndpoint(), DEFAULT_OPENAI_ENDPOINT),
          first(config.getApiKey(), settings == null ? null : settings.openAiApiKey()),
          first(model, settings == null ? null : settings.openAiModel(), DEFAULT_OPENAI_MODEL));
      case "deepseek" -> new OpenAiLlmClient(
          first(config.getEndpoint(), settings == null ? null : settings.deepSeekEndpoint(), DEFAULT_DEEPSEEK_ENDPOINT),
          first(config.getApiKey(), settings == null ? null : settings.deepSeekApiKey()),
          first(model, settings == null ? null : settings.deepSeekModel(), DEFAULT_DEEPSEEK_MODEL));
      case "codex", "codex-app-server" -> new CodexAppServerLlmClient(
          settings == null ? null : settings.codexExecutable(),
          first(model, settings == null ? null : settings.codexModel()));
      default -> throw new IllegalArgumentException("Unsupported LLM provider");
    };
  }

  private static String first(String... choices) {
    for (String value : choices) {
      if (value != null && !value.isBlank()) return value;
    }
    return null;
  }
}
