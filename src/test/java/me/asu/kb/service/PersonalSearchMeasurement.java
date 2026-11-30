package me.asu.kb.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import me.asu.kb.llm.EchoLlmClient;
import me.asu.kb.runtime.PersonalKnowledgeApplication;
import me.asu.kb.runtime.PersonalKnowledgeApplication.Caller;
import me.asu.kb.runtime.PersonalKnowledgeApplication.Operation;
import me.asu.kb.runtime.PersonalKnowledgeSettings;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Opt-in via -Dtest=PersonalSearchMeasurement. Index creation is outside the timed region. */
class PersonalSearchMeasurement {
  @TempDir Path tempDirectory;

  @Test
  void measuresSecretarySearch() throws Exception {
    for (int size : List.of(1000, 10000)) {
      Path root = tempDirectory.resolve("workspace-" + size);
      seed(root, size);
      try (var kb = new KnowledgeBase(root, new EchoLlmClient())) {
        kb.initializePersonalService(new PersonalKnowledgeSettings(true, "127.0.0.1",
            URI.create("https://fixture.invalid"), null, null, 0));
        var app = kb.personalApplication();
        search(app);
        long[] samples = new long[20];
        for (int i = 0; i < samples.length; i++) {
          long start = System.nanoTime();
          search(app);
          samples[i] = System.nanoTime() - start;
        }
        Arrays.sort(samples);
        System.out.printf(Locale.ROOT, "documents=%d n=%d p50=%.2fms p95=%.2fms%n",
            size, samples.length, samples[9] / 1e6, samples[18] / 1e6);
        if (size == 10000) verifyRestrictedSearch(root, app, size);
      }
    }
  }

  private static void verifyRestrictedSearch(Path root, PersonalKnowledgeApplication app, int size)
      throws Exception {
    try (var repo = new KnowledgeRepository(root.resolve("data/kb.sqlite"))) {
      var catalog = repo.initializePersonalCatalog(root.resolve("backup.sqlite"));
      catalog.update("UPDATE personal_documents SET collection_id='notes' WHERE document_id=?", size);
    }
    // The sole permitted match sorts behind more than 5,001 equally relevant chunks.
    var caller = new Caller("limited", Set.of("knowledge:read"), Set.of("notes"));
    var result = app.execute(Operation.SEARCH, caller, Map.of("query", "ordinary", "limit", 1));
    var items = (List<?>) result.data().get("items");
    assertEquals(1, items.size());
    assertEquals("doc-" + (size - 1), ((Map<?, ?>) items.get(0)).get("title"));
    assertEquals(true, result.data().get("complete"));
    assertEquals(false, result.data().get("hasMore"));
  }

  private static void search(PersonalKnowledgeApplication app) throws Exception {
    var caller = new Caller("fixture", Set.of("knowledge:read"), Set.of("*"));
    var result = app.execute(Operation.SEARCH, caller, Map.of("query", "quartzneedle"));
    assertEquals(8, ((List<?>) result.data().get("items")).size());
    assertEquals(true, result.data().get("complete"));
    assertEquals(true, result.data().get("hasMore"));
  }

  private static void seed(Path root, int size) throws Exception {
    Path db = Files.createDirectories(root.resolve("data")).resolve("kb.sqlite");
    Path indexPath = Files.createDirectories(root.resolve("index/lucene"));
    try (var repo = new KnowledgeRepository(db); var index = new LuceneSearchIndex(indexPath)) {
      var catalog = repo.initializePersonalCatalog(root.resolve("backup.sqlite"));
      repo.inTransaction(() -> {
        for (int i = 0; i < size; i++) {
          String name = "doc-" + i;
          long id = repo.upsertDocument("docs", "docs/" + name + ".md", "md", "UTF-8", name);
          repo.upsertDocumentMetadata(id, "title", name, "manual", null);
          String content = i < 10 ? "quartzneedle" : "ordinary text";
          repo.insertChunk(id, 1, name, content, 1, 1);
        }
        catalog.update("UPDATE articles SET projection_state='INDEXED'");
        return null;
      });
      var documents = repo.findAllDocuments().stream().collect(java.util.stream.Collectors.toMap(
          KnowledgeRepository.DocumentRow::id, row -> row));
      for (var chunk : repo.findAllChunks()) {
        index.addChunk(documents.get(chunk.documentId()), chunk,
            repo.findEffectiveDocumentMetadata(chunk.documentId()));
      }
      index.commit();
    }
  }
}
