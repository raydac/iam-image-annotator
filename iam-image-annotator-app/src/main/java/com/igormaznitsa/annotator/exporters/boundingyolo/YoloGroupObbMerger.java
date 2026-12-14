package com.igormaznitsa.annotator.exporters.boundingyolo;

import static java.lang.Math.hypot;
import static java.lang.Math.max;

import com.igormaznitsa.annotator.api.model.NormPoint;
import com.igormaznitsa.annotator.api.model.ObbCorners;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

final class YoloGroupObbMerger {

  private static final double EPSILON = 1e-9d;

  private YoloGroupObbMerger() {
  }

  static Optional<List<NormPoint>> minimumAreaObb(
      final List<NormPoint> points,
      final int imageWidth,
      final int imageHeight) {
    if (points == null || points.size() < 3) {
      return Optional.empty();
    }
    final double width = max(1, imageWidth);
    final double height = max(1, imageHeight);

    final List<PxPoint> pixelPoints = points.stream()
        .filter(pt -> pt != null && Double.isFinite(pt.x()) && Double.isFinite(pt.y()))
        .map(pt -> new PxPoint(pt.x() * width, pt.y() * height))
        .toList();
    if (pixelPoints.size() < 3) {
      return Optional.empty();
    }

    final List<PxPoint> hull = convexHull(pixelPoints);
    if (hull.size() < 3) {
      return Optional.empty();
    }

    double bestArea = Double.POSITIVE_INFINITY;
    List<PxPoint> bestCorners = null;

    for (int i = 0; i < hull.size(); i++) {
      final PxPoint a = hull.get(i);
      final PxPoint b = hull.get((i + 1) % hull.size());
      final double edgeLen = hypot(b.x() - a.x(), b.y() - a.y());
      if (edgeLen < EPSILON) {
        continue;
      }
      final double ux = (b.x() - a.x()) / edgeLen;
      final double uy = (b.y() - a.y()) / edgeLen;
      final double vx = -uy;
      final double vy = ux;

      double minU = Double.POSITIVE_INFINITY;
      double maxU = Double.NEGATIVE_INFINITY;
      double minV = Double.POSITIVE_INFINITY;
      double maxV = Double.NEGATIVE_INFINITY;
      for (final PxPoint pt : hull) {
        final double u = pt.x() * ux + pt.y() * uy;
        final double v = pt.x() * vx + pt.y() * vy;
        if (u < minU) {
          minU = u;
        }
        if (u > maxU) {
          maxU = u;
        }
        if (v < minV) {
          minV = v;
        }
        if (v > maxV) {
          maxV = v;
        }
      }

      final double area = (maxU - minU) * (maxV - minV);
      if (area > EPSILON && area < bestArea) {
        bestArea = area;
        bestCorners = List.of(
            new PxPoint(minU * ux + minV * vx, minU * uy + minV * vy),
            new PxPoint(maxU * ux + minV * vx, maxU * uy + minV * vy),
            new PxPoint(maxU * ux + maxV * vx, maxU * uy + maxV * vy),
            new PxPoint(minU * ux + maxV * vx, minU * uy + maxV * vy));
      }
    }

    if (bestCorners == null) {
      return Optional.empty();
    }

    final List<NormPoint> normalized = bestCorners.stream()
        .map(pt -> NormPoint.of(pt.x() / width, pt.y() / height))
        .toList();
    try {
      return Optional.of(ObbCorners.normalizeForYolo(normalized));
    } catch (final IllegalArgumentException ignored) {
      return Optional.empty();
    }
  }

  private static List<PxPoint> convexHull(final List<PxPoint> input) {
    final List<PxPoint> sorted = input.stream()
        .sorted(Comparator.comparingDouble(PxPoint::x).thenComparingDouble(PxPoint::y))
        .toList();

    final List<PxPoint> lower = new ArrayList<>();
    for (final PxPoint pt : sorted) {
      while (lower.size() >= 2 && cross(lower.get(lower.size() - 2), lower.getLast(), pt) <= 0.0d) {
        lower.removeLast();
      }
      lower.add(pt);
    }

    final List<PxPoint> upper = new ArrayList<>();
    for (int i = sorted.size() - 1; i >= 0; i--) {
      final PxPoint pt = sorted.get(i);
      while (upper.size() >= 2 && cross(upper.get(upper.size() - 2), upper.getLast(), pt) <= 0.0d) {
        upper.removeLast();
      }
      upper.add(pt);
    }

    lower.removeLast();
    upper.removeLast();
    lower.addAll(upper);
    return List.copyOf(lower);
  }

  private static double cross(final PxPoint o, final PxPoint a, final PxPoint b) {
    return (a.x() - o.x()) * (b.y() - o.y()) - (a.y() - o.y()) * (b.x() - o.x());
  }

  private record PxPoint(double x, double y) {
  }
}
