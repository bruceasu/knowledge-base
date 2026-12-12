package me.asu.kb.runtime;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import me.asu.kb.adapter.codesearch.RipgrepCodeSearchAdapter;
import me.asu.kb.adapter.gitevidence.GitEvidenceSettings;
import me.asu.kb.adapter.symbol.CtagsSymbolExtractor;
import me.asu.kb.llm.LlmClient;
import me.asu.kb.llm.LlmClientFactory;
import me.asu.kb.llm.LlmProviderSettings;
import me.asu.kb.llm.ModelConfig;
import me.asu.kb.service.KnowledgeBase;
import me.asu.kb.embedding.EmbeddingClient;
import me.asu.kb.embedding.OpenAiEmbeddingClient;

/** Shared configuration and production composition entry point for the HTTP launcher. */
public final class SingleWorkspaceLauncher {
  private static final String CONFIG = "--config";

  private SingleWorkspaceLauncher() {}

  public static Configuration load(String[] arguments) throws IOException {
    return load(
        arguments,
        Path.of(System.getProperty("user.home")),
        System.getenv());
  }

  static Configuration load(
      String[] arguments, Path homeDirectory, Map<String, String> processEnvironment)
      throws IOException {
    String[] args = arguments == null ? new String[0] : arguments.clone();
    Path home = Objects.requireNonNull(homeDirectory, "homeDirectory").toAbsolutePath().normalize();
    Map<String, String> fileEnvironment = loadEnvironmentFile(home);
    Map<String, String> systemEnvironment =
        processEnvironment == null ? Map.of() : Map.copyOf(processEnvironment);
    Map<String, String> environment = new LinkedHashMap<>(fileEnvironment);
    environment.putAll(systemEnvironment);
    Path configFile = configFile(args, environment, home);
    Map<String, String> sources = new LinkedHashMap<>();
    Map<String, Object> parsedToml = new LinkedHashMap<>();
    if (configFile != null) parsedToml = readToml(configFile, environment, sources);
    normalizeTomlAliases(parsedToml, sources);

    Map<String, Object> toml = new LinkedHashMap<>(SingleWorkspaceConfigurationSchema.defaults());
    Map<String, String> resolvedSources = new LinkedHashMap<>();
    SingleWorkspaceConfigurationSchema.defaults()
        .keySet()
        .forEach(key -> resolvedSources.put(key, "application default"));
    toml.putAll(parsedToml);
    resolvedSources.putAll(sources);
    overlayEnvironment(toml, resolvedSources, fileEnvironment, "env file");
    overlayEnvironment(toml, resolvedSources, systemEnvironment, "process environment");
    if (hasCanonicalCliRoot(args)) {
      toml.remove(SingleWorkspaceServiceConfig.TOML_WORKSPACE_ROOT);
      resolvedSources.put(
          SingleWorkspaceServiceConfig.TOML_WORKSPACE_ROOT, "command line --workspace-root");
    }
    SingleWorkspaceServiceConfig service;
    try {
      service = SingleWorkspaceServiceConfig.parse(args, toml);
    } catch (IllegalArgumentException invalid) {
      String rootSource = resolvedSources.get(SingleWorkspaceServiceConfig.TOML_WORKSPACE_ROOT);
      if (rootSource == null) throw invalid;
      throw new IllegalArgumentException(
          invalid.getMessage() + " (source: " + rootSource + ")", invalid);
    }
    Map<String, String> values = stringValues(toml);
    overlayCli(values, resolvedSources, args);
    LlmProviderSettings llm = llmConfiguration(values, resolvedSources);
    SingleWorkspaceKnowledgeService.ToolProfiles tools =
        toolProfiles(values, resolvedSources, systemEnvironment);
    return new Configuration(
        service,
        llm,
        tools,
        httpPort(values, resolvedSources),
        virtualProjectSyncInterval(values, resolvedSources),
        virtualProjectSyncConcurrency(values, resolvedSources),
        PersonalKnowledgeSettings.parse(values, resolvedSources),
        configured(values, "embedding_model"), configured(values, "embedding_url"),
        minimumCosine(values, resolvedSources));
  }

