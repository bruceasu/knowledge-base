package me.asu.kb.service;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import me.asu.kb.search.SearchHit;

final class HybridAskRanking {
  private static final Pattern IDENTIFIER = Pattern.compile(
      "\\b[A-Z][A-Z0-9_]*-\\d+\\b|(?:[\\w.-]+[/\\\\])+[\\w.-]+|\\b(?:[a-z_]\\w*\\.)+[A-Z]\\w*\\b");
  private static final int OFFSET = 20;

  private HybridAskRanking() {}

  static List<SearchHit> merge(String question, List<SearchHit> lexical, List<SearchHit> semantic, int limit) {
    if (semantic.isEmpty()) return lexical.stream().limit(limit).toList();
    double semanticWeight = IDENTIFIER.matcher(question).find() ? 0.25 : 0.60;
    return fuse(lexical, semantic, semanticWeight, limit);
  }

  static List<SearchHit> mergeQueries(List<SearchHit> original, List<SearchHit> rewritten, int limit) {
    return fuse(original, rewritten, 0.5, limit);
  }

  private static List<SearchHit> fuse(List<SearchHit> first, List<SearchHit> second,
      double secondWeight, int limit) {
    if (second.isEmpty()) return first.stream().limit(limit).toList();
    Map<Long, Double> scores = new HashMap<>();
    Map<Long, SearchHit> chunks = new HashMap<>();
    addRanks(first, 1 - secondWeight, scores, chunks);
    addRanks(second, secondWeight, scores, chunks);
    return chunks.values().stream()
        .sorted(Comparator.<SearchHit>comparingDouble(hit -> scores.get(hit.chunkId())).reversed()
            .thenComparingLong(SearchHit::chunkId))
        .limit(limit).toList();
  }

  private static void addRanks(List<SearchHit> hits, double weight, Map<Long, Double> scores,
      Map<Long, SearchHit> chunks) {
    for (int i = 0; i < hits.size(); i++) {
      SearchHit hit = hits.get(i);
      chunks.putIfAbsent(hit.chunkId(), hit);
      scores.merge(hit.chunkId(), weight / (OFFSET + 1.0 + i), Double::sum);
    }
  }
}
