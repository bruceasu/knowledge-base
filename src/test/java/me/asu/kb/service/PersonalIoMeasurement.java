package me.asu.kb.service;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.management.ManagementFactory;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import jdk.jfr.Recording;
import jdk.jfr.consumer.RecordingFile;
import me.asu.kb.llm.EchoLlmClient;
import me.asu.kb.runtime.PersonalKnowledgeApplication;
import me.asu.kb.runtime.PersonalKnowledgeApplication.Caller;
import me.asu.kb.runtime.PersonalKnowledgeApplication.Operation;
import me.asu.kb.runtime.PersonalKnowledgeSettings;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.font.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Opt-in offline benchmark. Fixture creation and worker startup are outside the measurements. */
class PersonalIoMeasurement {
  @TempDir Path workspace;
  final Caller browser = new Caller("browser", Set.of("knowledge:read"), Set.of("*"));

  private KnowledgeBase open() throws Exception {
    var kb = new KnowledgeBase(workspace, new EchoLlmClient());
    kb.initializePersonalService(new PersonalKnowledgeSettings(true, "127.0.0.1",
        URI.create("https://fixture.invalid"), null, null, 0));
    return kb;
  }

  @Test void threePages() throws Exception {
    Path path = Files.createDirectories(workspace.resolve(".kb/personal/text")).resolve("fixture.txt");
    byte[] block = "0123456789".repeat(1000).getBytes(java.nio.charset.StandardCharsets.UTF_8);
    var digest = MessageDigest.getInstance("SHA-256");
    try (var stream = Files.newOutputStream(path)) {
      for (int i = 0; i < 1000; i++) { stream.write(block); digest.update(block); }
    }
    String hash = HexFormat.of().formatHex(digest.digest());
    try (var repo = new KnowledgeRepository(Files.createDirectories(workspace.resolve("data")).resolve("kb.sqlite"))) {
      var catalog = repo.initializePersonalCatalog(workspace.resolve("backup.sqlite"));
      long id = repo.upsertDocument(path.getParent().toString(), path.toString(), "txt", "UTF-8", hash);
      catalog.update("INSERT INTO personal_documents(id,document_id,collection_id,format,source_kind,extraction_state,created_at,updated_at) VALUES('fixture',?,'default','text','import','ready','t','t')", id);
    }
    try (var kb = open(); var recording = new Recording()) {
      var app = kb.personalApplication();
      recording.enable("jdk.FileRead").withThreshold(Duration.ZERO).withoutStackTrace();
      recording.start();
      var pools = ManagementFactory.getMemoryPoolMXBeans().stream()
          .filter(p -> p.getType() == java.lang.management.MemoryType.HEAP).toList();
      System.gc();
      pools.forEach(p -> p.resetPeakUsage());
      long used = pools.stream().mapToLong(p -> p.getUsage().getUsed()).sum();
      Map<String,Object> request = new HashMap<>(Map.of("documentId","fixture","revision","rev_1_" + hash,"maxChars",12000));
      long start = System.nanoTime();
      for (int i = 0; i < 3; i++) {
        var page = app.execute(Operation.READ, browser, request).data();
        assertEquals("0123456789".repeat(1200), page.get("content"));
        request.put("cursor", page.get("nextCursor"));
      }
      long elapsed = System.nanoTime() - start;
      long peak = pools.stream().mapToLong(p -> p.getPeakUsage().getUsed()).sum() - used;
      recording.stop();
      Path jfr = workspace.resolve("reads.jfr");
      recording.dump(jfr);
      long bytes = RecordingFile.readAllEvents(jfr).stream()
          .filter(e -> e.getEventType().getName().equals("jdk.FileRead") && path.toString().equals(e.getString("path")))
          .mapToLong(e -> e.getLong("bytesRead")).sum();
      assertTrue(bytes >= Files.size(path), "missing JFR file reads: " + bytes);
      System.out.printf(Locale.ROOT, "threePages fileBytes=%d heapPoolPeakDeltaMiB=%.1f elapsedMs=%.1f%n", bytes, peak / 1048576.0, elapsed / 1e6);
    }
  }

  @Test void searchDuringPdf() throws Exception {
    Path pdf = writePdf();
    var pool = Executors.newFixedThreadPool(20);
    try (var kb = open()) {
      var app = kb.personalApplication();
      Path seed = Files.writeString(workspace.resolve("fixture.txt"), "quartzneedle");
      kb.ingest(seed);
      search(app);
      burst(app, pool, "idle");
      Object importId;
      try (var in = Files.newInputStream(pdf)) { importId = app.upload(browser, "sample.pdf", in).data().get("id"); }
      awaitExtraction();
      burst(app, pool, "extract");
      assertEquals("ready", awaitImport(app, importId).get("state"));
    } finally { pool.shutdownNow(); }
  }

  private Path writePdf() throws Exception {
    Path pdf = workspace.resolve("sample.pdf");
    try (var doc = new PDDocument()) {
      var font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
      for (int i = 0; i < 180; i++) {
        var page = new PDPage();
        doc.addPage(page);
        try (var out = new PDPageContentStream(doc, page)) {
          out.beginText(); out.setFont(font, 10); out.setLeading(12); out.newLineAtOffset(40, 740);
          for (int j = 0; j < 40; j++) { out.showText("Data on page " + i + " line " + j); out.newLine(); }
          out.endText();
        }
      }
      doc.save(pdf.toFile());
    }
    return pdf;
  }

