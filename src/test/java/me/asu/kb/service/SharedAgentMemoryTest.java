package me.asu.kb.service;

import static me.asu.kb.runtime.PersonalKnowledgeApplication.Operation.*;
import static me.asu.kb.service.PersonalValues.map;
import static org.junit.jupiter.api.Assertions.*;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import me.asu.kb.embedding.EmbeddingVector;
import me.asu.kb.runtime.PersonalKnowledgeApplication;
import me.asu.kb.runtime.PersonalKnowledgeApplication.Caller;
import me.asu.kb.runtime.PersonalKnowledgeApplication.Failure;
import me.asu.kb.runtime.PersonalKnowledgeSettings;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SharedAgentMemoryTest {
  private static final Set<String> SCOPES = Set.of("knowledge:read", "knowledge:note:create");
  private static final Caller HUMAN = new Caller("browser", SCOPES, Set.of("*"));
  private static final Caller AUTHOR = new Caller("writer", SCOPES, Set.of("notes"));
  private static final Caller OTHER = new Caller("other", SCOPES, Set.of("notes"));
  private static final String CANTONESE = "放大假要邊個批";
  private final List<String> embedded = new CopyOnWriteArrayList<>();
  private final List<String> generated = new CopyOnWriteArrayList<>();
  @TempDir Path workspace;

  private KnowledgeBase open(boolean optIn) throws Exception {
    var kb = new KnowledgeBase(workspace, prompt -> {
      generated.add(prompt);
      return "";
    }, text -> {
      embedded.add(text);
      if (text.equals("outage")) throw new IllegalStateException("model offline");
      return new EmbeddingVector("fixture", text.contains("leave") || text.equals(CANTONESE)
          ? new float[]{1, 0} : new float[]{0, 1});
    });
    kb.initializePersonalService(new PersonalKnowledgeSettings(true, "127.0.0.1",
        URI.create("https://kb.example.test"), null, null, 0, optIn));
    return kb;
  }

  @Test
  void idempotentCorrectionsSurviveRestartAndRejectOtherAuthorsAndOldVersions() throws Exception {
    var original = note("Oldjdkmarker JDK 21", Map.of("kind", "decision"));
    Map<String, Object> old;
    Map<String, Object> corrected;
    Map<String, Object> correction;
    try (var kb = open(false)) {
      var app = kb.personalApplication();
      old = save(app, AUTHOR, original);
      assertFalse((Boolean) map(old.get("memory")).get("confirmed"));
      var oldResult = search(app, OTHER, "Oldjdkmarker");
      assertEquals("insufficient", oldResult.get("evidenceStatus"));
      assertEquals(1, items(oldResult).size());
      var conflicting = new java.util.LinkedHashMap<>(original);
      conflicting.put("memory", Map.of("kind", "inference"));
      assertFailure("IDEMPOTENCY_CONFLICT", () -> app.execute(CREATE_NOTE, AUTHOR, conflicting));
      var stale = note("Wrong version", Map.of("kind", "decision",
          "supersedes", Map.of("documentId", old.get("documentId"), "revision", "rev_wrong")));
      assertFailure("REVISION_CHANGED", () -> app.execute(CREATE_NOTE, AUTHOR, stale));

      correction = note("Newjdkmarker JDK 25", Map.of("kind", "decision", "supersedes", link(old)));
      assertFailure("FORBIDDEN", () -> app.execute(CREATE_NOTE, OTHER, correction));
      var createOnly = new Caller("writer", Set.of("knowledge:note:create"), Set.of("notes"));
      assertFailure("FORBIDDEN", () -> app.execute(CREATE_NOTE, createOnly, correction));
      synchronized (kb) {
        assertEquals(202, app.execute(CREATE_NOTE, AUTHOR, correction).status());
        assertEquals(1, items(search(app, OTHER, "Oldjdkmarker")).size());
        assertFailure("MEMORY_SUPERSEDED", () -> app.execute(CREATE_NOTE, AUTHOR,
            note("racing writer", Map.of("kind", "note", "supersedes", link(old)))));
      }
      corrected = waitForSave(app, AUTHOR, correction);
      assertEquals(0, items(search(app, OTHER, "Oldjdkmarker")).size());
      assertEquals("superseded", map(app.execute(READ, OTHER, link(old)).data().get("memory")).get("status"));
      assertEquals(1, items(search(app, OTHER, "Newjdkmarker")).size());
    }

    try (var kb = open(false)) {
      var app = kb.personalApplication();
      assertEquals(corrected, app.execute(CREATE_NOTE, AUTHOR, correction).data());
      assertEquals(old, app.execute(CREATE_NOTE, AUTHOR, original).data());
      var decision = save(app, HUMAN, note("Confirmedjdkmarker JDK 25",
          Map.of("kind", "decision", "supersedes", link(corrected))));
      var results = search(app, OTHER, "Confirmedjdkmarker");
      assertEquals("available", results.get("evidenceStatus"));
      var item = map(items(results).get(0));
      assertEquals(decision.get("documentId"), item.get("documentId"));
      assertEquals(true, item.get("canCite"));
      assertEquals("human", map(item.get("memory")).get("recordedBy"));
      assertEquals(link(corrected), map(item.get("memory")).get("supersedes"));
      assertEquals(1, items(app.execute(RECENT, HUMAN, Map.of()).data()).size());
      assertTrue(kb.ask("Confirmedjdkmarker", 5).sources().isEmpty());
      kb.rebuild();
      assertTrue(embedded.isEmpty());
      assertTrue(generated.isEmpty());
      assertEquals(0, items(search(app, OTHER, "Newjdkmarker")).size());
    }
  }

  @Test
  void privateEmbeddingsRequireConsentAndNeverBypassCollectionOrKindFilters() throws Exception {
    try (var kb = open(false)) {
      var app = kb.personalApplication();
      save(app, HUMAN, note("Annual leave needs supervisor approval. outage", Map.of("kind", "fact")));
      assertTrue(items(search(app, OTHER, CANTONESE)).isEmpty());
      kb.rebuild();
      assertTrue(embedded.isEmpty());
    }
    try (var kb = open(true)) {
      var app = kb.personalApplication();
      assertFalse((Boolean) search(app, AUTHOR, CANTONESE).get("complete"));
      kb.rebuild();
      var result = search(app, OTHER, CANTONESE);
      assertEquals("available", result.get("evidenceStatus"));
      assertTrue(map(items(result).get(0)).get("excerpt").toString().contains("supervisor"));
      assertTrue(items(app.execute(SEARCH, OTHER, Map.of("query", CANTONESE,
          "filters", Map.of("memoryKinds", List.of("inference")))).data()).isEmpty());
      var denied = new Caller("elsewhere", SCOPES, Set.of("default"));
      int before = embedded.size();
      assertTrue(items(search(app, denied, CANTONESE)).isEmpty());
      assertEquals(before, embedded.size());
      var fallback = search(app, OTHER, "outage");
      assertEquals(1, items(fallback).size());
      assertEquals(false, fallback.get("complete"));
      assertTrue(fallback.get("diagnostics").toString().contains("EMBEDDING_UNAVAILABLE"));
      var inference = save(app, AUTHOR, note("An unrelated guess.", Map.of("kind", "inference")));
      long stop = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
      Map<String, Object> related;
      do {
        related = search(app, OTHER, "a paraphrase");
        if (!items(related).isEmpty()) break;
        Thread.sleep(50);
      } while (System.nanoTime() < stop);
      assertEquals(inference.get("documentId"), map(items(related).get(0)).get("documentId"));
      assertEquals("insufficient", related.get("evidenceStatus"));
      assertEquals(false, map(items(related).get(0)).get("canCite"));
      assertTrue(kb.ask(CANTONESE, 1).sources().isEmpty());
      assertTrue(generated.isEmpty());
    }
    embedded.clear();
    try (var kb = open(false)) {
      assertTrue(items(search(kb.personalApplication(), OTHER, CANTONESE)).isEmpty());
      assertTrue(embedded.isEmpty());
    }
  }

  @Test
  void citationsRespectRevocationAndRevisionsWithoutLeakingSnapshots() throws Exception {
    try (var kb = open(false)) {
      var app = kb.personalApplication();
      Path path = Files.writeString(workspace.resolve("confidential.md"), "Restrictedsource policy");
      kb.ingest(path, null);
      var original = map(items(search(app, HUMAN, "Restrictedsource")).get(0));
      assertEquals("source", map(original.get("memory")).get("kind"));
      var request = new java.util.LinkedHashMap<>(note("Policydecision", Map.of("kind", "decision")));
      request.put("citations", List.of(link(original)));
      var saved = save(app, HUMAN, request);
      var authorized = app.execute(READ, HUMAN, link(saved)).data();
      assertEquals("current", authorized.get("citationState"));
      assertEquals(1, ((List<?>) authorized.get("citations")).size());
      var limited = app.execute(READ, OTHER, link(saved)).data();
      assertEquals("incomplete", limited.get("citationState"));
      assertEquals(false, limited.get("canCite"));
      assertFalse(limited.toString().contains(original.get("documentId").toString()));
      assertFalse(limited.toString().contains("confidential"));
      Files.writeString(path, "Updatedsource policy");
      var outOfDate = search(app, HUMAN, "Restrictedsource");
      assertTrue(items(outOfDate).isEmpty());
      assertEquals("insufficient", outOfDate.get("evidenceStatus"));
      assertTrue(outOfDate.get("diagnostics").toString().contains("SOURCE_CHANGED"));
      assertEquals("incomplete", app.execute(READ, HUMAN, link(saved)).data().get("citationState"));
      kb.ingest(path, null);
      var changed = app.execute(READ, HUMAN, link(saved)).data();
      assertEquals("incomplete", changed.get("citationState"));
      assertTrue(((List<?>) changed.get("citations")).isEmpty());
      assertEquals(false, changed.get("canCite"));
    }
  }

  @Test
  void legacyRequestsRemainIdempotentAndTheServerRejectsForgedConfirmation() throws Exception {
    try (var kb = open(false)) {
      var app = kb.personalApplication();
      var legacy = new java.util.LinkedHashMap<>(note("Legacytext", Map.of()));
      legacy.remove("memory");
      var saved = save(app, AUTHOR, legacy);
      assertEquals(saved, app.execute(CREATE_NOTE, AUTHOR, legacy).data());
      assertEquals("note", map(saved.get("memory")).get("kind"));
      assertFailure("INVALID_ARGUMENT", () -> app.execute(CREATE_NOTE, AUTHOR,
          note("forged", Map.of("kind", "decision", "confirmed", true))));
      assertFailure("INVALID_ARGUMENT", () -> app.execute(CREATE_NOTE, AUTHOR,
          note("forged", Map.of("kind", "source"))));
      assertFailure("MEMORY_EXPIRED", () -> app.execute(CREATE_NOTE, AUTHOR,
          note("past", Map.of("kind", "fact", "expiresAt", "2000-01-01T00:00:00Z"))));
    }
  }

  @Test
  void deletionOrExpiryOfASuccessorNeverMakesOldEvidenceCurrent() throws Exception {
    try (var kb = open(false)) {
      var app = kb.personalApplication();
      var prior = save(app, HUMAN, note("Priorpolicy", Map.of("kind", "fact")));
      var current = save(app, HUMAN, note("Currentpolicy",
          Map.of("kind", "decision", "supersedes", link(prior))));
      var renewal = save(app, HUMAN, note("Renewedpolicy",
          Map.of("kind", "decision", "supersedes", link(current))));
      try (var repo = new KnowledgeRepository(workspace.resolve("data/kb.sqlite"))) {
        var catalog = repo.initializePersonalCatalog(workspace.resolve("backup.sqlite"));
        // Advance the stored deadline without waiting for wall time.
        catalog.update("""
            UPDATE personal_operations SET result_json=json_set(result_json,'$.memory.expiresAt',?)
            WHERE document_id=?
            """, "2001-01-01T00:00:00Z", renewal.get("documentId"));
      }
      assertEquals("expired", map(app.execute(READ, HUMAN, link(renewal)).data().get("memory")).get("status"));
      assertTrue(items(search(app, HUMAN, "Renewedpolicy")).isEmpty());
      assertTrue(items(search(app, HUMAN, "Currentpolicy")).isEmpty());
      var replacement = save(app, HUMAN, note("Replacementpolicy",
          Map.of("kind", "decision", "supersedes", link(renewal))));
      long internalId;
      try (var repo = new KnowledgeRepository(workspace.resolve("data/kb.sqlite"))) {
        var catalog = repo.initializePersonalCatalog(workspace.resolve("backup.sqlite"));
        var row = catalog.query("SELECT document_id FROM personal_documents WHERE id=?", replacement.get("documentId")).get(0);
        internalId = ((Number) row.get("document_id")).longValue();
      }
      kb.deleteDocument(internalId);
      assertTrue(items(app.execute(RECENT, HUMAN, Map.of()).data()).isEmpty());
      assertTrue(items(search(app, HUMAN, "Priorpolicy")).isEmpty());
      assertTrue(items(search(app, HUMAN, "Currentpolicy")).isEmpty());
    }
  }

  @Test
  void failedReplacementDoesNotWithdrawTheLastSavedVersion() throws Exception {
    try (var kb = open(false)) {
      var app = kb.personalApplication();
      var prior = save(app, AUTHOR, note("Stillusable", Map.of("kind", "note")));
      var pending = note("Neverpublished", Map.of("kind", "note", "supersedes", link(prior)));
      synchronized (kb) {
        app.execute(CREATE_NOTE, AUTHOR, pending);
        try (var repo = new KnowledgeRepository(workspace.resolve("data/kb.sqlite"))) {
          var catalog = repo.initializePersonalCatalog(workspace.resolve("backup.sqlite"));
          var target = catalog.query("SELECT target_path FROM personal_operations WHERE idempotency_key=?",
              pending.get("key")).get(0).get("target_path").toString();
          Files.writeString(workspace.resolve(".kb/personal").resolve(target), "conflicting data");
        }
      }
      var stop = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
      Map<String, Object> receipt;
      do {
        receipt = app.execute(CREATION_STATUS, AUTHOR, Map.of("key", pending.get("key"))).data();
        if ("failed".equals(receipt.get("state"))) break;
        Thread.sleep(50);
      } while (System.nanoTime() < stop);
      assertEquals("failed", receipt.get("state"));
      assertEquals(1, items(search(app, AUTHOR, "Stillusable")).size());
      assertTrue(items(search(app, AUTHOR, "Neverpublished")).isEmpty());
      assertNotNull(save(app, AUTHOR,
          note("Retrynewkey", Map.of("kind", "note", "supersedes", link(prior)))).get("documentId"));
    }
  }

  private static Map<String, Object> note(String content, Map<String, ?> memory) {
    return Map.of("key", UUID.randomUUID().toString(), "format", "markdown", "title", "Policy",
        "content", content, "memory", memory);
  }

  private static Map<String, Object> link(Map<String, Object> receipt) {
    return Map.of("documentId", receipt.get("documentId"), "revision", receipt.get("revision"));
  }

  private static Map<String, Object> search(PersonalKnowledgeApplication app, Caller caller, String query)
      throws Exception {
    return app.execute(SEARCH, caller, Map.of("query", query)).data();
  }

  private static List<?> items(Map<String, Object> response) { return (List<?>) response.get("items"); }

  private static Map<String, Object> save(PersonalKnowledgeApplication app, Caller caller, Map<String, Object> note)
      throws Exception {
    assertEquals(202, app.execute(CREATE_NOTE, caller, note).status());
    return waitForSave(app, caller, note);
  }

  private static Map<String, Object> waitForSave(PersonalKnowledgeApplication app, Caller caller,
      Map<String, Object> note) throws Exception {
    long stop = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
    while (System.nanoTime() < stop) {
      var result = app.execute(CREATION_STATUS, caller, Map.of("key", note.get("key"))).data();
      if ("pending".equals(result.get("state"))) {
        Thread.sleep(50);
        continue;
      }
      assertEquals("succeeded", result.get("state"), result.toString());
      return result;
    }
    throw new AssertionError("No terminal publication receipt");
  }

  private static void assertFailure(String code, org.junit.jupiter.api.function.Executable action) {
    assertEquals(code, assertThrows(Failure.class, action).code());
  }
}
