package com.igormaznitsa.annotator.mcp;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.util.Objects.requireNonNull;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.locks.ReentrantLock;

public final class McpStdioTransport {

  private static final int MAX_MESSAGE_BYTES = 64 * 1024 * 1024;
  private static final String CONTENT_LENGTH_PREFIX = "content-length:";

  private final BufferedInputStream input;
  private final OutputStream output;
  private final ReentrantLock writeLock = new ReentrantLock();
  private volatile Framing framing = Framing.NDJSON;

  public McpStdioTransport(final InputStream input, final OutputStream output) {
    this.input = new BufferedInputStream(requireNonNull(input, "input"));
    this.output = requireNonNull(output, "output");
  }

  public Optional<String> readMessage() throws IOException {
    while (true) {
      final Optional<String> lineOpt = this.readLineUtf8();
      if (lineOpt.isEmpty()) {
        return Optional.empty();
      }
      final String trimmed = lineOpt.get().strip();
      if (trimmed.isEmpty()) {
        continue;
      }
      if (this.isContentLengthHeader(trimmed)) {
        this.framing = Framing.CONTENT_LENGTH;
        return Optional.of(this.readContentLengthBody(trimmed));
      }
      this.framing = Framing.NDJSON;
      return Optional.of(trimmed);
    }
  }

  public void writeMessage(final String jsonMessage) throws IOException {
    requireNonNull(jsonMessage, "jsonMessage");
    final byte[] payload = jsonMessage.getBytes(UTF_8);
    this.writeLock.lock();
    try {
      if (this.framing == Framing.CONTENT_LENGTH) {
        final String header = "Content-Length: " + payload.length + "\r\n\r\n";
        this.output.write(header.getBytes(UTF_8));
        this.output.write(payload);
      } else {
        this.output.write(payload);
        this.output.write('\n');
      }
      this.output.flush();
    } finally {
      this.writeLock.unlock();
    }
  }

  private boolean isContentLengthHeader(final String line) {
    return line.toLowerCase(Locale.ROOT).startsWith(CONTENT_LENGTH_PREFIX);
  }

  private String readContentLengthBody(final String firstHeader) throws IOException {
    int contentLength = this.parseContentLength(firstHeader);
    while (true) {
      final Optional<String> headerLine = this.readLineUtf8();
      if (headerLine.isEmpty()) {
        throw new IOException("Unexpected EOF while reading MCP headers");
      }
      final String stripped = headerLine.get().strip();
      if (stripped.isEmpty()) {
        break;
      }
      if (this.isContentLengthHeader(stripped)) {
        contentLength = this.parseContentLength(stripped);
      }
    }
    final byte[] body = this.input.readNBytes(contentLength);
    if (body.length != contentLength) {
      throw new IOException("Unexpected EOF while reading MCP message body");
    }
    return new String(body, UTF_8);
  }

  private int parseContentLength(final String header) throws IOException {
    final String value = header.substring(CONTENT_LENGTH_PREFIX.length()).strip();
    final int length;
    try {
      length = Integer.parseInt(value);
    } catch (final NumberFormatException exception) {
      throw new IOException("Invalid Content-Length header: " + header, exception);
    }
    if (length <= 0 || length > MAX_MESSAGE_BYTES) {
      throw new IOException("Content-Length out of allowed bounds: " + length);
    }
    return length;
  }

  private Optional<String> readLineUtf8() throws IOException {
    final ByteArrayOutputStream buffer = new ByteArrayOutputStream(256);
    boolean sawByte = false;
    while (true) {
      final int value = this.input.read();
      if (value < 0) {
        return sawByte ? Optional.of(buffer.toString(UTF_8)) : Optional.empty();
      }
      sawByte = true;
      if (value == '\n') {
        return Optional.of(buffer.toString(UTF_8));
      }
      if (value != '\r') {
        if (buffer.size() >= MAX_MESSAGE_BYTES) {
          throw new IOException("MCP input line exceeds maximum allowed size");
        }
        buffer.write(value);
      }
    }
  }

  private enum Framing {
    NDJSON,
    CONTENT_LENGTH
  }
}
