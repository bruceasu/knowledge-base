package me.asu.kb.service;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import me.asu.kb.runtime.PersonalKnowledgeApplication.Failure;

/** Sparse index for UTF-8 files written by the personal service. Access under the KB monitor. */
final class ManagedTextPages {
  private static final int BLOCK = 64 * 1024;
  static final int MAX_BYTES = 100_000_000;
  record Page(String content, boolean truncated) {}
  private record Stamp(long size, FileTime modified, FileTime created, Object fileKey) {}
  private record Block(long position, int length, int startChar, byte[] digest) {}
  private record Index(String hash, Stamp stamp, List<Block> blocks, int chars) {}
  private final LinkedHashMap<Path, Index> recent = new LinkedHashMap<>(8, 0.75f, true);

  Page read(Path path, String hash, int offset, int maximum) throws Exception {
    Stamp before = stamp(path);
    if (before.size() > MAX_BYTES) throw new Failure(422, "UNSUPPORTED_CONTENT");
    Index index = recent.get(path);
    var digest = MessageDigest.getInstance("SHA-256");
    try (var channel = FileChannel.open(path)) {
      if (index == null || !index.hash().equals(hash) || !index.stamp().equals(before)) {
        index = build(channel, hash, before, digest);
      }
      if (offset > index.chars()) throw PersonalValues.invalid();
      int end = Math.min(index.chars(), offset + maximum);
      StringBuilder page = new StringBuilder();
      for (int i = 0; i < index.blocks().size(); i++) {
        Block block = index.blocks().get(i);
        if (block.startChar() >= end) break;
        int next = i + 1 < index.blocks().size() ? index.blocks().get(i + 1).startChar() : index.chars();
        if (next <= offset) continue;
        channel.position(block.position());
        byte[] bytes = new byte[block.length()];
        var buffer = ByteBuffer.wrap(bytes);
        while (buffer.hasRemaining()) {
          if (channel.read(buffer) < 0) throw changed();
        }
        if (!MessageDigest.isEqual(block.digest(), digest.digest(bytes))) throw changed();
        int skip = bomLength(bytes, block.position());
        String part = new String(bytes, skip, bytes.length - skip, StandardCharsets.UTF_8);
        int from = Math.max(offset, block.startChar()) - block.startChar();
        int until = Math.min(end, next) - block.startChar();
        page.append(part, part.offsetByCodePoints(0, from), part.offsetByCodePoints(0, until));
      }
      if (!before.equals(stamp(path))) throw changed();
      recent.put(path, index);
      if (recent.size() > 8) recent.remove(recent.keySet().iterator().next());
      return new Page(page.toString(), end < index.chars());
    }
  }

  private static Index build(FileChannel channel, String hash, Stamp stamp, MessageDigest blockDigest)
      throws Exception {
    var whole = MessageDigest.getInstance("SHA-256");
    var blocks = new ArrayList<Block>();
    byte[] bytes = new byte[BLOCK + 3];
    var decoder = StandardCharsets.UTF_8.newDecoder();
    var decoded = java.nio.CharBuffer.allocate(bytes.length);
    int chars = 0;
    long position = 0;
    // Start each block on a UTF-8 character boundary so existing character-offset cursors can seek.
    while (position < stamp.size()) {
      if (Thread.currentThread().isInterrupted()) throw new Failure(503, "UNAVAILABLE");
      int requested = (int) Math.min(bytes.length, stamp.size() - position);
      var buffer = ByteBuffer.wrap(bytes, 0, requested);
      channel.position(position);
      while (buffer.hasRemaining()) {
        if (channel.read(buffer) < 0) throw changed();
      }
      int length = Math.min(BLOCK, requested);
      while (length < requested && (bytes[length] & 0xc0) == 0x80) length++;
      whole.update(bytes, 0, length);
      blockDigest.update(bytes, 0, length);
      blocks.add(new Block(position, length, chars, blockDigest.digest()));
      int skip = bomLength(bytes, position);
      var input = ByteBuffer.wrap(bytes, skip, length - skip);
      decoded.clear();
      var status = decoder.reset().decode(input, decoded, true);
      if (status.isError()) status.throwException();
      decoded.flip();
      chars += Character.codePointCount(decoded, 0, decoded.remaining());
      position += length;
    }
    if (channel.size() != stamp.size() || !HexFormat.of().formatHex(whole.digest()).equals(hash)) throw changed();
    return new Index(hash, stamp, blocks, chars);
  }

  private static int bomLength(byte[] bytes, long position) {
    return position == 0 && bytes.length >= 3 && bytes[0] == (byte) 0xef
        && bytes[1] == (byte) 0xbb && bytes[2] == (byte) 0xbf ? 3 : 0;
  }

  private static Stamp stamp(Path path) throws IOException {
    var attributes = Files.readAttributes(path, BasicFileAttributes.class);
    return new Stamp(attributes.size(), attributes.lastModifiedTime(), attributes.creationTime(), attributes.fileKey());
  }

  private static Failure changed() { return new Failure(409, "REVISION_CHANGED"); }
}
