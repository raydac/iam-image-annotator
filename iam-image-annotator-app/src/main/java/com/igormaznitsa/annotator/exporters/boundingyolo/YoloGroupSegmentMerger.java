package com.igormaznitsa.annotator.exporters.boundingyolo;

import static java.lang.Math.abs;
import static java.lang.Math.clamp;
import static java.lang.Math.max;

import com.igormaznitsa.annotator.api.model.NormPoint;
import java.awt.geom.Area;
import java.awt.geom.Path2D;
import java.awt.geom.PathIterator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

final class YoloGroupSegmentMerger {

  private static final int MIN_POLYGON_POINTS = 3;
  private static final double MIN_POLYGON_AREA = 1e-6d;
  private static final double DUPLICATE_EPSILON = 1e-9d;

  private YoloGroupSegmentMerger() {
  }

  static List<NormPoint> merge(
      final List<List<NormPoint>> polygons,
      final int imageWidth,
      final int imageHeight) {
    if (polygons == null || polygons.isEmpty()) {
      return List.of();
    }
    if (polygons.size() == 1) {
      return List.copyOf(polygons.getFirst());
    }

    final double width = max(1, imageWidth);
    final double height = max(1, imageHeight);
    final List<List<NormPoint>> normalized = polygons.stream()
        .filter(poly -> poly != null && poly.size() >= MIN_POLYGON_POINTS)
        .map(List::copyOf)
        .toList();
    if (normalized.isEmpty()) {
      return List.of();
    }
    if (normalized.size() == 1) {
      return normalized.getFirst();
    }

    final List<List<NormPoint>> components = hasAnyOverlap(normalized, width, height)
        ? unionPolygons(normalized, width, height)
        : normalized;
    if (components.isEmpty()) {
      return List.of();
    }
    if (components.size() == 1) {
      return components.getFirst();
    }

    final List<List<NormPoint>> ordered = orderByNearestNeighbor(components, width, height);
    return bridgeUltralyticsMultiSegment(ordered, width, height);
  }

  private static boolean hasAnyOverlap(
      final List<List<NormPoint>> polygons,
      final double width,
      final double height) {
    final List<double[]> boxes =
        polygons.stream().map(YoloGroupSegmentMerger::boundingBox).toList();
    for (int i = 0; i < polygons.size(); i++) {
      for (int j = i + 1; j < polygons.size(); j++) {
        if (!boxesOverlap(boxes.get(i), boxes.get(j))) {
          continue;
        }
        final Area area = toPixelArea(polygons.get(i), width, height);
        area.intersect(toPixelArea(polygons.get(j), width, height));
        if (!area.isEmpty()) {
          return true;
        }
      }
    }
    return false;
  }

  private static List<List<NormPoint>> unionPolygons(
      final List<List<NormPoint>> polygons,
      final double width,
      final double height) {
    final Area union = new Area();
    for (final List<NormPoint> poly : polygons) {
      union.add(toPixelArea(poly, width, height));
    }
    if (union.isEmpty()) {
      return List.of();
    }

    final List<List<NormPoint>> contours = new ArrayList<>();
    final double[] coords = new double[6];
    List<NormPoint> current = null;
    for (final PathIterator it = union.getPathIterator(null); !it.isDone(); it.next()) {
      final int segType = it.currentSegment(coords);
      switch (segType) {
        case PathIterator.SEG_MOVETO -> {
          addValidContour(contours, current);
          current = new ArrayList<>();
          current.add(toNormalizedPoint(coords[0], coords[1], width, height));
        }
        case PathIterator.SEG_LINETO -> {
          if (current != null) {
            current.add(toNormalizedPoint(coords[0], coords[1], width, height));
          }
        }
        case PathIterator.SEG_CLOSE -> {
          addValidContour(contours, current);
          current = null;
        }
        default -> {
          // Polygon union produces only linear segments.
        }
      }
    }
    addValidContour(contours, current);
    return List.copyOf(contours);
  }

