package me.asu.kb.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SingleWorkspaceLauncherTest {
  @TempDir Path temporaryDirectory;

  @Test
  void cliOverridesCanonicalTomlAndToolsAreUnavailableWithoutPath() throws Exception {
    Path fromToml = temporaryDirectory.resolve("toml-root");
    Path fromCli = temporaryDirectory.resolve("cli-root");
    Path config = temporaryDirectory.resolve("service.toml");
    Files.writeString(
        config,
        "workspace_root = \"" + fromToml.toString().replace("\\", "\\\\") + "\"\n"
            + "llm_provider = \"disabled\"\n");

    SingleWorkspaceLauncher.Configuration loaded =
        load(
            new String[] {
              "--config", config.toString(),
              "--workspace-root", fromCli.toString(),
              "--llm-provider", "echo",
              "--port", "9090"
            });

    assertEquals(fromCli.toAbsolutePath().normalize(), loaded.service().workspaceRoot());
    assertEquals("echo", loaded.llm().provider());
    assertEquals(9090, loaded.httpPort());
    assertTrue(loaded.tools().ripgrep().executable().isBlank());
    assertTrue(loaded.tools().ctags().executable().isBlank());
    assertTrue(loaded.tools().git().executable().isBlank());
    assertTrue(Files.notExists(fromToml));
    assertTrue(Files.notExists(fromCli));
  }

  @Test
  void discoversOptionalToolsInPathOrderAndHonorsExplicitPath() throws Exception {
    Path first = Files.createDirectory(temporaryDirectory.resolve("first tools"));
    Path second = Files.createDirectory(temporaryDirectory.resolve("second tools"));
    Path ripgrep = createTool(first, "rg");
    createTool(second, "rg");
    Path ctags = createTool(second, "ctags");
    Path git = createTool(second, "git");
    String[] args = {"--workspace-root", temporaryDirectory.resolve("workspace").toString()};
    String pathKey = File.separatorChar == '\\' ? "Path" : "PATH";
    String path = String.join(File.pathSeparator, "", "relative", first.toString(), second.toString());

    var detected = SingleWorkspaceLauncher.load(args, temporaryDirectory, Map.of(pathKey, path)).tools();
    assertEquals(ripgrep.toString(), detected.ripgrep().executable());
    assertEquals(ctags.toString(), detected.ctags().executable());
    assertEquals(git.toString(), detected.git().executable());

    Path explicit = temporaryDirectory.resolve("explicit-rg");
    var overridden = SingleWorkspaceLauncher.load(
        args, temporaryDirectory, Map.of(pathKey, path, "KB_RIPGREP_EXECUTABLE", explicit.toString())).tools();
    assertEquals(explicit.toString(), overridden.ripgrep().executable());
  }

  private static Path createTool(Path directory, String name) throws Exception {
    if (File.separatorChar == '\\') return Files.createFile(directory.resolve(name + ".exe"));
    return Files.createFile(directory.resolve(name),
        PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
  }

  @Test
  void rejectsRelativeToolExecutablesAndObsoleteWorkspaceKeysBeforeMutation() throws Exception {
    Path root = temporaryDirectory.resolve("workspace");
    assertThrows(
        IllegalArgumentException.class,
        () ->
            load(
                new String[] {
                  "--workspace-root", root.toString(), "--ctags-executable", "ctags"
                }));
    assertThrows(
        IllegalArgumentException.class,
        () ->
            load(
                new String[] {"--workspace-root", root.toString(), "--workspace", "legacy"}));
    assertTrue(Files.notExists(root));
    assertThrows(
        IllegalArgumentException.class,
        () ->
            load(
                new String[] {"--workspace-root", root.toString(), "--port", "70000"}));
  }

  @Test
  void processEnvironmentOverridesEnvFileAndTomlWhileCliRemainsHighestPriority()
      throws Exception {
    Path home = temporaryDirectory.resolve("home");
    Path config = home.resolve(".config/knowledge/config.toml");
    Files.createDirectories(config.getParent());
    Files.writeString(
        config,
        "workspace_root = \"workspace\"\n"
            + "port = 8080\n"
            + "model = \"toml-model\"\n"
            + "openai_api_key = \"toml-secret\"\n");
    Files.writeString(
        config.resolveSibling("env"),
        "KB_PORT=7070\nKB_MODEL=file-model\nOPENAI_API_KEY=file-secret\n");
    Map<String, String> processEnvironment =
        Map.of("KB_PORT", "9090", "KB_MODEL", "system-model", "OPENAI_API_KEY", "system-secret");

    SingleWorkspaceLauncher.Configuration fileOverride =
        SingleWorkspaceLauncher.load(new String[0], home, Map.of());
    SingleWorkspaceLauncher.Configuration loaded =
        SingleWorkspaceLauncher.load(new String[0], home, processEnvironment);
    SingleWorkspaceLauncher.Configuration cliOverride =
        SingleWorkspaceLauncher.load(new String[] {"--port", "9191"}, home, processEnvironment);

    assertEquals(7070, fileOverride.httpPort());
    assertEquals("file-model", fileOverride.llm().model());
    assertEquals("file-secret", fileOverride.llm().openAiApiKey());
    assertEquals(9090, loaded.httpPort());
    assertEquals("system-model", loaded.llm().model());
    assertEquals("system-secret", loaded.llm().openAiApiKey());
    assertEquals(9191, cliOverride.httpPort());
  }

  @Test
  void explicitEnvironmentAndAutomaticConfigPathsFollowTheirDocumentedOrder() throws Exception {
    Path home = temporaryDirectory.resolve("path-home");
    Path autoConfig = home.resolve(".config/knowledge/config.toml");
    Path envConfig = temporaryDirectory.resolve("env-config.toml");
    Path systemConfig = temporaryDirectory.resolve("system-config.toml");
    Path explicitConfig = temporaryDirectory.resolve("explicit-config.toml");
    writeConfig(autoConfig, 8001);
    writeConfig(envConfig, 8002);
    writeConfig(systemConfig, 8003);
    writeConfig(explicitConfig, 8004);
    Files.writeString(autoConfig.resolveSibling("env"), "KB_CONFIG=" + envConfig + "\n");

    assertEquals(8002, SingleWorkspaceLauncher.load(new String[0], home, Map.of()).httpPort());
    assertEquals(
        8003,
        SingleWorkspaceLauncher.load(
                new String[0], home, Map.of("KB_CONFIG", systemConfig.toString()))
            .httpPort());
    assertEquals(
        8004,
        SingleWorkspaceLauncher.load(
                new String[] {"--config", explicitConfig.toString()},
                home,
                Map.of("KB_CONFIG", systemConfig.toString()))
            .httpPort());

    Path autoOnlyHome = temporaryDirectory.resolve("auto-only-home");
    writeConfig(autoOnlyHome.resolve(".config/knowledge/config.toml"), 8005);
    assertEquals(
        8005, SingleWorkspaceLauncher.load(new String[0], autoOnlyHome, Map.of()).httpPort());
  }

  @Test
  void reportsUndefinedExpansionAndInvalidValuesWithSourceWithoutEchoingValues() throws Exception {
    Path home = temporaryDirectory.resolve("diagnostic-home");
    Path config = home.resolve(".config/knowledge/config.toml");
    Files.createDirectories(config.getParent());
    Files.writeString(config, "workspace_root = \"workspace\"\nmodel = \"${MISSING_MODEL}\"\n");
    IllegalArgumentException undefined =
        assertThrows(
            IllegalArgumentException.class,
            () -> SingleWorkspaceLauncher.load(new String[0], home, Map.of()));
    assertTrue(undefined.getMessage().contains("model"));
    assertTrue(undefined.getMessage().contains("MISSING_MODEL"));
    assertTrue(undefined.getMessage().contains(config.toString()));
    assertTrue(undefined.getMessage().contains("line 2"));

    Files.writeString(config, "workspace_root = \"workspace\"\nport = \"9090-secret\"\n");
    IllegalArgumentException invalidPort =
        assertThrows(
            IllegalArgumentException.class,
            () -> SingleWorkspaceLauncher.load(new String[0], home, Map.of()));
    assertTrue(invalidPort.getMessage().contains("port"));
    assertTrue(invalidPort.getMessage().contains("TOML file"));
    assertFalse(invalidPort.getMessage().contains("9090-secret"));

    IllegalArgumentException invalidProvider =
        assertThrows(
            IllegalArgumentException.class,
            () ->
                SingleWorkspaceLauncher.load(
                    new String[0], home, Map.of("KB_LLM_PROVIDER", "private-provider-value")));
    assertTrue(invalidProvider.getMessage().contains("llm_provider"));
    assertTrue(invalidProvider.getMessage().contains("process environment variable KB_LLM_PROVIDER"));
    assertFalse(invalidProvider.getMessage().contains("private-provider-value"));
  }

  @Test
  void exampleListsEverySupportedSettingAndMatchesRuntimeDefaults() throws Exception {
    Map<String, String> example = new LinkedHashMap<>();
    for (String raw : Files.readAllLines(Path.of("config-example.toml"))) {
      String line = raw.trim();
      if (line.isEmpty() || line.startsWith("#")) continue;
      int separator = line.indexOf('=');
      String key = line.substring(0, separator).trim();
      String value = line.substring(separator + 1).trim();
      if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
        value = value.substring(1, value.length() - 1);
      }
      example.put(key, value);
    }

    assertEquals(SingleWorkspaceConfigurationSchema.settings().keySet(), example.keySet());
    SingleWorkspaceConfigurationSchema.settings()
        .forEach(
            (key, setting) -> {
              if (setting.defaultValue() != null) {
                assertEquals(setting.defaultValue(), example.get(key), key);
              }
            });
  }

  @Test
  void modelsAreExplicitAndSecretsAreNotPrinted() throws Exception {
    String[] args = {"--workspace-root", temporaryDirectory.resolve("root").toString()};
    assertEquals("disabled", load(args).llm().provider());
    assertFalse(load(args).personalKnowledge().personalEmbeddingEnabled());
    assertThrows(IllegalArgumentException.class, () -> load(new String[] {
        "--workspace-root", args[1], "--ollama-url", "retired"}));
    var deepSeek = temporaryDirectory.resolve("deepseek.toml");
    Files.writeString(deepSeek, "workspace_root = \"./service-workspace\"\nllm_provider = \"deepseek\"\n"
        + "deepseek_api_key = \"${DEEPSEEK_API_KEY}\"\n");
    var fromEnvironment = SingleWorkspaceLauncher.load(
        new String[] {"--config", deepSeek.toString()}, temporaryDirectory, Map.of("DEEPSEEK_API_KEY", "test-key"));
    assertEquals("test-key", fromEnvironment.llm().deepSeekApiKey());
    assertEquals("deepseek-flash", fromEnvironment.llm().deepSeekModel());
    assertThrows(IllegalArgumentException.class, () -> SingleWorkspaceLauncher.load(args, temporaryDirectory,
        Map.of("KB_PERSONAL_EMBEDDING_ENABLED", "true")));
    var enabled = SingleWorkspaceLauncher.load(args, temporaryDirectory, Map.of(
        "KB_PERSONAL_EMBEDDING_ENABLED", "true", "KB_PERSONAL_KNOWLEDGE_ENABLED", "true",
        "KB_PUBLIC_BASE_URL", "https://kb.example.test", "KB_SECRETARY_CREDENTIALS_FILE", temporaryDirectory.resolve("creds").toString(),
        "KB_TRUSTED_PROXY_SECRET_FILE", temporaryDirectory.resolve("proxy").toString(),
        "KB_EMBEDDING_MODEL", "v", "KB_EMBEDDING_API_KEY", "vector-secret"));
    assertTrue(enabled.personalKnowledge().personalEmbeddingEnabled());
    assertThrows(IllegalArgumentException.class, () -> SingleWorkspaceLauncher.load(args, temporaryDirectory,
        Map.of("KB_LLM_PROVIDER", "codex-app-server", "KB_CODEX_EXECUTABLE", "relative")));
    assertThrows(IllegalArgumentException.class, () -> SingleWorkspaceLauncher.load(args, temporaryDirectory,
        Map.of("KB_LLM_PROVIDER", "ollama")));
    assertThrows(IllegalArgumentException.class, () -> SingleWorkspaceLauncher.load(args, temporaryDirectory,
        Map.of("KB_EMBEDDING_MODEL", "v", "OPENAI_API_KEY", "chat-secret")));
    var configured = SingleWorkspaceLauncher.load(args, temporaryDirectory, Map.of(
        "KB_LLM_PROVIDER", "deepseek", "DEEPSEEK_API_KEY", "chat-secret", "KB_EMBEDDING_MODEL", "v",
        "KB_EMBEDDING_API_KEY", "embedding-secret"));
    assertEquals("embedding-secret", configured.llm().embeddingApiKey());
    assertEquals("chat-secret", configured.llm().deepSeekApiKey());
    assertFalse(configured.toString().contains("-secret"));
  }

  private SingleWorkspaceLauncher.Configuration load(String[] arguments) throws Exception {
    return SingleWorkspaceLauncher.load(
        arguments, temporaryDirectory.resolve("isolated-home"), Map.of());
  }

  private void writeConfig(Path path, int port) throws Exception {
    Files.createDirectories(path.getParent());
    Files.writeString(
        path, "workspace_root = \"workspace\"\nport = " + port + "\n");
  }
}
