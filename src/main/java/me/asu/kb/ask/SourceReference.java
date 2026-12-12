package me.asu.kb.ask;

import java.util.List;

public record SourceReference(
    long documentId,
    String path,
    String title,
    int chunkNo,
    String snippet,
    List<String> tags,
    String citationId,
    String revision,
    int startLine,
    int endLine,
    String kind) {

  public SourceReference(long documentId, String path, String title, int chunkNo, String snippet, List<String> tags) {
    this(documentId, path, title, chunkNo, snippet, tags, null, null, 0, 0, "source");
  }

  /** Preserves source compatibility for callers that do not yet have a document identity. */
  public SourceReference(String path, String title, int chunkNo, String snippet, List<String> tags) {
    this(0L, path, title, chunkNo, snippet, tags);
  }
}
