package me.asu.kb.service;

import static org.junit.jupiter.api.Assertions.*;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import me.asu.kb.llm.EchoLlmClient;
import me.asu.kb.runtime.PersonalKnowledgeApplication.Caller;
import me.asu.kb.runtime.PersonalKnowledgeApplication.Failure;
import me.asu.kb.runtime.PersonalKnowledgeApplication.Operation;
import me.asu.kb.runtime.PersonalKnowledgeSettings;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PersonalPagingTest {
  @TempDir Path workspace;
  private final Caller reader = new Caller("reader", Set.of("knowledge:read"), Set.of("default"));

  private KnowledgeBase open() throws Exception {
    var kb = new KnowledgeBase(workspace, new EchoLlmClient());
    kb.initializePersonalService(new PersonalKnowledgeSettings(true, "127.0.0.1",
        URI.create("https://fixture.invalid"), null, null, 0));
    return kb;
  }

  @Test void cursorSurvivesRestartAndRejectsChangedRevision() throws Exception {
    // The emoji straddles the first 64 KiB block after the UTF-8 BOM.
    String content = "a".repeat(65532) + "🌗中文".repeat(2000);
    Path path = Files.createDirectories(workspace.resolve(".kb/personal/text")).resolve("fixture.txt");
    Files.writeString(path, "\ufeff" + content);
    String revision = "rev_1_" + PersonalValues.hash("\ufeff" + content);
    Object cursor;
    try (var kb = open()) {
      long id = kb.ingestPersonal(path, "sample");
      try (var repo = new KnowledgeRepository(workspace.resolve("data/kb.sqlite"))) {
        var catalog = repo.initializePersonalCatalog(workspace.resolve("backup.sqlite"));
        catalog.update("INSERT INTO personal_documents(id,document_id,collection_id,format,source_kind,extraction_state,created_at,updated_at) VALUES('fixture',?,'default','text','import','ready','t','t')", id);
      }
      var first = kb.personalApplication().execute(Operation.READ, reader,
          Map.of("documentId","fixture","revision",revision,"maxChars",20000)).data();
      assertEquals(content.substring(0, 20000), first.get("content"));
      cursor = first.get("nextCursor");
    }
    try (var kb = open()) {
      var app = kb.personalApplication();
      Map<String,Object> request = new java.util.HashMap<>(Map.of(
          "documentId","fixture","revision",revision,"maxChars",16001,"cursor",cursor));
      var other = new Caller("other", reader.scopes(), reader.collections());
      assertEquals("INVALID_CURSOR", assertThrows(Failure.class,
          () -> app.execute(Operation.READ, other, request)).code());
      int offset = 20000;
      while (true) {
        var page = app.execute(Operation.READ, reader, request).data();
        String expected = PersonalValues.slice(content, offset, 16001);
        assertEquals(expected, page.get("content"));
        offset += expected.codePointCount(0, expected.length());
        if (page.get("nextCursor") == null) { assertEquals(false, page.get("truncated")); break; }
        request.put("cursor", page.get("nextCursor"));
      }
      assertEquals(content.codePointCount(0, content.length()), offset);
      Files.writeString(path, "replacement revision");
      assertEquals("REVISION_CHANGED", assertThrows(Failure.class,
          () -> app.execute(Operation.READ, reader, request)).code());
      kb.ingestPersonal(path, "updated");
      assertEquals("REVISION_CHANGED", assertThrows(Failure.class,
          () -> app.execute(Operation.READ, reader, request)).code());
    }
  }

  @Test void legacyEncodingAndExternalFileChangesRespectTheOriginalReadContract() throws Exception {
    String text = "资料".repeat(3000);
    byte[] bytes = text.getBytes(StandardCharsets.UTF_16);
    String hash = java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes));
    Path path = Files.write(workspace.resolve("legacy.txt"), bytes);
    try (var repo = new KnowledgeRepository(Files.createDirectories(workspace.resolve("data")).resolve("kb.sqlite"))) {
      var catalog = repo.initializePersonalCatalog(workspace.resolve("backup.sqlite"));
      long id = repo.upsertDocument(workspace.toString(), path.toString(), "txt", "UTF-16", hash);
      catalog.update("INSERT INTO personal_documents(id,document_id,collection_id,format,source_kind,extraction_state,created_at,updated_at) VALUES('legacy',?,'default','text','note','ready','t','t')", id);
    }
    try (var kb = open(); var repo = new KnowledgeRepository(workspace.resolve("data/kb.sqlite"))) {
      var request = new java.util.HashMap<String,Object>(Map.of("documentId","legacy","revision","rev_1_" + hash,"maxChars",1000));
      var first = kb.personalApplication().execute(Operation.READ, reader, request).data();
      assertEquals(text.substring(0, 1000), first.get("content"));
      request.put("cursor", first.get("nextCursor"));
      repo.initializePersonalCatalog(workspace.resolve("backup.sqlite"))
          .update("UPDATE personal_documents SET source_kind='external_reference' WHERE id='legacy'");
      var modified = Files.getLastModifiedTime(path);
      bytes[bytes.length - 1] ^= 1;
      Files.write(path, bytes);
      Files.setLastModifiedTime(path, modified);
      assertEquals("REVISION_CHANGED", assertThrows(Failure.class,
          () -> kb.personalApplication().execute(Operation.READ, reader, request)).code());
    }
  }

  @Test void detectsModifiedBlockEvenWhenSizeAndTimestampMatch() throws Exception {
    Path path = workspace.resolve("note.txt");
    String content = "12345".repeat(20000);
    Files.writeString(path, content, StandardCharsets.UTF_8);
    var modified = Files.getLastModifiedTime(path);
    var pages = new ManagedTextPages();
    String hash = PersonalValues.hash(content);
    pages.read(path, hash, 0, 1000);
    Files.writeString(path, content.substring(0, 80000) + "X" + content.substring(80001));
    Files.setLastModifiedTime(path, modified);
    assertEquals("REVISION_CHANGED", assertThrows(Failure.class,
        () -> pages.read(path, hash, 80000, 1000)).code());
  }
}
