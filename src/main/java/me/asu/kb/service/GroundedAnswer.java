package me.asu.kb.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import me.asu.kb.ask.SourceReference;

/** Resolve citations against the actual excerpts, never against model-supplied paths or summaries. */
record GroundedAnswer(String text, String status) {
  static final GroundedAnswer UNKNOWN = new GroundedAnswer("在本地知识库中未找到足够依据。", "insufficient");
  private static final GroundedAnswer CLARIFY_SCOPE =
      new GroundedAnswer("请先说明要查询的系统、文件范围或版本。", "clarification");
  private static final ObjectMapper JSON = new ObjectMapper().enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
  private static final Pattern CITATION = Pattern.compile("(?i)\\[\\s*S\\d+[^\\]]*]");

  static GroundedAnswer verify(String raw, List<SourceReference> sources) {
    if (raw == null || raw.isBlank() || raw.length() > 64_000) return UNKNOWN;
    try {
      Map<?, ?> result = JSON.readValue(raw, Map.class);
      if (result != null && result.size() == 1 && Boolean.TRUE.equals(result.get("clarifyScope"))) {
        return CLARIFY_SCOPE;
      }
      if (result == null || !(result.get("claims") instanceof List<?> claims)
          || claims.isEmpty() || claims.size() > 20) return UNKNOWN;
      List<String> answer = new ArrayList<>();
      for (Object value : claims) {
        if (!(value instanceof Map<?, ?> claim)
            || !(claim.get("text") instanceof String text) || text.isBlank() || CITATION.matcher(text).find()
            || !(claim.get("source") instanceof String id)
            || !(claim.get("quote") instanceof String quote) || quote.isBlank()) return UNKNOWN;
        var cited = sources.stream().filter(source -> id.equals(source.citationId())).findFirst();
        if (cited.isEmpty() || !cited.get().snippet().contains(quote)) return UNKNOWN;
        answer.add(text.strip() + " [" + id + "]\n「" + quote + "」");
      }
      return new GroundedAnswer(String.join("\n\n", answer), "cited");
    } catch (com.fasterxml.jackson.core.JsonProcessingException malformed) {
      return UNKNOWN;
    }
  }

  static String searchRewrite(String raw, String question) {
    if (raw == null || raw.isBlank() || raw.length() > 4096) return null;
    try {
      Map<?, ?> result = JSON.readValue(raw, Map.class);
      if (result == null || !(result.get("query") instanceof String value)) return null;
      String query = value.strip();
      if (query.length() > 256 || query.equalsIgnoreCase(question.strip())
          || query.codePoints().noneMatch(Character::isLetterOrDigit)) return null;
      return query;
    } catch (com.fasterxml.jackson.core.JsonProcessingException malformed) {
      return null;
    }
  }

  /** Retain an exact, code-point-safe slice, including a late lexical hit when possible. */
  static String excerpt(String content, String question, int maximum) {
    int length = content.codePointCount(0, content.length());
    if (length <= maximum) return content;
    String lower = content.toLowerCase(Locale.ROOT);
    int start = 0;
    for (String term : question.toLowerCase(Locale.ROOT).split("\\s+")) {
      if (term.isBlank()) continue;
      int hit = lower.indexOf(term);
      if (hit >= 0) {
        int offset = content.codePointCount(0, Math.min(hit, content.length()));
        start = Math.max(0, Math.min(offset - maximum / 3, length - maximum));
        break;
      }
    }
    return PersonalValues.slice(content, start, maximum);
  }
}
