package com.igormaznitsa.annotator.api.json;

import static java.util.Objects.requireNonNull;

import com.igormaznitsa.annotator.api.model.AnnotationCoords;
import com.igormaznitsa.annotator.api.model.AnnotationDocument;
import com.igormaznitsa.annotator.api.model.AnnotationEntry;
import com.igormaznitsa.annotator.api.model.AnnotationGroup;
import com.igormaznitsa.annotator.api.model.AnnotationType;
import com.igormaznitsa.annotator.api.model.NormPoint;
import com.igormaznitsa.annotator.api.model.ObbCorners;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

final class AnnotationJsonMapper {

  private AnnotationJsonMapper() {
  }

  static AnnotationRootJson toRoot(final AnnotationDocument document) {
    final Map<String, AnnotationEntry> entriesByKey = document.entries().stream()
        .collect(Collectors.toMap(AnnotationEntry::key, Function.identity()));
    final Set<String> groupedKeys = document.groups().stream()
        .flatMap(group -> group.memberKeys().stream())
        .collect(Collectors.toSet());

    final List<AnnotationEntryJson> ungrouped = document.entries().stream()
        .filter(entry -> !groupedKeys.contains(entry.key()))
        .map(AnnotationJsonMapper::toEntryJson)
        .toList();

    final List<AnnotationGroupJson> groups = new ArrayList<>();
    for (final AnnotationGroup group : document.groups()) {
      final List<AnnotationEntryJson> members = group.memberKeys().stream()
          .map(entriesByKey::get)
          .filter(Objects::nonNull)
          .map(AnnotationJsonMapper::toEntryJson)
          .toList();
      if (members.size() >= AnnotationGroup.MIN_MEMBERS) {
        groups.add(new AnnotationGroupJson(group.id(), members));
      }
    }

    return new AnnotationRootJson(ungrouped, groups.isEmpty() ? null : groups);
  }

  static AnnotationDocument toDocument(final AnnotationRootJson root) {
    final AnnotationDocument document = new AnnotationDocument();
    final List<AnnotationEntry> entries = new ArrayList<>();
    final List<AnnotationGroup> groups = new ArrayList<>();

    if (root.annotations != null) {
      for (final AnnotationEntryJson item : root.annotations) {
        if (isInlineGroup(item)) {
          decodeGroupItems(item.id, item.annotations, entries, groups);
        } else {
          entries.add(toEntry(item));
        }
      }
    }

    if (root.groups != null) {
      for (final AnnotationGroupJson groupJson : root.groups) {
        if (groupJson != null) {
          decodeGroupItems(groupJson.id, groupJson.annotations, entries, groups);
        }
      }
    }

    document.replaceAll(entries, groups);
    return document;
  }

  private static boolean isInlineGroup(final AnnotationEntryJson item) {
    return item != null
        && item.type != null
        && "group".equals(item.type.strip().toLowerCase(Locale.ROOT));
  }

  private static void decodeGroupItems(
      final String rawGroupId,
      final List<AnnotationEntryJson> memberItems,
      final List<AnnotationEntry> allEntries,
      final List<AnnotationGroup> allGroups) {
    if (memberItems == null || memberItems.isEmpty()) {
      return;
    }
    final List<AnnotationEntry> decodedMembers = new ArrayList<>(memberItems.size());
    for (final AnnotationEntryJson memberJson : memberItems) {
      if (memberJson == null) {
        continue;
      }
      final AnnotationEntry entry = toEntry(memberJson);
      allEntries.add(entry);
      decodedMembers.add(entry);
    }
    if (decodedMembers.size() < AnnotationGroup.MIN_MEMBERS) {
      return;
    }
    final String groupId = rawGroupId != null && !rawGroupId.isBlank()
        ? rawGroupId.strip()
        : decodedMembers.getFirst().id();
    final List<String> memberKeys = decodedMembers.stream()
        .map(AnnotationEntry::key)
        .toList();
    allGroups.add(AnnotationGroup.create(groupId, memberKeys));
  }

