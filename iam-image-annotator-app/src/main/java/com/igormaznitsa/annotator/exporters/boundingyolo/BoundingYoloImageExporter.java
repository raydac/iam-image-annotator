package com.igormaznitsa.annotator.exporters.boundingyolo;

import com.igormaznitsa.annotator.api.model.AnnotationCoords;
import com.igormaznitsa.annotator.api.model.AnnotationDocument;
import com.igormaznitsa.annotator.api.model.AnnotationEntry;
import com.igormaznitsa.annotator.api.model.AnnotationGroup;
import com.igormaznitsa.annotator.api.service.EditorSession;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;

public final class BoundingYoloImageExporter extends AbstractYoloDatasetExporter {

  private static final String TITLE = "YOLO bounding boxes dataset";

  public BoundingYoloImageExporter(final int firstClassId) {
    this(firstClassId, ignored -> true);
  }

  public BoundingYoloImageExporter(
      final int firstClassId,
      final Predicate<Map<String, Integer>> classConfirmation) {
    this(firstClassId, classConfirmation, ignored -> Optional.empty());
  }

  public BoundingYoloImageExporter(
      final int firstClassId,
      final Predicate<Map<String, Integer>> classConfirmation,
      final Function<Path, Optional<EditorSession>> openSessionResolver) {
    super(TITLE, firstClassId, classConfirmation, openSessionResolver);
  }

  static String toYoloClassName(final String className) {
    return AbstractYoloDatasetExporter.toYoloClassName(className);
  }

  @Override
  protected List<YoloRawLabel> rawLabelsOf(
      final AnnotationDocument document,
      final int imageWidth,
      final int imageHeight) {
    final Set<String> groupedKeys = document.groups().stream()
        .flatMap(group -> group.memberKeys().stream())
        .collect(Collectors.toSet());

    final List<YoloRawLabel> labels = new ArrayList<>();
    document.entries().stream()
        .filter(AnnotationEntry::visible)
        .filter(entry -> !groupedKeys.contains(entry.key()))
        .map(this::toRawLabel)
        .flatMap(Optional::stream)
        .forEach(labels::add);

    for (final AnnotationGroup group : document.groups()) {
      this.toGroupRawLabel(document, group).ifPresent(labels::add);
    }
    return List.copyOf(labels);
  }

  private Optional<YoloRawLabel> toGroupRawLabel(
      final AnnotationDocument document,
      final AnnotationGroup group) {
    final List<YoloBoundingBox.Bounds> memberBounds = group.memberKeys().stream()
        .map(document::findByKey)
        .flatMap(Optional::stream)
        .filter(AnnotationEntry::visible)
        .map(this::entryBounds)
        .flatMap(Optional::stream)
        .toList();
    if (memberBounds.isEmpty()) {
      return Optional.empty();
    }
    final double minX =
        memberBounds.stream().mapToDouble(YoloBoundingBox.Bounds::minX).min().orElseThrow();
    final double minY =
        memberBounds.stream().mapToDouble(YoloBoundingBox.Bounds::minY).min().orElseThrow();
    final double maxX =
        memberBounds.stream().mapToDouble(YoloBoundingBox.Bounds::maxX).max().orElseThrow();
    final double maxY =
        memberBounds.stream().mapToDouble(YoloBoundingBox.Bounds::maxY).max().orElseThrow();
    final String className = toYoloClassName(group.id());
    return this.createBounds(minX, minY, maxX, maxY)
        .map(bounds -> new YoloRawLabel(
            className,
            classId -> YoloBoundingBox.of(className, classId, bounds).toLabelLine(),
            bounds));
  }

  private Optional<YoloRawLabel> toRawLabel(final AnnotationEntry entry) {
    return this.entryBounds(entry).map(value -> this.toRawLabel(entry, value));
  }

  private Optional<YoloBoundingBox.Bounds> entryBounds(final AnnotationEntry entry) {
    final AnnotationCoords coords = entry.coords();
    return switch (entry.type()) {
      case RECTANGLE, POSE2D -> this.rectangleBounds(coords);
      case POLYGON -> this.pointBounds(coords.points());
      case OBB -> this.pointBounds(coords.corners());
    };
  }

  private YoloRawLabel toRawLabel(
      final AnnotationEntry entry,
      final YoloBoundingBox.Bounds bounds) {
    final String className = this.normalizedClassName(entry);
    return new YoloRawLabel(
        className,
        classId -> YoloBoundingBox.of(className, classId, bounds).toLabelLine(),
        bounds);
  }

  private Optional<YoloBoundingBox.Bounds> rectangleBounds(final AnnotationCoords coords) {
    if (coords.x() == null || coords.y() == null || coords.width() == null
        || coords.height() == null
        || !Double.isFinite(coords.x()) || !Double.isFinite(coords.y())
        || !Double.isFinite(coords.width()) || !Double.isFinite(coords.height())
        || coords.width() <= 0.0d || coords.height() <= 0.0d) {
      return Optional.empty();
    }
    return this.createBounds(
        coords.x(),
        coords.y(),
        coords.x() + coords.width(),
        coords.y() + coords.height());
  }

  private Optional<YoloBoundingBox.Bounds> createBounds(
      final double minX,
      final double minY,
      final double maxX,
      final double maxY) {
    try {
      return Optional.of(new YoloBoundingBox.Bounds(minX, minY, maxX, maxY));
    } catch (final IllegalArgumentException ignored) {
      return Optional.empty();
    }
  }
}
