package com.igormaznitsa.annotator.mcp;

import static java.lang.Math.abs;
import static java.lang.Math.clamp;
import static java.lang.Math.max;
import static java.lang.Math.min;
import static java.lang.Math.round;
import static java.util.Objects.requireNonNull;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.igormaznitsa.annotator.api.model.AnnotationCoords;
import com.igormaznitsa.annotator.api.model.AnnotationDocument;
import com.igormaznitsa.annotator.api.model.AnnotationEntry;
import com.igormaznitsa.annotator.api.model.AnnotationType;
import com.igormaznitsa.annotator.api.model.ClassNameSuggester;
import com.igormaznitsa.annotator.api.model.ClassNames;
import com.igormaznitsa.annotator.api.model.NormPoint;
import com.igormaznitsa.annotator.api.model.ObbCorners;
import com.igormaznitsa.annotator.ui.editor.AnnotationSelectionEditor;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

public final class McpZoneParser {

  private static final double RANGE_EPSILON = 1e-6;
  private static final double MIN_BOX_SPAN = 1e-6;
  private static final int MIN_POLYGON_POINTS = 3;
  private static final int OBB_CORNER_COUNT = 4;

  private McpZoneParser() {
  }

  public static JsonObject toZoneJson(
      final AnnotationEntry entry,
      final int index,
      final boolean selected) {
    return toZoneJson(entry, index, selected, 0, 0);
  }

  public static JsonObject toZoneJson(
      final AnnotationEntry entry,
      final int index,
      final boolean selected,
      final int imageWidth,
      final int imageHeight) {
    requireNonNull(entry, "entry");
    final NormalizedBounds bounds = normalizedBounds(entry);
    final JsonObject zone = new JsonObject();
    zone.addProperty("key", entry.key());
    zone.addProperty("index", index);
    zone.addProperty("className", entry.id());
    zone.addProperty("type", entry.type().jsonName());
    zone.addProperty("fillColor", entry.fillColorHex());
    zone.addProperty("locked", entry.locked());
    zone.addProperty("visible", entry.visible());
    zone.addProperty("selected", selected);
    zone.addProperty("handleCount", AnnotationSelectionEditor.handlePositions(entry).size());
    zone.addProperty("areaRatio", areaRatio(entry));
    zone.add("bounds", toBoundsJson(bounds));
    if (imageWidth > 0 && imageHeight > 0) {
      zone.add("pixelBounds", toPixelBoundsJson(bounds, imageWidth, imageHeight));
    }
    zone.add("coords", toCoordsJson(entry.type(), entry.coords()));
    return zone;
  }

  public static NormalizedBounds normalizedBounds(final AnnotationEntry entry) {
    requireNonNull(entry, "entry");
    final AnnotationCoords coords = entry.coords();
    return switch (entry.type()) {
      case RECTANGLE, POSE2D -> new NormalizedBounds(
          clamp(coords.x(), 0.0, 1.0),
          clamp(coords.y(), 0.0, 1.0),
          clamp(coords.width(), 0.0, 1.0),
          clamp(coords.height(), 0.0, 1.0));
      case POLYGON -> pointsBounds(coords.points());
      case OBB -> pointsBounds(coords.corners());
    };
  }

  public static double areaRatio(final AnnotationEntry entry) {
    requireNonNull(entry, "entry");
    final AnnotationCoords coords = entry.coords();
    return switch (entry.type()) {
      case RECTANGLE, POSE2D -> max(0.0, coords.width() * coords.height());
      case POLYGON -> polygonArea(coords.points());
      case OBB -> polygonArea(coords.corners());
    };
  }

  public static McpImageRenderer.NormalizedCrop parseCrop(final JsonObject cropJson) {
    requireNonNull(cropJson, "crop");
    final double x = requireNormalizedCoord(requireDouble(cropJson, "x"), "crop.x");
    final double y = requireNormalizedCoord(requireDouble(cropJson, "y"), "crop.y");
    final double width = requirePositiveSpan(requireDouble(cropJson, "width"), "crop.width");
    final double height = requirePositiveSpan(requireDouble(cropJson, "height"), "crop.height");
    return new McpImageRenderer.NormalizedCrop(
        x,
        y,
        validateAndClampBoxSpan(x, width, "crop.x + crop.width"),
        validateAndClampBoxSpan(y, height, "crop.y + crop.height"));
  }