  public static SingleWorkspaceKnowledgeService open(Configuration configuration) throws Exception {
    Objects.requireNonNull(configuration, "configuration");
    LlmClient llm = new LlmClientFactory().create(configuration.llm());
    return SingleWorkspaceKnowledgeService.open(
        configuration.service(),
        documentPath -> openDocuments(configuration, llm, documentPath),
        configuration.tools(),
        configuration.virtualProjectSyncInterval(),
        configuration.virtualProjectSyncConcurrency());
  }

  private static SingleWorkspaceDocumentApplication openDocuments(
      Configuration configuration, LlmClient llm, Path documentPath) throws Exception {
    EmbeddingClient embeddings = configuration.embeddingModel().isBlank()
        ? EmbeddingClient.disabled()
        : new OpenAiEmbeddingClient(configuration.embeddingUrl(), configuration.llm().embeddingApiKey(),
            configuration.embeddingModel());
    KnowledgeBase knowledgeBase = new KnowledgeBase(documentPath, llm, embeddings, configuration.minimumCosine());
    try {
      if (configuration.personalKnowledge().enabled()) knowledgeBase.initializePersonalService(configuration.personalKnowledge());
      return new KnowledgeBaseDocumentApplication(configuration.service().workspaceRoot(), knowledgeBase);
    } catch (Exception failure) {
      try { knowledgeBase.close(); } catch (Exception closeFailure) { failure.addSuppressed(closeFailure); }
      throw failure;
    }
  }

  private static Path configFile(String[] args, Map<String, String> environment, Path home) {
    Path selected = null;
    for (int index = 0; index < args.length; index++) {
      String argument = args[index];
      if (CONFIG.equals(argument)) {
        if (index + 1 >= args.length || args[index + 1] == null || args[index + 1].startsWith("--")) {
          throw new IllegalArgumentException("missing value for --config");
        }
        if (selected != null) throw new IllegalArgumentException("--config may be supplied only once");
        selected = Path.of(args[++index]).toAbsolutePath().normalize();
      } else if (argument != null && argument.startsWith(CONFIG + "=")) {
        if (selected != null) throw new IllegalArgumentException("--config may be supplied only once");
        selected = Path.of(argument.substring((CONFIG + "=").length())).toAbsolutePath().normalize();
      }
    }
    if (selected == null) {
      String configuredPath = environment.get("KB_CONFIG");
      if (configuredPath != null && !configuredPath.isBlank()) {
        selected = Path.of(configuredPath).toAbsolutePath().normalize();
      }
    }
    if (selected == null) {
      Path automatic = home.resolve(Path.of(".config", "knowledge", "config.toml"));
      if (Files.isRegularFile(automatic)) selected = automatic;
    }
    if (selected != null && !Files.isRegularFile(selected)) {
      throw new IllegalArgumentException("configuration file does not exist: " + selected);
    }
    return selected;
  }

  private static Map<String, String> loadEnvironmentFile(Path home) throws IOException {
    Path environmentFile = home.resolve(Path.of(".config", "knowledge", "env"));
    return Files.isRegularFile(environmentFile)
        ? readEnvironmentFile(environmentFile)
        : new LinkedHashMap<>();
  }

