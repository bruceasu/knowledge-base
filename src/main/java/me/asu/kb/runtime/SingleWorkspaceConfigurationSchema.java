package me.asu.kb.runtime;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import me.asu.kb.embedding.OpenAiEmbeddingClient;
import me.asu.kb.llm.LlmClientFactory;

/** The supported launcher settings, their defaults, and environment-variable aliases. */
final class SingleWorkspaceConfigurationSchema {
  private static final Map<String, Setting> SETTINGS;

  static {
    Map<String, Setting> settings = new LinkedHashMap<>();
    add(settings, "workspace_root", "path", null, true, false, false);
    add(settings, "port", "integer", "8080", false, false, false);
    add(settings, "llm_provider", "provider", LlmClientFactory.DEFAULT_PROVIDER, false, false, false);
    add(settings, "embedding_model", "string", "", false, false, false);
    add(settings, "embedding_url", "url", OpenAiEmbeddingClient.DEFAULT_URL, false, false, false);
    add(settings, "embedding_api_key", "secret", null, false, true, false);
    add(settings, "embedding_min_cosine", "number", "0.70", false, false, false);
    add(settings, "model", "string", "", false, false, false);
    add(settings, "codex_executable", "absolute path", "", false, false, false);
    add(settings, "codex_model", "string", "", false, false, false);
    add(settings, "openai_url", "url", LlmClientFactory.DEFAULT_OPENAI_ENDPOINT, false, false, false);
    add(settings, "openai_api_key", "secret", null, false, true, false);
    add(settings, "openai_model", "string", LlmClientFactory.DEFAULT_OPENAI_MODEL, false, false, false);
    add(settings, "deepseek_url", "url", LlmClientFactory.DEFAULT_DEEPSEEK_ENDPOINT, false, false, false);
    add(settings, "deepseek_api_key", "secret", null, false, true, false);
    add(settings, "deepseek_model", "string", LlmClientFactory.DEFAULT_DEEPSEEK_MODEL, false, false, false);
    add(settings, "ripgrep_executable", "absolute path", "", false, false, false);
    add(settings, "ctags_executable", "absolute path", "", false, false, false);
    add(settings, "git_executable", "absolute path", "", false, false, false);
    add(settings, "virtual_project_sync_interval", "duration", "", false, false, false);
    add(
        settings,
        "virtual_project_sync_concurrency",
        "integer",
        Integer.toString(VirtualProjectSyncScheduler.DEFAULT_MAX_CONCURRENT_PROJECTS),
        false,
        false,
        false);
    add(settings, "http_bind_host", "loopback address", "127.0.0.1", false, false, false);
    add(settings, "personal_knowledge_enabled", "boolean", "false", false, false, false);
    add(settings, "personal_embedding_enabled", "boolean", "false", false, false, false);
    add(settings, "public_base_url", "HTTPS origin", "", false, false, true);
    add(settings, "secretary_credentials_file", "absolute path", "", false, false, true);
    add(settings, "trusted_proxy_secret_file", "absolute path", "", false, false, true);
    add(settings, "personal_storage_quota_bytes", "integer", "0", false, false, false);
    SETTINGS = Collections.unmodifiableMap(settings);
  }

  private SingleWorkspaceConfigurationSchema() {}

  static Map<String, Setting> settings() {
    return SETTINGS;
  }

  static boolean supports(String key) {
    return SETTINGS.containsKey(key) || "llm".equals(key);
  }

  static Map<String, String> defaults() {
    Map<String, String> defaults = new LinkedHashMap<>();
    SETTINGS.forEach(
        (key, setting) -> {
          if (setting.defaultValue() != null) defaults.put(key, setting.defaultValue());
        });
    return defaults;
  }

  static String environmentSetting(String name) {
    if (name.startsWith("KB_")) {
      String key = name.substring("KB_".length()).toLowerCase(Locale.ROOT);
      if ("llm".equals(key)) return "llm_provider";
      return SETTINGS.containsKey(key) ? key : null;
    }
    return switch (name) {
      case "OPENAI_API_KEY" -> "openai_api_key";
      case "DEEPSEEK_API_KEY" -> "deepseek_api_key";
      default -> null;
    };
  }

  private static void add(
      Map<String, Setting> settings,
      String key,
      String type,
      String defaultValue,
      boolean required,
      boolean secret,
      boolean requiredWhenPersonalKnowledgeEnabled) {
    settings.put(
        key,
        new Setting(key, type, defaultValue, required, secret, requiredWhenPersonalKnowledgeEnabled));
  }

  record Setting(
      String key,
      String type,
      String defaultValue,
      boolean required,
      boolean secret,
      boolean requiredWhenPersonalKnowledgeEnabled) {}
}