  private static AnnotationEntryJson toEntryJson(final AnnotationEntry entry) {
    return new AnnotationEntryJson(
        entry.id(),
        entry.type().jsonName(),
        entry.fillColorHex(),
        entry.locked() ? Boolean.TRUE : null,
        entry.visible(),
        toCoordsJson(entry.type(), entry.coords()));
  }

  private static AnnotationEntry toEntry(final AnnotationEntryJson json) {
    requireNonNull(json, "annotation item");
    final String id = Objects.toString(json.id, "").strip();
    if (id.isEmpty()) {
      throw new IllegalArgumentException("Annotation id is required");
    }
    final AnnotationType type = AnnotationType.fromJson(Objects.toString(json.type, "rectangle"));
    final String fillColor = Objects.toString(json.fillColor, "#808080");
    if (json.coords == null) {
      throw new IllegalArgumentException("coords must be an object");
    }
    return new AnnotationEntry(
        id,
        type,
        fillColor,
        toCoords(type, json.coords),
        parseBoolean(json.lock, false),
        parseBoolean(json.visible, true));
  }

  private static boolean parseBoolean(final Object source, final boolean defaultValue) {
    if (source instanceof Boolean value) {
      return value;
    }
    if (source instanceof Number number) {
      return number.intValue() != 0;
    }
    return defaultValue;
  }

  private static AnnotationCoordsJson toCoordsJson(
      final AnnotationType type,
      final AnnotationCoords coords) {
    return switch (type) {
      case RECTANGLE ->
          new AnnotationCoordsJson(coords.x(), coords.y(), coords.width(), coords.height(), null,
              null);
      case POLYGON ->
          new AnnotationCoordsJson(null, null, null, null, toPointJsonList(coords.points()), null);
      case POSE2D -> new AnnotationCoordsJson(
          coords.x(),
          coords.y(),
          coords.width(),
          coords.height(),
          toPointJsonList(coords.points()),
          null);
      case OBB ->
          new AnnotationCoordsJson(null, null, null, null, null, toPointJsonList(coords.corners()));
    };
  }

  private static AnnotationCoords toCoords(
      final AnnotationType type,
      final AnnotationCoordsJson json) {
    return switch (type) {
      case RECTANGLE -> AnnotationCoords.rectangle(
          requireDouble(json.x, "x"),
          requireDouble(json.y, "y"),
          requireDouble(json.width, "width"),
          requireDouble(json.height, "height"));
      case POLYGON -> AnnotationCoords.polygon(toPoints(json.points));
      case POSE2D -> AnnotationCoords.pose(
          requireDouble(json.x, "x"),
          requireDouble(json.y, "y"),
          requireDouble(json.width, "width"),
          requireDouble(json.height, "height"),
          toPoints(json.points));
      case OBB -> AnnotationCoords.obb(ObbCorners.normalize(toPoints(json.corners)));
    };
  }

  private static double requireDouble(final Double value, final String field) {
    if (value == null) {
      throw new IllegalArgumentException("coords." + field + " is required");
    }
    return value;
  }

  private static List<NormPointJson> toPointJsonList(final List<NormPoint> points) {
    return points.stream().map(AnnotationJsonMapper::toPointJson).toList();
  }

  private static NormPointJson toPointJson(final NormPoint point) {
    final Integer visibility = point.visibility() == 2 ? null : point.visibility();
    return new NormPointJson(point.x(), point.y(), visibility);
  }

  private static List<NormPoint> toPoints(final List<NormPointJson> jsonPoints) {
    if (jsonPoints == null || jsonPoints.isEmpty()) {
      return List.of();
    }
    return jsonPoints.stream()
        .filter(Objects::nonNull)
        .map(pt -> new NormPoint(pt.x, pt.y, pt.v == null ? 2 : pt.v))
        .toList();
  }
}
