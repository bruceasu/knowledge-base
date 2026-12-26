package me.asu.kb.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.file.Path;
import java.util.List;
import me.asu.kb.workspace.EngineeringWorkspace;
import me.asu.kb.workspace.ImmutableEngineeringWorkspaceCatalog;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AgentOutputSanitizerTest {
  @TempDir Path workspace;

  @Test
  void returnsRelativePathsAndRejectsPathsOutsideTheWorkspace() throws Exception {
    var sanitizer = sanitizer();
    assertEquals(
        "src/Main.java", sanitizer.relativePath("repo", workspace.resolve("src/Main.java").toString()));

    var failure = assertThrows(AgentRequestException.class,
        () -> sanitizer.relativePath("repo", workspace.resolve("../outside.txt").toString()));
    assertEquals(AgentToolValues.Status.INTERNAL, failure.status());
    assertEquals("UNSAFE_OUTPUT", failure.code());
    assertFalse(failure.getMessage().contains("outside.txt"));
  }

  @Test
  void preservesSafeDiagnosticsAndSuppressesSensitiveDetails() {
    var sanitizer = sanitizer();
    String detail = "source is temporarily unavailable";
    assertEquals(detail, sanitizer.diagnostic("SOURCE_UNAVAILABLE", detail).detail());

    var suppressed = sanitizer.diagnostic("FAILED", "SQLException at C:\\secret\\store.db");
    assertEquals("FAILED", suppressed.code());
    assertEquals("operation did not complete", suppressed.detail());
  }

  private AgentOutputSanitizer sanitizer() {
    var catalog = new ImmutableEngineeringWorkspaceCatalog(
        List.of(new EngineeringWorkspace("repo", workspace)));
    return new AgentOutputSanitizer(catalog);
  }
}
