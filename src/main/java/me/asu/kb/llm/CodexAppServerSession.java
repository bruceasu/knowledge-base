package me.asu.kb.llm;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Writer;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Minimal app-server JSONL protocol. No server-side commands or approval requests are accepted. */
final class CodexAppServerSession {
  // app-server regularly emits empty objects and nullable nested fields.
  private static final ObjectMapper JSON = new ObjectMapper().enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
  private final BufferedReader input;
  private final Writer output;

  CodexAppServerSession(BufferedReader input, Writer output) {
    this.input = input;
    this.output = output;
  }

  String generate(String model, String prompt) throws IOException {
    request(1, "initialize", Map.of("clientInfo",
        Map.of("name", "knowledge_base", "title", "Knowledge Base", "version", "1.0")));
    send(Map.of("method", "initialized", "params", Map.of()));
    var params = new LinkedHashMap<String, Object>();
    params.put("ephemeral", true);
    params.put("sandbox", "read-only");
    params.put("approvalPolicy", "never");
    params.put("developerInstructions", "Respond to the supplied text only. Do not use tools or read files.");
    params.put("config", Map.of(
        "web_search", "disabled", "project_doc_max_bytes", 0, "mcp_servers", Map.of(),
        "features", Map.of("shell_tool", false, "multi_agent", false, "apps", false, "hooks", false)));
    if (model != null && !model.isBlank()) params.put("model", model);
    String thread = id(request(2, "thread/start", params).get("thread"));
    String turn = id(request(3, "turn/start", Map.of(
        "threadId", thread,
        "sandboxPolicy", Map.of("type", "readOnly", "networkAccess", false,
            "access", Map.of("type", "restricted", "includePlatformDefaults", false, "readableRoots", List.of())),
        "input", List.of(Map.of("type", "text", "text", prompt)))).get("turn"));
    String answer = null;
    while (true) {
      var event = receive();
      if (!(event.get("params") instanceof Map<?, ?> data) || !thread.equals(data.get("threadId"))) continue;
      if ("item/completed".equals(event.get("method")) && turn.equals(data.get("turnId"))
          && data.get("item") instanceof Map<?, ?> item && "agentMessage".equals(item.get("type"))
          && (item.get("phase") == null || "final_answer".equals(item.get("phase")))
          && item.get("text") instanceof String text) {
        answer = text;
      }
      if ("turn/completed".equals(event.get("method")) && data.get("turn") instanceof Map<?, ?> done
          && turn.equals(done.get("id"))) {
        if ("completed".equals(done.get("status")) && answer != null && !answer.isBlank()) return answer;
        throw new IOException("No completed Codex answer");
      }
    }
  }

  private Map<?, ?> request(int id, String method, Map<String, ?> params) throws IOException {
    send(Map.of("id", id, "method", method, "params", params));
    while (true) {
      var message = receive();
      if (!(message.get("id") instanceof Number responseId) || responseId.longValue() != id) continue;
      if (message.containsKey("error") || !(message.get("result") instanceof Map<?, ?> result)) {
        throw new IOException("Invalid response for " + method);
      }
      return result;
    }
  }

  private void send(Map<String, ?> message) throws IOException {
    output.write(JSON.writeValueAsString(message));
    output.write('\n');
    output.flush();
  }

  private Map<?, ?> receive() throws IOException {
    StringBuilder line = new StringBuilder();
    for (int c; (c = input.read()) != '\n'; ) {
      if (c < 0 || line.length() >= 4_194_304) throw new IOException("Invalid app-server frame");
      line.append((char) c);
    }
    Map<?, ?> message = JSON.readValue(line.toString(), Map.class);
    if (message == null || (message.containsKey("method") && message.containsKey("id"))) {
      throw new IOException("Unexpected app-server request");
    }
    return message;
  }

  private static String id(Object value) throws IOException {
    if (value instanceof Map<?, ?> object && object.get("id") instanceof String id && !id.isBlank()) return id;
    throw new IOException("Missing app-server id");
  }
}
