package me.asu.kb.service;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import me.asu.kb.embedding.EmbeddingVector;
import me.asu.kb.embedding.FixedEmbeddingClient;
import me.asu.kb.llm.EchoLlmClient;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class KnowledgeBaseEmbeddingTest {

  @TempDir
  Path tempDir;

  @Test
  void rebuildRestoresChunkEmbeddingsFromStoredChunks() throws Exception {
    Path docsDir = Files.createDirectories(tempDir.resolve("docs"));
    Path file = docsDir.resolve("vector.md");
    Files.writeString(file, "# Vector\n\nEmbedding should be stored and rebuilt.", StandardCharsets.UTF_8);

    try (KnowledgeBase kb =
        new KnowledgeBase(
            tempDir, new EchoLlmClient(), new FixedEmbeddingClient("fixed-model", new float[] {1f, 2f, 3f}))) {
      kb.sync(docsDir);

      List<KnowledgeRepository.ChunkRow> chunks;
      try (KnowledgeRepository repo = new KnowledgeRepository(tempDir.resolve("data/kb.sqlite"))) {
        chunks = repo.findAllChunks();
        assertFalse(chunks.isEmpty());
        List<Long> chunkIds = chunks.stream().map(KnowledgeRepository.ChunkRow::id).toList();
        assertFalse(repo.findChunkEmbeddingsByChunkIds(chunkIds).isEmpty());
      }

      clearChunkEmbeddings(tempDir.resolve("data/kb.sqlite"));

      try (KnowledgeRepository repo = new KnowledgeRepository(tempDir.resolve("data/kb.sqlite"))) {
        assertTrue(repo.findAllChunks().size() > 0);
        assertEquals(0, repo.findChunkEmbeddingsByChunkIds(repo.findAllChunks().stream().map(KnowledgeRepository.ChunkRow::id).toList()).size());
      }

      kb.rebuild();

      try (KnowledgeRepository repo = new KnowledgeRepository(tempDir.resolve("data/kb.sqlite"))) {
        List<Long> chunkIds = repo.findAllChunks().stream().map(KnowledgeRepository.ChunkRow::id).toList();
        assertFalse(repo.findChunkEmbeddingsByChunkIds(chunkIds).isEmpty());
      }
    }
  }

  @Test
  void rebuildReusesMatchingVectorsAndCanRefreshThem() throws Exception {
    Path root = Files.createDirectory(tempDir.resolve("docs"));
    Files.writeString(root.resolve("first.md"), "Annual leave requires approval.");
    Files.writeString(root.resolve("second.md"), "The release checklist requires a test report.");
    AtomicInteger calls = new AtomicInteger();
    var response = new AtomicReference<>(new EmbeddingVector("fixture", new float[]{1, 2}));
    try (KnowledgeBase kb = new KnowledgeBase(tempDir, new EchoLlmClient(), text -> {
      calls.incrementAndGet();
      return response.get();
    })) {
      kb.sync(root);
      try (KnowledgeRepository repo = new KnowledgeRepository(tempDir.resolve("data/kb.sqlite"))) {
        var ids = repo.findAllChunks().stream().map(KnowledgeRepository.ChunkRow::id).toList();
        var original = repo.findChunkEmbeddingsByChunkIds(ids);
        assertEquals(2, original.size());

        calls.set(0);
        kb.rebuild();
        assertEquals(1, calls.get());
        assertEquals(original, repo.findChunkEmbeddingsByChunkIds(ids));

        repo.upsertChunkEmbedding(ids.get(1), "fixture", "[0,0]", 2);
        calls.set(0);
        kb.rebuild();
        assertEquals(2, calls.get());
        assertEquals("[1.0,2.0]",
            repo.findChunkEmbeddingByChunkId(ids.get(1)).orElseThrow().vectorJson());

        response.set(new EmbeddingVector("fixture", new float[]{3, 4, 5}));
        calls.set(0);
        kb.rebuild();
        assertEquals(2, calls.get());
        assertTrue(repo.findChunkEmbeddingsByChunkIds(ids).stream().allMatch(row -> row.vectorDim() == 3));

        response.set(new EmbeddingVector("fixture-v2", new float[]{3, 4, 5}));
        calls.set(0);
        kb.rebuild();
        assertEquals(2, calls.get());
        assertTrue(repo.findChunkEmbeddingsByChunkIds(ids).stream()
            .allMatch(row -> row.embeddingModel().equals("fixture-v2")));

        calls.set(0);
        kb.rebuild(true);
        assertEquals(2, calls.get());
      }
    }
  }

  @Test
  void askFindsSemanticOnlyEvidenceAndRejectsUnrelatedOrInactiveChunks() throws Exception {
    Path root = Files.createDirectory(tempDir.resolve("docs"));
    Path policy = root.resolve("policy.md");
    Files.writeString(policy, "Annual leave requires supervisor approval.");
    try (KnowledgeBase kb = new KnowledgeBase(tempDir, new EchoLlmClient(), text ->
        new me.asu.kb.embedding.EmbeddingVector("fixture",
            text.equals("quasar") ? new float[]{0, 1} : new float[]{1, 0}))) {
      kb.sync(root);
      assertTrue(kb.search("放大假要邊個批", 1).isEmpty());
      assertEquals(policy.toString(), kb.ask("放大假要邊個批", 1).sources().get(0).path());
      assertTrue(kb.ask("quasar", 1).sources().isEmpty());
      try (KnowledgeRepository repo = new KnowledgeRepository(tempDir.resolve("data/kb.sqlite"))) {
        repo.setRootLifecycle(root.toString(), "inactive", "test");
      }
      assertTrue(kb.ask("放大假要邊個批", 1).sources().isEmpty());
    }
  }

  @Test
  void unavailableQueryEmbeddingKeepsLexicalEvidence() throws Exception {
    Path root = Files.createDirectory(tempDir.resolve("docs"));
    Files.writeString(root.resolve("policy.md"), "Annual leave approval.");
    try (KnowledgeBase kb = new KnowledgeBase(tempDir, new EchoLlmClient(), text -> {
      if (text.equals("approval")) throw new IllegalStateException("offline");
      return new me.asu.kb.embedding.EmbeddingVector("fixture", new float[]{1});
    })) {
      kb.sync(root);
      assertEquals(kb.search("approval", 1).get(0).path(), kb.ask("approval", 1).sources().get(0).path());
    }
  }

  @Test
  void weightedFusionFavorsSemanticLanguageAndLexicalIdentifiers() {
    var lexical = new me.asu.kb.search.SearchHit(1, 1, "a", "", 0, "a", "", 1, List.of());
    var semantic = new me.asu.kb.search.SearchHit(2, 2, "b", "", 0, "b", "", 1, List.of());
    assertEquals(List.of(semantic), HybridAskRanking.merge("放大假要邊個批", List.of(lexical), List.of(semantic), 1));
    for (String query : List.of("ORA-00001", "src/app.java", "me.asu.KnowledgeBase")) {
      assertEquals(List.of(lexical), HybridAskRanking.merge(query, List.of(lexical), List.of(semantic), 1));
    }
    assertEquals(List.of(lexical), HybridAskRanking.merge("leave", List.of(lexical), List.of(lexical), 5));
  }

  private void clearChunkEmbeddings(Path dbFile) throws Exception {
    String url = "jdbc:sqlite:" + dbFile.toAbsolutePath();
    try (Connection connection = DriverManager.getConnection(url);
        Statement statement = connection.createStatement()) {
      statement.executeUpdate("DELETE FROM chunk_embeddings");
    }
  }
}
