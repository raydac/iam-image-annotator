package com.igormaznitsa.annotator.mcp;

import static java.util.Objects.requireNonNull;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.igormaznitsa.annotator.mcp.EditorMcpFacade.PurePngResult;
import java.io.IOException;
import java.util.List;
import java.util.Optional;

public final class McpProtocolServer {

  private static final String JSON_RPC_VERSION = "2.0";
  private static final String SERVER_NAME = "iam-image-annotator";
  private static final String SERVER_VERSION = "1.0.0-SNAPSHOT";
  private static final String LATEST_PROTOCOL_VERSION = "2025-06-18";
  private static final List<String> SUPPORTED_PROTOCOL_VERSIONS = List.of(
      "2025-11-25",
      "2025-06-18",
      "2025-03-26",
      "2024-11-05");

  private static final String RESOURCE_WORKSPACE_STATE = "annotator://workspace/state";
  private static final String RESOURCE_FOCUSED_IMAGE = "annotator://focused/image.png";
  private static final String RESOURCE_FOCUSED_ANNOTATIONS = "annotator://focused/annotations.json";

  private static final int ERR_PARSE = -32700;
  private static final int ERR_INVALID_REQUEST = -32600;
  private static final int ERR_METHOD_NOT_FOUND = -32601;
  private static final int ERR_INVALID_PARAMS = -32602;
  private static final int ERR_INTERNAL = -32603;

  private static final String SERVER_INSTRUCTIONS =
      "IAM Image Annotator MCP server. Use open_folder, get_workspace_state, and list_folder_images "
          + "to inspect the opened folder, marked/unmarked images with per-image class lists, and "
          + "focused image. Use get_image_png to retrieve the pure Base64 PNG without annotation "
          +
          "zones (supports maxDimension, crop, and zoneKey zoom), get_zones for separate zone JSON "
          +
          "(including bounds, pixelBounds, handleCount, areaRatio), and get_annotated_preview_png "
          + "for visual QA overlays with labels, vertex indices, and normalized coordinate rulers. "
          + "Edit or replace zones with add_zone, update_zone, replace_zones, rename_class, "
          + "edit_zone_vertex, magic_wand_select, and save with save_image.";

  private static final Gson WIRE_GSON =
      new GsonBuilder().disableHtmlEscaping().serializeNulls().create();

  private final EditorMcpFacade facade;
  private final McpToolRegistry registry;

  public McpProtocolServer(final EditorMcpFacade facade, final McpToolRegistry registry) {
    this.facade = requireNonNull(facade, "facade");
    this.registry = requireNonNull(registry, "registry");
  }

  public void serve(final McpStdioTransport transport) throws IOException {
    requireNonNull(transport, "transport");
    while (true) {
      final Optional<String> incoming = transport.readMessage();
      if (incoming.isEmpty()) {
        return;
      }
      final Optional<String> reply = this.handleRawMessage(incoming.get());
      if (reply.isPresent()) {
        transport.writeMessage(reply.get());
      }
    }
  }

  public Optional<String> handleRawMessage(final String rawJson) {
    final JsonElement parsed;
    try {
      parsed = JsonParser.parseString(requireNonNull(rawJson, "rawJson"));
    } catch (final JsonParseException exception) {
      return Optional.of(this.encodeError(JsonNull.INSTANCE, ERR_PARSE,
          "Parse error: " + exception.getMessage()));
    }

    if (!parsed.isJsonObject()) {
      return Optional.of(this.encodeError(JsonNull.INSTANCE, ERR_INVALID_REQUEST,
          "Invalid Request: JSON-RPC message must be an object"));
    }
    return this.handleRequestObject(parsed.getAsJsonObject());
  }

