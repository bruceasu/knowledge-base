package me.asu.kb.embedding;

import static org.junit.jupiter.api.Assertions.*;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;
import me.asu.json.OKJSON;
import org.junit.jupiter.api.Test;

class OpenAiEmbeddingClientTest {
  @Test
  void usesAnIndependentEmbeddingRequestAndRejectsMalformedVectors() throws Exception {
    var request = new AtomicReference<String>();
    var auth = new AtomicReference<String>();
    var vector = new AtomicReference<>("[0.5,-0.5]");
    var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext("/v1/embeddings", exchange -> {
      request.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
      auth.set(exchange.getRequestHeaders().getFirst("Authorization"));
      byte[] body = ("{\"data\":[{\"index\":0,\"object\":\"embedding\",\"embedding\":"
          + vector.get() + "}],\"model\":\"multilingual\",\"object\":\"list\"}").getBytes(StandardCharsets.UTF_8);
      exchange.getResponseHeaders().set("Content-Type", "application/json");
      exchange.sendResponseHeaders(200, body.length);
      try (var out = exchange.getResponseBody()) { out.write(body); }
    });
    server.start();
    String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1/embeddings";
    try (var client = new OpenAiEmbeddingClient(url, "vector-test", "multilingual")) {
      var result = client.embed("年假\nannual leave");
      assertArrayEquals(new float[] {0.5f, -0.5f}, result.values());
      assertEquals("multilingual", result.model());
      var payload = OKJSON.toMap(request.get(), OKJSON.OPTIONS_STRICT_POLICY);
      assertEquals("年假\nannual leave", payload.get("input"));
      assertEquals("multilingual", payload.get("model"));
      assertEquals("float", payload.get("encoding_format"));
      assertEquals("Bearer vector-test", auth.get());
      for (String invalid : new String[] {"[]", "[0,0]", "[null]", "\"private\""}) {
        vector.set(invalid);
        var error = assertThrows(IllegalStateException.class, () -> client.embed("private"), "invalid vector " + invalid);
        assertFalse(error.toString().contains("private"));
      }
    } finally {
      server.stop(0);
    }
  }
}
