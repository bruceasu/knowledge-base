package me.asu.kb.service;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import me.asu.kb.ask.SourceReference;
import me.asu.kb.llm.DisabledLlmClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GroundedAnswerTest {
  private static final String VALID = """
      {"claims":[{"text":"主管批准年假。","source":"S1","quote":"supervisor approval"}]}
      """;
  @TempDir Path workspace;

  @Test
  void validatesEveryClaimAndDoesNotAcceptGeneratedMetadataAsEvidence() {
    var sources = List.of(new SourceReference(2, "a.md", "Example", 1, "Requires supervisor approval",
        List.of(), "S1", "rev_1_hash", 3, 4, "source"));
    var answer = GroundedAnswer.verify(VALID, sources);
    assertEquals("cited", answer.status());
    assertTrue(answer.text().contains("[S1]"));
    assertTrue(answer.text().contains("「supervisor approval」"));
    for (var unsupported : List.of(VALID.replace("S1", "S2"), VALID.replace("approval", "denial"),
        VALID.replace("主管", "[S9] 主管"), VALID.replace("supervisor approval", "Example"),
        VALID.replace("}]", "},{\"text\":\"unknown\"}]"), "plain text", "{\"claims\":[]}")) {
      assertEquals(GroundedAnswer.UNKNOWN, GroundedAnswer.verify(unsupported, sources));
    }
  }

  @Test
  void onlyUsesCurrentSourceRevisionsAndAbstainsOnUnverifiedAnswers() throws Exception {
    var calls = new AtomicInteger();
    try (var kb = new KnowledgeBase(workspace, prompt -> {
      if (!prompt.contains("[Evidence]")) return "";
      calls.incrementAndGet();
      return VALID;
    })) {
      var path = Files.writeString(workspace.resolve("leave.md"), "Annual leave requires supervisor approval.");
      kb.ingest(path, null);
      var first = kb.ask("annual leave", 1);
      assertEquals("cited", first.evidenceStatus());
      assertEquals("S1", first.sources().get(0).citationId());
      assertTrue(first.sources().get(0).revision().startsWith("rev_1_"));
      assertEquals(1, first.sources().get(0).startLine());
      assertTrue(first.prompt().contains("[S1]"));
      Files.writeString(path, "Annual leave needs director approval.");
      var stale = kb.ask("annual leave", 1);
      assertEquals("insufficient", stale.evidenceStatus());
      assertTrue(stale.sources().isEmpty());
      assertEquals(1, calls.get());
      kb.ingest(path, null);
      var revised = kb.ask("annual leave", 1);
      assertTrue(revised.sources().get(0).revision().startsWith("rev_2_"));
      assertFalse(revised.sources().get(0).snippet().contains("supervisor"));
      assertEquals("insufficient", revised.evidenceStatus());
      assertEquals(2, calls.get());
      assertEquals("insufficient", kb.ask("absentword", 1).evidenceStatus());
      assertEquals(2, calls.get());
    }
  }

  @Test
  void changingTheOriginalDuringGenerationInvalidatesTheWholeAnswer() throws Exception {
    Path file = Files.writeString(workspace.resolve("policy.txt"), "Leave needs supervisor approval");
    var owner = new java.util.concurrent.atomic.AtomicReference<KnowledgeBase>();
    try (var kb = new KnowledgeBase(workspace, prompt -> {
      if (!prompt.contains("[Evidence]")) return "";
      assertFalse(Thread.holdsLock(owner.get()));
      try {
        Files.writeString(file, "The policy is now under review.");
      } catch (java.io.IOException error) {
        throw new java.io.UncheckedIOException(error);
      }
      return VALID;
    })) {
      owner.set(kb);
      kb.ingest(file, null);
      var result = kb.ask("Leave", 1);
      assertEquals("insufficient", result.evidenceStatus());
      assertTrue(result.sources().isEmpty());
      assertTrue(result.prompt().isEmpty());
    }
  }

  @Test
  void disabledGenerationStillReturnsAnExactExcerptAroundALateMatch() throws Exception {
    var text = "🗓 ".repeat(4500) + "latekeyword";
    try (var kb = new KnowledgeBase(workspace, new DisabledLlmClient())) {
      kb.ingest(Files.writeString(workspace.resolve("long.md"), text), null);
      var result = kb.ask("latekeyword", 1);
      assertEquals("disabled", result.evidenceStatus());
      String excerpt = result.sources().get(0).snippet();
      assertTrue(excerpt.contains("latekeyword"));
      assertTrue(text.contains(excerpt));
      assertFalse(Character.isLowSurrogate(excerpt.charAt(0)));
    }
  }
}
