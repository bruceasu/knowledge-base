package me.asu.kb.http;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

class SingleWorkspaceWebUiContractTest {
  @Test
  void sourceAndBundledAssetsAreIdentical() throws IOException {
    Path source = Path.of("webui");
    Path bundled = Path.of("src/main/resources/webui");
    List<String> assets = assetNames(source);
    assertEquals(assets, assetNames(bundled), "WebUI resource paths differ");
    for (String asset : assets) {
      assertEquals(-1L, Files.mismatch(source.resolve(asset), bundled.resolve(asset)),
          "out-of-sync WebUI resource: " + asset);
    }

    for (String required : List.of("index.html", "app.js", "manage.html", "manage.js",
        "styles.css", "personal.html", "personal.js", "personal.css")) {
      assertTrue(assets.contains(required), "missing required WebUI resource: " + required);
    }
    assertFalse(Files.exists(bundled.resolve("workspace.js")));
  }

  @Test
  void importActionOpensDocumentQuestions() throws IOException {
    String management = Files.readString(Path.of("webui/manage.html"));
    assertTrue(management.contains("href=\"./index.html?mode=ask\" hidden>查询刚导入的文件</a>"));
    String home = Files.readString(Path.of("webui/index.html"));
    assertTrue(home.contains(">工程知识检索</button>"));
    assertTrue(home.contains(">文件问答</button>"));
    String script = Files.readString(Path.of("webui/manage.js"));
    assertTrue(script.contains("JSON.stringify({ path: file })"));
    assertTrue(script.contains("JSON.stringify({ root })"));
  }

  private static List<String> assetNames(Path root) throws IOException {
    try (var paths = Files.walk(root)) {
      return paths.filter(Files::isRegularFile)
          .map(root::relativize)
          .map(Path::toString)
          .sorted()
          .toList();
    }
  }

  @Test
  void retainedBrowserFlowsUseOnlyWorkspaceFreeEndpoints() throws IOException {
    String scripts =
        Files.readString(Path.of("webui/app.js"), StandardCharsets.UTF_8)
            + Files.readString(Path.of("webui/manage.js"), StandardCharsets.UTF_8);

    assertFalse(scripts.contains("/api/v1"));
    assertFalse(scripts.contains("workspaceId"));
    assertFalse(scripts.contains("workspaceUrl"));
    assertFalse(scripts.contains("workspaceBody"));
    for (String endpoint :
        List.of(
            "/api/health",
            "/api/status",
            "/api/knowledge/search",
            "/api/knowledge/objects/",
            "/api/ask",
            "/api/sessions",
            "/api/documents",
            "/api/ingest/file",
            "/api/ingest/dir",
            "/api/index/rebuild",
            "/api/roots",
            "/api/virtual-projects")) {
      assertTrue(scripts.contains(endpoint), "missing retained endpoint " + endpoint);
    }
    assertTrue(scripts.contains("aria-busy"));
    assertTrue(scripts.contains("freshness"));
    assertTrue(scripts.contains("projectFeedback"));
  }
}
