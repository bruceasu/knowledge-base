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
  void rewritesQuestionsAndAnswersFromTheSelectedVersion() throws Exception {
    Path current = Files.createDirectories(workspace.resolve("task"));
    Path old = Files.createDirectories(workspace.resolve("workflow"));
    var rewrites = new AtomicInteger();
    try (var kb = new KnowledgeBase(workspace, prompt -> {
      if (prompt.startsWith("Rewrite the question")) {
        rewrites.incrementAndGet();
        return prompt.contains("冷氣") ? "{\"query\":\"空调滤网更换\"}"
            : "{\"query\":\"任务请求断线重送 requestId\"}";
      }
      if (!prompt.contains("[Evidence]")) return "";
      if (prompt.contains("Idempotency-Key")) return "{\"clarifyScope\":true}";
      return """
          {"claims":[{"text":"重送時沿用同一個 requestId。","source":"S1","quote":"任务请求断线重送沿用 requestId。"}]}
          """;
    })) {
      kb.ingest(Files.writeString(current.resolve("task.md"), "任务请求断线重送沿用 requestId。"), null);
      kb.ingest(Files.writeString(old.resolve("workflow.md"), "任务请求断线重送使用 Idempotency-Key，兼容 requestId。"), null);
      for (String question : List.of("送單斷線，點避免開多張單？", "网断了又寄会不会变成两单？",
          "The line went dead while sending, how do I avoid a duplicate?",
          "通信が切れたときに二重登録を防ぐには？")) {
        var result = kb.ask(null, question, 3, current);
        assertEquals("cited", result.evidenceStatus());
        assertEquals(1, result.sources().size());
        assertTrue(result.sources().get(0).path().endsWith("task.md"));
        assertTrue(result.answer().contains("requestId"));
        assertTrue(result.prompt().endsWith(question + "\n"));
        assertFalse(result.prompt().contains("Idempotency-Key"));
      }
      assertEquals("clarification", kb.ask("How should I resend my request after a disconnect?", 3).evidenceStatus());
      var unsupported = kb.ask(null, "點樣更換辦公室冷氣隔塵網？", 3, current);
      assertEquals("insufficient", unsupported.evidenceStatus());
      assertTrue(unsupported.sources().isEmpty());
      assertEquals(6, rewrites.get());
    }
  }

  @Test
  void keepsOriginalHitsWhenRewriteFailsOrReturnsDifferentTerms() throws Exception {
    for (boolean fail : List.of(false, true)) {
      try (var kb = new KnowledgeBase(Files.createDirectories(workspace.resolve("case-" + fail)), prompt -> {
        if (prompt.startsWith("Rewrite the question")) {
          if (fail) throw new IllegalStateException("rewrite unavailable");
          return "{\"query\":\"unmatched rewritten phrase\"}";
        }
        return prompt.contains("[Evidence]") ? VALID : "";
      })) {
        Path file = workspace.resolve("case-" + fail).resolve("leave.md");
        kb.ingest(Files.writeString(file, "Annual leave requires supervisor approval."), null);
        assertEquals("cited", kb.ask("annual leave", 1).evidenceStatus());
      }
    }
  }

  @Test
  void answersCantoneseQuestionFromJapaneseDocumentWithoutLanguageMetadata() throws Exception {
    String quote = "期限切れのトークンを再発行する。";
    try (var kb = new KnowledgeBase(workspace, prompt -> {
      if (prompt.startsWith("Rewrite the question")) {
        assertTrue(prompt.contains("English or Japanese"));
        return "{\"query\":\"トークン 再発行\"}";
      }
      if (!prompt.contains("[Evidence]")) return "";
      return """
          {"claims":[{"text":"過期嘅權杖要重新發行。","source":"S1","quote":"%s"}]}
          """.formatted(quote);
    })) {
      kb.ingest(Files.writeString(workspace.resolve("access.md"), quote), null);
      var answer = kb.ask("張通行證過咗期要點搞？", 3);
      assertEquals("cited", answer.evidenceStatus());
      assertTrue(answer.answer().contains("過期嘅權杖"));
      assertTrue(answer.answer().contains(quote));
      assertTrue(answer.sources().get(0).path().endsWith("access.md"));
    }
  }

  @Test
  void retainsKanaMatchesWhenJapaneseQueryAlsoHasUnmatchedKanji() throws Exception {
    try (var kb = new KnowledgeBase(workspace, new DisabledLlmClient())) {
      kb.ingest(Files.writeString(workspace.resolve("access.md"), "トークンを再発行する。"), null);
      assertFalse(kb.ask("管理画面でトークン", 3).sources().isEmpty());
    }
  }

  @Test
  void doesNotTreatScatteredHanCharactersAsEvidence() throws Exception {
    try (var kb = new KnowledgeBase(workspace, new DisabledLlmClient())) {
      kb.ingest(Files.writeString(workspace.resolve("deploy.md"), "控制台监听地址。"), null);
      var unrelated = kb.ask("址控听台", 3);
      assertEquals("insufficient", unrelated.evidenceStatus());
      assertTrue(unrelated.sources().isEmpty());
      var related = kb.ask("监听地址", 3);
      assertFalse(related.sources().isEmpty());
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
