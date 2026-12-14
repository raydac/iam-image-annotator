package com.igormaznitsa.annotator.mcp;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import org.junit.jupiter.api.Test;

final class McpStdioTransportTest {

  @Test
  void readsAndWritesNewlineDelimitedJsonMessages() throws IOException {
    final String inputPayload = "\n  {\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"ping\"} \r\n\n";
    final ByteArrayOutputStream output = new ByteArrayOutputStream();
    final McpStdioTransport transport = new McpStdioTransport(
        new ByteArrayInputStream(inputPayload.getBytes(UTF_8)), output);

    assertEquals("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"ping\"}",
        transport.readMessage().orElseThrow());
    assertTrue(transport.readMessage().isEmpty());

    transport.writeMessage("{\"jsonrpc\":\"2.0\",\"id\":1,\"result\":{}}");
    assertEquals("{\"jsonrpc\":\"2.0\",\"id\":1,\"result\":{}}\n", output.toString(UTF_8));
  }

  @Test
  void readsAndWritesContentLengthFramedMessages() throws IOException {
    final String body = "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"ping\"}";
    final byte[] bodyBytes = body.getBytes(UTF_8);
    final String framed = "Content-Length: " + bodyBytes.length + "\r\n\r\n" + body;
    final ByteArrayOutputStream output = new ByteArrayOutputStream();
    final McpStdioTransport transport = new McpStdioTransport(
        new ByteArrayInputStream(framed.getBytes(UTF_8)), output);

    assertEquals(body, transport.readMessage().orElseThrow());
    assertTrue(transport.readMessage().isEmpty());

    final String reply = "{\"jsonrpc\":\"2.0\",\"id\":2,\"result\":{}}";
    transport.writeMessage(reply);
    assertEquals(
        "Content-Length: " + reply.getBytes(UTF_8).length + "\r\n\r\n" + reply,
        output.toString(UTF_8));
  }

  @Test
  void rejectsInvalidContentLengthHeader() {
    final String bad = "Content-Length: -5\r\n\r\n{}";
    final McpStdioTransport transport = new McpStdioTransport(
        new ByteArrayInputStream(bad.getBytes(UTF_8)),
        new ByteArrayOutputStream());
    assertThrows(IOException.class, transport::readMessage);
  }
}
