package com.igormaznitsa.annotator.mcp;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Base64;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class McpProtocolServerTest {

  private static void writeSolidPng(
      final Path path,
      final int width,
      final int height,
      final Color color) throws IOException {
    final BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
    final Graphics2D g2 = image.createGraphics();
    try {
      g2.setColor(color);
      g2.fillRect(0, 0, width, height);
    } finally {
      g2.dispose();
    }
    ImageIO.write(image, "png", path.toFile());
  }

  @Test
  void handlesInitializeNotificationsPingToolsAndResources(@TempDir final Path tempDir)
      throws IOException {
    final Path imagePath = tempDir.resolve("sample.png");
    writeSolidPng(imagePath, 64, 48, new Color(10, 120, 220));

    final HeadlessEditorMcpHost host = new HeadlessEditorMcpHost();
    host.openFolder(tempDir);
    host.openImage(imagePath);

    final EditorMcpFacade facade = new EditorMcpFacade(host);
    final McpToolRegistry registry = new McpToolRegistry(facade);
    final McpProtocolServer server = new McpProtocolServer(facade, registry);

    final JsonObject initReply = JsonParser.parseString(server.handleRawMessage("""
        {
          "jsonrpc": "2.0",
          "id": 1,
          "method": "initialize",
          "params": { "protocolVersion": "2025-03-26" }
        }
        """).orElseThrow()).getAsJsonObject();
    assertEquals("2025-03-26",
        initReply.getAsJsonObject("result").get("protocolVersion").getAsString());
    assertEquals("iam-image-annotator",
        initReply.getAsJsonObject("result").getAsJsonObject("serverInfo").get("name")
            .getAsString());

    assertTrue(server.handleRawMessage("""
        { "jsonrpc": "2.0", "method": "notifications/initialized" }
        """).isEmpty());

    final JsonObject pingReply = JsonParser.parseString(server.handleRawMessage("""
        { "jsonrpc": "2.0", "id": "p-1", "method": "ping" }
        """).orElseThrow()).getAsJsonObject();
    assertEquals("p-1", pingReply.get("id").getAsString());
    assertTrue(pingReply.has("result"));

    final JsonObject listReply = JsonParser.parseString(server.handleRawMessage("""
        { "jsonrpc": "2.0", "id": 2, "method": "tools/list" }
        """).orElseThrow()).getAsJsonObject();
    final JsonArray tools = listReply.getAsJsonObject("result").getAsJsonArray("tools");
    assertTrue(tools.size() >= 30);

    final JsonObject resourcesReply = JsonParser.parseString(server.handleRawMessage("""
        { "jsonrpc": "2.0", "id": 3, "method": "resources/list" }
        """).orElseThrow()).getAsJsonObject();
    assertEquals(3, resourcesReply.getAsJsonObject("result").getAsJsonArray("resources").size());

    final JsonObject imageResourceReply = JsonParser.parseString(server.handleRawMessage("""
        {
          "jsonrpc": "2.0",
          "id": 4,
          "method": "resources/read",
          "params": { "uri": "annotator://focused/image.png" }
        }
        """).orElseThrow()).getAsJsonObject();
    final String blob = imageResourceReply.getAsJsonObject("result")
        .getAsJsonArray("contents").get(0).getAsJsonObject().get("blob").getAsString();
    final BufferedImage decoded =
        ImageIO.read(new ByteArrayInputStream(Base64.getDecoder().decode(blob)));
    assertEquals(64, decoded.getWidth());
    assertEquals(48, decoded.getHeight());

    final JsonObject parseError = JsonParser.parseString(
        server.handleRawMessage("{not valid json").orElseThrow()).getAsJsonObject();
    assertTrue(parseError.has("id") && parseError.get("id").isJsonNull());
    assertEquals(-32700, parseError.getAsJsonObject("error").get("code").getAsInt());

    final JsonObject unknownMethod = JsonParser.parseString(server.handleRawMessage("""
        { "jsonrpc": "2.0", "id": 5, "method": "nonexistent/method" }
        """).orElseThrow()).getAsJsonObject();
    assertEquals(-32601, unknownMethod.getAsJsonObject("error").get("code").getAsInt());

    final JsonObject unknownTool = JsonParser.parseString(server.handleRawMessage("""
        { "jsonrpc": "2.0", "id": 6, "method": "tools/call", "params": { "name": "no_such_tool" } }
        """).orElseThrow()).getAsJsonObject();
    assertEquals(-32602, unknownTool.getAsJsonObject("error").get("code").getAsInt());
  }

  @Test
  void servesFullStdioSessionAndReturnsToolErrorsGracefully() throws IOException {
    final HeadlessEditorMcpHost host = new HeadlessEditorMcpHost();
    final EditorMcpFacade facade = new EditorMcpFacade(host);
    final McpProtocolServer server = new McpProtocolServer(facade, new McpToolRegistry(facade));

    final String wireInput = String.join("\n",
        "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\",\"params\":{\"protocolVersion\":\"2025-06-18\"}}",
        "{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}",
        "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/call\",\"params\":{\"name\":\"get_zones\",\"arguments\":{}}}",
        "{\"jsonrpc\":\"2.0\",\"id\":3,\"method\":\"tools/call\",\"params\":{\"name\":\"get_workspace_state\",\"arguments\":{}}}")
        + "\n";

    final ByteArrayOutputStream wireOutput = new ByteArrayOutputStream();
    final McpStdioTransport transport = new McpStdioTransport(
        new ByteArrayInputStream(wireInput.getBytes(UTF_8)), wireOutput);

    server.serve(transport);

    final String[] lines = wireOutput.toString(UTF_8).strip().split("\\R");
    assertEquals(3, lines.length);

    final JsonObject errCall = JsonParser.parseString(lines[1]).getAsJsonObject()
        .getAsJsonObject("result");
    assertTrue(errCall.get("isError").getAsBoolean());

    final JsonObject okCall = JsonParser.parseString(lines[2]).getAsJsonObject()
        .getAsJsonObject("result");
    assertFalse(okCall.get("isError").getAsBoolean());
    final JsonObject state = JsonParser.parseString(
            okCall.getAsJsonArray("content").get(0).getAsJsonObject().get("text").getAsString())
        .getAsJsonObject();
    assertTrue(state.get("headless").getAsBoolean());
    assertTrue(state.get("openedFolder").isJsonNull());
  }
}
