package me.asu.kb.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import me.asu.kb.embedding.EmbeddingVector;
import me.asu.kb.llm.DisabledLlmClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SearchQualityBaselineTest {
  private static final String LEAVE_QUESTION = "放大假要邊個批？";
  private static final String BACKUP_QUESTION = "備份檔案會保留幾耐？";
  private static final String IDENTIFIER = "OPS-4281";
  private static final String UNSUPPORTED = "火星殖民地的稅率是多少？";

  @TempDir Path workspace;

  @Test
  void measuresSourceRecallAndAbstentionWithDeterministicVectors() throws Exception {
    Path docs = Files.createDirectory(workspace.resolve("docs"));
    Files.writeString(docs.resolve("leave.txt"), "Annual leave requires approval from the team manager.");
    Files.writeString(docs.resolve("backup.txt"), "バックアップの保存期間は三十日です。");
    Files.writeString(docs.resolve("incident.txt"), "OPS-4281 tracks a failed deployment.");

    try (var kb = new KnowledgeBase(workspace, new DisabledLlmClient(),
        SearchQualityBaselineTest::fixtureEmbedding)) {
      kb.sync(docs);
      assertTrue(kb.search(LEAVE_QUESTION, 5).isEmpty());
      assertTrue(kb.search(BACKUP_QUESTION, 5).isEmpty());

      List<Query> queries = List.of(
          new Query(LEAVE_QUESTION, "leave.txt", 5),
          new Query(BACKUP_QUESTION, "backup.txt", 5),
          new Query(IDENTIFIER, "incident.txt", 1),
          new Query(UNSUPPORTED, null, 5));
      for (Query query : queries) {
        long start = System.nanoTime();
        var response = kb.ask(query.text(), 5);
        long millis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
        var files = response.sources().stream()
            .map(source -> Path.of(source.path()).getFileName().toString())
            .toList();
        System.out.printf("Search baseline %s %d ms %s %s%n", query.text(), millis,
            response.evidenceStatus(), files);
        if (query.expectedFile() == null) {
          assertTrue(files.isEmpty(), query.text());
          assertEquals("insufficient", response.evidenceStatus());
        } else {
          assertTrue(files.stream().limit(query.maxRank()).anyMatch(query.expectedFile()::equals),
              query.text() + " returned " + files);
          assertEquals("disabled", response.evidenceStatus());
        }
      }
    }
  }

  private static EmbeddingVector fixtureEmbedding(String text) {
    float[] values = new float[4];
    if (text.equals(LEAVE_QUESTION) || text.contains("Annual leave")) values[0] = 1;
    else if (text.equals(BACKUP_QUESTION) || text.contains("バックアップ")) values[1] = 1;
    else if (text.contains(IDENTIFIER) && !text.equals(IDENTIFIER)) values[2] = 1;
    else values[3] = 1;
    return new EmbeddingVector("search-baseline", values);
  }

  private record Query(String text, String expectedFile, int maxRank) {}
}