  private static void addValidContour(
      final List<List<NormPoint>> target,
      final List<NormPoint> raw) {
    if (raw == null || raw.size() < MIN_POLYGON_POINTS) {
      return;
    }
    final List<NormPoint> cleaned = new ArrayList<>(raw.size());
    for (final NormPoint pt : raw) {
      if (cleaned.isEmpty() || !samePoint(cleaned.getLast(), pt)) {
        cleaned.add(pt);
      }
    }
    while (cleaned.size() > 1 && samePoint(cleaned.getFirst(), cleaned.getLast())) {
      cleaned.removeLast();
    }
    if (cleaned.size() >= MIN_POLYGON_POINTS && polygonArea(cleaned) >= MIN_POLYGON_AREA) {
      target.add(List.copyOf(cleaned));
    }
  }

  private static List<List<NormPoint>> orderByNearestNeighbor(
      final List<List<NormPoint>> components,
      final double width,
      final double height) {
    final List<List<NormPoint>> remaining = new ArrayList<>(components);
    final List<List<NormPoint>> ordered = new ArrayList<>(components.size());
    ordered.add(remaining.removeFirst());

    while (!remaining.isEmpty()) {
      final List<NormPoint> tail = ordered.getLast();
      int bestIdx = 0;
      double bestDistSq = Double.POSITIVE_INFINITY;
      for (int i = 0; i < remaining.size(); i++) {
        final double distSq = closestVertexDistanceSq(tail, remaining.get(i), width, height);
        if (distSq < bestDistSq) {
          bestDistSq = distSq;
          bestIdx = i;
        }
      }
      ordered.add(remaining.remove(bestIdx));
    }
    return ordered;
  }

  /**
   * Implements Ultralytics' {@code merge_multi_segment} two-pass closest-vertex bridging so
   * disjoint parts of one instance form a single closed polygon with zero-width return seams.
   */
  private static List<NormPoint> bridgeUltralyticsMultiSegment(
      final List<List<NormPoint>> inputSegments,
      final double width,
      final double height) {
    final int count = inputSegments.size();
    final List<List<NormPoint>> segments = new ArrayList<>(count);
    final List<int[]> bridgeIndices = new ArrayList<>(count);
    for (int i = 0; i < count; i++) {
      segments.add(new ArrayList<>(inputSegments.get(i)));
      bridgeIndices.add(i == 0 || i == count - 1 ? new int[1] : new int[2]);
    }

    for (int i = 1; i < count; i++) {
      final int[] pair = closestVertexIndices(segments.get(i - 1), segments.get(i), width, height);
      if (i - 1 == 0) {
        bridgeIndices.getFirst()[0] = pair[0];
      } else {
        bridgeIndices.get(i - 1)[1] = pair[0];
      }
      bridgeIndices.get(i)[0] = pair[1];
    }

    final List<NormPoint> merged = new ArrayList<>();
    for (int i = 0; i < count; i++) {
      final int[] idx = bridgeIndices.get(i);
      List<NormPoint> seg = segments.get(i);
      if (idx.length == 2 && idx[0] > idx[1]) {
        final int n = seg.size();
        idx[0] = n - 1 - idx[0];
        idx[1] = n - 1 - idx[1];
        Collections.reverse(seg);
      }
      final List<NormPoint> rolledClosed = rotateAndClose(seg, idx[0]);
      segments.set(i, rolledClosed);

      if (i == 0 || i == count - 1) {
        merged.addAll(rolledClosed);
      } else {
        final int endInclusive = idx[1] - idx[0];
        for (int j = 0; j <= endInclusive; j++) {
          merged.add(rolledClosed.get(j));
        }
      }
    }

    for (int i = count - 2; i >= 1; i--) {
      final int[] idx = bridgeIndices.get(i);
      final List<NormPoint> rolledClosed = segments.get(i);
      final int start = abs(idx[1] - idx[0]);
      for (int j = start; j < rolledClosed.size(); j++) {
        merged.add(rolledClosed.get(j));
      }
    }

    final List<NormPoint> compacted = new ArrayList<>(merged.size());
    for (final NormPoint pt : merged) {
      if (compacted.isEmpty() || !samePoint(compacted.getLast(), pt)) {
        compacted.add(pt);
      }
    }
    return List.copyOf(compacted);
  }

