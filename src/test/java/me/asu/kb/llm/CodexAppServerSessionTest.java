package me.asu.kb.llm;

import static org.junit.jupiter.api.Assertions.*;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.util.Map;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

class CodexAppServerSessionTest {
  private static final String START = """
      {"id":1,"result":{"userAgent":"test"}}
      {"method":"thread/started","params":{}}
      {"id":2,"result":{"thread":{"id":"t"}}}
      {"id":3,"result":{"turn":{"id":"u","status":"inProgress"}}}
      """;
  private static final String END = """
      {"method":"turn/completed","params":{"threadId":"t","turn":{"id":"u","status":"completed"}}}
      """;
  private final StringWriter output = new StringWriter();

  @Test
  void sendsAnEphemeralReadOnlyRequestAndIgnoresOtherTurnsAndProgress() throws Exception {
    String input = START + """
        {"method":"item/completed","params":{"threadId":"t","turnId":"u","item":{"type":"agentMessage","text":"final","phase":"final_answer"}}}
        {"method":"item/completed","params":{"threadId":"t","turnId":"u","item":{"type":"agentMessage","text":"still working","phase":"commentary"}}}
        {"method":"item/completed","params":{"threadId":"t","turnId":"past","item":{"type":"agentMessage","text":"old"}}}
        {"method":"item/completed","params":{"threadId":"other","turnId":"u","item":{"type":"agentMessage","text":"private"}}}
        """ + END;
    assertEquals("final", session(input).generate("chosen", "年假\n\"query\""));
    var json = new ObjectMapper();
    var frames = new java.util.ArrayList<Map<?, ?>>();
    for (String frame : output.toString().lines().toList()) frames.add(json.readValue(frame, Map.class));
    assertEquals(4, frames.size());
    assertEquals("initialize", frames.get(0).get("method"));
    assertEquals("initialized", frames.get(1).get("method"));
    assertFalse(frames.get(1).containsKey("id"));
    var params = (Map<?, ?>) frames.get(2).get("params");
    assertEquals("chosen", params.get("model"));
    assertEquals(true, params.get("ephemeral"));
    assertEquals("never", params.get("approvalPolicy"));
    assertEquals("read-only", params.get("sandbox"));
    assertEquals("turn/start", frames.get(3).get("method"));
    assertTrue(output.toString().contains("\\n\\\"query\\\""));
  }

  @Test
  void ignoresPartialOrFailedMessagesAndDoesNotGrantRequests() {
    assertThrows(IOException.class, () -> session(START + END).generate(null, "query"));
    assertThrows(IOException.class, () -> session(START + """
        {"method":"item/completed","params":{"threadId":"t","turnId":"u","item":{"type":"agentMessage","text":"unfinished"}}}
        """ + END.replace("\"completed\"", "\"failed\"")).generate(null, "query"));
    assertThrows(IOException.class, () -> session(START + """
        {"id":8,"method":"item/commandExecution/requestApproval","params":{}}
        """).generate(null, "query"));
    assertFalse(output.toString().contains("accept"));
    assertThrows(IOException.class, () -> session("{\"id\":1,\"error\":{\"message\":\"private\"}}\n")
        .generate(null, "query"));
  }

  private CodexAppServerSession session(String input) {
    return new CodexAppServerSession(new BufferedReader(new StringReader(input)), output);
  }
}