  private Optional<String> handleRequestObject(final JsonObject request) {
    final boolean hasId = request.has("id");
    final JsonElement id = hasId ? request.get("id") : JsonNull.INSTANCE;

    if (!request.has("method") || !request.get("method").isJsonPrimitive()
        || !request.get("method").getAsJsonPrimitive().isString()) {
      return hasId
          ?
          Optional.of(this.encodeError(id, ERR_INVALID_REQUEST, "Invalid Request: missing method"))
          : Optional.empty();
    }

    final String method = request.get("method").getAsString();
    if (!hasId) {
      return Optional.empty();
    }

    try {
      final JsonObject params = this.extractParams(request);
      return Optional.of(this.dispatchRequest(id, method, params));
    } catch (final ProtocolErrorException exception) {
      return Optional.of(this.encodeError(id, exception.code(), exception.getMessage()));
    } catch (final Exception exception) {
      final String message = exception.getMessage() == null
          ? exception.getClass().getSimpleName()
          : exception.getMessage();
      return Optional.of(this.encodeError(id, ERR_INTERNAL, message));
    }
  }

  private String dispatchRequest(
      final JsonElement id,
      final String method,
      final JsonObject params) throws IOException {
    return switch (method) {
      case "initialize" -> this.encodeResult(id, this.handleInitialize(params));
      case "ping", "logging/setLevel" -> this.encodeResult(id, new JsonObject());
      case "tools/list" -> this.encodeResult(id, this.handleToolsList());
      case "tools/call" -> this.encodeResult(id, this.handleToolsCall(params));
      case "resources/list" -> this.encodeResult(id, this.handleResourcesList());
      case "resources/read" -> this.encodeResult(id, this.handleResourcesRead(params));
      default -> throw new ProtocolErrorException(
          ERR_METHOD_NOT_FOUND, "Method not found: " + method);
    };
  }

  private JsonObject handleInitialize(final JsonObject params) {
    final String requestedVersion = McpZoneParser.optionalString(params, "protocolVersion")
        .orElse(LATEST_PROTOCOL_VERSION);
    final String negotiatedVersion = SUPPORTED_PROTOCOL_VERSIONS.contains(requestedVersion)
        ? requestedVersion
        : LATEST_PROTOCOL_VERSION;

    final JsonObject toolsCap = new JsonObject();
    toolsCap.addProperty("listChanged", false);
    final JsonObject resourcesCap = new JsonObject();
    resourcesCap.addProperty("subscribe", false);
    resourcesCap.addProperty("listChanged", false);
    final JsonObject capabilities = new JsonObject();
    capabilities.add("tools", toolsCap);
    capabilities.add("resources", resourcesCap);

    final JsonObject serverInfo = new JsonObject();
    serverInfo.addProperty("name", SERVER_NAME);
    serverInfo.addProperty("version", SERVER_VERSION);

    final JsonObject result = new JsonObject();
    result.addProperty("protocolVersion", negotiatedVersion);
    result.add("capabilities", capabilities);
    result.add("serverInfo", serverInfo);
    result.addProperty("instructions", SERVER_INSTRUCTIONS);
    return result;
  }

  private JsonObject handleToolsList() {
    final JsonArray toolArray = new JsonArray();
    this.registry.definitions().stream()
        .map(McpToolDefinition::toJson)
        .forEach(toolArray::add);
    final JsonObject result = new JsonObject();
    result.add("tools", toolArray);
    return result;
  }

  private JsonObject handleToolsCall(final JsonObject params) {
    final String toolName = McpZoneParser.optionalString(params, "name")
        .orElseThrow(() -> new ProtocolErrorException(
            ERR_INVALID_PARAMS, "Missing required param 'name'"));
    if (!this.registry.hasTool(toolName)) {
      throw new ProtocolErrorException(ERR_INVALID_PARAMS, "Unknown tool: " + toolName);
    }
    final JsonObject arguments;
    if (!params.has("arguments") || params.get("arguments").isJsonNull()) {
      arguments = new JsonObject();
    } else if (params.get("arguments").isJsonObject()) {
      arguments = params.getAsJsonObject("arguments");
    } else {
      throw new ProtocolErrorException(ERR_INVALID_PARAMS, "Param 'arguments' must be an object");
    }
    return this.registry.call(toolName, arguments).toJson();
  }