  private static NormalizedBounds pointsBounds(final List<NormPoint> points) {
    if (points == null || points.isEmpty()) {
      return new NormalizedBounds(0.0, 0.0, 0.0, 0.0);
    }
    double minX = Double.POSITIVE_INFINITY;
    double minY = Double.POSITIVE_INFINITY;
    double maxX = Double.NEGATIVE_INFINITY;
    double maxY = Double.NEGATIVE_INFINITY;
    for (final NormPoint pt : points) {
      minX = min(minX, pt.x());
      minY = min(minY, pt.y());
      maxX = max(maxX, pt.x());
      maxY = max(maxY, pt.y());
    }
    final double cx = clamp(minX, 0.0, 1.0);
    final double cy = clamp(minY, 0.0, 1.0);
    return new NormalizedBounds(
        cx,
        cy,
        max(0.0, clamp(maxX, 0.0, 1.0) - cx),
        max(0.0, clamp(maxY, 0.0, 1.0) - cy));
  }

  private static double polygonArea(final List<NormPoint> points) {
    if (points == null || points.size() < MIN_POLYGON_POINTS) {
      return 0.0;
    }
    double sum = 0.0;
    for (int i = 0; i < points.size(); i++) {
      final NormPoint a = points.get(i);
      final NormPoint b = points.get((i + 1) % points.size());
      sum += a.x() * b.y() - b.x() * a.y();
    }
    return abs(sum) * 0.5;
  }

  private static JsonObject toBoundsJson(final NormalizedBounds bounds) {
    final JsonObject obj = new JsonObject();
    obj.addProperty("x", bounds.x());
    obj.addProperty("y", bounds.y());
    obj.addProperty("width", bounds.width());
    obj.addProperty("height", bounds.height());
    return obj;
  }

  private static JsonObject toPixelBoundsJson(
      final NormalizedBounds bounds,
      final int imageWidth,
      final int imageHeight) {
    final JsonObject obj = new JsonObject();
    obj.addProperty("x", (int) round(bounds.x() * imageWidth));
    obj.addProperty("y", (int) round(bounds.y() * imageHeight));
    obj.addProperty("width", (int) round(bounds.width() * imageWidth));
    obj.addProperty("height", (int) round(bounds.height() * imageHeight));
    return obj;
  }

  public static JsonObject toCoordsJson(
      final AnnotationType type,
      final AnnotationCoords coords) {
    final JsonObject result = new JsonObject();
    switch (type) {
      case RECTANGLE -> {
        result.addProperty("x", coords.x());
        result.addProperty("y", coords.y());
        result.addProperty("width", coords.width());
        result.addProperty("height", coords.height());
      }
      case POLYGON -> result.add("points", toPointsArray(coords.points()));
      case OBB -> result.add("corners", toPointsArray(coords.corners()));
      case POSE2D -> {
        result.addProperty("x", coords.x());
        result.addProperty("y", coords.y());
        result.addProperty("width", coords.width());
        result.addProperty("height", coords.height());
        result.add("points", toPointsArray(coords.points()));
      }
    }
    return result;
  }

  public static AnnotationEntry parseNewZone(
      final JsonObject zoneJson,
      final AnnotationDocument document,
      final Optional<String> lastClassId) {
    requireNonNull(zoneJson, "zoneJson");
    requireNonNull(document, "document");
    requireNonNull(lastClassId, "lastClassId");

    final String className = optionalClassName(zoneJson)
        .map(ClassNames::normalize)
        .orElseGet(() -> ClassNameSuggester.suggest(document, lastClassId));
    final AnnotationType type = parseType(requireString(zoneJson, "type"));
    final String fillColor = optionalString(zoneJson, "fillColor")
        .map(ClassNames::normalizeColor)
        .orElseGet(document::nextFillColor);
    final AnnotationCoords coords = parseCoords(type, requireObject(zoneJson, "coords"));
    final boolean locked = optionalBoolean(zoneJson, "locked")
        .or(() -> optionalBoolean(zoneJson, "lock"))
        .orElse(false);
    final boolean visible = optionalBoolean(zoneJson, "visible").orElse(true);

    return new AnnotationEntry(className, type, fillColor, coords, locked, visible);
  }

  public static AnnotationType parseType(final String rawType) {
    return AnnotationType.fromJson(requireNonNull(rawType, "type"));
  }

