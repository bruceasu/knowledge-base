package me.asu.kb.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import me.asu.kb.llm.EchoLlmClient;
import me.asu.kb.runtime.PersonalKnowledgeApplication;
import me.asu.kb.runtime.PersonalKnowledgeApplication.Caller;
import me.asu.kb.runtime.PersonalKnowledgeApplication.Failure;
import me.asu.kb.runtime.PersonalKnowledgeApplication.Operation;
import me.asu.kb.runtime.PersonalKnowledgeSettings;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PersonalSearchTest {
  private static final Instant UPDATED = Instant.parse("2026-11-01T00:00:00.123456789Z");
  private static final Caller READER = new Caller("reader", Set.of("knowledge:read"), Set.of("default"));
  @TempDir Path workspace;
  private KnowledgeBase kb;
  private PersonalKnowledgeApplication app;

  @BeforeEach
  void setUp() throws Exception {
    kb = new KnowledgeBase(workspace, new EchoLlmClient());
    long visible = ingest(kb, "active", "visible", "quartzneedle");
    long privateDoc = ingest(kb, "active", "private", "quartzneedle");
    long deleted = ingest(kb, "active", "deleted", "quartzneedle");
    long detached = ingest(kb, "detached", "detached", "quartzneedle");
    long tombstone = ingest(kb, "active", "tombstone", "quartzneedle");
    kb.initializePersonalService(new PersonalKnowledgeSettings(true, "127.0.0.1",
        URI.create("https://fixture.invalid"), null, null, 0));
    app = kb.personalApplication();
    try (var repo = new KnowledgeRepository(workspace.resolve("data/kb.sqlite"))) {
      var catalog = repo.initializePersonalCatalog(workspace.resolve("backup.sqlite"));
      catalog.update("UPDATE personal_documents SET collection_id='notes' WHERE document_id=?", privateDoc);
      catalog.update("UPDATE articles SET state='DELETED' WHERE article_id=?", deleted);
      catalog.update("UPDATE workspace_roots SET lifecycle='removed' WHERE path=(SELECT root_path FROM documents WHERE id=?)", detached);
      catalog.update("UPDATE personal_documents SET deleted=1 WHERE document_id=?", tombstone);
      catalog.update("UPDATE articles SET projection_state='PENDING' WHERE article_id<>?", visible);
      repo.upsertDocumentTag(visible, "blue", "manual");
      catalog.update("UPDATE article_revisions SET created_at=? WHERE article_id=?", UPDATED.toString(), visible);
    }
  }

  @AfterEach
  void close() throws Exception {
    if (kb != null) kb.close();
  }

  @Test
  void returnsOnlyLiveDocumentsInAuthorizedCollections() throws Exception {
    var all = search(app, READER, Map.of());
    var items = (List<?>) all.get("items");
    assertEquals(1, items.size());
    Map<?, ?> item = (Map<?, ?>) items.get(0);
    assertEquals("visible", item.get("title"));
    assertEquals("unknown", item.get("freshness"));
    assertEquals(List.of("default"), item.get("collectionIds"));
    assertTrue(((List<?>) item.get("tags")).contains("blue"));
    var read = app.execute(Operation.READ, READER, Map.of("documentId", item.get("documentId"),
        "revision", item.get("revision"))).data();
    for (String field : List.of("documentId", "revision", "contentHash", "title", "tags",
        "format", "collectionIds", "updatedAt", "source", "freshness")) {
      assertEquals(read.get(field), item.get(field), field);
    }
    assertEquals(true, all.get("complete"));
    assertEquals(false, all.get("hasMore"));
    assertEquals(List.of(), all.get("diagnostics"));
    assertEquals(List.of(), search(app, new Caller("reader", READER.scopes(), Set.of()), Map.of()).get("items"));
    for (String inaccessible : List.of("notes", "unknown")) {
      Failure denied = assertThrows(Failure.class,
          () -> search(app, READER, Map.of("collectionIds", List.of(inaccessible))));
      assertEquals(404, denied.status());
    }
  }

  @Test
  void combinesCollectionTagFormatAndNanosecondRevisionFilters() throws Exception {
    var all = search(app, READER, Map.of());
    assertEquals(1, ((List<?>) all.get("items")).size());
    Map<String, Object> filters = Map.of("collectionIds", List.of("default"),
        "tags", List.of("red", "blue"), "formats", List.of("pdf", "markdown"),
        "updatedFrom", UPDATED.toString(), "updatedBefore", UPDATED.plusNanos(1).toString());
    assertEquals(all, search(app, READER, filters));
    for (var excluded : List.of(Map.of("tags", List.of("red")), Map.of("formats", List.of("pdf")),
        Map.of("updatedFrom", UPDATED.plusNanos(1).toString()), Map.of("updatedBefore", UPDATED.toString()))) {
      assertEquals(List.of(), search(app, READER, excluded).get("items"));
    }
  }

  @Test
  void staleDiagnosticsFollowTheCallersVisibleSet() throws Exception {
    var wildcard = search(app, new Caller("owner", READER.scopes(), Set.of("*")), Map.of());
    assertEquals(true, wildcard.get("hasMore"));
    assertEquals(false, wildcard.get("complete"));
    var notesReader = new Caller("reader", READER.scopes(), Set.of("notes"));
    var stale = search(app, notesReader, Map.of());
    assertFalse(((List<?>) stale.get("diagnostics")).isEmpty());
    assertEquals("stale", ((Map<?, ?>) ((List<?>) stale.get("items")).get(0)).get("freshness"));
    Failure unavailable = assertThrows(Failure.class, () -> app.execute(Operation.SEARCH,
        notesReader, Map.of("query", "missingword")));
    assertEquals(503, unavailable.status());
  }

  private long ingest(KnowledgeBase kb, String root, String title, String content) throws Exception {
    Path file = Files.createDirectories(workspace.resolve(root)).resolve(title + ".md");
    Files.writeString(file, content);
    long id = kb.ingestPersonal(file, file.getFileName().toString());
    kb.personalMetadata(id, title, List.of());
    kb.reprojectDocument(id);
    return id;
  }

  private static Map<String, Object> search(PersonalKnowledgeApplication app, Caller caller,
      Map<String, ?> filters) throws Exception {
    return app.execute(Operation.SEARCH, caller,
        Map.of("query", "quartzneedle", "limit", 1, "filters", filters)).data();
  }
}
