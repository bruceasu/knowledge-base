package me.asu.kb.search;

import java.util.LinkedHashSet;
import java.util.regex.Pattern;
import org.apache.lucene.search.BooleanClause;
import org.apache.lucene.search.BooleanQuery;
import org.apache.lucene.search.PhraseQuery;
import org.apache.lucene.search.Query;

/** Filters isolated Han matches in queries without kana, Latin letters or digits. */
public final class HanPhraseFilter {
  private static final Pattern OTHER_QUERY_TERMS =
      Pattern.compile("[\\p{IsLatin}\\p{Nd}\\p{IsHiragana}\\p{IsKatakana}]");
  private static final Pattern HAN_PAIR = Pattern.compile("(?=(\\p{IsHan})(\\p{IsHan}))");

  private HanPhraseFilter() {}

  public static Query apply(String text, Query lexical, String... fields) {
    if (OTHER_QUERY_TERMS.matcher(text).find()) return lexical;

    var pairs = HAN_PAIR.matcher(text);
    var phrases = new LinkedHashSet<Phrase>();
    while (phrases.size() < 64 && pairs.find()) {
      phrases.add(new Phrase(pairs.group(1), pairs.group(2)));
    }
    if (phrases.isEmpty()) return lexical;

    var adjacent = new BooleanQuery.Builder();
    for (var phrase : phrases) {
      for (String field : fields) {
        adjacent.add(new PhraseQuery(field, phrase.first(), phrase.second()), BooleanClause.Occur.SHOULD);
      }
    }
    return new BooleanQuery.Builder()
        .add(lexical, BooleanClause.Occur.MUST)
        .add(adjacent.build(), BooleanClause.Occur.FILTER)
        .build();
  }

  private record Phrase(String first, String second) {}
}