  public static AnnotationCoords parseCoords(
      final AnnotationType type,
      final JsonObject coordsJson) {
    requireNonNull(type, "type");
    requireNonNull(coordsJson, "coords");
    return switch (type) {
      case RECTANGLE -> parseRectangleCoords(coordsJson);
      case POLYGON -> parsePolygonCoords(coordsJson);
      case OBB -> parseObbCoords(coordsJson);
      case POSE2D -> parsePoseCoords(coordsJson);
    };
  }

  public static double requireNormalizedCoord(final double value, final String fieldName) {
    if (!Double.isFinite(value)) {
      throw new IllegalArgumentException(fieldName + " must be a finite number");
    }
    if (value < -RANGE_EPSILON || value > 1.0 + RANGE_EPSILON) {
      throw new IllegalArgumentException(String.format(
          Locale.ROOT,
          "%s must be a normalized coordinate in [0.0, 1.0], got %.6f (divide pixel coordinates by image width/height)",
          fieldName,
          value));
    }
    return clamp(value, 0.0, 1.0);
  }

  public static Optional<String> optionalClassName(final JsonObject object) {
    return optionalString(object, "className").or(() -> optionalString(object, "id"));
  }

  public static Optional<String> optionalString(final JsonObject object, final String key) {
    if (object == null || !object.has(key) || object.get(key).isJsonNull()) {
      return Optional.empty();
    }
    final JsonElement element = object.get(key);
    if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()) {
      throw new IllegalArgumentException("Field '" + key + "' must be a string");
    }
    final String value = element.getAsString().strip();
    return value.isEmpty() ? Optional.empty() : Optional.of(value);
  }

  public static String requireString(final JsonObject object, final String key) {
    return optionalString(object, key)
        .orElseThrow(() -> new IllegalArgumentException("Missing required string field: " + key));
  }

  public static Optional<Boolean> optionalBoolean(final JsonObject object, final String key) {
    if (object == null || !object.has(key) || object.get(key).isJsonNull()) {
      return Optional.empty();
    }
    final JsonElement element = object.get(key);
    if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isBoolean()) {
      throw new IllegalArgumentException("Field '" + key + "' must be a boolean");
    }
    return Optional.of(element.getAsBoolean());
  }

  public static Optional<Double> optionalDouble(final JsonObject object, final String key) {
    if (object == null || !object.has(key) || object.get(key).isJsonNull()) {
      return Optional.empty();
    }
    final JsonElement element = object.get(key);
    if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
      throw new IllegalArgumentException("Field '" + key + "' must be a number");
    }
    final double value = element.getAsDouble();
    if (!Double.isFinite(value)) {
      throw new IllegalArgumentException("Field '" + key + "' must be finite");
    }
    return Optional.of(value);
  }

  public static double requireDouble(final JsonObject object, final String key) {
    return optionalDouble(object, key)
        .orElseThrow(() -> new IllegalArgumentException("Missing required numeric field: " + key));
  }

  public static Optional<Integer> optionalInt(final JsonObject object, final String key) {
    if (object == null || !object.has(key) || object.get(key).isJsonNull()) {
      return Optional.empty();
    }
    final JsonElement element = object.get(key);
    if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
      throw new IllegalArgumentException("Field '" + key + "' must be an integer");
    }
    final double raw = element.getAsDouble();
    if (!Double.isFinite(raw) || raw != Math.rint(raw)) {
      throw new IllegalArgumentException("Field '" + key + "' must be an integer");
    }
    return Optional.of((int) raw);
  }

  public static JsonObject requireObject(final JsonObject object, final String key) {
    if (object == null || !object.has(key) || !object.get(key).isJsonObject()) {
      throw new IllegalArgumentException("Missing required object field: " + key);
    }
    return object.getAsJsonObject(key);
  }

  public static JsonArray requireArray(final JsonObject object, final String key) {
    if (object == null || !object.has(key) || !object.get(key).isJsonArray()) {
      throw new IllegalArgumentException("Missing required array field: " + key);
    }
    return object.getAsJsonArray(key);
  }

  private static AnnotationCoords parseRectangleCoords(final JsonObject coords) {
    final double x = requireNormalizedCoord(requireDouble(coords, "x"), "coords.x");
    final double y = requireNormalizedCoord(requireDouble(coords, "y"), "coords.y");
    final double width = requirePositiveSpan(requireDouble(coords, "width"), "coords.width");
    final double height = requirePositiveSpan(requireDouble(coords, "height"), "coords.height");
    final double clampedWidth = validateAndClampBoxSpan(x, width, "coords.x + coords.width");
    final double clampedHeight = validateAndClampBoxSpan(y, height, "coords.y + coords.height");
    return AnnotationCoords.rectangle(x, y, clampedWidth, clampedHeight);
  }

  private static AnnotationCoords parsePolygonCoords(final JsonObject coords) {
    final List<NormPoint> points = parsePointList(requireArray(coords, "points"), "coords.points");
    if (points.size() < MIN_POLYGON_POINTS) {
      throw new IllegalArgumentException(
          "Polygon requires at least " + MIN_POLYGON_POINTS + " points");
    }
    return AnnotationCoords.polygon(points);
  }

  private static AnnotationCoords parseObbCoords(final JsonObject coords) {
    final List<NormPoint> corners =
        parsePointList(requireArray(coords, "corners"), "coords.corners");
    if (corners.size() != OBB_CORNER_COUNT) {
      throw new IllegalArgumentException("OBB requires exactly 4 corners");
    }
    return AnnotationCoords.obb(ObbCorners.normalize(corners));
  }

  private static AnnotationCoords parsePoseCoords(final JsonObject coords) {
    final double x = requireNormalizedCoord(requireDouble(coords, "x"), "coords.x");
    final double y = requireNormalizedCoord(requireDouble(coords, "y"), "coords.y");
    final double width = requirePositiveSpan(requireDouble(coords, "width"), "coords.width");
    final double height = requirePositiveSpan(requireDouble(coords, "height"), "coords.height");
    final double clampedWidth = validateAndClampBoxSpan(x, width, "coords.x + coords.width");
    final double clampedHeight = validateAndClampBoxSpan(y, height, "coords.y + coords.height");
    final List<NormPoint> keypoints = coords.has("points") && !coords.get("points").isJsonNull()
        ? parsePointList(requireArray(coords, "points"), "coords.points")
        : List.of();
    return AnnotationCoords.pose(x, y, clampedWidth, clampedHeight, keypoints);
  }

  private static double requirePositiveSpan(final double value, final String fieldName) {
    if (!Double.isFinite(value) || value < MIN_BOX_SPAN || value > 1.0 + RANGE_EPSILON) {
      throw new IllegalArgumentException(String.format(
          Locale.ROOT,
          "%s must be a positive normalized span in (0.0, 1.0], got %.6f",
          fieldName,
          value));
    }
    return clamp(value, MIN_BOX_SPAN, 1.0);
  }

  private static double validateAndClampBoxSpan(
      final double origin,
      final double span,
      final String combinedField) {
    if (origin + span > 1.0 + RANGE_EPSILON) {
      throw new IllegalArgumentException(String.format(
          Locale.ROOT,
          "%s must not exceed 1.0 (got %.6f)",
          combinedField,
          origin + span));
    }
    final double bounded = clamp(span, 0.0, 1.0 - origin);
    if (bounded < MIN_BOX_SPAN) {
      throw new IllegalArgumentException(combinedField + " produces a degenerate box");
    }
    return bounded;
  }

  private static List<NormPoint> parsePointList(final JsonArray array, final String fieldName) {
    final List<NormPoint> result = new ArrayList<>(array.size());
    for (int i = 0; i < array.size(); i++) {
      final JsonElement element = array.get(i);
      if (element == null || !element.isJsonObject()) {
        throw new IllegalArgumentException(fieldName + "[" + i + "] must be an object");
      }
      final JsonObject point = element.getAsJsonObject();
      final double x =
          requireNormalizedCoord(requireDouble(point, "x"), fieldName + "[" + i + "].x");
      final double y =
          requireNormalizedCoord(requireDouble(point, "y"), fieldName + "[" + i + "].y");
      final int visibility = optionalInt(point, "v").orElse(2);
      result.add(new NormPoint(x, y, visibility));
    }
    return List.copyOf(result);
  }

  private static JsonArray toPointsArray(final List<NormPoint> points) {
    final JsonArray array = new JsonArray();
    for (final NormPoint point : points) {
      final JsonObject item = new JsonObject();
      item.addProperty("x", point.x());
      item.addProperty("y", point.y());
      if (point.visibility() != 2) {
        item.addProperty("v", point.visibility());
      }
      array.add(item);
    }
    return array;
  }

  public record NormalizedBounds(double x, double y, double width, double height) {
  }
}
