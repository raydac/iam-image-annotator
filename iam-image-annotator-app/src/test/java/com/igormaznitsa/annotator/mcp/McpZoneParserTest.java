package com.igormaznitsa.annotator.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.igormaznitsa.annotator.api.model.AnnotationCoords;
import com.igormaznitsa.annotator.api.model.AnnotationDocument;
import com.igormaznitsa.annotator.api.model.AnnotationEntry;
import com.igormaznitsa.annotator.api.model.AnnotationType;
import java.util.Optional;
import org.junit.jupiter.api.Test;

final class McpZoneParserTest {

  @Test
  void parsesAllFourZoneTypesAndDefaultsClassAndFillColor() {
    final AnnotationDocument document = new AnnotationDocument();

    final JsonObject rect = JsonParser.parseString("""
        {
          "type": "rectangle",
          "coords": { "x": 0.1, "y": 0.2, "width": 0.3, "height": 0.4 }
        }
        """).getAsJsonObject();
    final AnnotationEntry rectEntry = McpZoneParser.parseNewZone(rect, document, Optional.empty());
    assertEquals("class_1", rectEntry.id());
    assertEquals(AnnotationType.RECTANGLE, rectEntry.type());
    assertFalse(rectEntry.locked());
    assertTrue(rectEntry.visible());

    final JsonObject poly = JsonParser.parseString("""
        {
          "className": "roof",
          "type": "polygon",
          "fillColor": "#00ff88",
          "locked": true,
          "visible": false,
          "coords": {
            "points": [
              { "x": 0.1, "y": 0.1 },
              { "x": 0.5, "y": 0.1 },
              { "x": 0.3, "y": 0.5 }
            ]
          }
        }
        """).getAsJsonObject();
    final AnnotationEntry polyEntry = McpZoneParser.parseNewZone(poly, document, Optional.empty());
    assertEquals("roof", polyEntry.id());
    assertEquals("#00FF88", polyEntry.fillColorHex());
    assertTrue(polyEntry.locked());
    assertFalse(polyEntry.visible());
    assertEquals(3, polyEntry.coords().points().size());

    final JsonObject obb = JsonParser.parseString("""
        {
          "id": "sign",
          "type": "obb",
          "coords": {
            "corners": [
              { "x": 0.2, "y": 0.2 },
              { "x": 0.4, "y": 0.2 },
              { "x": 0.4, "y": 0.5 },
              { "x": 0.2, "y": 0.5 }
            ]
          }
        }
        """).getAsJsonObject();
    final AnnotationEntry obbEntry = McpZoneParser.parseNewZone(obb, document, Optional.empty());
    assertEquals("sign", obbEntry.id());
    assertEquals(4, obbEntry.coords().corners().size());

    final JsonObject pose = JsonParser.parseString("""
        {
          "className": "person",
          "type": "pose2d",
          "coords": {
            "x": 0.1, "y": 0.1, "width": 0.5, "height": 0.8,
            "points": [
              { "x": 0.35, "y": 0.2 },
              { "x": 0.35, "y": 0.5, "v": 0 }
            ]
          }
        }
        """).getAsJsonObject();
    final AnnotationEntry poseEntry = McpZoneParser.parseNewZone(pose, document, Optional.empty());
    assertEquals(AnnotationType.POSE2D, poseEntry.type());
    assertEquals(2, poseEntry.coords().points().size());
    assertEquals(2, poseEntry.coords().points().get(0).visibility());
    assertEquals(0, poseEntry.coords().points().get(1).visibility());
  }

  @Test
  void rejectsPixelCoordinatesAndInvalidGeometry() {
    final JsonObject pixelRect = JsonParser.parseString(
        """
            { "x": 120, "y": 50, "width": 200, "height": 100 }
            """).getAsJsonObject();
    final IllegalArgumentException error = assertThrows(
        IllegalArgumentException.class,
        () -> McpZoneParser.parseCoords(AnnotationType.RECTANGLE, pixelRect));
    assertTrue(error.getMessage().contains("normalized"));

    final JsonObject shortPoly = JsonParser.parseString(
        """
            { "points": [ { "x": 0.1, "y": 0.1 }, { "x": 0.2, "y": 0.2 } ] }
            """).getAsJsonObject();
    assertThrows(IllegalArgumentException.class,
        () -> McpZoneParser.parseCoords(AnnotationType.POLYGON, shortPoly));

    final JsonObject overflowRect = JsonParser.parseString(
        """
            { "x": 0.8, "y": 0.1, "width": 0.5, "height": 0.2 }
            """).getAsJsonObject();
    assertThrows(IllegalArgumentException.class,
        () -> McpZoneParser.parseCoords(AnnotationType.RECTANGLE, overflowRect));

    final AnnotationCoords coords = AnnotationCoords.rectangle(0.1, 0.2, 0.3, 0.4);
    final AnnotationEntry entry =
        new AnnotationEntry("box", AnnotationType.RECTANGLE, "#FF0000", coords);
    final JsonObject serialized = McpZoneParser.toZoneJson(entry, 0, true);
    assertEquals(entry.key(), serialized.get("key").getAsString());
    assertEquals("box", serialized.get("className").getAsString());
    assertTrue(serialized.get("selected").getAsBoolean());
  }
}
