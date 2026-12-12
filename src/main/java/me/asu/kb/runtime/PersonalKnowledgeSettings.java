package me.asu.kb.runtime;

import java.net.URI;
import java.nio.file.Path;
import java.util.Map;

/** Validated configuration only; loading settings does not open secrets or mutable state. */
public record PersonalKnowledgeSettings(
    boolean enabled, String bindHost, URI publicBaseUrl, Path credentialsFile,
    Path proxySecretFile, long storageQuotaBytes, boolean personalEmbeddingEnabled) {

  public PersonalKnowledgeSettings(boolean enabled, String bindHost, URI publicBaseUrl,
      Path credentialsFile, Path proxySecretFile, long storageQuotaBytes) {
    this(enabled, bindHost, publicBaseUrl, credentialsFile, proxySecretFile, storageQuotaBytes, false);
  }

  public static PersonalKnowledgeSettings localOnly() {
    return new PersonalKnowledgeSettings(false, "127.0.0.1", null, null, null, 0);
  }

  public static PersonalKnowledgeSettings parse(Map<String, String> values) {
    return parse(values, Map.of());
  }

  static PersonalKnowledgeSettings parse(
      Map<String, String> values, Map<String, String> sources) {
    String enabledText = values.getOrDefault("personal_knowledge_enabled", "false");
    if (!enabledText.equals("true") && !enabledText.equals("false")) {
      throw invalid("personal_knowledge_enabled", sources, "must be true or false");
    }
    boolean enabled = Boolean.parseBoolean(enabledText);
    String optIn = values.getOrDefault("personal_embedding_enabled", "false");
    if (!optIn.equals("true") && !optIn.equals("false")) {
      throw invalid("personal_embedding_enabled", sources, "must be true or false");
    }
    boolean embeddings = Boolean.parseBoolean(optIn);
    if (embeddings && (!enabled || values.getOrDefault("embedding_model", "").isBlank())) {
      throw invalid("personal_embedding_enabled", sources, "requires personal_knowledge_enabled and embedding_model");
    }
    String host = values.getOrDefault("http_bind_host", "127.0.0.1");
    // This deployment profile deliberately supports only a same-host trusted proxy.
    if (!host.equals("127.0.0.1") && !host.equals("::1")) {
      throw invalid("http_bind_host", sources, "must be a numeric loopback address");
    }
    long quota;
    try {
      quota = Long.parseLong(values.getOrDefault("personal_storage_quota_bytes", "0"));
    } catch (NumberFormatException invalid) {
      throw invalid("personal_storage_quota_bytes", sources, "must be a nonnegative integer");
    }
    if (quota < 0) {
      throw invalid("personal_storage_quota_bytes", sources, "must not be negative");
    }
    if (!enabled) return new PersonalKnowledgeSettings(false, host, null, null, null, quota);
    String configuredOrigin = required(values, "public_base_url", sources);
    URI origin;
    try {
      origin = URI.create(configuredOrigin);
    } catch (IllegalArgumentException invalid) {
      throw invalid("public_base_url", sources, "must be an HTTPS origin");
    }
    String originHost = origin.getHost();
    if (!"https".equals(origin.getScheme()) || originHost == null
        || origin.getRawUserInfo() != null || origin.getRawQuery() != null
        || origin.getRawFragment() != null || !origin.getRawPath().isEmpty()
        || origin.getPort() == 0 || origin.getPort() > 65535
        || originHost.equalsIgnoreCase("localhost") || originHost.equals("127.0.0.1")
        || originHost.equals("[::1]") || originHost.equals("::1")) {
      throw invalid(
          "public_base_url", sources, "must be a browser-reachable HTTPS origin without a path");
    }
    return new PersonalKnowledgeSettings(true, host, origin,
        absoluteFile(values, "secretary_credentials_file", sources),
        absoluteFile(values, "trusted_proxy_secret_file", sources), quota, embeddings);
  }

  private static String required(
      Map<String, String> values, String key, Map<String, String> sources) {
    String value = values.get(key);
    if (value == null || value.isBlank()) throw invalid(key, sources, "is required");
    return value;
  }

  private static Path absoluteFile(
      Map<String, String> values, String key, Map<String, String> sources) {
    Path path;
    try {
      path = Path.of(required(values, key, sources));
    } catch (java.nio.file.InvalidPathException invalid) {
      throw invalid(key, sources, "is invalid");
    }
    if (!path.isAbsolute()) throw invalid(key, sources, "must be an absolute path");
    return path.normalize();
  }

  private static IllegalArgumentException invalid(
      String key, Map<String, String> sources, String message) {
    String source = sources.getOrDefault(key, "application default");
    return new IllegalArgumentException(
        "invalid configuration '" + key + "' from " + source + ": " + message);
  }
}
