package com.igormaznitsa.annotator.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.igormaznitsa.annotator.ui.MainFrame;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class SwingEditorMcpHostTest {

  private static JsonObject json(final String text) {
    return JsonParser.parseString(text).getAsJsonObject();
  }

  private static String esc(final Path path) {
    return path.toString().replace("\\", "\\\\").replace("\"", "\\\"");
  }

  @Test
  void drivesLiveMainFrameWithoutBlockingDialogs(@TempDir final Path tempDir) throws Exception {
    Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());

    final Path imagePath = tempDir.resolve("live.png");
    final BufferedImage image = new BufferedImage(80, 60, BufferedImage.TYPE_INT_RGB);
    final Graphics2D g2 = image.createGraphics();
    try {
      g2.setColor(new Color(40, 160, 80));
      g2.fillRect(0, 0, 80, 60);
    } finally {
      g2.dispose();
    }
    ImageIO.write(image, "png", imagePath.toFile());

    final AtomicReference<MainFrame> frameRef = new AtomicReference<>();
    SwingUtilities.invokeAndWait(() -> frameRef.set(new MainFrame()));
    final SwingEditorMcpHost host = new SwingEditorMcpHost(frameRef.get());
    try {
      final McpToolRegistry registry = new McpToolRegistry(new EditorMcpFacade(host));

      assertFalse(
          registry.call("open_folder", json("{\"path\":\"" + esc(tempDir) + "\"}")).isError());
      assertFalse(registry.call("open_image", json("{\"path\":\"live.png\"}")).isError());

      final McpToolResult addResult = registry.call("add_zone", json("""
          {
            "className": "leaf",
            "type": "rectangle",
            "coords": { "x": 0.2, "y": 0.2, "width": 0.5, "height": 0.5 }
          }
          """));
      assertFalse(addResult.isError());

      final McpToolResult wandToolResult = registry.call("set_active_tool", json(
          "{\"toolId\":\"magic-wand\"}"));
      assertFalse(wandToolResult.isError());
      final JsonObject toolBody = JsonParser.parseString(
          ((McpToolResult.TextContent) wandToolResult.content().get(0)).text()).getAsJsonObject();
      assertEquals("magic-wand", toolBody.get("activeToolId").getAsString());

      final McpToolResult viewResult = registry.call("set_view_options", json(
          "{\"zoom\":2.0,\"gridVisible\":true,\"classNamesVisible\":true}"));
      assertFalse(viewResult.isError());

      assertFalse(registry.call("save_image", json("{}")).isError());
      assertFalse(registry.call("get_image_png", json("{}")).isError());
      assertFalse(registry.call("close_image", json("{}")).isError());

      final McpToolResult stateResult = registry.call("get_workspace_state", json("{}"));
      final JsonObject state = JsonParser.parseString(
          ((McpToolResult.TextContent) stateResult.content().get(0)).text()).getAsJsonObject();
      assertFalse(state.get("headless").getAsBoolean());
      assertTrue(state.get("focusedImage").isJsonNull());
    } finally {
      host.dispose();
    }
  }
}