  private static Map<String, String> readEnvironmentFile(Path file) throws IOException {
    Map<String, String> values = new LinkedHashMap<>();
    int lineNumber = 0;
    for (String raw : Files.readAllLines(file, StandardCharsets.UTF_8)) {
      lineNumber++;
      String line = raw.trim();
      if (line.isEmpty() || line.startsWith("#")) continue;
      if (line.startsWith("export ")) line = line.substring("export ".length()).trim();
      int separator = line.indexOf('=');
      if (separator <= 0) {
        throw new IllegalArgumentException("invalid environment assignment at line " + lineNumber + " in " + file);
      }
      String name = line.substring(0, separator).trim();
      if (!name.matches("[A-Za-z_][A-Za-z0-9_]*")) {
        throw new IllegalArgumentException("invalid environment variable name at line " + lineNumber + " in " + file);
      }
      String value;
      try {
        value = environmentValue(line.substring(separator + 1).trim());
      } catch (IllegalArgumentException invalid) {
        throw new IllegalArgumentException(
            "invalid value for environment variable '" + name + "' at line " + lineNumber
                + " in " + file + ": " + invalid.getMessage(),
            invalid);
      }
      values.put(name, value);
    }
    return values;
  }

  private static String environmentValue(String raw) {
    if (raw.startsWith("\"") || raw.startsWith("'")) {
      char quote = raw.charAt(0);
      int end = raw.indexOf(quote, 1);
      String suffix = end < 0 ? "" : raw.substring(end + 1).trim();
      if (end < 0 || (!suffix.isEmpty() && !suffix.startsWith("#"))) {
        throw new IllegalArgumentException("invalid quoted value in environment file");
      }
      return raw.substring(1, end);
    }
    int comment = raw.indexOf(" #");
    return (comment >= 0 ? raw.substring(0, comment) : raw).trim();
  }

  private static void overlayEnvironment(
      Map<String, Object> values,
      Map<String, String> sources,
      Map<String, String> environment,
      String sourceName) {
    Set<String> resolvedSettings = new HashSet<>();
    environment.forEach(
        (name, value) -> {
          if ("KB_CONFIG".equals(name)) return;
          String key = SingleWorkspaceConfigurationSchema.environmentSetting(name);
          if (key == null) {
            if (name.startsWith("KB_")) {
              throw new IllegalArgumentException(
                  "unknown configuration environment variable '" + name + "' in " + sourceName);
            }
            return;
          }
          if (!resolvedSettings.add(key)) {
            throw new IllegalArgumentException(
                "multiple environment variables in " + sourceName
                    + " map to configuration setting '" + key + "'");
          }
          values.put(key, value);
          sources.put(key, sourceName + " variable " + name);
        });
  }

  private static void normalizeTomlAliases(
      Map<String, Object> values, Map<String, String> sources) {
    if (values.containsKey("llm")) {
      // Preserve the historical alias precedence when both provider keys are in TOML.
      values.put("llm_provider", values.remove("llm"));
      sources.put("llm_provider", sources.remove("llm"));
    }
  }

  private static String canonicalConfigKey(String key) {
    return "llm".equals(key) ? "llm_provider" : key;
  }

  private static boolean hasCanonicalCliRoot(String[] args) {
    for (String argument : args) {
      if (SingleWorkspaceServiceConfig.CLI_WORKSPACE_ROOT.equals(argument)
          || (argument != null
              && argument.startsWith(SingleWorkspaceServiceConfig.CLI_WORKSPACE_ROOT + "="))) {
        return true;
      }
    }
    return false;
  }

