package me.asu.kb.http;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class SingleWorkspaceWebUiContractTest {
  @Test
  void requiredAssetsAreOnTheClasspath() throws IOException {
    for (String required : List.of("index.html", "app.js", "manage.html", "manage.js",
        "styles.css", "personal.html", "personal.js", "personal.css")) {
      assertFalse(readAsset(required).isBlank(), "empty WebUI resource: " + required);
    }
    assertNull(SingleWorkspaceHttpApp.class.getResource("/webui/workspace.js"));
  }

  @Test
  void importActionOpensDocumentQuestions() throws IOException {
    String management = readAsset("manage.html");
    assertTrue(management.contains("href=\"./index.html?mode=ask\" hidden>查询刚导入的文件</a>"));
    String home = readAsset("index.html");
    assertTrue(home.contains(">工程知识检索</button>"));
    assertTrue(home.contains(">文件问答</button>"));
    String script = readAsset("manage.js");
    assertTrue(script.contains("JSON.stringify({ path: file })"));
    assertTrue(script.contains("JSON.stringify({ root })"));
  }

  private static String readAsset(String name) throws IOException {
    try (var input = SingleWorkspaceHttpApp.class.getResourceAsStream("/webui/" + name)) {
      assertNotNull(input, "missing WebUI resource: " + name);
      return new String(input.readAllBytes(), StandardCharsets.UTF_8);
    }
  }

  @Test
  void retainedBrowserFlowsUseOnlyWorkspaceFreeEndpoints() throws IOException {
    String scripts = readAsset("app.js") + readAsset("manage.js");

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
