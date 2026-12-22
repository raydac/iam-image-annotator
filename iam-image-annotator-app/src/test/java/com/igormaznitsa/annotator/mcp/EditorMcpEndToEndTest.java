package com.igormaznitsa.annotator.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class EditorMcpEndToEndTest {

  private static McpToolRegistry createRegistry() {
    final HeadlessEditorMcpHost host = new HeadlessEditorMcpHost();
    return new McpToolRegistry(new EditorMcpFacade(host));
  }

  private static JsonObject json(final String text) {
    return JsonParser.parseString(text).getAsJsonObject();
  }

  private static void assertOk(final McpToolResult result) {
    assertFalse(result.isError(), () -> "Expected success, got error: " + result.toJson());
  }

  private static JsonObject okJson(final McpToolResult result) {
    assertOk(result);
    return JsonParser.parseString(((McpToolResult.TextContent) result.content().get(0)).text())
        .getAsJsonObject();
  }

  private static String esc(final Path path) {
    return escRaw(path.toString());
  }

  private static String escRaw(final String value) {
    return value.replace("\\", "\\\\").replace("\"", "\\\"");
  }

  private static void writeSolidImage(
      final Path path,
      final String format,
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
    ImageIO.write(image, format, path.toFile());
  }

  @Test
  void purePngExcludesZonesWhileZonesAndStatesAreReturnedSeparately(@TempDir final Path tempDir)
      throws IOException {
    final Color background = new Color(18, 92, 164);
    final Path pngPath = tempDir.resolve("scene.png");
    writeSolidImage(pngPath, "png", 100, 80, background);

    final McpToolRegistry registry = createRegistry();
    assertOk(registry.call("open_folder", json("{\"path\":\"" + esc(tempDir) + "\"}")));
    assertOk(registry.call("open_image", json("{\"path\":\"scene.png\"}")));

    final JsonObject added = okJson(registry.call("add_zone", json("""
        {
          "className": "target",
          "type": "rectangle",
          "fillColor": "#FF0000",
          "coords": { "x": 0.1, "y": 0.1, "width": 0.8, "height": 0.8 }
        }
        """)));
    final String zoneKey = added.getAsJsonObject("zone").get("key").getAsString();

    assertOk(registry.call("save_image", json("{}")));

    final BufferedImage previewFromDisk = ImageIO.read(pngPath.toFile());
    assertNotEquals(background.getRGB(), previewFromDisk.getRGB(50, 40));

    final McpToolResult pngResult =
        registry.call("get_image_png", json("{\"includeBase64InJson\":true}"));
    assertFalse(pngResult.isError());
    assertEquals(2, pngResult.content().size());
    final McpToolResult.ImageContent imageBlock =
        (McpToolResult.ImageContent) pngResult.content().get(0);
    assertEquals("image/png", imageBlock.mimeType());
    final JsonObject pngMeta = JsonParser.parseString(
        ((McpToolResult.TextContent) pngResult.content().get(1)).text()).getAsJsonObject();
    assertEquals(imageBlock.data(), pngMeta.get("pngBase64").getAsString());
    assertTrue(pngMeta.get("pureBaseImage").getAsBoolean());
    assertEquals(100, pngMeta.get("width").getAsInt());
    assertEquals(80, pngMeta.get("height").getAsInt());

    final BufferedImage decodedPure = ImageIO.read(
        new ByteArrayInputStream(Base64.getDecoder().decode(imageBlock.data())));
    assertEquals(background.getRGB(), decodedPure.getRGB(50, 40));

    final JsonObject zones = okJson(registry.call("get_zones", json("{}")));
    assertEquals(1, zones.get("zoneCount").getAsInt());
    final JsonObject z0 = zones.getAsJsonArray("zones").get(0).getAsJsonObject();
    assertEquals(zoneKey, z0.get("key").getAsString());
    assertEquals("target", z0.get("className").getAsString());
    assertEquals("rectangle", z0.get("type").getAsString());
    assertEquals("#FF0000", z0.get("fillColor").getAsString());
    assertFalse(z0.get("locked").getAsBoolean());
    assertTrue(z0.get("visible").getAsBoolean());
    assertTrue(z0.get("selected").getAsBoolean());

    final JsonObject showJson = okJson(registry.call("get_annotations_json", json("{}")));
    assertTrue(showJson.get("json").getAsString().contains("\"id\": \"target\""));
  }

  @Test
  void editsReplacesRenamesTransformsReordersAndUndoesZones(@TempDir final Path tempDir)
      throws IOException {
    final Path img1 = tempDir.resolve("a.png");
    final Path img2 = tempDir.resolve("b.jpg");
    writeSolidImage(img1, "png", 120, 120, Color.DARK_GRAY);
    writeSolidImage(img2, "jpg", 120, 120, Color.LIGHT_GRAY);

    final McpToolRegistry registry = createRegistry();
    assertOk(registry.call("open_folder", json("{\"path\":\"" + esc(tempDir) + "\"}")));
    assertOk(registry.call("open_image", json("{\"path\":\"a.png\"}")));
    assertOk(registry.call("open_image", json("{\"path\":\"b.jpg\"}")));
    assertOk(registry.call("focus_image", json("{\"path\":\"a.png\"}")));

    final JsonObject replaced = okJson(registry.call("replace_zones", json("""
        {
          "zones": [
            {
              "className": "car",
              "type": "rectangle",
              "fillColor": "#112233",
              "coords": { "x": 0.1, "y": 0.1, "width": 0.3, "height": 0.3 }
            },
            {
              "className": "road",
              "type": "polygon",
              "coords": {
                "points": [
                  { "x": 0.0, "y": 0.7 },
                  { "x": 1.0, "y": 0.7 },
                  { "x": 1.0, "y": 1.0 },
                  { "x": 0.0, "y": 1.0 }
                ]
              }
            }
          ]
        }
        """)));
    assertEquals(2, replaced.get("zoneCount").getAsInt());
    final String carKey =
        replaced.getAsJsonArray("zones").get(0).getAsJsonObject().get("key").getAsString();
    final String roadKey =
        replaced.getAsJsonArray("zones").get(1).getAsJsonObject().get("key").getAsString();

    assertOk(registry.call("update_zone", json(
        "{\"zoneKey\":\"" + carKey + "\",\"locked\":true,\"visible\":true}")));
    assertTrue(registry.call("update_zone", json(
        "{\"zoneKey\":\"" + carKey + "\",\"className\":\"truck\"}")).isError());
    assertTrue(registry.call("delete_zone", json(
        "{\"zoneKey\":\"" + carKey + "\"}")).isError());

    final JsonObject unlockedAndRenamed = okJson(registry.call("update_zone", json(
        "{\"zoneKey\":\"" + carKey + "\",\"locked\":false,\"className\":\"truck\"}")));
    assertEquals("truck",
        unlockedAndRenamed.getAsJsonObject("zone").get("className").getAsString());
    assertEquals("#112233",
        unlockedAndRenamed.getAsJsonObject("zone").get("fillColor").getAsString());

    final JsonObject moved = okJson(registry.call("translate_zone", json(
        "{\"zoneKey\":\"" + carKey + "\",\"dx\":0.1,\"dy\":0.05}")));
    assertEquals(0.2,
        moved.getAsJsonObject("zone").getAsJsonObject("coords").get("x").getAsDouble(), 1e-6);

    final JsonObject rotated = okJson(registry.call("rotate_zone", json(
        "{\"zoneKey\":\"" + carKey + "\",\"angleDegrees\":30}")));
    assertEquals("obb", rotated.getAsJsonObject("zone").get("type").getAsString());

    final JsonObject addedVertex = okJson(registry.call("edit_zone_vertex", json(
        "{\"zoneKey\":\"" + roadKey + "\",\"action\":\"add\",\"vertexIndex\":0}")));
    assertEquals(5, addedVertex.getAsJsonObject("zone").getAsJsonObject("coords")
        .getAsJsonArray("points").size());

    final JsonObject removedVertex = okJson(registry.call("edit_zone_vertex", json(
        "{\"zoneKey\":\"" + roadKey + "\",\"action\":\"remove\",\"vertexIndex\":1}")));
    assertEquals(4, removedVertex.getAsJsonObject("zone").getAsJsonObject("coords")
        .getAsJsonArray("points").size());

    final JsonObject reordered = okJson(registry.call("reorder_zone", json(
        "{\"zoneKey\":\"" + roadKey + "\",\"action\":\"up\"}")));
    assertEquals(roadKey,
        reordered.getAsJsonArray("zones").get(0).getAsJsonObject().get("key").getAsString());

    final JsonObject renamedClass = okJson(registry.call("rename_class", json(
        "{\"oldClassName\":\"TRUCK\",\"newClassName\":\"van\",\"scope\":\"open\"}")));
    assertEquals(1, renamedClass.get("updatedZonesCount").getAsInt());

    final JsonObject undoResult = okJson(registry.call("undo", json("{}")));
    assertTrue(undoResult.get("applied").getAsBoolean());
    final JsonObject redoResult = okJson(registry.call("redo", json("{}")));
    assertTrue(redoResult.get("applied").getAsBoolean());

    assertTrue(registry.call("close_image", json("{\"path\":\"a.png\"}")).isError());

    assertOk(registry.call("add_zone", json("""
        {
          "path": "b.jpg",
          "className": "van",
          "type": "rectangle",
          "coords": { "x": 0.2, "y": 0.2, "width": 0.4, "height": 0.4 }
        }
        """)));
    final JsonObject savedAll = okJson(registry.call("save_all_images", json("{}")));
    assertEquals(2, savedAll.get("savedCount").getAsInt());
    assertTrue(Files.exists(tempDir.resolve("b.png")));

    assertOk(registry.call("close_all_images", json("{}")));
    final JsonObject stateAfterClose =
        okJson(registry.call("get_workspace_state", json("{\"includeAnnotationSummary\":true}")));
    assertEquals(0, stateAfterClose.getAsJsonArray("openImages").size());
    assertTrue(stateAfterClose.get("focusedImage").isJsonNull());
  }

  @Test
  void supportsMagicWandMenuScansViewToolsExportSettingsAndSafeDelete(@TempDir final Path tempDir)
      throws IOException {
    final Path wandImg = tempDir.resolve("wand.png");
    final BufferedImage image = new BufferedImage(100, 100, BufferedImage.TYPE_INT_RGB);
    final Graphics2D g2 = image.createGraphics();
    try {
      g2.setColor(Color.BLACK);
      g2.fillRect(0, 0, 100, 100);
      g2.setColor(Color.WHITE);
      g2.fillRect(25, 25, 50, 50);
    } finally {
      g2.dispose();
    }
    ImageIO.write(image, "png", wandImg.toFile());

    final Path plainImg = tempDir.resolve("plain.png");
    writeSolidImage(plainImg, "png", 80, 80, Color.GRAY);

    final McpToolRegistry registry = createRegistry();
    assertOk(registry.call("open_folder", json("{\"path\":\"" + esc(tempDir) + "\"}")));
    assertOk(registry.call("open_image", json("{\"path\":\"wand.png\"}")));

    final JsonObject wandCreated = okJson(registry.call("magic_wand_select", json("""
        {
          "x": 0.5,
          "y": 0.5,
          "mode": "luminance",
          "tolerance": 0.15,
          "className": "square"
        }
        """)));
    assertTrue(wandCreated.get("found").getAsBoolean());
    assertTrue(wandCreated.get("created").getAsBoolean());
    assertEquals("square", wandCreated.getAsJsonObject("zone").get("className").getAsString());

    final JsonObject view = okJson(registry.call("set_view_options", json("""
        { "zoomAction": "in", "gridVisible": true, "classNamesVisible": true }
        """)));
    assertEquals(1.25, view.getAsJsonObject("view").get("zoom").getAsDouble(), 1e-6);
    assertTrue(view.getAsJsonObject("view").get("gridVisible").getAsBoolean());
    assertTrue(view.getAsJsonObject("view").get("classNamesVisible").getAsBoolean());

    final JsonObject tool = okJson(registry.call("set_active_tool", json(
        "{\"toolId\":\"polygon\",\"cancelDrawing\":true}")));
    assertEquals("polygon", tool.get("activeToolId").getAsString());

    final JsonObject nonAnnotated =
        okJson(registry.call("select_non_annotated_images", json("{}")));
    assertEquals(1, nonAnnotated.get("matchedCount").getAsInt());
    assertTrue(nonAnnotated.getAsJsonArray("paths").get(0).getAsString().endsWith("plain.png"));

    final JsonObject byClass = okJson(registry.call("select_images_by_class", json(
        "{\"className\":\"SQUARE\"}")));
    assertEquals(1, byClass.get("matchedCount").getAsInt());
    assertTrue(byClass.getAsJsonArray("paths").get(0).getAsString().endsWith("wand.png"));

    final JsonObject allClasses = okJson(registry.call("search_all_classes", json("{}")));
    final JsonArray classes = allClasses.getAsJsonArray("classes");
    assertEquals(1, classes.size());
    assertEquals("square", classes.get(0).getAsString());

    final Path yoloOut = tempDir.resolve("export_yolo");
    final JsonObject exportedYolo = okJson(registry.call("export_dataset", json(
        "{\"format\":\"yolo_bounding\",\"destinationFolder\":\"" + esc(yoloOut)
            + "\",\"firstClassId\":1}")));
    assertEquals(1, exportedYolo.getAsJsonObject("detectedClassIds").get("square").getAsInt());
    assertEquals(1, exportedYolo.get("trainImageCount").getAsInt());
    assertEquals(0, exportedYolo.get("validationImageCount").getAsInt());
    assertEquals(0, exportedYolo.get("validationGroupCount").getAsInt());
    assertEquals(0, exportedYolo.get("validationTarget").getAsInt());
    assertTrue(exportedYolo.get("splitSummary").getAsString().contains("VAL is empty"));
    assertTrue(Files.exists(yoloOut.resolve("data.yaml")));

    final Path segOut = tempDir.resolve("export_seg");
    assertOk(registry.call("export_dataset", json(
        "{\"format\":\"yolo_segment\",\"destinationFolder\":\"" + esc(segOut) + "\"}")));
    assertTrue(Files.exists(segOut.resolve("data.yaml")));

    final Path jsonOut = tempDir.resolve("export_json");
    final JsonObject exportedJson = okJson(registry.call("export_dataset", json(
        "{\"format\":\"json\",\"destinationFolder\":\"" + esc(jsonOut) + "\"}")));
    assertFalse(exportedJson.has("splitSummary"));
    assertTrue(Files.exists(jsonOut.resolve("wand.json")));

    final JsonObject settings = okJson(registry.call("get_settings", json("{}")));
    assertEquals("IAM Image Annotator", settings.get("appTitle").getAsString());
    assertTrue(settings.getAsJsonArray("availableLookAndFeels").size() > 0);
    final String firstLaf = settings.getAsJsonArray("availableLookAndFeels")
        .get(0).getAsJsonObject().get("name").getAsString();
    assertOk(
        registry.call("set_look_and_feel", json("{\"lookAndFeel\":\"" + escRaw(firstLaf) + "\"}")));

    assertTrue(registry.call("delete_paths", json(
        "{\"paths\":[\"plain.png\"],\"confirm\":false}")).isError());
    assertTrue(registry.call("delete_paths", json(
        "{\"paths\":[\"" + esc(tempDir) + "\"],\"confirm\":true}")).isError());
    assertTrue(registry.call("delete_paths", json(
        "{\"paths\":[\"" + esc(tempDir.getParent()) + "\"],\"confirm\":true}")).isError());

    final JsonObject deleted = okJson(registry.call("delete_paths", json(
        "{\"paths\":[\"plain.png\"],\"confirm\":true}")));
    assertEquals(1, deleted.get("deletedCount").getAsInt());
    assertFalse(Files.exists(plainImg));
  }

  @Test
  void listsMarkedAndNonMarkedFolderImagesWithPerImageClassLists(@TempDir final Path tempDir)
      throws IOException {
    final Path subDir = Files.createDirectories(tempDir.resolve("nested"));
    final Path markedSaved = tempDir.resolve("marked.png");
    final Path unmarkedPng = subDir.resolve("unmarked.png");
    final Path unmarkedJpg = tempDir.resolve("photo.jpg");
    writeSolidImage(markedSaved, "png", 80, 60, Color.BLUE);
    writeSolidImage(unmarkedPng, "png", 80, 60, Color.GREEN);
    writeSolidImage(unmarkedJpg, "jpg", 80, 60, Color.RED);

    final McpToolRegistry registry = createRegistry();
    assertOk(registry.call("open_folder", json("{\"path\":\"" + esc(tempDir) + "\"}")));
    assertOk(registry.call("open_image", json("{\"path\":\"marked.png\"}")));
    assertOk(registry.call("replace_zones", json("""
        {
          "zones": [
            {
              "className": "car",
              "type": "rectangle",
              "coords": { "x": 0.1, "y": 0.1, "width": 0.2, "height": 0.2 }
            },
            {
              "className": "person",
              "type": "rectangle",
              "coords": { "x": 0.4, "y": 0.1, "width": 0.2, "height": 0.3 }
            },
            {
              "className": "car",
              "type": "rectangle",
              "coords": { "x": 0.7, "y": 0.5, "width": 0.2, "height": 0.2 }
            }
          ]
        }
        """)));
    assertOk(registry.call("save_image", json("{}")));
    assertOk(registry.call("close_image", json("{}")));

    final JsonObject reopened = okJson(registry.call("open_folder", json(
        "{\"path\":\"" + esc(tempDir) + "\",\"includeAnnotationSummary\":true}")));
    assertEquals(3, reopened.get("folderImageCount").getAsInt());
    assertEquals(1, reopened.get("annotatedImageCount").getAsInt());
    assertEquals(2, reopened.get("nonAnnotatedImageCount").getAsInt());

    final JsonObject allImages = okJson(registry.call("list_folder_images", json("{}")));
    assertEquals(3, allImages.get("totalCount").getAsInt());
    assertEquals(1, allImages.get("annotatedCount").getAsInt());
    assertEquals(2, allImages.get("nonAnnotatedCount").getAsInt());
    assertEquals(3, allImages.get("returnedCount").getAsInt());
    assertEquals(2, allImages.getAsJsonArray("allClasses").size());
    assertEquals("car", allImages.getAsJsonArray("allClasses").get(0).getAsString());
    assertEquals("person", allImages.getAsJsonArray("allClasses").get(1).getAsString());

    final JsonObject markedEntry = allImages.getAsJsonArray("images").get(0).getAsJsonObject();
    assertEquals("marked.png", markedEntry.get("fileName").getAsString());
    assertEquals("marked.png", markedEntry.get("relativePath").getAsString());
    assertTrue(markedEntry.get("annotated").getAsBoolean());
    assertEquals(3, markedEntry.get("annotationCount").getAsInt());
    assertEquals(2, markedEntry.getAsJsonArray("classes").size());
    assertEquals("car", markedEntry.getAsJsonArray("classes").get(0).getAsString());
    assertEquals("person", markedEntry.getAsJsonArray("classes").get(1).getAsString());
    assertEquals(2, markedEntry.getAsJsonObject("classCounts").get("car").getAsInt());
    assertEquals(1, markedEntry.getAsJsonObject("classCounts").get("person").getAsInt());

    final JsonObject onlyAnnotated = okJson(registry.call("list_folder_images", json(
        "{\"filter\":\"annotated\"}")));
    assertEquals(1, onlyAnnotated.get("returnedCount").getAsInt());
    assertEquals("marked.png", onlyAnnotated.getAsJsonArray("images").get(0)
        .getAsJsonObject().get("fileName").getAsString());

    final JsonObject onlyNonAnnotated = okJson(registry.call("list_folder_images", json(
        "{\"filter\":\"non_annotated\"}")));
    assertEquals(2, onlyNonAnnotated.get("returnedCount").getAsInt());
    assertEquals("nested/unmarked.png", onlyNonAnnotated.getAsJsonArray("images").get(0)
        .getAsJsonObject().get("relativePath").getAsString());
    assertEquals(0, onlyNonAnnotated.getAsJsonArray("images").get(0)
        .getAsJsonObject().getAsJsonArray("classes").size());

    assertOk(registry.call("open_image", json("{\"path\":\"nested/unmarked.png\"}")));
    assertOk(registry.call("add_zone", json("""
        {
          "className": "tree",
          "type": "rectangle",
          "coords": { "x": 0.2, "y": 0.2, "width": 0.3, "height": 0.3 }
        }
        """)));
    final JsonObject liveScan = okJson(registry.call("list_folder_images", json(
        "{\"filter\":\"annotated\"}")));
    assertEquals(2, liveScan.get("annotatedCount").getAsInt());
    assertEquals(1, liveScan.get("nonAnnotatedCount").getAsInt());
  }

  @Test
  void movesAddsExactVerticesReplacesShapesAndPersistsMarkedImage(@TempDir final Path tempDir)
      throws IOException {
    final Path imagePath = tempDir.resolve("review.png");
    writeSolidImage(imagePath, "png", 200, 200, new Color(30, 60, 90));

    final McpToolRegistry registry = createRegistry();
    assertOk(registry.call("open_folder", json("{\"path\":\"" + esc(tempDir) + "\"}")));
    assertOk(registry.call("open_image", json("{\"path\":\"review.png\"}")));
    assertOk(registry.call("replace_zones", json("""
        {
          "zones": [
            {
              "className": "roof",
              "type": "polygon",
              "coords": {
                "points": [
                  { "x": 0.2, "y": 0.2 },
                  { "x": 0.8, "y": 0.2 },
                  { "x": 0.8, "y": 0.8 },
                  { "x": 0.2, "y": 0.8 }
                ]
              }
            },
            {
              "className": "wrong_box",
              "type": "rectangle",
              "coords": { "x": 0.05, "y": 0.05, "width": 0.1, "height": 0.1 }
            }
          ]
        }
        """)));
    assertOk(registry.call("save_image", json("{}")));
    assertOk(registry.call("close_image", json("{}")));

    assertOk(registry.call("open_image", json("{\"path\":\"review.png\"}")));
    assertFalse(registry.call("get_image_png", json("{}")).isError());
    final JsonObject loadedZones = okJson(registry.call("get_zones", json("{}")));
    final String polyKey = loadedZones.getAsJsonArray("zones").get(0)
        .getAsJsonObject().get("key").getAsString();
    final String badBoxKey = loadedZones.getAsJsonArray("zones").get(1)
        .getAsJsonObject().get("key").getAsString();

    final JsonObject movedVertex = okJson(registry.call("edit_zone_vertex", json(
        "{\"zoneKey\":\"" + polyKey +
            "\",\"action\":\"move\",\"vertexIndex\":0,\"x\":0.15,\"y\":0.25}")));
    final JsonObject p0 = movedVertex.getAsJsonObject("zone").getAsJsonObject("coords")
        .getAsJsonArray("points").get(0).getAsJsonObject();
    assertEquals(0.15, p0.get("x").getAsDouble(), 1e-6);
    assertEquals(0.25, p0.get("y").getAsDouble(), 1e-6);

    final JsonObject addedExact = okJson(registry.call("edit_zone_vertex", json(
        "{\"zoneKey\":\"" + polyKey + "\",\"action\":\"add\",\"x\":0.5,\"y\":0.1}")));
    final JsonArray pts = addedExact.getAsJsonObject("zone").getAsJsonObject("coords")
        .getAsJsonArray("points");
    assertEquals(5, pts.size());
    assertEquals(0.5, pts.get(1).getAsJsonObject().get("x").getAsDouble(), 1e-6);
    assertEquals(0.1, pts.get(1).getAsJsonObject().get("y").getAsDouble(), 1e-6);

    assertOk(registry.call("delete_zone", json("{\"zoneKey\":\"" + badBoxKey + "\"}")));
    assertOk(registry.call("add_zone", json("""
        {
          "className": "chimney",
          "type": "obb",
          "coords": {
            "corners": [
              { "x": 0.6, "y": 0.05 },
              { "x": 0.72, "y": 0.06 },
              { "x": 0.71, "y": 0.2 },
              { "x": 0.59, "y": 0.19 }
            ]
          }
        }
        """)));
    assertOk(registry.call("save_image", json("{}")));
    assertOk(registry.call("close_image", json("{}")));

    final JsonObject persisted =
        okJson(registry.call("get_zones", json("{\"path\":\"review.png\"}")));
    assertEquals(2, persisted.get("zoneCount").getAsInt());
    assertEquals("roof",
        persisted.getAsJsonArray("zones").get(0).getAsJsonObject().get("className").getAsString());
    assertEquals(5, persisted.getAsJsonArray("zones").get(0).getAsJsonObject()
        .getAsJsonObject("coords").getAsJsonArray("points").size());
    assertEquals("chimney",
        persisted.getAsJsonArray("zones").get(1).getAsJsonObject().get("className").getAsString());
    assertEquals("obb",
        persisted.getAsJsonArray("zones").get(1).getAsJsonObject().get("type").getAsString());
  }

  @Test
  void createsRenamesPersistsAndDeletesGroupsViaMcp(@TempDir final Path tempDir)
      throws IOException {
    final Path img = tempDir.resolve("parts.png");
    writeSolidImage(img, "png", 120, 120, Color.GRAY);

    final McpToolRegistry registry = createRegistry();
    assertOk(registry.call("open_folder", json("{\"path\":\"" + esc(tempDir) + "\"}")));
    assertOk(registry.call("open_image", json("{\"path\":\"parts.png\"}")));

    final String key1 = okJson(registry.call("add_zone", json("""
        {"className":"part1","type":"rectangle","coords":{"x":0.1,"y":0.1,"width":0.2,"height":0.2}}
        """))).getAsJsonObject("zone").get("key").getAsString();
    final String key2 = okJson(registry.call("add_zone", json("""
        {"className":"part2","type":"rectangle","coords":{"x":0.5,"y":0.5,"width":0.2,"height":0.2}}
        """))).getAsJsonObject("zone").get("key").getAsString();

    final JsonObject created = okJson(registry.call("create_group", json(
        "{\"memberKeys\":[\"" + key1 + "\",\"" + key2 + "\"]}")));
    final String groupKey = created.getAsJsonObject("group").get("key").getAsString();
    assertEquals("part1", created.getAsJsonObject("group").get("className").getAsString());

    final JsonObject renamed = okJson(registry.call("rename_group", json(
        "{\"groupKey\":\"" + groupKey + "\",\"className\":\"assembly\"}")));
    assertEquals("assembly", renamed.getAsJsonObject("group").get("className").getAsString());

    assertOk(registry.call("save_image", json("{}")));
    assertOk(registry.call("close_image", json("{}")));

    final JsonObject folderSummary = okJson(registry.call("list_folder_images", json("{}")));
    final JsonObject entry = folderSummary.getAsJsonArray("images").get(0).getAsJsonObject();
    assertEquals(1, entry.get("groupCount").getAsInt());
    assertEquals("assembly", entry.getAsJsonArray("classes").get(0).getAsString());

    assertOk(registry.call("open_image", json("{\"path\":\"parts.png\"}")));
    final JsonObject reopenedZones = okJson(registry.call("get_zones", json("{}")));
    assertEquals(1, reopenedZones.get("groupCount").getAsInt());
    final String reloadedGroupKey = reopenedZones.getAsJsonArray("groups").get(0)
        .getAsJsonObject().get("key").getAsString();

    final JsonObject deleted = okJson(registry.call("delete_group", json(
        "{\"groupKey\":\"" + reloadedGroupKey + "\"}")));
    assertEquals(0, deleted.get("groupCount").getAsInt());
  }
}
