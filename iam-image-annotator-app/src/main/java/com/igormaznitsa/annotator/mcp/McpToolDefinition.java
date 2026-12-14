package com.igormaznitsa.annotator.mcp;

import static java.util.Objects.requireNonNull;

import com.google.gson.JsonObject;

public record McpToolDefinition(
    String name,
    String description,
    JsonObject inputSchema) {

  public McpToolDefinition {
    requireNonNull(name, "name");
    requireNonNull(description, "description");
    requireNonNull(inputSchema, "inputSchema");
  }

  public JsonObject toJson() {
    final JsonObject tool = new JsonObject();
    tool.addProperty("name", this.name);
    tool.addProperty("description", this.description);
    tool.add("inputSchema", this.inputSchema);
    return tool;
  }
}
