package com.igormaznitsa.annotator.exporters.boundingyolo;

import static java.lang.Math.abs;
import static java.lang.Math.clamp;

import com.igormaznitsa.annotator.api.model.AnnotationCoords;
import com.igormaznitsa.annotator.api.model.AnnotationDocument;
import com.igormaznitsa.annotator.api.model.AnnotationEntry;
import com.igormaznitsa.annotator.api.model.AnnotationGroup;
import com.igormaznitsa.annotator.api.model.NormPoint;
import com.igormaznitsa.annotator.api.service.EditorSession;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public final class SegmentYoloImageExporter extends AbstractYoloDatasetExporter {

  private static final String TITLE = "YOLO segmentation dataset";
  private static final int MIN_SEGMENT_POINTS = 3;
  private static final double MIN_POLYGON_AREA = 1e-6d;
  private static final double DUPLICATE_EPSILON = 1e-9d;

  public SegmentYoloImageExporter(final int firstClassId) {
    this(firstClassId, ignored -> true);
  }

  public SegmentYoloImageExporter(
      final int firstClassId,
      final Predicate<Map<String, Integer>> classConfirmation) {
    this(firstClassId, classConfirmation, ignored -> Optional.empty());
  }

  public SegmentYoloImageExporter(
      final int firstClassId,
      final Predicate<Map<String, Integer>> classConfirmation,
      final Function<Path, Optional<EditorSession>> openSessionResolver) {
    super(TITLE, firstClassId, classConfirmation, openSessionResolver);
  }

  @Override
  protected List<String> additionalDataYamlLines(final Map<String, Integer> classIds) {
    return List.of("task: segment", "nc: " + classIds.size());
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
      this.toGroupRawLabel(document, group, imageWidth, imageHeight).ifPresent(labels::add);
    }
    return List.copyOf(labels);
  }

  private Optional<YoloRawLabel> toGroupRawLabel(
      final AnnotationDocument document,
      final AnnotationGroup group,
      final int imageWidth,
      final int imageHeight) {
    final List<List<NormPoint>> memberPolygons = group.memberKeys().stream()
        .map(document::findByKey)
        .flatMap(Optional::stream)
        .filter(AnnotationEntry::visible)
        .map(this::validSegmentPoints)
        .flatMap(Optional::stream)
        .toList();
    if (memberPolygons.isEmpty()) {
      return Optional.empty();
    }
    final List<NormPoint> merged =
        YoloGroupSegmentMerger.merge(memberPolygons, imageWidth, imageHeight);
    if (merged.size() < MIN_SEGMENT_POINTS) {
      return Optional.empty();
    }
    return this.pointBounds(merged)
        .map(bounds -> new YoloRawLabel(
            toYoloClassName(group.id()),
            classId -> this.formatSegmentLine(classId, merged),
            bounds));
  }

  private Optional<YoloRawLabel> toRawLabel(final AnnotationEntry entry) {
    return this.validSegmentPoints(entry)
        .flatMap(points -> this.pointBounds(points)
            .map(bounds -> new YoloRawLabel(
                this.normalizedClassName(entry),
                classId -> this.formatSegmentLine(classId, points),
                bounds)));
  }

  private Optional<List<NormPoint>> validSegmentPoints(final AnnotationEntry entry) {
    final List<NormPoint> points = this.sanitizePolygon(this.segmentPoints(entry));
    if (points.size() < MIN_SEGMENT_POINTS || this.polygonArea(points) < MIN_POLYGON_AREA) {
      return Optional.empty();
    }
    return Optional.of(points);
  }

  private List<NormPoint> segmentPoints(final AnnotationEntry entry) {
    return switch (entry.type()) {
      case RECTANGLE, POSE2D -> this.rectangleSegmentPoints(entry.coords());
      case POLYGON -> entry.coords().points();
      case OBB -> entry.coords().corners();
    };
  }

  private List<NormPoint> rectangleSegmentPoints(final AnnotationCoords coords) {
    if (coords.x() == null || coords.y() == null || coords.width() == null
        || coords.height() == null
        || !Double.isFinite(coords.x()) || !Double.isFinite(coords.y())
        || !Double.isFinite(coords.width()) || !Double.isFinite(coords.height())
        || coords.width() <= 0.0d || coords.height() <= 0.0d) {
      return List.of();
    }
    return List.of(
        NormPoint.of(coords.x(), coords.y()),
        NormPoint.of(coords.x() + coords.width(), coords.y()),
        NormPoint.of(coords.x() + coords.width(), coords.y() + coords.height()),
        NormPoint.of(coords.x(), coords.y() + coords.height()));
  }

  private List<NormPoint> sanitizePolygon(final List<NormPoint> rawPoints) {
    if (rawPoints == null || rawPoints.size() < MIN_SEGMENT_POINTS) {
      return List.of();
    }
    final List<NormPoint> sanitized = new ArrayList<>(rawPoints.size());
    for (final NormPoint point : rawPoints) {
      if (point == null || !Double.isFinite(point.x()) || !Double.isFinite(point.y())) {
        return List.of();
      }
      final NormPoint clamped = NormPoint.of(
          clamp(point.x(), 0.0d, 1.0d) + 0.0d,
          clamp(point.y(), 0.0d, 1.0d) + 0.0d);
      if (sanitized.isEmpty() || !this.isSamePoint(sanitized.getLast(), clamped)) {
        sanitized.add(clamped);
      }
    }
    while (sanitized.size() > 1 && this.isSamePoint(sanitized.getFirst(), sanitized.getLast())) {
      sanitized.removeLast();
    }
    return List.copyOf(sanitized);
  }

  private boolean isSamePoint(final NormPoint left, final NormPoint right) {
    return abs(left.x() - right.x()) < DUPLICATE_EPSILON
        && abs(left.y() - right.y()) < DUPLICATE_EPSILON;
  }

  private double polygonArea(final List<NormPoint> points) {
    double sum = 0.0d;
    final int count = points.size();
    for (int i = 0; i < count; i++) {
      final NormPoint current = points.get(i);
      final NormPoint next = points.get((i + 1) % count);
      sum += current.x() * next.y() - next.x() * current.y();
    }
    return abs(sum) * 0.5d;
  }

  private String formatSegmentLine(final int classId, final List<NormPoint> points) {
    return Stream.concat(
            Stream.of(Integer.toString(classId)),
            points.stream().flatMap(point -> Stream.of(
                this.formatCoordinate(point.x()),
                this.formatCoordinate(point.y()))))
        .collect(Collectors.joining(" "));
  }

  private String formatCoordinate(final double value) {
    return String.format(Locale.US, "%.6f", clamp(value, 0.0d, 1.0d) + 0.0d);
  }
}
