package me.asu.kb.llm;

import java.util.List;

public interface LlmProviderSettings {

  String provider();

  String model();

  default String codexExecutable() {
    return null;
  }

  default String codexModel() {
    return null;
  }

  default String embeddingApiKey() {
    return null;
  }

  String openAiEndpoint();

  String openAiApiKey();

  String openAiModel();

  default String deepSeekEndpoint() {
    return null;
  }

  default String deepSeekApiKey() {
    return null;
  }

  default String deepSeekModel() {
    return null;
  }


  List<ModelConfig> llmModels();

  default long llmCooldown() {
    return 60000;
  }
}
