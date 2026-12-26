package me.asu.kb.http;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import me.asu.json.OKJSON;
import me.asu.kb.adapter.codesearch.RipgrepCodeSearchAdapter;
import me.asu.kb.adapter.document.LegacyDocumentSnapshot;
import me.asu.kb.adapter.document.LegacySourceProvenance;
import me.asu.kb.adapter.gitevidence.GitEvidenceSettings;
import me.asu.kb.adapter.symbol.CtagsSymbolExtractor;
import me.asu.kb.ingestion.DocumentIngestionUnit;
import me.asu.kb.ingestion.IngestionRequest;
import me.asu.kb.ingestion.IngestionReport;
import me.asu.kb.runtime.ServiceLifecycleState;
import me.asu.kb.runtime.SingleWorkspaceLauncher;
import me.asu.kb.runtime.SingleWorkspaceDocumentApplication;
import me.asu.kb.runtime.SingleWorkspaceKnowledgeService;
import me.asu.kb.runtime.SingleWorkspaceServiceConfig;
import me.asu.kb.service.Article;
import me.asu.kb.service.ArticleId;
import me.asu.kb.service.ArticleMetadata;
import me.asu.kb.service.ArticleRevision;
import me.asu.kb.service.ArticleSourceKind;
import me.asu.kb.service.ArticleState;
import me.asu.kb.service.ProjectionState;
import me.asu.kb.service.ProjectionStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SingleWorkspaceHttpIntegrationTest {
  private static final Instant NOW = Instant.parse("2026-09-21T00:00:00Z");
  private static final Pattern ID_PATTERN = Pattern.compile("\\\"id\\\"\\s*:\\s*(\\d+)");

  @TempDir Path tempDirectory;

  @Test
  void servesFreshSharedWorkspaceAndShutsDownDeterministically() throws Exception {
    Path root = tempDirectory.resolve("workspace");
    AtomicInteger documentCloseCount = new AtomicInteger();
    SingleWorkspaceKnowledgeService service = openService(root, documentCloseCount);
    int port = freePort();
    SingleWorkspaceHttpApp app = new SingleWorkspaceHttpApp(service, port);
    HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
    try {
      app.start();
      waitForHealth(client, port);

      HttpResponse<String> ready = get(client, port, "/api/ready");
      assertEquals(200, ready.statusCode());
      assertTrue(ready.body().contains("\"ready\":true"));
      assertFalse(ready.body().contains(root.toString()));

      HttpResponse<String> webUi = get(client, port, "/webui/index.html");
      assertEquals(200, webUi.statusCode());
      assertTrue(webUi.body().contains("src=\"./app.js\""));
      HttpResponse<String> webUiScript = get(client, port, "/webui/app.js");
      assertEquals(200, webUiScript.statusCode());
      assertTrue(webUiScript.body().contains("/api/knowledge/search"));
      assertFalse(webUiScript.body().contains("/api/v1"));
      assertFalse(webUiScript.body().contains("workspaceId"));

      HttpResponse<String> obsolete =
          client.send(
              HttpRequest.newBuilder(uri(port, "/api/status"))
                  .header("X-Workspace-Id", "legacy")
                  .GET()
                  .build(),
              HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
      assertEquals(400, obsolete.statusCode());
      assertTrue(obsolete.body().contains("OBSOLETE_WORKSPACE_FIELD"));

      IngestionReport ingestion =
          service
          .projectionIngestion()
          .ingest(
              IngestionRequest.of(
                  SingleWorkspaceServiceConfig.INTERNAL_WORKSPACE_ID,
                  List.of(documentUnit())));
      assertTrue(ingestion.fullySuccessful(), ingestion.toString());
      String objectId = "document:v1:sha256:" + sha256("doc:http-integration");

      HttpResponse<String> search =
          get(client, port, "/api/knowledge/search?query=deterministic&limit=5");
      assertEquals(200, search.statusCode());
      assertTrue(search.body().contains(objectId), search.body());
      assertFalse(search.body().contains("workspaceId"));

      HttpResponse<String> read =
          get(client, port, "/api/knowledge/objects/" + encode(objectId));
      assertEquals(200, read.statusCode());
      assertTrue(read.body().contains("Deterministic HTTP Service"));

      HttpResponse<String> trace =
          get(client, port, "/api/knowledge/trace/" + encode(objectId));
      assertEquals(200, trace.statusCode());
      assertTrue(trace.body().contains(objectId));

      HttpResponse<String> context =
          postJson(
              client,
              port,
              "/api/knowledge/context",
              Map.of("target", "deterministic", "intent", "UNDERSTAND", "tokenBudget", 512));
      assertEquals(200, context.statusCode());
      assertTrue(context.body().contains(objectId));

      HttpResponse<String> missing =
          get(client, port, "/api/knowledge/objects/missing-object");
      assertEquals(404, missing.statusCode());
    } finally {
      app.close();
      app.close();
    }

    assertEquals(1, documentCloseCount.get());
    assertEquals(ServiceLifecycleState.CLOSED, service.readiness().state());
    HttpClient newClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(1)).build();
    assertThrows(IOException.class, () -> get(newClient, port, "/api/health"));
  }

  @Test
  void rejectsObsoleteConfigurationBeforeCreatingFreshState() {
    Path root = tempDirectory.resolve("uncreated-workspace");

    IllegalArgumentException failure =
        assertThrows(
            IllegalArgumentException.class,
            () ->
                SingleWorkspaceServiceConfig.parse(
                    new String[] {
                      "--workspace-root", root.toString(), "--server-workspace", "legacy"
                    },
                    Map.of()));

    assertTrue(failure.getMessage().contains("--server-workspace"));
    assertFalse(java.nio.file.Files.exists(root));
  }

  @Test
  void firstDirectoryImportReturnsTheSampleFileAsAnAskSource() throws Exception {
    Path root = tempDirectory.resolve("service-workspace");
    int port = freePort();
    try (SingleWorkspaceHttpApp app = new SingleWorkspaceHttpApp(openProductionService(root), port)) {
      app.start();
      HttpClient client = HttpClient.newHttpClient();
      waitForHealth(client, port);
      assertEquals(200, get(client, port, "/api/ready").statusCode());

      Path file = Files.createDirectories(root.resolve("docs")).resolve("first-import.md");
      Files.writeString(file, "# First import\n\nThe marker is kbquartzfox.\n");
      HttpResponse<String> ingested = postJson(client, port, "/api/ingest/dir", Map.of("root", "docs"));
      assertEquals(200, ingested.statusCode(), ingested.body());

      var rebuild = postJson(client, port, "/api/index/rebuild", Map.of("refreshEmbeddings", true));
      assertEquals(200, rebuild.statusCode(), rebuild.body());
      assertEquals(400, postJson(client, port, "/api/index/rebuild",
          Map.of("refreshEmbeddings", "invalid")).statusCode());

      HttpResponse<String> answer = postJson(client, port, "/api/ask",
          Map.of("question", "kbquartzfox", "topK", 1));
      assertEquals(200, answer.statusCode(), answer.body());
      Map<?, ?> body = OKJSON.toJson(answer.body(), Map.class, OKJSON.OPTIONS_DIRECT_ACCESS_PROPERTY_ENABLE);
      List<?> sources = (List<?>) body.get("sources");
      assertEquals(1, sources.size(), answer.body());
      Map<?, ?> source = (Map<?, ?>) sources.get(0);
      assertTrue(Path.of((String) source.get("path")).endsWith(Path.of("docs", "first-import.md")));
      assertTrue(((String) source.get("snippet")).contains("kbquartzfox"), answer.body());
    }
  }

  @Test
  void searchesVirtualProjectWithAnAbsoluteSourcePath() throws Exception {
    Path root = tempDirectory.resolve("project-workspace");
    int port = freePort();
    try (var app = new SingleWorkspaceHttpApp(openProductionService(root), port)) {
      app.start();
      var client = HttpClient.newHttpClient();
      waitForHealth(client, port);

      Path file = Files.createDirectories(root.resolve("project")).resolve("manual.md");
      Files.writeString(file, "# Manual\n\nThe marker is projectquartz.\n控制台监听地址。\n");
      var created = postJson(client, port, "/api/virtual-projects", Map.of("name", "Manual"));
      assertEquals(200, created.statusCode(), created.body());
      var body = OKJSON.toJson(created.body(), Map.class, OKJSON.OPTIONS_DIRECT_ACCESS_PROPERTY_ENABLE);
      String projectId = (String) ((Map<?, ?>) body.get("project")).get("id");
      String projectPath = "/api/virtual-projects/" + projectId;

      var resource = postJson(client, port, projectPath + "/resources",
          Map.of("kind", "FILE", "sourcePath", file.toAbsolutePath().toString()));
      assertEquals(200, resource.statusCode(), resource.body());
      var synced = client.send(
          HttpRequest.newBuilder(uri(port, projectPath + "/sync"))
              .POST(HttpRequest.BodyPublishers.noBody())
              .build(),
          HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
      assertEquals(200, synced.statusCode(), synced.body());

      var found = get(client, port, "/api/knowledge/search?query=projectquartz&virtualProjectId="
          + encode(projectId));
      assertEquals(200, found.statusCode(), found.body());
      var results = OKJSON.toJson(found.body(), Map.class, OKJSON.OPTIONS_DIRECT_ACCESS_PROPERTY_ENABLE);
      var items = (List<?>) ((Map<?, ?>) results.get("data")).get("items");
      var projectResult = items.stream().map(Map.class::cast)
          .filter(item -> "VIRTUAL_PROJECT".equals(item.get("scope")))
          .findFirst().orElseThrow();
      assertEquals(projectId, projectResult.get("virtualProjectId"));
      var source = (Map<?, ?>) projectResult.get("source");
      String locator = (String) source.get("relativePath");
      assertTrue(locator.startsWith("virtual-projects/" + projectId + "/"), locator);
      assertTrue(locator.endsWith("/project/manual.md"), locator);

      String projectSelector = "&virtualProjectId=" + encode(projectId);
      var related = get(client, port, "/api/knowledge/search?query=" + encode("监听地址") + projectSelector);
      assertEquals(200, related.statusCode(), related.body());
      assertTrue(related.body().contains("VIRTUAL_PROJECT"), related.body());
      var unrelated = get(client, port, "/api/knowledge/search?query=" + encode("址控听台") + projectSelector);
      assertEquals(200, unrelated.statusCode(), unrelated.body());
      var unrelatedResults = OKJSON.toJson(unrelated.body(), Map.class, OKJSON.OPTIONS_DIRECT_ACCESS_PROPERTY_ENABLE);
      var unrelatedItems = (List<?>) ((Map<?, ?>) unrelatedResults.get("data")).get("items");
      assertTrue(unrelatedItems.stream().map(Map.class::cast)
          .noneMatch(item -> "VIRTUAL_PROJECT".equals(item.get("scope"))), unrelated.body());
    }
  }

  @Test
  void asksOnlyWithinTheRequestedWorkspaceDirectory() throws Exception {
    Path root = tempDirectory.resolve("scoped-ask-workspace");
    int port = freePort();
    try (var app = new SingleWorkspaceHttpApp(openProductionService(root), port)) {
      app.start();
      var client = HttpClient.newHttpClient();
      waitForHealth(client, port);
      for (String folder : List.of("task", "task-archive")) {
        Path file = Files.createDirectories(root.resolve(folder)).resolve(folder + ".md");
        Files.writeString(file, "# " + folder + "\n\nThe marker is scopequartz.\n");
        var imported = postJson(client, port, "/api/ingest/dir", Map.of("root", folder));
        assertEquals(200, imported.statusCode(), imported.body());
      }
      var scoped = postJson(client, port, "/api/ask",
          Map.of("question", "scopequartz", "scope", "task", "topK", 3));
      assertEquals(200, scoped.statusCode(), scoped.body());
      var body = OKJSON.toJson(scoped.body(), Map.class, OKJSON.OPTIONS_DIRECT_ACCESS_PROPERTY_ENABLE);
      var sources = (List<?>) body.get("sources");
      assertEquals(1, sources.size(), scoped.body());
      assertTrue(((String) ((Map<?, ?>) sources.get(0)).get("path")).endsWith("task.md"), scoped.body());
      var escaped = postJson(client, port, "/api/ask", Map.of("question", "scopequartz", "scope", "../"));
      assertEquals(400, escaped.statusCode(), escaped.body());
    }
  }

  @Test
  void askWithOneSourceSkipsThePreviousWinnerAfterDetach() throws Exception {
    Path root = tempDirectory.resolve("ranked-workspace");
    int port = freePort();
    try (var app = new SingleWorkspaceHttpApp(openProductionService(root), port)) {
      app.start();
      var client = HttpClient.newHttpClient();
      waitForHealth(client, port);
      for (String name : List.of("manual", "notes")) {
        Path file = Files.createDirectories(root.resolve(name)).resolve(name + ".md");
        Files.writeString(file, "# " + name + "\n\nThe marker is rankquartz.\n");
        var imported = postJson(client, port, "/api/ingest/file", Map.of("path", name + "/" + name + ".md"));
        assertEquals(200, imported.statusCode(), imported.body());
      }
      Path winner = firstAskSource(client, port);
      Path firstRoot = winner.getParent();
      var detached = postJson(client, port, "/api/roots/remove", Map.of("root", firstRoot.toString(), "mode", "detach"));
      assertEquals(200, detached.statusCode(), detached.body());
      String remaining = firstRoot.endsWith("manual") ? "notes" : "manual";
      assertTrue(firstAskSource(client, port).endsWith(Path.of(remaining, remaining + ".md")));
    }
  }

  private Path firstAskSource(HttpClient client, int port) throws Exception {
    var answer = postJson(client, port, "/api/ask", Map.of("question", "rankquartz", "topK", 1));
    assertEquals(200, answer.statusCode(), answer.body());
    var body = OKJSON.toJson(answer.body(), Map.class, OKJSON.OPTIONS_DIRECT_ACCESS_PROPERTY_ENABLE);
    var sources = (List<?>) body.get("sources");
    assertEquals(1, sources.size(), answer.body());
    return Path.of((String) ((Map<?, ?>) sources.get(0)).get("path"));
  }

  @Test
  void documentRoutesPreserveEditingConflictHistoryAndBoundedListing() throws Exception {
    Path root = tempDirectory.resolve("document-workspace");
    SingleWorkspaceKnowledgeService service = openProductionService(root);
    int port = freePort();
    SingleWorkspaceHttpApp app = new SingleWorkspaceHttpApp(service, port);
    HttpClient client = HttpClient.newHttpClient();
    try {
      app.start();
      waitForHealth(client, port);

      HttpResponse<String> created =
          postJson(
              client,
              port,
              "/api/documents",
              Map.of(
                  "filename", "http.md",
                  "content", "# HTTP\n\nfirst",
                  "title", "HTTP Article",
                  "tags", List.of("transport")));
      assertEquals(200, created.statusCode());
      long documentId = extractId(created.body());

      HttpResponse<String> view = get(client, port, "/api/documents/" + documentId);
      assertEquals(200, view.statusCode());
      assertTrue(view.body().contains("# HTTP"), view.body());
      assertTrue(view.body().contains("HTTP Article"), view.body());
      assertTrue(view.body().contains("currentRevision"), view.body());

      HttpResponse<String> invalidId = get(client, port, "/api/documents/invalid");
      assertEquals(400, invalidId.statusCode());
      assertTrue(invalidId.body().contains("id must be an integer"), invalidId.body());

      HttpResponse<String> conflict =
          patchJson(
              client,
              port,
              "/api/documents/" + documentId,
              Map.of("content", "# HTTP\n\nsecond", "expectedBaseHash", "invalid-base"));
      assertEquals(409, conflict.statusCode());
      assertTrue(conflict.body().contains("DOCUMENT_CONFLICT"), conflict.body());

      HttpResponse<String> metadata =
          patchJson(
              client,
              port,
              "/api/documents/" + documentId,
              Map.of("content", "# HTTP\n\nfirst", "title", "Updated HTTP"));
      assertEquals(200, metadata.statusCode());
      assertTrue(metadata.body().contains("Updated HTTP"), metadata.body());

      HttpResponse<String> history =
          get(client, port, "/api/documents/" + documentId + "/revisions");
      assertEquals(200, history.statusCode());
      assertTrue(history.body().contains("document-revisions"), history.body());

      HttpResponse<String> page =
          get(client, port, "/api/documents?limit=1&offset=0&query=HTTP");
      assertEquals(200, page.statusCode());
      assertTrue(page.body().contains("\"limit\":1"), page.body());
      assertTrue(page.body().contains("\"total\":1"), page.body());
    } finally {
      app.close();
    }
  }

  @Test
  void metadataPatchPreservesRevisionAndReprojectsOnlySuppliedFields() throws Exception {
    Path root = tempDirectory.resolve("metadata-patch");
    int port = freePort();
    try (var app = new SingleWorkspaceHttpApp(openProductionService(root), port)) {
      app.start();
      var client = HttpClient.newHttpClient();
      waitForHealth(client, port);
      var created = postJson(client, port, "/api/documents", Map.of("filename", "guide.md",
          "content", "# Original", "title", "Manual title", "summary", "Manual summary",
          "keywords", List.of("unchangedword"), "tags", List.of("olduniquetag")));
      assertEquals(200, created.statusCode(), created.body());
      String path = "/api/documents/" + extractId(created.body());
      var before = jsonBody(get(client, port, path));
      var updated = patchJson(client, port, path, Map.of("tags", List.of("newuniquetag")));
      assertEquals(200, updated.statusCode(), updated.body());
      var after = jsonBody(get(client, port, path));
      for (String key : List.of("id", "content", "contentHash", "currentRevision")) {
        assertEquals(before.get(key), after.get(key), key);
      }
      var original = (Map<?,?>) before.get("metadata");
      var metadata = (Map<?,?>) after.get("metadata");
      for (String key : List.of("title", "summary", "keywords")) assertEquals(original.get(key), metadata.get(key));
      assertEquals(1, askSourceCount(client, port, "newuniquetag"));
      assertEquals(0, askSourceCount(client, port, "olduniquetag"));

      var clear = patchJson(client, port, path, Map.of("tags", List.of(), "summary", ""));
      assertEquals(200, clear.statusCode(), clear.body());
      assertEquals(0, askSourceCount(client, port, "newuniquetag"));
      assertEquals(before.get("currentRevision"), jsonBody(get(client, port, path)).get("currentRevision"));
      assertEquals(400, patchJson(client, port, path, Map.of("title", "ignored", "tags", 123)).statusCode());
      var finalMetadata = (Map<?,?>) jsonBody(get(client, port, path)).get("metadata");
      assertEquals(original.get("title"), finalMetadata.get("title"));
    }
  }

  @Test
  void rootPurgeNeedsExplicitConfirmationAfterDetach() throws Exception {
    Path root = tempDirectory.resolve("root-lifecycle");
    int port = freePort();
    try (var app = new SingleWorkspaceHttpApp(openProductionService(root), port)) {
      app.start();
      var client = HttpClient.newHttpClient();
      waitForHealth(client, port);
      Path file = Files.createDirectories(root.resolve("sample")).resolve("first.md");
      Files.writeString(file, "# Fresh source");
      jsonBody(postJson(client, port, "/api/ingest/dir", Map.of("root", "sample")));
      String route = "/api/roots/remove";
      assertEquals(400, postJson(client, port, route, Map.of("root", "sample", "mode", "purge")).statusCode());
      jsonBody(postJson(client, port, route, Map.of("root", "sample", "mode", "detach")));
      assertEquals("detached", currentRootLifecycle(client, port));
      assertEquals(400, postJson(client, port, route, Map.of("root", "sample", "mode", "purge", "confirmed", false)).statusCode());
      assertTrue(Files.isRegularFile(file));
      jsonBody(postJson(client, port, route, Map.of("root", "sample", "mode", "purge", "confirmed", true)));
      assertEquals("purged", currentRootLifecycle(client, port));
      assertFalse(Files.exists(file));
    }
  }

  private static Object currentRootLifecycle(HttpClient client, int port) throws Exception {
    List<?> roots = (List<?>) jsonBody(get(client, port, "/api/roots")).get("roots");
    assertEquals(1, roots.size());
    return ((Map<?, ?>) roots.get(0)).get("lifecycle");
  }

  private static Map<?,?> jsonBody(HttpResponse<String> response) {
    assertEquals(200, response.statusCode(), response.body());
    return OKJSON.toJson(response.body(), Map.class, OKJSON.OPTIONS_DIRECT_ACCESS_PROPERTY_ENABLE);
  }

  private static int askSourceCount(HttpClient client, int port, String term) throws Exception {
    var response = postJson(client, port, "/api/ask", Map.of("question", term, "topK", 1));
    return ((List<?>) jsonBody(response).get("sources")).size();
  }

  @Test
  void sessionRoutesPreserveCreateListMessageSummaryExportAndImport() throws Exception {
    Path root = tempDirectory.resolve("session-workspace");
    SingleWorkspaceKnowledgeService service = openProductionService(root);
    int port = freePort();
    SingleWorkspaceHttpApp app = new SingleWorkspaceHttpApp(service, port);
    HttpClient client = HttpClient.newHttpClient();
    try {
      app.start();
      waitForHealth(client, port);

      HttpResponse<String> created =
          postJson(client, port, "/api/sessions", Map.of("title", "Daily"));
      assertEquals(200, created.statusCode());
      long sessionId = extractId(created.body());

      HttpResponse<String> listed = get(client, port, "/api/sessions");
      assertEquals(200, listed.statusCode());
      assertTrue(listed.body().contains("Daily"), listed.body());

      HttpResponse<String> message =
          postJson(
              client,
              port,
              "/api/sessions/" + sessionId + "/messages",
              Map.of("role", "user", "content", "What changed today?"));
      assertEquals(200, message.statusCode());

      HttpResponse<String> summary =
          postJson(
              client,
              port,
              "/api/sessions/" + sessionId + "/summary",
              Map.of("summaryText", "Daily notes"));
      assertEquals(200, summary.statusCode());

      HttpResponse<String> exported =
          get(client, port, "/api/sessions/" + sessionId + "/export");
      assertEquals(200, exported.statusCode());
      assertTrue(exported.body().contains("What changed today?"), exported.body());
      assertTrue(exported.body().contains("Daily notes"), exported.body());

      HttpResponse<String> imported =
          postRawJson(client, port, "/api/sessions/import", exported.body());
      assertEquals(200, imported.statusCode());

      HttpResponse<String> relisted = get(client, port, "/api/sessions");
      assertEquals(200, relisted.statusCode());
      assertTrue(countOccurrences(relisted.body(), "Daily") >= 2, relisted.body());
    } finally {
      app.close();
    }
  }

  private SingleWorkspaceKnowledgeService openProductionService(Path root) throws Exception {
    // The user's KB_CONFIG may contain real credentials or a different provider.
    Path config = Files.writeString(tempDirectory.resolve("http-test.toml"), "llm_provider = \"echo\"\n");
    return SingleWorkspaceLauncher.open(SingleWorkspaceLauncher.load(new String[] {
        "--config", config.toString(), "--workspace-root", root.toString(), "--llm-provider", "echo",
        "--embedding-model=", "--personal-knowledge-enabled=false", "--personal-embedding-enabled=false"}));
  }

  private SingleWorkspaceKnowledgeService openService(Path root, AtomicInteger closeCount)
      throws Exception {
    SingleWorkspaceServiceConfig config =
        SingleWorkspaceServiceConfig.parse(
            new String[] {"--workspace-root", root.toString()}, Map.of());
    Path unavailableCtags = tempDirectory.resolve("tools/ctags.exe").toAbsolutePath();
    Path unavailableGit = tempDirectory.resolve("tools/git.exe").toAbsolutePath();
    var profiles =
        new SingleWorkspaceKnowledgeService.ToolProfiles(
            RipgrepCodeSearchAdapter.Settings.defaults(),
            CtagsSymbolExtractor.Settings.defaults(unavailableCtags.toString()),
            GitEvidenceSettings.defaults(unavailableGit.toString()));
    return SingleWorkspaceKnowledgeService.open(
        config,
        ignored ->
            new SingleWorkspaceDocumentApplication() {
              @Override
              public Object execute(Operation operation, Map<String, Object> arguments) {
                return Map.of("ok", true, "operation", operation.name());
              }

              @Override
              public void close() {
                closeCount.incrementAndGet();
              }
            },
        profiles);
  }

  private static DocumentIngestionUnit documentUnit() {
    ArticleRevision revision =
        new ArticleRevision(
            1,
            "document-hash",
            "markdown",
            "docs/http-service.md",
            ArticleSourceKind.ROOT,
            NOW);
    Article article =
        new Article(
            new ArticleId(1),
            revision,
            new ArticleMetadata(
                Optional.of("Deterministic HTTP Service"),
                Optional.empty(),
                List.of(),
                List.of()),
            ArticleState.ACTIVE,
            new ProjectionStatus(ProjectionState.INDEXED, 1, Optional.empty(), NOW));
    return new DocumentIngestionUnit(
        new LegacyDocumentSnapshot(
            "doc:http-integration",
            article,
            "# Deterministic HTTP Service\nShared ingestion and retrieval state.",
            Optional.of(
                new LegacySourceProvenance(
                    Optional.of("workspace-file"),
                    Optional.of("docs/http-service.md"),
                    Optional.of("revision-1"))),
            List.of(),
            Optional.empty(),
            Optional.empty(),
            Optional.of("docs/http-service.md")));
  }

  private static HttpResponse<String> get(HttpClient client, int port, String path)
      throws IOException, InterruptedException {
    return client.send(
        HttpRequest.newBuilder(uri(port, path)).timeout(Duration.ofSeconds(5)).GET().build(),
        HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
  }

  private static HttpResponse<String> postJson(
      HttpClient client, int port, String path, Map<String, Object> body)
      throws IOException, InterruptedException {
    return client.send(
        HttpRequest.newBuilder(uri(port, path))
            .timeout(Duration.ofSeconds(5))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(OKJSON.stringify(body, 0)))
            .build(),
        HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
  }

  private static HttpResponse<String> postRawJson(
      HttpClient client, int port, String path, String body)
      throws IOException, InterruptedException {
    return client.send(
        HttpRequest.newBuilder(uri(port, path))
            .timeout(Duration.ofSeconds(5))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
            .build(),
        HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
  }

  private static HttpResponse<String> patchJson(
      HttpClient client, int port, String path, Map<String, Object> body)
      throws IOException, InterruptedException {
    return client.send(
        HttpRequest.newBuilder(uri(port, path))
            .timeout(Duration.ofSeconds(5))
            .header("Content-Type", "application/json")
            .method("PATCH", HttpRequest.BodyPublishers.ofString(OKJSON.stringify(body, 0)))
            .build(),
        HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
  }

  private static long extractId(String body) {
    Matcher matcher = ID_PATTERN.matcher(body);
    if (matcher.find()) {
      return Long.parseLong(matcher.group(1));
    }
    throw new IllegalArgumentException("id not found in response: " + body);
  }

  private static int countOccurrences(String text, String token) {
    int count = 0;
    int index = 0;
    while ((index = text.indexOf(token, index)) >= 0) {
      count++;
      index += token.length();
    }
    return count;
  }

  private static URI uri(int port, String path) {
    return URI.create("http://127.0.0.1:" + port + path);
  }

  private static String encode(String value) {
    return URLEncoder.encode(value, StandardCharsets.UTF_8);
  }

  private static int freePort() throws IOException {
    try (ServerSocket socket = new ServerSocket()) {
      socket.bind(new InetSocketAddress("127.0.0.1", 0));
      return socket.getLocalPort();
    }
  }

  private static void waitForHealth(HttpClient client, int port) throws Exception {
    long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
    IOException lastFailure = null;
    while (System.nanoTime() < deadline) {
      try {
        if (get(client, port, "/api/health").statusCode() == 200) {
          return;
        }
      } catch (IOException failure) {
        lastFailure = failure;
      }
      Thread.sleep(25);
    }
    if (lastFailure != null) {
      throw lastFailure;
    }
    throw new IllegalStateException("single-workspace HTTP service did not start");
  }

  private static String sha256(String value) throws Exception {
    byte[] digest =
        MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
    StringBuilder result = new StringBuilder(64);
    for (byte item : digest) {
      result.append(String.format("%02x", Byte.toUnsignedInt(item)));
    }
    return result.toString();
  }
}
