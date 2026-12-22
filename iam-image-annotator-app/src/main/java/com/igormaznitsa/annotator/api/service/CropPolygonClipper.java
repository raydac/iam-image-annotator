package com.igormaznitsa.annotator.api.service;

import static java.lang.Math.abs;
import static java.lang.Math.hypot;

import com.igormaznitsa.annotator.api.model.NormPoint;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

final class CropPolygonClipper {

  private static final double MIN_EDGE_PX = 1e-6;
  private static final double MIN_AREA_PX_SQ = 4.0;

  private CropPolygonClipper() {
  }

  static Optional<List<NormPoint>> clipNormPolygonToCrop(
      final List<NormPoint> polygon,
      final int imageWidth,
      final int imageHeight,
      final double cropLeft,
      final double cropTop,
      final double cropRight,
      final double cropBottom) {
    if (polygon.size() < 3) {
      return Optional.empty();
    }
    final List<double[]> ring = polygon.stream()
        .map(point -> new double[] {
            point.x() * imageWidth,
            point.y() * imageHeight})
        .toList();
    List<double[]> clipped = clipRingToRect(ring, cropLeft, cropTop, cropRight, cropBottom);
    clipped = dedupeRing(clipped);
    if (clipped.size() < 3 || polygonAreaSq(clipped) < MIN_AREA_PX_SQ) {
      return Optional.empty();
    }
    final double cropWidth = cropRight - cropLeft;
    final double cropHeight = cropBottom - cropTop;
    return Optional.of(clipped.stream()
        .map(coords -> NormPoint.of(
            (coords[0] - cropLeft) / cropWidth,
            (coords[1] - cropTop) / cropHeight))
        .toList());
  }

  static boolean isPixelInsideCrop(
      final NormPoint point,
      final int imageWidth,
      final int imageHeight,
      final double cropLeft,
      final double cropTop,
      final double cropRight,
      final double cropBottom) {
    final double px = point.x() * imageWidth;
    final double py = point.y() * imageHeight;
    return px >= cropLeft && px <= cropRight && py >= cropTop && py <= cropBottom;
  }

  private static List<double[]> clipRingToRect(
      final List<double[]> input,
      final double left,
      final double top,
      final double right,
      final double bottom) {
    List<double[]> output = clipEdge(
        input,
        (point, edge) -> point[0] >= edge,
        (start, end, edge) -> intersectVertical(start, end, edge),
        left);
    output = clipEdge(
        output,
        (point, edge) -> point[0] <= edge,
        (start, end, edge) -> intersectVertical(start, end, edge),
        right);
    output = clipEdge(
        output,
        (point, edge) -> point[1] >= edge,
        (start, end, edge) -> intersectHorizontal(start, end, edge),
        top);
    output = clipEdge(
        output,
        (point, edge) -> point[1] <= edge,
        (start, end, edge) -> intersectHorizontal(start, end, edge),
        bottom);
    return output;
  }

  private static List<double[]> clipEdge(
      final List<double[]> input,
      final InsideAtEdge inside,
      final IntersectAtEdge intersect,
      final double edge) {
    if (input.isEmpty()) {
      return List.of();
    }
    final List<double[]> output = new ArrayList<>();
    double[] previous = input.getLast();
    boolean previousInside = inside.inside(previous, edge);
    for (final double[] current : input) {
      final boolean currentInside = inside.inside(current, edge);
      if (currentInside) {
        if (!previousInside) {
          output.add(intersect.intersect(previous, current, edge));
        }
        output.add(current);
      } else if (previousInside) {
        output.add(intersect.intersect(previous, current, edge));
      }
      previous = current;
      previousInside = currentInside;
    }
    return output;
  }

  private static double[] intersectVertical(
      final double[] a,
      final double[] b,
      final double x) {
    final double dx = b[0] - a[0];
    if (abs(dx) < MIN_EDGE_PX) {
      return new double[] {x, a[1]};
    }
    final double t = (x - a[0]) / dx;
    return new double[] {x, a[1] + t * (b[1] - a[1])};
  }

  private static double[] intersectHorizontal(
      final double[] a,
      final double[] b,
      final double y) {
    final double dy = b[1] - a[1];
    if (abs(dy) < MIN_EDGE_PX) {
      return new double[] {a[0], y};
    }
    final double t = (y - a[1]) / dy;
    return new double[] {a[0] + t * (b[0] - a[0]), y};
  }

  private static List<double[]> dedupeRing(final List<double[]> ring) {
    if (ring.size() < 2) {
      return ring;
    }
    final List<double[]> result = new ArrayList<>();
    double[] previous = ring.getFirst();
    result.add(previous);
    for (int i = 1; i < ring.size(); i++) {
      final double[] current = ring.get(i);
      if (hypot(current[0] - previous[0], current[1] - previous[1]) >= MIN_EDGE_PX) {
        result.add(current);
        previous = current;
      }
    }
    if (result.size() >= 2) {
      final double[] first = result.getFirst();
      final double[] last = result.getLast();
      if (hypot(first[0] - last[0], first[1] - last[1]) < MIN_EDGE_PX) {
        result.removeLast();
      }
    }
    return result;
  }

  private static double polygonAreaSq(final List<double[]> ring) {
    double sum = 0.0;
    for (int i = 0; i < ring.size(); i++) {
      final double[] a = ring.get(i);
      final double[] b = ring.get((i + 1) % ring.size());
      sum += a[0] * b[1] - b[0] * a[1];
    }
    return abs(sum) * 0.5;
  }

  @FunctionalInterface
  private interface InsideAtEdge {
    boolean inside(double[] point, double edge);
  }

  @FunctionalInterface
  private interface IntersectAtEdge {
    double[] intersect(double[] start, double[] end, double edge);
  }
}