  private JsonObject handleResourcesList() {
    final JsonArray resources = new JsonArray();
    resources.add(this.resourceDescriptor(
        RESOURCE_WORKSPACE_STATE,
        "Workspace State",
        "Opened folder, image list, tree selection, open tabs, and focused image.",
        "application/json"));
    resources.add(this.resourceDescriptor(
        RESOURCE_FOCUSED_IMAGE,
        "Focused Pure PNG Image",
        "Pure original Base64 PNG of the focused image without any annotation zones.",
        "image/png"));
    resources.add(this.resourceDescriptor(
        RESOURCE_FOCUSED_ANNOTATIONS,
        "Focused Image Zones JSON",
        "Zones, class names, states, and normalized coordinates of the focused image.",
        "application/json"));
    final JsonObject result = new JsonObject();
    result.add("resources", resources);
    return result;
  }

  private JsonObject handleResourcesRead(final JsonObject params) throws IOException {
    final String uri = McpZoneParser.optionalString(params, "uri")
        .orElseThrow(() -> new ProtocolErrorException(
            ERR_INVALID_PARAMS, "Missing required param 'uri'"));
    final JsonObject content = new JsonObject();
    content.addProperty("uri", uri);
    switch (uri) {
      case RESOURCE_WORKSPACE_STATE -> {
        content.addProperty("mimeType", "application/json");
        content.addProperty("text", WIRE_GSON.toJson(this.facade.getWorkspaceState(false)));
      }
      case RESOURCE_FOCUSED_IMAGE -> {
        final PurePngResult png = this.facade.getPureImagePng(Optional.empty(), false);
        content.addProperty("mimeType", "image/png");
        content.addProperty("blob", png.base64Png());
      }
      case RESOURCE_FOCUSED_ANNOTATIONS -> {
        content.addProperty("mimeType", "application/json");
        content.addProperty("text", WIRE_GSON.toJson(this.facade.getZones(Optional.empty())));
      }
      default -> throw new ProtocolErrorException(
          ERR_INVALID_PARAMS, "Unknown resource URI: " + uri);
    }
    final JsonArray contents = new JsonArray();
    contents.add(content);
    final JsonObject result = new JsonObject();
    result.add("contents", contents);
    return result;
  }

  private JsonObject resourceDescriptor(
      final String uri,
      final String name,
      final String description,
      final String mimeType) {
    final JsonObject item = new JsonObject();
    item.addProperty("uri", uri);
    item.addProperty("name", name);
    item.addProperty("description", description);
    item.addProperty("mimeType", mimeType);
    return item;
  }

  private JsonObject extractParams(final JsonObject request) {
    if (!request.has("params") || request.get("params").isJsonNull()) {
      return new JsonObject();
    }
    if (!request.get("params").isJsonObject()) {
      throw new ProtocolErrorException(ERR_INVALID_PARAMS, "Params must be a JSON object");
    }
    return request.getAsJsonObject("params");
  }

  private String encodeResult(final JsonElement id, final JsonObject result) {
    final JsonObject response = new JsonObject();
    response.addProperty("jsonrpc", JSON_RPC_VERSION);
    response.add("id", id);
    response.add("result", result);
    return WIRE_GSON.toJson(response);
  }

  private String encodeError(final JsonElement id, final int code, final String message) {
    final JsonObject error = new JsonObject();
    error.addProperty("code", code);
    error.addProperty("message", message == null ? "Internal error" : message);
    final JsonObject response = new JsonObject();
    response.addProperty("jsonrpc", JSON_RPC_VERSION);
    response.add("id", id);
    response.add("error", error);
    return WIRE_GSON.toJson(response);
  }

  private static final class ProtocolErrorException extends RuntimeException {

    private final int code;

    private ProtocolErrorException(final int code, final String message) {
      super(message);
      this.code = code;
    }

    private int code() {
      return this.code;
    }
  }
}