  private static Map<String, Object> readToml(
      Path file, Map<String, String> environment, Map<String, String> sources) throws IOException {
    Map<String, Object> values = new LinkedHashMap<>();
    Path base = file.getParent();
    int lineNumber = 0;
    for (String raw : Files.readAllLines(file, StandardCharsets.UTF_8)) {
      lineNumber++;
      String line = stripComment(raw).trim();
      if (line.isEmpty()) continue;
      if (line.startsWith("[") && line.endsWith("]")) {
        throw new IllegalArgumentException("TOML sections are not supported by the service launcher at line " + lineNumber);
      }
      int separator = line.indexOf('=');
      if (separator <= 0) throw new IllegalArgumentException("invalid TOML assignment at line " + lineNumber);
      String key = line.substring(0, separator).trim();
      if ("ollama_url".equals(key)) {
        throw new IllegalArgumentException("Remove ollama_url and the old model override from " + file
            + ". Choose openai, deepseek, codex-app-server, or disabled.");
      }
      if (!SingleWorkspaceConfigurationSchema.supports(key)) {
        throw new IllegalArgumentException(
            "unknown configuration key '" + key + "' in TOML file " + file + " at line " + lineNumber);
      }
      String value;
      try {
        value = expandEnvironment(unquote(line.substring(separator + 1).trim()), environment);
      } catch (IllegalArgumentException invalid) {
        throw new IllegalArgumentException(
            "invalid value for '" + canonicalConfigKey(key) + "' in TOML file " + file
                + " at line " + lineNumber + ": " + invalid.getMessage(),
            invalid);
      }
      if (values.putIfAbsent(key, value) != null) {
        throw new IllegalArgumentException(
            "duplicate TOML key '" + key + "' in " + file + " at line " + lineNumber);
      }
      sources.put(key, "TOML file " + file + " line " + lineNumber);
    }
    Object root = values.get(SingleWorkspaceServiceConfig.TOML_WORKSPACE_ROOT);
    if (root instanceof String text && !text.isBlank() && base != null) {
      Path parsed = Path.of(text);
      if (!parsed.isAbsolute()) values.put(SingleWorkspaceServiceConfig.TOML_WORKSPACE_ROOT, base.resolve(parsed).normalize().toString());
    }
    return values;
  }

  private static String stripComment(String value) {
    boolean quoted = false;
    for (int index = 0; index < value.length(); index++) {
      char current = value.charAt(index);
      if (current == '"') quoted = !quoted;
      else if (current == '#' && !quoted) return value.substring(0, index);
    }
    return value;
  }

