package com.igormaznitsa.annotator.mcp;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.util.Objects.requireNonNull;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class McpHttpServer implements AutoCloseable {

  public static final int DEFAULT_PORT = 39271;
  public static final String MCP_PATH = "/mcp";
  public static final String HEALTH_PATH = "/health";

  private static final int MAX_BODY_BYTES = 64 * 1024 * 1024;
  private static final int SESSION_ID_BYTES = 16;
  private static final String HEADER_SESSION_ID = "Mcp-Session-Id";
  private static final String CONTENT_TYPE_JSON = "application/json; charset=utf-8";

  private final McpProtocolServer protocolServer;
  private final Optional<byte[]> bearerTokenBytes;
  private final HttpServer httpServer;
  private final ExecutorService executor;
  private final Set<String> activeSessions = ConcurrentHashMap.newKeySet();
  private final SecureRandom secureRandom = new SecureRandom();

  public McpHttpServer(
      final McpProtocolServer protocolServer,
      final int port,
      final Optional<String> bearerToken) throws IOException {
    this.protocolServer = requireNonNull(protocolServer, "protocolServer");
    requireNonNull(bearerToken, "bearerToken");
    if (port < 0 || port > 65535) {
      throw new IllegalArgumentException("Port must be in range 0..65535: " + port);
    }
    this.bearerTokenBytes = bearerToken
        .map(String::strip)
        .filter(token -> !token.isEmpty())
        .map(token -> token.getBytes(UTF_8));

    this.executor = Executors.newCachedThreadPool(runnable -> {
      final Thread thread = new Thread(runnable, "iam-annotator-mcp-http");
      thread.setDaemon(true);
      return thread;
    });

    final InetSocketAddress bindAddress =
        new InetSocketAddress(InetAddress.getLoopbackAddress(), port);
    this.httpServer = HttpServer.create(bindAddress, 0);
    this.httpServer.setExecutor(this.executor);
    this.httpServer.createContext(MCP_PATH, this::handleMcpExchange);
    this.httpServer.createContext(HEALTH_PATH, this::handleHealthExchange);
  }

  public void start() {
    this.httpServer.start();
  }

  public int port() {
    return this.httpServer.getAddress().getPort();
  }

  public String endpointUrl() {
    return "http://127.0.0.1:" + this.port() + MCP_PATH;
  }

  @Override
  public void close() {
    this.httpServer.stop(0);
    this.executor.shutdownNow();
    this.activeSessions.clear();
  }

  private void handleHealthExchange(final HttpExchange exchange) throws IOException {
    try (exchange) {
      if (!this.isAllowedLoopbackRequest(exchange)) {
        this.sendJsonError(exchange, 403, "Forbidden: non-loopback Host or Origin");
        return;
      }
      if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
        exchange.getResponseHeaders().set("Allow", "GET");
        this.sendEmpty(exchange, 405);
        return;
      }
      final JsonObject payload = new JsonObject();
      payload.addProperty("status", "ok");
      payload.addProperty("server", "iam-image-annotator");
      payload.addProperty("endpoint", this.endpointUrl());
      payload.addProperty("authRequired", this.bearerTokenBytes.isPresent());
      this.sendJson(exchange, 200, payload.toString());
    }
  }

  private void handleMcpExchange(final HttpExchange exchange) throws IOException {
    try (exchange) {
      if (!this.isAllowedLoopbackRequest(exchange)) {
        this.sendJsonError(exchange, 403, "Forbidden: non-loopback Host or Origin");
        return;
      }
      if (!this.isAuthorized(exchange)) {
        exchange.getResponseHeaders().set("WWW-Authenticate", "Bearer");
        this.sendJsonError(exchange, 401, "Unauthorized");
        return;
      }

      final String method = exchange.getRequestMethod().toUpperCase(Locale.ROOT);
      switch (method) {
        case "POST" -> this.handlePostMcp(exchange);
        case "DELETE" -> this.handleDeleteMcp(exchange);
        case "OPTIONS" -> {
          exchange.getResponseHeaders().set("Allow", "POST, DELETE, OPTIONS");
          this.sendEmpty(exchange, 204);
        }
        default -> {
          exchange.getResponseHeaders().set("Allow", "POST, DELETE, OPTIONS");
          this.sendEmpty(exchange, 405);
        }
      }
    } catch (final BodyTooLargeException exception) {
      this.sendJsonError(exchange, 413, exception.getMessage());
    } catch (final Exception exception) {
      final String message = exception.getMessage() == null
          ? exception.getClass().getSimpleName()
          : exception.getMessage();
      this.sendJsonError(exchange, 500, message);
    }
  }

  private void handlePostMcp(final HttpExchange exchange) throws IOException {
    final String body = this.readBodyUtf8(exchange.getRequestBody());
    final boolean isInitialize = this.isInitializeMethod(body);
    final Optional<String> incomingSessionId =
        this.headerValue(exchange.getRequestHeaders(), HEADER_SESSION_ID);

    if (!isInitialize && incomingSessionId.isPresent()
        && !this.activeSessions.contains(incomingSessionId.get())) {
      this.sendJsonError(exchange, 404, "Unknown or expired MCP session");
      return;
    }

    final Optional<String> reply = this.protocolServer.handleRawMessage(body);
    if (reply.isEmpty()) {
      incomingSessionId.ifPresent(id -> exchange.getResponseHeaders().set(HEADER_SESSION_ID, id));
      this.sendEmpty(exchange, 202);
      return;
    }

    final String responseJson = reply.get();
    if (isInitialize && this.isSuccessfulJsonRpc(responseJson)) {
      final String newSessionId = this.generateSessionId();
      this.activeSessions.add(newSessionId);
      exchange.getResponseHeaders().set(HEADER_SESSION_ID, newSessionId);
    } else {
      incomingSessionId.ifPresent(id -> exchange.getResponseHeaders().set(HEADER_SESSION_ID, id));
    }

    this.sendJson(exchange, 200, responseJson);
  }

  private void handleDeleteMcp(final HttpExchange exchange) throws IOException {
    final Optional<String> sessionId =
        this.headerValue(exchange.getRequestHeaders(), HEADER_SESSION_ID);
    if (sessionId.isEmpty() || !this.activeSessions.remove(sessionId.get())) {
      this.sendJsonError(exchange, 404, "Unknown or missing MCP session");
      return;
    }
    this.sendEmpty(exchange, 204);
  }

  private boolean isAllowedLoopbackRequest(final HttpExchange exchange) {
    final Headers headers = exchange.getRequestHeaders();
    final Optional<String> hostHeader = this.headerValue(headers, "Host");
    if (hostHeader.isPresent() && !this.isLoopbackHostHeader(hostHeader.get())) {
      return false;
    }
    final Optional<String> originHeader = this.headerValue(headers, "Origin");
    return originHeader.isEmpty() || this.isLoopbackOrigin(originHeader.get());
  }

  private boolean isLoopbackHostHeader(final String rawHost) {
    final String value = rawHost.strip().toLowerCase(Locale.ROOT);
    if (value.isEmpty()) {
      return false;
    }
    if (value.startsWith("[")) {
      final int closeBracket = value.indexOf(']');
      if (closeBracket < 0) {
        return false;
      }
      return "[::1]".equals(value.substring(0, closeBracket + 1));
    }
    final int colon = value.indexOf(':');
    final String host = colon >= 0 ? value.substring(0, colon) : value;
    return "127.0.0.1".equals(host) || "localhost".equals(host);
  }

  private boolean isLoopbackOrigin(final String rawOrigin) {
    try {
      final URI uri = URI.create(rawOrigin.strip());
      final String host = uri.getHost();
      if (host == null) {
        return false;
      }
      final String lower = host.toLowerCase(Locale.ROOT);
      return "127.0.0.1".equals(lower) || "localhost".equals(lower) || "::1".equals(lower)
          || "[::1]".equals(lower);
    } catch (final IllegalArgumentException ignored) {
      return false;
    }
  }

  private boolean isAuthorized(final HttpExchange exchange) {
    if (this.bearerTokenBytes.isEmpty()) {
      return true;
    }
    final Optional<String> auth = this.headerValue(exchange.getRequestHeaders(), "Authorization");
    if (auth.isEmpty()) {
      return false;
    }
    final String value = auth.get().strip();
    if (value.length() <= 7 || !value.regionMatches(true, 0, "Bearer ", 0, 7)) {
      return false;
    }
    final byte[] provided = value.substring(7).strip().getBytes(UTF_8);
    return MessageDigest.isEqual(this.bearerTokenBytes.get(), provided);
  }

  private boolean isInitializeMethod(final String body) {
    try {
      final JsonElement parsed = JsonParser.parseString(body);
      if (!parsed.isJsonObject()) {
        return false;
      }
      final JsonObject obj = parsed.getAsJsonObject();
      return obj.has("method")
          && obj.get("method").isJsonPrimitive()
          && "initialize".equals(obj.get("method").getAsString());
    } catch (final JsonParseException ignored) {
      return false;
    }
  }

  private boolean isSuccessfulJsonRpc(final String responseJson) {
    try {
      final JsonElement parsed = JsonParser.parseString(responseJson);
      return parsed.isJsonObject() && parsed.getAsJsonObject().has("result");
    } catch (final JsonParseException ignored) {
      return false;
    }
  }

  private String generateSessionId() {
    final byte[] bytes = new byte[SESSION_ID_BYTES];
    this.secureRandom.nextBytes(bytes);
    return HexFormat.of().formatHex(bytes);
  }

  private Optional<String> headerValue(final Headers headers, final String name) {
    final String value = headers.getFirst(name);
    if (value == null || value.isBlank()) {
      return Optional.empty();
    }
    return Optional.of(value.strip());
  }

  private String readBodyUtf8(final InputStream input) throws IOException {
    final ByteArrayOutputStream out = new ByteArrayOutputStream(1024);
    final byte[] buffer = new byte[8192];
    int total = 0;
    int read;
    while ((read = input.read(buffer)) >= 0) {
      total += read;
      if (total > MAX_BODY_BYTES) {
        throw new BodyTooLargeException("Request body exceeds maximum allowed size");
      }
      out.write(buffer, 0, read);
    }
    return out.toString(UTF_8);
  }

  private void sendJson(
      final HttpExchange exchange,
      final int statusCode,
      final String json) throws IOException {
    final byte[] bytes = json.getBytes(UTF_8);
    exchange.getResponseHeaders().set("Content-Type", CONTENT_TYPE_JSON);
    exchange.getResponseHeaders().set("Cache-Control", "no-store");
    exchange.sendResponseHeaders(statusCode, bytes.length);
    try (OutputStream os = exchange.getResponseBody()) {
      os.write(bytes);
    }
  }

  private void sendJsonError(
      final HttpExchange exchange,
      final int statusCode,
      final String message) throws IOException {
    final JsonObject error = new JsonObject();
    error.addProperty("error", message);
    this.sendJson(exchange, statusCode, error.toString());
  }

  private void sendEmpty(final HttpExchange exchange, final int statusCode) throws IOException {
    exchange.getResponseHeaders().set("Cache-Control", "no-store");
    exchange.sendResponseHeaders(statusCode, -1);
  }

  private static final class BodyTooLargeException extends RuntimeException {

    private BodyTooLargeException(final String message) {
      super(message);
    }
  }
}
