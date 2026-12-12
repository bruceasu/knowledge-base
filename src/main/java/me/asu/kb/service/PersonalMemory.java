package me.asu.kb.service;

import static me.asu.kb.service.PersonalValues.*;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import me.asu.kb.runtime.PersonalKnowledgeApplication.Caller;
import me.asu.kb.runtime.PersonalKnowledgeApplication.Failure;

/** Typed notes are immutable publications. An old version remains readable by its own id. */
final class PersonalMemory {
  static final Set<String> KINDS = Set.of("source", "fact", "decision", "inference", "note");

  private PersonalMemory() {}

  static Map<String, Object> normalize(Object value) {
    var input = map(value);
    fields(input, "kind", "supersedes", "expiresAt");
    String kind = text(input, "kind", 1, 20);
    if (!KINDS.contains(kind) || kind.equals("source")) throw invalid();
    var result = new LinkedHashMap<String, Object>();
    result.put("kind", kind);
    if (input.containsKey("expiresAt")) {
      try {
        result.put("expiresAt", Instant.parse(text(input, "expiresAt", 1, 50)).toString());
      } catch (DateTimeParseException malformed) {
        throw invalid();
      }
    }
    if (input.containsKey("supersedes")) {
      var old = map(input.get("supersedes"));
      fields(old, "documentId", "revision");
      result.put("supersedes", Map.of("documentId", text(old, "documentId", 1, 100),
          "revision", text(old, "revision", 1, 200)));
    }
    return result;
  }

  static Map<String, Object> published(Map<String, Object> request, String subject) {
    var result = request.containsKey("memory") ? map(request.get("memory")) : new LinkedHashMap<String, Object>();
    result.putIfAbsent("kind", "note");
    boolean human = subject.equals("browser");
    result.put("recordedBy", human ? "human" : "agent");
    result.put("confirmed", human && Set.of("fact", "decision").contains(result.get("kind")));
    return result;
  }

  static boolean expired(Map<String, Object> memory) {
    return memory.get("expiresAt") instanceof String expiry && !Instant.parse(expiry).isAfter(Instant.now());
  }

  // Called after the idempotency lookup and again on recovery, under the service's writer lock.
  static void validate(PersonalCatalog catalog, PersonalReadService reader, Caller caller,
      Map<String, Object> request, String operationId) throws Exception {
    if (!request.containsKey("memory")) return;
    var memory = map(request.get("memory"));
    if (expired(memory)) throw new Failure(409, "MEMORY_EXPIRED");
    if (!memory.containsKey("supersedes")) return;
    if (!caller.scopes().contains("knowledge:read")) throw new Failure(403, "FORBIDDEN");
    var previous = map(memory.get("supersedes"));
    String id = (String) previous.get("documentId");
    var row = reader.row(id, caller);
    if (!"note".equals(row.get("source_kind")) || !request.get("collectionId").equals(row.get("collection_id"))) {
      throw new Failure(409, "INVALID_PREDECESSOR");
    }
    var owner = catalog.query("SELECT subject FROM personal_operations WHERE document_id=? AND state='succeeded'", id);
    if (owner.isEmpty()) throw new Failure(409, "INVALID_PREDECESSOR");
    if (!caller.subject().equals("browser") && !caller.subject().equals(owner.get(0).get("subject"))) {
      throw new Failure(403, "FORBIDDEN");
    }
    if (!catalog.query("""
        SELECT id FROM personal_operations WHERE id<>? AND state IN ('pending','succeeded')
        AND json_extract(request_json,'$.memory.supersedes.documentId')=? LIMIT 1
        """, operationId, id).isEmpty()) throw new Failure(409, "MEMORY_SUPERSEDED");
    // Also validate the backing file hash. A matching catalog revision alone is insufficient.
    reader.read(caller, Map.of("documentId", id, "revision", previous.get("revision"), "maxChars", 1000));
  }

  static boolean canCite(Map<String, Object> item) {
    var memory = map(item.get("memory"));
    return "current".equals(memory.get("status")) && !"stale".equals(item.get("freshness"))
        && !"incomplete".equals(item.get("citationState"))
        && ("source".equals(memory.get("kind")) || Boolean.TRUE.equals(memory.get("confirmed")));
  }
}