  private static String unquote(String value) {
    if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
      return value.substring(1, value.length() - 1).replace("\\\"", "\"").replace("\\\\", "\\");
    }
    if (value.length() >= 2 && value.startsWith("'") && value.endsWith("'")) {
      return value.substring(1, value.length() - 1);
    }
    return value;
  }

  private static String expandEnvironment(String value, Map<String, String> environment) {
    StringBuilder result = new StringBuilder();
    int cursor = 0;
    while (cursor < value.length()) {
      int start = value.indexOf("${", cursor);
      if (start < 0) { result.append(value.substring(cursor)); break; }
      result.append(value, cursor, start);
      int end = value.indexOf('}', start + 2);
      if (end < 0) throw new IllegalArgumentException("unterminated environment reference");
      String name = value.substring(start + 2, end);
      String replacement = environment.get(name);
      if (replacement == null) throw new IllegalArgumentException("environment variable is not defined: " + name);
      result.append(replacement);
      cursor = end + 1;
    }
    return result.toString();
  }

  private static Map<String, String> stringValues(Map<String, Object> source) {
    Map<String, String> result = new LinkedHashMap<>();
    source.forEach((key, value) -> result.put(key, value == null ? null : String.valueOf(value)));
    return result;
  }

  private static void overlayCli(
      Map<String, String> values, Map<String, String> sources, String[] args) {
    for (int index = 0; index < args.length; index++) {
      String argument = args[index];
      if (argument == null || !argument.startsWith("--")) continue;
      String key;
      String value;
      int equals = argument.indexOf('=');
      if (equals > 2) {
        key = canonicalConfigKey(argument.substring(2, equals).replace('-', '_'));
        value = argument.substring(equals + 1);
      } else {
        key = canonicalConfigKey(argument.substring(2).replace('-', '_'));
        if ("config".equals(key)) { index++; continue; }
        if (index + 1 >= args.length || args[index + 1] == null || args[index + 1].startsWith("--")) {
          throw new IllegalArgumentException("missing value for --" + key.replace('_', '-'));
        }
        value = args[++index];
      }
      if ("ollama_url".equals(key)) {
        throw new IllegalArgumentException("Retired --ollama-url. Choose --llm-provider and its matching settings.");
      }
      values.put(key, value);
      sources.put(key, "command line --" + key.replace('_', '-'));
    }
  }

  private static LlmProviderSettings llmConfiguration(
      Map<String, String> values, Map<String, String> sources) {
    String provider = configured(values, "llm_provider").toLowerCase(Locale.ROOT);
    if (!Set.of("openai", "deepseek", "codex", "codex-app-server", "disabled", "echo").contains(provider)) {
      throw invalidSetting(
          "llm_provider", sources, "choose openai, deepseek, codex-app-server, disabled, or echo");
    }
    String executable = absoluteExecutable(values.get("codex_executable"), "codex_executable", sources);
    if (provider.startsWith("codex") && executable == null) {
      throw invalidSetting("codex_executable", sources, "required for Codex app-server");
    }
    if (provider.equals("openai") || provider.equals("deepseek")) {
      String key = provider + "_api_key";
      if (values.getOrDefault(key, "").isBlank()) throw invalidSetting(key, sources, "API key required");
    }
    if (!configured(values, "embedding_model").isBlank()) {
      if (configured(values, "embedding_url").matches(".*/api/embeddings/?")) {
        throw invalidSetting("embedding_url", sources, "replace retired URL with an OpenAI embeddings endpoint");
      }
      if (values.getOrDefault("embedding_api_key", "").isBlank()) {
        throw invalidSetting("embedding_api_key", sources, "set a separate key or clear embedding_model");
      }
    }
    return new RuntimeLlmSettings(
        provider,
        configured(values, "model"),
        executable,
        configured(values, "codex_model"),
        values.get("embedding_api_key"),
        configured(values, "openai_url"),
        values.get("openai_api_key"),
        configured(values, "openai_model"),
        configured(values, "deepseek_url"),
        values.get("deepseek_api_key"),
        configured(values, "deepseek_model"),
        List.of());
  }

  private static SingleWorkspaceKnowledgeService.ToolProfiles toolProfiles(
      Map<String, String> values, Map<String, String> sources, Map<String, String> environment) {
    boolean windows = File.separatorChar == '\\';
    String path = windows
        ? environment.entrySet().stream()
            .filter(entry -> "PATH".equalsIgnoreCase(entry.getKey()))
            .map(Map.Entry::getValue)
            .findFirst().orElse("")
        : environment.getOrDefault("PATH", "");
    String ripgrep = absoluteExecutable(values.get("ripgrep_executable"), "ripgrep_executable", sources);
    String ctags = absoluteExecutable(values.get("ctags_executable"), "ctags_executable", sources);
    String git = absoluteExecutable(values.get("git_executable"), "git_executable", sources);
    if (ripgrep == null) ripgrep = findOnPath(path, windows ? "rg.exe" : "rg");
    if (ctags == null) ctags = findOnPath(path, windows ? "ctags.exe" : "ctags");
    if (git == null) git = findOnPath(path, windows ? "git.exe" : "git");
    RipgrepCodeSearchAdapter.Settings rgProfile = ripgrep == null
        ? RipgrepCodeSearchAdapter.Settings.unavailable()
        : new RipgrepCodeSearchAdapter.Settings(ripgrep, 512, 64, 3, 200, 4_096, 1_048_576, Duration.ofSeconds(5));
    return new SingleWorkspaceKnowledgeService.ToolProfiles(
        rgProfile,
        ctags == null ? CtagsSymbolExtractor.Settings.unavailable() : CtagsSymbolExtractor.Settings.defaults(ctags),
        git == null ? GitEvidenceSettings.unavailable() : GitEvidenceSettings.defaults(git));
  }

  private static String findOnPath(String path, String executable) {
    for (String entry : path.split(File.pathSeparator)) {
      if (entry.length() >= 2 && entry.startsWith("\"") && entry.endsWith("\"")) {
        entry = entry.substring(1, entry.length() - 1);
      }
      try {
        Path directory = Path.of(entry);
        if (!directory.isAbsolute()) continue;
        Path candidate = directory.resolve(executable);
        if (Files.isRegularFile(candidate) && Files.isExecutable(candidate)) {
          return candidate.toString();
        }
      } catch (InvalidPathException ignored) {
        // A malformed PATH entry does not prevent searching the remaining directories.
      }
    }
    return null;
  }

  private static int httpPort(Map<String, String> values, Map<String, String> sources) {
    String configured = values.get("port");
    if (configured == null || configured.isBlank()) {
      return Integer.parseInt(SingleWorkspaceConfigurationSchema.settings().get("port").defaultValue());
    }
    try {
      int port = Integer.parseInt(configured);
      if (port < 1 || port > 65_535) {
        throw invalidSetting("port", sources, "must be between 1 and 65535");
      }
      return port;
    } catch (NumberFormatException error) {
      throw invalidSetting("port", sources, "must be an integer", error);
    }
  }

  private static Duration virtualProjectSyncInterval(
      Map<String, String> values, Map<String, String> sources) {
    String configured = values.get("virtual_project_sync_interval");
    if (configured == null || configured.isBlank()) {
      return null;
    }
    final Duration interval;
    try {
      interval = Duration.parse(configured.trim());
    } catch (RuntimeException invalid) {
      throw invalidSetting(
          "virtual_project_sync_interval", sources, "must be an ISO-8601 duration", invalid);
    }
    if (interval.compareTo(VirtualProjectSyncScheduler.MIN_INTERVAL) < 0
        || interval.compareTo(VirtualProjectSyncScheduler.MAX_INTERVAL) > 0) {
      throw invalidSetting(
          "virtual_project_sync_interval", sources,
          "must be between "
              + VirtualProjectSyncScheduler.MIN_INTERVAL
              + " and "
              + VirtualProjectSyncScheduler.MAX_INTERVAL);
    }
    return interval;
  }

  private static int virtualProjectSyncConcurrency(
      Map<String, String> values, Map<String, String> sources) {
    String configured = values.get("virtual_project_sync_concurrency");
    if (configured == null || configured.isBlank()) {
      return VirtualProjectSyncScheduler.DEFAULT_MAX_CONCURRENT_PROJECTS;
    }
    try {
      int concurrency = Integer.parseInt(configured.trim());
      if (concurrency < 1 || concurrency > 32) {
        throw invalidSetting(
            "virtual_project_sync_concurrency", sources, "must be between 1 and 32");
      }
      return concurrency;
    } catch (NumberFormatException invalid) {
      throw invalidSetting(
          "virtual_project_sync_concurrency", sources, "must be an integer", invalid);
    }
  }

  private static String absoluteExecutable(
      String value, String key, Map<String, String> sources) {
    if (value == null || value.isBlank()) return null;
    try {
      if (!Path.of(value).isAbsolute()) {
        throw invalidSetting(key, sources, "must be an absolute path");
      }
      return Path.of(value).normalize().toString();
    } catch (InvalidPathException error) {
      throw invalidSetting(key, sources, "is invalid", error);
    }
  }

  private static double minimumCosine(Map<String, String> values, Map<String, String> sources) {
    try {
      double value = Double.parseDouble(configured(values, "embedding_min_cosine"));
      if (Double.isFinite(value) && value > 0 && value <= 1) return value;
    } catch (NumberFormatException ignored) {
      // Report the configuration key and source below.
    }
    throw invalidSetting("embedding_min_cosine", sources, "must be greater than zero and at most one");
  }

  private static String configured(Map<String, String> values, String key) {
    String value = values.get(key);
    return value == null
        ? SingleWorkspaceConfigurationSchema.settings().get(key).defaultValue()
        : value;
  }

  private static IllegalArgumentException invalidSetting(
      String key, Map<String, String> sources, String message) {
    return invalidSetting(key, sources, message, null);
  }

  private static IllegalArgumentException invalidSetting(
      String key, Map<String, String> sources, String message, Throwable cause) {
    String source = sources.getOrDefault(key, "application default");
    String detail = "invalid configuration '" + key + "' from " + source + ": " + message;
    return cause == null
        ? new IllegalArgumentException(detail)
        : new IllegalArgumentException(detail, cause);
  }

  public record Configuration(
      SingleWorkspaceServiceConfig service,
      LlmProviderSettings llm,
      SingleWorkspaceKnowledgeService.ToolProfiles tools,
      int httpPort,
      Duration virtualProjectSyncInterval,
      int virtualProjectSyncConcurrency,
      PersonalKnowledgeSettings personalKnowledge,
      String embeddingModel, String embeddingUrl, double minimumCosine) {
    public Configuration(SingleWorkspaceServiceConfig service, LlmProviderSettings llm,
        SingleWorkspaceKnowledgeService.ToolProfiles tools, int httpPort, Duration virtualProjectSyncInterval,
        int virtualProjectSyncConcurrency, PersonalKnowledgeSettings personalKnowledge) {
      this(service, llm, tools, httpPort, virtualProjectSyncInterval, virtualProjectSyncConcurrency,
          personalKnowledge, "", OpenAiEmbeddingClient.DEFAULT_URL, 0.70);
    }

    public Configuration(
        SingleWorkspaceServiceConfig service,
        LlmProviderSettings llm,
        SingleWorkspaceKnowledgeService.ToolProfiles tools,
        int httpPort,
        Duration virtualProjectSyncInterval,
        int virtualProjectSyncConcurrency) {
      this(service, llm, tools, httpPort, virtualProjectSyncInterval,
          virtualProjectSyncConcurrency, PersonalKnowledgeSettings.localOnly());
    }
    public Configuration(
        SingleWorkspaceServiceConfig service,
        LlmProviderSettings llm,
        SingleWorkspaceKnowledgeService.ToolProfiles tools,
        int httpPort) {
      this(
          service,
          llm,
          tools,
          httpPort,
          null,
          VirtualProjectSyncScheduler.DEFAULT_MAX_CONCURRENT_PROJECTS);
    }

    public Configuration {
      Objects.requireNonNull(service, "service");
      Objects.requireNonNull(llm, "llm");
      Objects.requireNonNull(tools, "tools");
      Objects.requireNonNull(personalKnowledge, "personalKnowledge");
      if (httpPort < 1 || httpPort > 65_535) {
        throw new IllegalArgumentException("httpPort must be between 1 and 65535");
      }
      if (virtualProjectSyncConcurrency < 1 || virtualProjectSyncConcurrency > 32) {
        throw new IllegalArgumentException("virtualProjectSyncConcurrency must be between 1 and 32");
      }
      if (virtualProjectSyncInterval != null
          && (virtualProjectSyncInterval.compareTo(VirtualProjectSyncScheduler.MIN_INTERVAL) < 0
              || virtualProjectSyncInterval.compareTo(VirtualProjectSyncScheduler.MAX_INTERVAL) > 0)) {
        throw new IllegalArgumentException("virtualProjectSyncInterval is outside the supported range");
      }
    }
  }

  private record RuntimeLlmSettings(
      String provider,
      String model,
      String codexExecutable,
      String codexModel,
      String embeddingApiKey,
      String openAiEndpoint,
      String openAiApiKey,
      String openAiModel,
      String deepSeekEndpoint,
      String deepSeekApiKey,
      String deepSeekModel,
      List<ModelConfig> llmModels)
      implements LlmProviderSettings {
    @Override public String toString() {
      return "RuntimeLlmSettings[provider=" + provider + "]";
    }

    private RuntimeLlmSettings {
      llmModels = List.copyOf(llmModels);
    }
  }
}