  private static List<NormPoint> rotateAndClose(
      final List<NormPoint> segment,
      final int startIndex) {
    final int size = segment.size();
    final List<NormPoint> result = new ArrayList<>(size + 1);
    for (int i = 0; i < size; i++) {
      result.add(segment.get((startIndex + i) % size));
    }
    result.add(segment.get(startIndex % size));
    return result;
  }

  private static int[] closestVertexIndices(
      final List<NormPoint> first,
      final List<NormPoint> second,
      final double width,
      final double height) {
    int bestI = 0;
    int bestJ = 0;
    double bestDistSq = Double.POSITIVE_INFINITY;
    for (int i = 0; i < first.size(); i++) {
      final NormPoint a = first.get(i);
      for (int j = 0; j < second.size(); j++) {
        final NormPoint b = second.get(j);
        final double dx = (a.x() - b.x()) * width;
        final double dy = (a.y() - b.y()) * height;
        final double distSq = dx * dx + dy * dy;
        if (distSq < bestDistSq) {
          bestDistSq = distSq;
          bestI = i;
          bestJ = j;
        }
      }
    }
    return new int[] {bestI, bestJ};
  }

  private static double closestVertexDistanceSq(
      final List<NormPoint> first,
      final List<NormPoint> second,
      final double width,
      final double height) {
    final int[] idx = closestVertexIndices(first, second, width, height);
    final NormPoint a = first.get(idx[0]);
    final NormPoint b = second.get(idx[1]);
    final double dx = (a.x() - b.x()) * width;
    final double dy = (a.y() - b.y()) * height;
    return dx * dx + dy * dy;
  }

  private static Area toPixelArea(
      final List<NormPoint> polygon,
      final double width,
      final double height) {
    final Path2D.Double path = new Path2D.Double();
    final NormPoint first = polygon.getFirst();
    path.moveTo(first.x() * width, first.y() * height);
    for (int i = 1; i < polygon.size(); i++) {
      final NormPoint pt = polygon.get(i);
      path.lineTo(pt.x() * width, pt.y() * height);
    }
    path.closePath();
    return new Area(path);
  }

  private static NormPoint toNormalizedPoint(
      final double px,
      final double py,
      final double width,
      final double height) {
    return NormPoint.of(
        clamp(px / width, 0.0d, 1.0d) + 0.0d,
        clamp(py / height, 0.0d, 1.0d) + 0.0d);
  }

  private static double[] boundingBox(final List<NormPoint> points) {
    double minX = Double.POSITIVE_INFINITY;
    double minY = Double.POSITIVE_INFINITY;
    double maxX = Double.NEGATIVE_INFINITY;
    double maxY = Double.NEGATIVE_INFINITY;
    for (final NormPoint pt : points) {
      minX = Math.min(minX, pt.x());
      minY = Math.min(minY, pt.y());
      maxX = Math.max(maxX, pt.x());
      maxY = Math.max(maxY, pt.y());
    }
    return new double[] {minX, minY, maxX, maxY};
  }

  private static boolean boxesOverlap(final double[] a, final double[] b) {
    return a[0] <= b[2] + DUPLICATE_EPSILON
        && a[2] >= b[0] - DUPLICATE_EPSILON
        && a[1] <= b[3] + DUPLICATE_EPSILON
        && a[3] >= b[1] - DUPLICATE_EPSILON;
  }

  private static boolean samePoint(final NormPoint a, final NormPoint b) {
    return abs(a.x() - b.x()) <= DUPLICATE_EPSILON && abs(a.y() - b.y()) <= DUPLICATE_EPSILON;
  }

  private static double polygonArea(final List<NormPoint> points) {
    double sum = 0.0d;
    for (int i = 0; i < points.size(); i++) {
      final NormPoint a = points.get(i);
      final NormPoint b = points.get((i + 1) % points.size());
      sum += a.x() * b.y() - b.x() * a.y();
    }
    return abs(sum) * 0.5d;
  }
}
