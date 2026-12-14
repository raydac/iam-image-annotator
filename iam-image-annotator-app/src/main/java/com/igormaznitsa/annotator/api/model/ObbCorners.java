package com.igormaznitsa.annotator.api.model;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Oriented box helpers aligned with
 * <a href="https://docs.ultralytics.com/datasets/obb/">YOLO OBB format</a>
 * ({@code class x1 y1 x2 y2 x3 y3 x4 y4}, normalized corners in order).
 */
public final class ObbCorners {

  private static final int CORNER_COUNT = 4;
  private static final double MIN_AREA = 1e-6;

  private ObbCorners() {
  }

  public static List<NormPoint> normalize(final List<NormPoint> corners) {
    requireCornerCount(corners);
    final List<NormPoint> ordered = orderClockwise(List.copyOf(corners));
    requireValidArea(ordered);
    return ordered;
  }

  public static List<NormPoint> fromThreePoints(final NormPoint p1, final NormPoint p2,
                                                final NormPoint p3) {
    final double p4x = p1.x() + (p3.x() - p2.x());
    final double p4y = p1.y() + (p3.y() - p2.y());
    return normalize(List.of(p1, p2, p3, NormPoint.of(p4x, p4y)));
  }

  public static void requireValid(final List<NormPoint> corners) {
    requireCornerCount(corners);
    requireValidArea(corners);
  }

  public static boolean isConvexNonDegenerate(final List<NormPoint> corners) {
    if (corners == null || corners.size() != CORNER_COUNT) {
      return false;
    }
    if (signedArea(corners) < MIN_AREA) {
      return false;
    }
    int expectedSign = 0;
    for (int i = 0; i < CORNER_COUNT; i++) {
      final NormPoint a = corners.get(i);
      final NormPoint b = corners.get((i + 1) % CORNER_COUNT);
      final NormPoint c = corners.get((i + 2) % CORNER_COUNT);
      final double cross = (b.x() - a.x()) * (c.y() - b.y()) - (b.y() - a.y()) * (c.x() - b.x());
      if (Math.abs(cross) < 1e-9) {
        return false;
      }
      final int sign = cross > 0.0 ? 1 : -1;
      if (expectedSign == 0) {
        expectedSign = sign;
      } else if (sign != expectedSign) {
        return false;
      }
    }
    return true;
  }

  private static void requireCornerCount(final List<NormPoint> corners) {
    if (corners == null || corners.size() != CORNER_COUNT) {
      throw new IllegalArgumentException("OBB requires exactly 4 corners (x1 y1 … x4 y4)");
    }
  }

  private static void requireValidArea(final List<NormPoint> corners) {
    if (signedArea(corners) < MIN_AREA) {
      throw new IllegalArgumentException("OBB corners are degenerate");
    }
  }

  public static String toYoloLine(final int classIndex, final List<NormPoint> corners) {
    final List<NormPoint> ordered = normalizeForYolo(corners);
    return String.format(
        Locale.US,
        "%d %.6f %.6f %.6f %.6f %.6f %.6f %.6f %.6f",
        classIndex,
        ordered.get(0).x() + 0.0d,
        ordered.get(0).y() + 0.0d,
        ordered.get(1).x() + 0.0d,
        ordered.get(1).y() + 0.0d,
        ordered.get(2).x() + 0.0d,
        ordered.get(2).y() + 0.0d,
        ordered.get(3).x() + 0.0d,
        ordered.get(3).y() + 0.0d);
  }

  public static List<NormPoint> normalizeForYolo(final List<NormPoint> corners) {
    requireCornerCount(corners);
    final List<NormPoint> clamped = new ArrayList<>(CORNER_COUNT);
    for (final NormPoint corner : corners) {
      if (corner == null || !Double.isFinite(corner.x()) || !Double.isFinite(corner.y())) {
        throw new IllegalArgumentException("OBB corner coordinates must be finite");
      }
      clamped.add(new NormPoint(
          Math.clamp(corner.x(), 0.0d, 1.0d) + 0.0d,
          Math.clamp(corner.y(), 0.0d, 1.0d) + 0.0d,
          corner.visibility()));
    }
    return normalize(clamped);
  }

  public static Map<String, Integer> classIndexMap(final List<AnnotationEntry> entries) {
    final Map<String, Integer> indices = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    for (final AnnotationEntry entry : entries) {
      indices.putIfAbsent(entry.id(), indices.size());
    }
    return indices;
  }

  private static List<NormPoint> orderClockwise(final List<NormPoint> corners) {
    double centerX = 0;
    double centerY = 0;
    for (final NormPoint corner : corners) {
      centerX += corner.x();
      centerY += corner.y();
    }
    centerX /= CORNER_COUNT;
    centerY /= CORNER_COUNT;
    final double cx = centerX;
    final double cy = centerY;
    final List<NormPoint> sorted = new ArrayList<>(corners);
    sorted.sort(Comparator.comparingDouble(point -> Math.atan2(point.y() - cy, point.x() - cx)));
    return List.copyOf(sorted);
  }

  private static double signedArea(final List<NormPoint> corners) {
    double sum = 0;
    for (int i = 0; i < CORNER_COUNT; i++) {
      final NormPoint a = corners.get(i);
      final NormPoint b = corners.get((i + 1) % CORNER_COUNT);
      sum += a.x() * b.y() - b.x() * a.y();
    }
    return Math.abs(sum) / 2.0;
  }
}
