package com.igormaznitsa.annotator.mcp;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.util.Optional;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class McpHttpServerTest {

  @Test
  void servesStreamableHttpSessionLifecycleAndToolCalls(@TempDir final Path tempDir)
      throws Exception {
    final Path imagePath = tempDir.resolve("sample.png");
    this.writePng(imagePath);

    final HeadlessEditorMcpHost host = new HeadlessEditorMcpHost();
    host.openFolder(tempDir);
    final EditorMcpFacade facade = new EditorMcpFacade(host);
    final McpProtocolServer protocol = new McpProtocolServer(facade, new McpToolRegistry(facade));

    try (McpHttpServer server = new McpHttpServer(protocol, 0, Optional.empty())) {
      server.start();
      final HttpClient client = HttpClient.newHttpClient();
      final URI mcpUri = URI.create(server.endpointUrl());
      final URI healthUri =
          URI.create("http://127.0.0.1:" + server.port() + McpHttpServer.HEALTH_PATH);

      final HttpResponse<String> health = client.send(
          HttpRequest.newBuilder(healthUri).GET().build(),
          HttpResponse.BodyHandlers.ofString(UTF_8));
      assertEquals(200, health.statusCode());
      assertEquals("ok",
          JsonParser.parseString(health.body()).getAsJsonObject().get("status").getAsString());

      final HttpResponse<String> getNotAllowed = client.send(
          HttpRequest.newBuilder(mcpUri).GET().build(),
          HttpResponse.BodyHandlers.ofString(UTF_8));
      assertEquals(405, getNotAllowed.statusCode());

      final HttpResponse<String> init = client.send(
          HttpRequest.newBuilder(mcpUri)
              .header("Content-Type", "application/json")
              .POST(HttpRequest.BodyPublishers.ofString("""
                  {
                    "jsonrpc": "2.0",
                    "id": 1,
                    "method": "initialize",
                    "params": { "protocolVersion": "2025-06-18" }
                  }
                  """, UTF_8))
              .build(),
          HttpResponse.BodyHandlers.ofString(UTF_8));
      assertEquals(200, init.statusCode());
      final String sessionId = init.headers().firstValue("Mcp-Session-Id").orElseThrow();
      assertFalse(sessionId.isBlank());

      final HttpResponse<String> initialized = client.send(
          HttpRequest.newBuilder(mcpUri)
              .header("Content-Type", "application/json")
              .header("Mcp-Session-Id", sessionId)
              .POST(HttpRequest.BodyPublishers.ofString(
                  "{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}", UTF_8))
              .build(),
          HttpResponse.BodyHandlers.ofString(UTF_8));
      assertEquals(202, initialized.statusCode());

      final HttpResponse<String> openResp = client.send(
          HttpRequest.newBuilder(mcpUri)
              .header("Content-Type", "application/json")
              .header("Mcp-Session-Id", sessionId)
              .POST(HttpRequest.BodyPublishers.ofString("""
                  {
                    "jsonrpc": "2.0",
                    "id": 2,
                    "method": "tools/call",
                    "params": { "name": "open_image", "arguments": { "path": "sample.png" } }
                  }
                  """, UTF_8))
              .build(),
          HttpResponse.BodyHandlers.ofString(UTF_8));
      assertEquals(200, openResp.statusCode());
      final JsonObject openResult = JsonParser.parseString(openResp.body()).getAsJsonObject()
          .getAsJsonObject("result");
      assertFalse(openResult.get("isError").getAsBoolean());

      final HttpResponse<String> addResp = client.send(
          HttpRequest.newBuilder(mcpUri)
              .header("Content-Type", "application/json")
              .header("Mcp-Session-Id", sessionId)
              .POST(HttpRequest.BodyPublishers.ofString("""
                  {
                    "jsonrpc": "2.0",
                    "id": 3,
                    "method": "tools/call",
                    "params": {
                      "name": "add_zone",
                      "arguments": {
                        "className": "item",
                        "type": "rectangle",
                        "coords": { "x": 0.1, "y": 0.1, "width": 0.4, "height": 0.4 }
                      }
                    }
                  }
                  """, UTF_8))
              .build(),
          HttpResponse.BodyHandlers.ofString(UTF_8));
      assertEquals(200, addResp.statusCode());
      assertFalse(JsonParser.parseString(addResp.body()).getAsJsonObject()
          .getAsJsonObject("result").get("isError").getAsBoolean());

      final HttpResponse<String> terminated = client.send(
          HttpRequest.newBuilder(mcpUri)
              .header("Mcp-Session-Id", sessionId)
              .DELETE()
              .build(),
          HttpResponse.BodyHandlers.ofString(UTF_8));
      assertEquals(204, terminated.statusCode());

      final HttpResponse<String> expiredSession = client.send(
          HttpRequest.newBuilder(mcpUri)
              .header("Content-Type", "application/json")
              .header("Mcp-Session-Id", sessionId)
              .POST(HttpRequest.BodyPublishers.ofString(
                  "{\"jsonrpc\":\"2.0\",\"id\":4,\"method\":\"ping\"}", UTF_8))
              .build(),
          HttpResponse.BodyHandlers.ofString(UTF_8));
      assertEquals(404, expiredSession.statusCode());
    }
  }

  @Test
  void enforcesBearerTokenAndRejectsNonLoopbackOrigin() throws Exception {
    final HeadlessEditorMcpHost host = new HeadlessEditorMcpHost();
    final EditorMcpFacade facade = new EditorMcpFacade(host);
    final McpProtocolServer protocol = new McpProtocolServer(facade, new McpToolRegistry(facade));

    try (McpHttpServer server = new McpHttpServer(protocol, 0, Optional.of("secret-token"))) {
      server.start();
      final HttpClient client = HttpClient.newHttpClient();
      final URI mcpUri = URI.create(server.endpointUrl());

      final HttpResponse<String> unauth = client.send(
          HttpRequest.newBuilder(mcpUri)
              .header("Content-Type", "application/json")
              .POST(HttpRequest.BodyPublishers.ofString(
                  "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"ping\"}", UTF_8))
              .build(),
          HttpResponse.BodyHandlers.ofString(UTF_8));
      assertEquals(401, unauth.statusCode());

      final HttpResponse<String> badOrigin = client.send(
          HttpRequest.newBuilder(mcpUri)
              .header("Content-Type", "application/json")
              .header("Authorization", "Bearer secret-token")
              .header("Origin", "https://evil.example.com")
              .POST(HttpRequest.BodyPublishers.ofString(
                  "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"ping\"}", UTF_8))
              .build(),
          HttpResponse.BodyHandlers.ofString(UTF_8));
      assertEquals(403, badOrigin.statusCode());

      final HttpResponse<String> ok = client.send(
          HttpRequest.newBuilder(mcpUri)
              .header("Content-Type", "application/json")
              .header("Authorization", "Bearer secret-token")
              .header("Origin", "http://127.0.0.1:5173")
              .POST(HttpRequest.BodyPublishers.ofString(
                  "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"ping\"}", UTF_8))
              .build(),
          HttpResponse.BodyHandlers.ofString(UTF_8));
      assertEquals(200, ok.statusCode());
      assertTrue(JsonParser.parseString(ok.body()).getAsJsonObject().has("result"));
    }
  }

  private void writePng(final Path path) throws IOException {
    final BufferedImage image = new BufferedImage(64, 64, BufferedImage.TYPE_INT_RGB);
    final Graphics2D g2 = image.createGraphics();
    try {
      g2.setColor(Color.GRAY);
      g2.fillRect(0, 0, 64, 64);
    } finally {
      g2.dispose();
    }
    ImageIO.write(image, "png", path.toFile());
  }
}
