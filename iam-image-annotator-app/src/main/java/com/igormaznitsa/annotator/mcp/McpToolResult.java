package com.igormaznitsa.annotator.mcp;

import static java.util.Objects.requireNonNull;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.List;

public record McpToolResult(List<ContentItem> content, boolean isError) {

  private static final Gson COMPACT_GSON =
      new GsonBuilder().disableHtmlEscaping().serializeNulls().create();

  public McpToolResult {
    content = List.copyOf(requireNonNull(content, "content"));
  }

  public static McpToolResult okJson(final JsonElement payload) {
    return new McpToolResult(
        List.of(new TextContent(COMPACT_GSON.toJson(requireNonNull(payload, "payload")))),
        false);
  }

  public static McpToolResult okText(final String text) {
    return new McpToolResult(List.of(new TextContent(requireNonNull(text, "text"))), false);
  }

  public static McpToolResult okPngImage(final String base64Png, final JsonObject metadata) {
    return new McpToolResult(
        List.of(
            new ImageContent(requireNonNull(base64Png, "base64Png"), "image/png"),
            new TextContent(COMPACT_GSON.toJson(requireNonNull(metadata, "metadata")))),
        false);
  }

  public static McpToolResult error(final String message) {
    final JsonObject errorObject = new JsonObject();
    errorObject.addProperty("error", message == null ? "Unknown error" : message);
    return new McpToolResult(List.of(new TextContent(COMPACT_GSON.toJson(errorObject))), true);
  }

  public JsonObject toJson() {
    final JsonObject result = new JsonObject();
    final JsonArray items = new JsonArray();
    this.content.stream().map(ContentItem::toJson).forEach(items::add);
    result.add("content", items);
    result.addProperty("isError", this.isError);
    return result;
  }

  public sealed interface ContentItem permits TextContent, ImageContent {

    JsonObject toJson();
  }

  public record TextContent(String text) implements ContentItem {

    public TextContent {
      requireNonNull(text, "text");
    }

    @Override
    public JsonObject toJson() {
      final JsonObject item = new JsonObject();
      item.addProperty("type", "text");
      item.addProperty("text", this.text);
      return item;
    }
  }

  public record ImageContent(String data, String mimeType) implements ContentItem {

    public ImageContent {
      requireNonNull(data, "data");
      requireNonNull(mimeType, "mimeType");
    }

    @Override
    public JsonObject toJson() {
      final JsonObject item = new JsonObject();
      item.addProperty("type", "image");
      item.addProperty("data", this.data);
      item.addProperty("mimeType", this.mimeType);
      return item;
    }
  }
}
