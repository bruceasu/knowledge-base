package me.asu.kb.runtime;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import me.asu.kb.http.SingleWorkspaceHttpApp;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Exercise the actual request parser, identity boundary, asynchronous receipt and response envelope. */
class SecretaryMemoryHttpTest {
  private static final ObjectMapper JSON = new ObjectMapper();
  private static final String ORIGIN = "https://memory.example.test";
  private final String proxy = "x".repeat(50);
  private final String writer = UUID.randomUUID().toString();
  private final String reader = UUID.randomUUID().toString();
  private final HttpClient client = HttpClient.newHttpClient();
  private String base;

  @Test
  void secretaryProposesAndHumanConfirmsWithRealHttpEnvelopes(@TempDir Path temporary) throws Exception {
    Path credentials = temporary.resolve("agents.json");
    Files.writeString(credentials, JSON.writeValueAsString(Map.of("credentials", List.of(
        credential("first", writer), credential("second", reader)))));
    Path proxyFile = Files.writeString(temporary.resolve("proxy"), proxy);
    int port;
    try (var socket = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
      port = socket.getLocalPort();
    }
    base = "http://127.0.0.1:" + port + "/api/";
    var config = SingleWorkspaceLauncher.load(
        new String[] {"--workspace-root", temporary.resolve("workspace").toString()}, temporary,
        Map.of("KB_PERSONAL_KNOWLEDGE_ENABLED", "true", "KB_PUBLIC_BASE_URL", ORIGIN,
            "KB_SECRETARY_CREDENTIALS_FILE", credentials.toString(), "KB_TRUSTED_PROXY_SECRET_FILE", proxyFile.toString()));
    try (var app = new SingleWorkspaceHttpApp(SingleWorkspaceLauncher.open(config), port, "127.0.0.1")) {
      app.configurePersonalAccess(config.personalKnowledge());
      app.start();
      var capabilities = call("capabilities", reader, null, null, 200).path("capabilities");
      assertTrue(capabilities.toString().contains("typed_memory"));
      String key = UUID.randomUUID().toString();
      var request = Map.of("format", "markdown", "title", "Release policy", "content", "Proposedversion JDK 21",
          "tags", List.of(), "memory", Map.of("kind", "decision"));
      call("notes", writer, key, request, 202);
      var published = waitForNote(writer, key);
      var replay = call("notes", writer, key, request, 200);
      assertEquals(published.path("documentId"), replay.path("documentId"));
      var old = call("search", reader, null, Map.of("query", "Proposedversion"), 200);
      assertEquals("insufficient", old.path("evidenceStatus").asText());
      assertEquals("agent", old.at("/items/0/memory/recordedBy").asText());
      var previous = Map.of("documentId", published.path("documentId").asText(),
          "revision", published.path("revision").asText());
      var update = Map.of("format", "markdown", "title", "Release policy", "content", "Finalversion JDK 25",
          "memory", Map.of("kind", "decision", "supersedes", previous));
      call("notes", reader, UUID.randomUUID().toString(), update, 403);
      String confirmation = UUID.randomUUID().toString();
      call("notes", null, confirmation, update, 202);
      waitForNote(null, confirmation);
      var current = call("search", writer, null,
          Map.of("query", "Finalversion", "filters", Map.of("memoryKinds", List.of("decision"))), 200);
      assertEquals("available", current.path("evidenceStatus").asText());
      assertTrue(current.at("/items/0/memory/confirmed").asBoolean());
      assertEquals("Finalversion JDK 25", current.at("/items/0/excerpt").asText());
      assertEquals(0, call("search", reader, null, Map.of("query", "Proposedversion"), 200).path("items").size());
      var historical = call("documents/" + previous.get("documentId") + "?revision=" + previous.get("revision"),
          reader, null, null, 200);
      assertEquals("superseded", historical.at("/memory/status").asText());
      assertFalse(historical.path("canCite").asBoolean());
    }
  }

  private Map<String, Object> credential(String subject, String token) throws Exception {
    var sha = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
    return Map.of("subject", subject, "tokenSha256", HexFormat.of().formatHex(sha),
        "scopes", List.of("knowledge:read", "knowledge:note:create"), "collections", List.of("notes"));
  }

  private JsonNode waitForNote(String token, String key) throws Exception {
    for (int i = 0; i < 80; i++) {
      var receipt = call("note-creations/" + key, token, null, null, 200);
      if ("pending".equals(receipt.path("state").asText())) { Thread.sleep(100); continue; }
      assertEquals("succeeded", receipt.path("state").asText());
      return receipt;
    }
    throw new AssertionError("No terminal receipt");
  }

  private JsonNode call(String path, String token, String key, Object body, int expected) throws Exception {
    var request = HttpRequest.newBuilder(URI.create(base + (token == null ? "personal/" : "secretary/") + path))
        .timeout(Duration.ofSeconds(5));
    if (token != null) request.header("Authorization", "Bearer " + token);
    else request.header("Remote-User", "tester").header("X-KB-Proxy-Secret", proxy)
        .header("Origin", ORIGIN).header("X-KB-CSRF", "1");
    if (key != null) request.header("Idempotency-Key", key);
    if (body != null) request.header("Content-Type", "application/json")
        .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body)));
    var result = client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    assertEquals(expected, result.statusCode(), result.body());
    var envelope = JSON.readTree(result.body());
    assertEquals("1.0", envelope.path("apiVersion").asText());
    return envelope.path("data");
  }
}
