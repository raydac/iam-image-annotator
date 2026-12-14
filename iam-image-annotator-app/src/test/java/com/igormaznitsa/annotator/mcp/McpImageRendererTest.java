package com.igormaznitsa.annotator.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.igormaznitsa.annotator.api.model.AnnotationCoords;
import com.igormaznitsa.annotator.api.model.AnnotationDocument;
import com.igormaznitsa.annotator.api.model.AnnotationEntry;
import com.igormaznitsa.annotator.api.model.AnnotationType;
import com.igormaznitsa.annotator.api.model.NormPoint;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class McpImageRendererTest {

  private static JsonObject json(final String text) {
    return JsonParser.parseString(text).getAsJsonObject();
  }

  private static JsonObject okJson(final McpToolResult result) {
    assertFalse(result.isError(), () -> "Expected OK, got: " + result.toJson());
    return JsonParser.parseString(((McpToolResult.TextContent) result.content().get(0)).text())
        .getAsJsonObject();
  }

  private static String esc(final Path path) {
    return path.toString().replace("\\", "\\\\").replace("\"", "\\\"");
  }

  @Test
  void rendersDownscaledAndCroppedPurePngWithoutAlteringBasePixels() throws IOException {
    final BufferedImage base = new BufferedImage(400, 200, BufferedImage.TYPE_INT_RGB);
    final Graphics2D g2 = base.createGraphics();
    try {
      g2.setColor(new Color(20, 40, 60));
      g2.fillRect(0, 0, 400, 200);
      g2.setColor(new Color(210, 50, 30));
      g2.fillRect(200, 100, 100, 50);
    } finally {
      g2.dispose();
    }

    final McpImageRenderer renderer = new McpImageRenderer();
    final McpImageRenderer.RenderedPng scaled = renderer.renderPure(
        base, new McpImageRenderer.RenderOptions(OptionalInt.of(100), Optional.empty()));
    assertEquals(100, scaled.width());
    assertEquals(50, scaled.height());
    assertEquals(400, scaled.originalWidth());
    assertEquals(200, scaled.originalHeight());
    assertEquals(0.25, scaled.scaleFactor(), 1e-6);
    assertFalse(scaled.cropped());

    final McpImageRenderer.RenderedPng cropped = renderer.renderPure(
        base,
        new McpImageRenderer.RenderOptions(
            OptionalInt.empty(),
            Optional.of(new McpImageRenderer.NormalizedCrop(0.5, 0.5, 0.25, 0.25))));
    assertTrue(cropped.cropped());
    assertEquals(100, cropped.width());
    assertEquals(50, cropped.height());
    assertEquals(200, cropped.cropPixels().x());
    assertEquals(100, cropped.cropPixels().y());
    final BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(cropped.pngBytes()));
    assertEquals(new Color(210, 50, 30).getRGB(), decoded.getRGB(50, 25));

    assertThrows(IllegalArgumentException.class, () -> renderer.renderPure(
        base, new McpImageRenderer.RenderOptions(OptionalInt.of(16), Optional.empty())));
  }

  @Test
  void rendersAnnotatedPreviewWithLabelsVertexIndicesAndGrid() throws IOException {
    final Color bg = new Color(15, 25, 35);
    final BufferedImage base = new BufferedImage(300, 300, BufferedImage.TYPE_INT_RGB);
    final Graphics2D g2 = base.createGraphics();
    try {
      g2.setColor(bg);
      g2.fillRect(0, 0, 300, 300);
    } finally {
      g2.dispose();
    }

    final AnnotationDocument document = new AnnotationDocument();
    final AnnotationEntry poly = document.create(
        "panel",
        AnnotationType.POLYGON,
        "#E53935",
        AnnotationCoords.polygon(List.of(
            NormPoint.of(0.2, 0.2),
            NormPoint.of(0.8, 0.2),
            NormPoint.of(0.8, 0.8),
            NormPoint.of(0.2, 0.8))));

    final McpImageRenderer renderer = new McpImageRenderer();
    final McpImageRenderer.RenderedPng preview = renderer.renderAnnotatedPreview(
        base,
        document,
        new McpImageRenderer.RenderOptions(
            OptionalInt.empty(),
            Optional.of(McpImageRenderer.computeZoneCrop(poly, 0.15))),
        new McpImageRenderer.PreviewOptions(true, true, true, true, Optional.of(poly.key())));

    assertTrue(preview.cropped());
    assertTrue(preview.coordinateGridStep().isPresent());
    final BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(preview.pngBytes()));
    assertNotEquals(bg.getRGB(), decoded.getRGB(decoded.getWidth() / 2, decoded.getHeight() / 2));
  }

  @Test
  void exposesScaledCropPreviewAndZoneBoundsThroughMcpTools(@TempDir final Path tempDir)
      throws IOException {
    final Color bg = new Color(40, 80, 120);
    final Path imgPath = tempDir.resolve("large.png");
    final BufferedImage image = new BufferedImage(400, 200, BufferedImage.TYPE_INT_RGB);
    final Graphics2D g2 = image.createGraphics();
    try {
      g2.setColor(bg);
      g2.fillRect(0, 0, 400, 200);
    } finally {
      g2.dispose();
    }
    ImageIO.write(image, "png", imgPath.toFile());

    final McpToolRegistry registry = new McpToolRegistry(
        new EditorMcpFacade(new HeadlessEditorMcpHost()));
    assertFalse(
        registry.call("open_folder", json("{\"path\":\"" + esc(tempDir) + "\"}")).isError());
    assertFalse(registry.call("open_image", json("{\"path\":\"large.png\"}")).isError());

    final JsonObject added = okJson(registry.call("add_zone", json("""
        {
          "className": "badge",
          "type": "rectangle",
          "fillColor": "#FF0000",
          "coords": { "x": 0.25, "y": 0.25, "width": 0.5, "height": 0.5 }
        }
        """)));
    final JsonObject addedZone = added.getAsJsonObject("zone");
    final String zoneKey = addedZone.get("key").getAsString();
    assertEquals(4, addedZone.get("handleCount").getAsInt());
    assertEquals(0.25, addedZone.get("areaRatio").getAsDouble(), 1e-6);
    assertEquals(100, addedZone.getAsJsonObject("pixelBounds").get("x").getAsInt());
    assertEquals(50, addedZone.getAsJsonObject("pixelBounds").get("y").getAsInt());
    assertEquals(200, addedZone.getAsJsonObject("pixelBounds").get("width").getAsInt());
    assertEquals(100, addedZone.getAsJsonObject("pixelBounds").get("height").getAsInt());

    final McpToolResult pureZoom = registry.call("get_image_png", json(
        "{\"zoneKey\":\"" + zoneKey + "\",\"padding\":0.1,\"maxDimension\":160}"));
    assertFalse(pureZoom.isError());
    final McpToolResult.ImageContent pureImgBlock =
        (McpToolResult.ImageContent) pureZoom.content().get(0);
    final JsonObject pureMeta = JsonParser.parseString(
        ((McpToolResult.TextContent) pureZoom.content().get(1)).text()).getAsJsonObject();
    assertTrue(pureMeta.get("pureBaseImage").getAsBoolean());
    assertFalse(pureMeta.get("annotatedPreview").getAsBoolean());
    assertTrue(pureMeta.get("cropped").getAsBoolean());
    assertTrue(pureMeta.get("width").getAsInt() <= 160);
    assertEquals(400, pureMeta.get("originalWidth").getAsInt());
    final BufferedImage decodedPure = ImageIO.read(
        new ByteArrayInputStream(Base64.getDecoder().decode(pureImgBlock.data())));
    assertEquals(bg.getRGB(),
        decodedPure.getRGB(decodedPure.getWidth() / 2, decodedPure.getHeight() / 2));

    final McpToolResult qaPreview = registry.call("get_annotated_preview_png", json(
        "{\"zoneKey\":\"" + zoneKey
            + "\",\"showLabels\":true,\"showVertexIndices\":true,\"showCoordinateGrid\":true}"));
    assertFalse(qaPreview.isError());
    final McpToolResult.ImageContent previewImgBlock =
        (McpToolResult.ImageContent) qaPreview.content().get(0);
    final JsonObject previewMeta = JsonParser.parseString(
        ((McpToolResult.TextContent) qaPreview.content().get(1)).text()).getAsJsonObject();
    assertFalse(previewMeta.get("pureBaseImage").getAsBoolean());
    assertTrue(previewMeta.get("annotatedPreview").getAsBoolean());
    assertTrue(previewMeta.get("showCoordinateGrid").getAsBoolean());
    assertTrue(previewMeta.has("coordinateGridStep"));
    final BufferedImage decodedPreview = ImageIO.read(
        new ByteArrayInputStream(Base64.getDecoder().decode(previewImgBlock.data())));
    assertNotEquals(bg.getRGB(),
        decodedPreview.getRGB(decodedPreview.getWidth() / 2, decodedPreview.getHeight() / 2));

    assertTrue(registry.call("get_image_png", json(
            "{\"zoneKey\":\"" + zoneKey +
                "\",\"crop\":{\"x\":0,\"y\":0,\"width\":0.5,\"height\":0.5}}"))
        .isError());
  }
}