  private static void awaitExtraction() throws Exception {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
    boolean extracting = false;
    while (!extracting && System.nanoTime() < deadline) {
      extracting = Thread.getAllStackTraces().entrySet().stream()
          .anyMatch(entry -> entry.getKey().getName().equals("personal-import-worker")
              && Arrays.stream(entry.getValue()).anyMatch(frame -> frame.getClassName().endsWith("OfficeTextExtractor")));
      if (!extracting) Thread.sleep(2);
    }
    assertTrue(extracting);
  }

  private Map<?,?> awaitImport(PersonalKnowledgeApplication app, Object id) throws Exception {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
    while (System.nanoTime() < deadline) {
      var imports = (List<?>) app.execute(Operation.LIST_IMPORTS, browser, Map.of()).data().get("items");
      var row = imports.stream().map(Map.class::cast).filter(item -> id.equals(item.get("id"))).findFirst().orElseThrow();
      if (!"pending".equals(row.get("state"))) return row;
      Thread.sleep(10);
    }
    throw new AssertionError("import stayed pending");
  }

  @Test void shutdownRecoversPendingImportAndDeletionWinsOverRetry() throws Exception {
    Path pdf = writePdf();
    Object importId;
    String documentId;
    try (var kb = open(); var in = Files.newInputStream(pdf)) {
      var receipt = kb.personalApplication().upload(browser, "sample.pdf", in).data();
      importId = receipt.get("id");
      documentId = (String) receipt.get("documentId");
      awaitExtraction();
    }
    try (var kb = open(); var repo = new KnowledgeRepository(workspace.resolve("data/kb.sqlite"))) {
      var app = kb.personalApplication();
      var catalog = repo.initializePersonalCatalog(workspace.resolve("backup.sqlite"));
      assertEquals("pending", catalog.query("SELECT state FROM personal_imports WHERE id=?", importId).get(0).get("state"));
      var recovered = awaitImport(app, importId);
      assertEquals(1, ((List<?>) app.execute(Operation.LIST_IMPORTS, browser, Map.of()).data().get("items")).size());
      assertEquals("ready", recovered.get("state"));
      assertEquals(documentId, recovered.get("documentId"));
      long id = ((Number) catalog.query("SELECT document_id FROM personal_documents WHERE id=?", documentId)
          .get(0).get("document_id")).longValue();
      // Create a retryable fixture without introducing an actual index failure.
      catalog.update("UPDATE personal_imports SET state='partial' WHERE id=?", importId);
      app.execute(Operation.RETRY_IMPORT, browser, Map.of("id",importId));
      awaitExtraction();
      synchronized (kb) {
        kb.deleteDocument(id);
      }
      // The single worker must pass its commit check before it can process this next upload.
      var probe = app.upload(browser, "probe.bin", java.io.InputStream.nullInputStream()).data();
      assertEquals("unsupported", awaitImport(app, probe.get("id")).get("state"));
      var deleted = awaitImport(app, importId);
      assertEquals("failed", deleted.get("state"));
      assertEquals("DOCUMENT_DELETED", deleted.get("error"));
      assertFalse(Files.exists(workspace.resolve(".kb/personal/text/" + documentId + ".txt")));
      assertTrue(kb.search("Data", 1).isEmpty());
    }
  }

  private void search(PersonalKnowledgeApplication app) throws Exception {
    var result = app.execute(Operation.SEARCH, browser, Map.of("query","quartzneedle"));
    assertEquals(1, ((List<?>) result.data().get("items")).size());
  }

  private void burst(PersonalKnowledgeApplication app, ExecutorService pool, String label) throws Exception {
    var ready = new CountDownLatch(20);
    var go = new CountDownLatch(1);
    var bean = ManagementFactory.getThreadMXBean();
    bean.setThreadContentionMonitoringEnabled(true);
    List<Future<long[]>> calls = new ArrayList<>();
    for (int i = 0; i < 20; i++) calls.add(pool.submit(() -> {
      ready.countDown(); go.await();
      long tid = Thread.currentThread().getId();
      long blocked = bean.getThreadInfo(tid).getBlockedTime();
      long start = System.nanoTime();
      search(app);
      return new long[]{System.nanoTime() - start, bean.getThreadInfo(tid).getBlockedTime() - blocked};
    }));
    assertTrue(ready.await(5, TimeUnit.SECONDS));
    go.countDown();
    List<long[]> samples = new ArrayList<>();
    for (var call : calls) samples.add(call.get(30, TimeUnit.SECONDS));
    var latency = samples.stream().mapToLong(v -> v[0]).sorted().toArray();
    var blocked = samples.stream().mapToLong(v -> v[1]).sorted().toArray();
    System.out.printf(Locale.ROOT, "%s n=20 p95Ms=%.1f p95MonitorBlockedMs=%d%n", label, latency[18] / 1e6, blocked[18]);
  }
}
