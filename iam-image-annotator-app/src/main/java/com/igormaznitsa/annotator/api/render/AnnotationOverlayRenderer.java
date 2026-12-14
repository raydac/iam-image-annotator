package com.igormaznitsa.annotator.api.render;

import static java.lang.Math.abs;
import static java.lang.Math.clamp;
import static java.lang.Math.max;
import static java.lang.Math.min;
import static java.util.Objects.requireNonNull;

import com.igormaznitsa.annotator.api.model.AnnotationColors;
import com.igormaznitsa.annotator.api.model.AnnotationCoords;
import com.igormaznitsa.annotator.api.model.AnnotationDocument;
import com.igormaznitsa.annotator.api.model.AnnotationEntry;
import com.igormaznitsa.annotator.api.model.AnnotationGroup;
import com.igormaznitsa.annotator.api.model.NormPoint;
import com.igormaznitsa.annotator.api.model.ObbCorners;
import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.Optional;

public final class AnnotationOverlayRenderer {

  private static final float FILL_ALPHA = 0.35f;
  private static final float DRAFT_FILL_ALPHA = 0.40f;
  private static final float HALO_ALPHA = 0.92f;
  private static final float STROKE_ALPHA = 1.0f;
  private static final double MIN_ZOOM = 0.05;
  private static final Color DRAFT_COLOR = new Color(255, 220, 0);
  private static final Color DRAFT_CLOSE_SNAP_COLOR = new Color(80, 235, 130);
  private static final Color DRAFT_OUTLINE = new Color(0, 0, 0, 200);
  private static final Color SELECTED_ACCENT = new Color(80, 235, 95);
  private static final Color SELECTED_LOCKED_ACCENT = new Color(255, 200, 60);
  private static final Color HIDDEN_PREVIEW_STROKE = new Color(210, 210, 210);
  private static final BasicStroke HIDDEN_PREVIEW_DASHED_STROKE = new BasicStroke(
      2.0f,
      BasicStroke.CAP_ROUND,
      BasicStroke.JOIN_ROUND,
      0.0f,
      new float[] {8.0f, 6.0f},
      0.0f);

  private static List<NormPoint> clampPoints(final List<NormPoint> points) {
    return points.stream()
        .map(p -> new NormPoint(clamp(p.x(), 0.0, 1.0), clamp(p.y(), 0.0, 1.0), p.visibility()))
        .toList();
  }

  private void paintPreviewAnnotations(
      final Graphics2D graphics,
      final int imageWidth,
      final int imageHeight,
      final AnnotationDocument document) {
    for (final AnnotationEntry entry : document.entries()) {
      if (entry.visible()) {
        this.paintAnnotation(graphics, imageWidth, imageHeight, entry, true, false);
      } else {
        this.paintHiddenPreviewAnnotation(graphics, imageWidth, imageHeight, entry);
      }
    }
  }

  public void paintAnnotations(
      final Graphics2D graphics,
      final int imageWidth,
      final int imageHeight,
      final AnnotationDocument document,
      final boolean filled) {
    for (final AnnotationEntry entry : document.entries()) {
      if (!entry.visible()) {
        continue;
      }
      this.paintAnnotation(graphics, imageWidth, imageHeight, entry, filled, false);
    }
  }

  public void paintAnnotation(
      final Graphics2D graphics,
      final int imageWidth,
      final int imageHeight,
      final AnnotationEntry entry,
      final boolean filled,
      final boolean selected) {
    this.paintAnnotation(graphics, imageWidth, imageHeight, entry, filled, selected, 1.0);
  }

  private static double safeZoom(final double zoom) {
    return max(MIN_ZOOM, zoom);
  }

  public BufferedImage compose(final BufferedImage base, final AnnotationDocument document) {
    requireNonNull(base, "base");
    final BufferedImage composed = new BufferedImage(
        base.getWidth(),
        base.getHeight(),
        BufferedImage.TYPE_INT_ARGB);
    final Graphics2D graphics = composed.createGraphics();
    try {
      graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
      graphics.drawImage(base, 0, 0, null);
      this.paintPreviewAnnotations(graphics, base.getWidth(), base.getHeight(), document);
      this.paintGroups(graphics, base.getWidth(), base.getHeight(), document, 1.0);
    } finally {
      graphics.dispose();
    }
    return composed;
  }

  public void paintGroups(
      final Graphics2D graphics,
      final int imageWidth,
      final int imageHeight,
      final AnnotationDocument document,
      final double zoom) {
    final double scale = safeZoom(zoom);
    final float haloWidth = (float) (4.0 / scale);
    final float lineWidth = (float) (2.0 / scale);
    final double dotRadius = 3.5 / scale;
    final double hubRadius = 7.0 / scale;

    for (final AnnotationGroup group : document.groups()) {
      final List<NormPoint> centers = group.memberKeys().stream()
          .map(document::findByKey)
          .flatMap(Optional::stream)
          .filter(AnnotationEntry::visible)
          .map(this::entryCentroid)
          .toList();
      if (centers.size() < AnnotationGroup.MIN_MEMBERS) {
        continue;
      }
      double sumX = 0.0;
      double sumY = 0.0;
      for (final NormPoint pt : centers) {
        sumX += pt.x();
        sumY += pt.y();
      }
      final double gx = (sumX / centers.size()) * imageWidth;
      final double gy = (sumY / centers.size()) * imageHeight;

      graphics.setComposite(AlphaComposite.SrcOver);
      for (final NormPoint pt : centers) {
        final double mx = pt.x() * imageWidth;
        final double my = pt.y() * imageHeight;
        graphics.setStroke(
            new BasicStroke(haloWidth, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        graphics.setColor(Color.BLACK);
        graphics.draw(new Line2D.Double(mx, my, gx, gy));
        graphics.setStroke(
            new BasicStroke(lineWidth, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        graphics.setColor(new Color(0, 225, 255));
        graphics.draw(new Line2D.Double(mx, my, gx, gy));

        graphics.setColor(Color.BLACK);
        graphics.fill(new Ellipse2D.Double(
            mx - dotRadius - 1.0 / scale, my - dotRadius - 1.0 / scale,
            (dotRadius + 1.0 / scale) * 2.0, (dotRadius + 1.0 / scale) * 2.0));
        graphics.setColor(Color.WHITE);
        graphics.fill(new Ellipse2D.Double(
            mx - dotRadius, my - dotRadius, dotRadius * 2.0, dotRadius * 2.0));
      }

      graphics.setColor(Color.BLACK);
      graphics.fill(new Ellipse2D.Double(
          gx - hubRadius - 2.0 / scale, gy - hubRadius - 2.0 / scale,
          (hubRadius + 2.0 / scale) * 2.0, (hubRadius + 2.0 / scale) * 2.0));
      graphics.setColor(Color.WHITE);
      graphics.fill(new Ellipse2D.Double(
          gx - hubRadius - 0.8 / scale, gy - hubRadius - 0.8 / scale,
          (hubRadius + 0.8 / scale) * 2.0, (hubRadius + 0.8 / scale) * 2.0));
      graphics.setColor(new Color(0, 200, 240));
      graphics.fill(new Ellipse2D.Double(
          gx - hubRadius + 0.6 / scale, gy - hubRadius + 0.6 / scale,
          (hubRadius - 0.6 / scale) * 2.0, (hubRadius - 0.6 / scale) * 2.0));
    }
  }

  private NormPoint entryCentroid(final AnnotationEntry entry) {
    final AnnotationCoords coords = entry.coords();
    return switch (entry.type()) {
      case RECTANGLE, POSE2D -> NormPoint.of(
          coords.x() + coords.width() / 2.0,
          coords.y() + coords.height() / 2.0);
      case POLYGON -> this.averagePoints(coords.points());
      case OBB -> this.averagePoints(coords.corners());
    };
  }

  private NormPoint averagePoints(final List<NormPoint> points) {
    if (points == null || points.isEmpty()) {
      return NormPoint.of(0.5, 0.5);
    }
    double sx = 0.0;
    double sy = 0.0;
    for (final NormPoint pt : points) {
      sx += pt.x();
      sy += pt.y();
    }
    return NormPoint.of(sx / points.size(), sy / points.size());
  }

  private void paintHiddenPreviewRectangle(
      final Graphics2D graphics,
      final int imageWidth,
      final int imageHeight,
      final AnnotationCoords coords) {
    graphics.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 1.0f));
    graphics.setColor(HIDDEN_PREVIEW_STROKE);
    graphics.draw(new Rectangle2D.Double(
        coords.x() * imageWidth,
        coords.y() * imageHeight,
        coords.width() * imageWidth,
        coords.height() * imageHeight));
  }

  public void paintAnnotation(
      final Graphics2D graphics,
      final int imageWidth,
      final int imageHeight,
      final AnnotationEntry entry,
      final boolean filled,
      final boolean selected,
      final double zoom) {
    if (!entry.visible()) {
      return;
    }
    final Color strokeColor = entry.strokeColor();
    final Color haloColor = AnnotationColors.contrastHaloColor(entry.fillColorHex());
    final Color fillColor = entry.fillColor();
    final AnnotationCoords coords = entry.coords();
    final double effectiveZoom = safeZoom(zoom);
    switch (entry.type()) {
      case RECTANGLE -> this.paintRectangle(
          graphics, imageWidth, imageHeight, haloColor, strokeColor, fillColor, coords,
          filled, selected, entry.locked(), effectiveZoom);
      case POLYGON -> this.paintPolygon(
          graphics, imageWidth, imageHeight, haloColor, strokeColor, fillColor, coords.points(),
          filled, selected, entry.locked(), effectiveZoom);
      case POSE2D -> {
        this.paintRectangle(
            graphics, imageWidth, imageHeight, haloColor, strokeColor, fillColor, coords,
            false, selected, entry.locked(), effectiveZoom);
        this.paintKeypoints(
            graphics, imageWidth, imageHeight, haloColor, strokeColor, coords.points(),
            effectiveZoom);
      }
      case OBB -> this.paintPolygon(
          graphics, imageWidth, imageHeight, haloColor, strokeColor, fillColor, coords.corners(),
          filled, selected, entry.locked(), effectiveZoom);
    }
  }

  public void paintHiddenPreviewAnnotation(
      final Graphics2D graphics,
      final int imageWidth,
      final int imageHeight,
      final AnnotationEntry entry) {
    final AnnotationCoords coords = entry.coords();
    graphics.setStroke(HIDDEN_PREVIEW_DASHED_STROKE);
    switch (entry.type()) {
      case RECTANGLE, POSE2D -> this.paintHiddenPreviewRectangle(
          graphics, imageWidth, imageHeight, coords);
      case POLYGON -> this.paintHiddenPreviewPolygon(
          graphics, imageWidth, imageHeight, coords.points());
      case OBB -> this.paintHiddenPreviewPolygon(
          graphics, imageWidth, imageHeight, coords.corners());
    }
  }

  private void paintHiddenPreviewPolygon(
      final Graphics2D graphics,
      final int imageWidth,
      final int imageHeight,
      final List<NormPoint> points) {
    if (points.size() < 2) {
      return;
    }
    graphics.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 1.0f));
    graphics.setColor(HIDDEN_PREVIEW_STROKE);
    graphics.draw(this.toPath(points, imageWidth, imageHeight, true));
  }

  public void paintDraftObbox(
      final Graphics2D graphics,
      final int imageWidth,
      final int imageHeight,
      final List<NormPoint> corners,
      final NormPoint cursor,
      final double zoom) {
    this.paintDraftObbox(graphics, imageWidth, imageHeight, corners, cursor, false, zoom);
  }

  public void paintDraftObbox(
      final Graphics2D graphics,
      final int imageWidth,
      final int imageHeight,
      final List<NormPoint> corners,
      final NormPoint cursor,
      final boolean freeQuad,
      final double zoom) {
    if (corners.isEmpty()) {
      return;
    }
    if (freeQuad) {
      this.paintFreeQuadDraft(graphics, imageWidth, imageHeight, corners, cursor, zoom);
      return;
    }
    if (corners.size() == 1) {
      this.paintDraftPolyline(
          graphics, imageWidth, imageHeight, corners, false, Optional.ofNullable(cursor), false,
          zoom);
      return;
    }
    if (corners.size() == 2 && cursor != null) {
      try {
        final List<NormPoint> rawPreview = ObbCorners.fromThreePoints(
            corners.get(0),
            corners.get(1),
            cursor);
        final List<NormPoint> clampedPreview = clampPoints(rawPreview);
        this.paintDraftPolyline(
            graphics, imageWidth, imageHeight, clampedPreview, true, Optional.empty(), false, zoom);
        this.paintDraftStroke(graphics, imageWidth, imageHeight, corners, false, zoom);
      } catch (final IllegalArgumentException ignored) {
        this.paintDraftPolyline(
            graphics, imageWidth, imageHeight, corners, false, Optional.of(cursor), false, zoom);
      }
      return;
    }
    this.paintDraftPolyline(
        graphics, imageWidth, imageHeight, corners, corners.size() >= 4, Optional.empty(), false,
        zoom);
  }

  private void paintFreeQuadDraft(
      final Graphics2D graphics,
      final int imageWidth,
      final int imageHeight,
      final List<NormPoint> corners,
      final NormPoint cursor,
      final double zoom) {
    if (corners.size() == 3 && cursor != null) {
      try {
        final List<NormPoint> preview = ObbCorners.normalize(List.of(
            corners.get(0), corners.get(1), corners.get(2), cursor));
        graphics.setComposite(
            AlphaComposite.getInstance(AlphaComposite.SRC_OVER, DRAFT_FILL_ALPHA * 0.7f));
        graphics.setColor(DRAFT_COLOR);
        graphics.fill(this.toPath(preview, imageWidth, imageHeight, true));
      } catch (final IllegalArgumentException ignored) {
        // Degenerate preview cursor; fall back to polyline preview only.
      }
    }
    this.paintDraftPolyline(
        graphics, imageWidth, imageHeight, corners, corners.size() >= 4,
        Optional.ofNullable(cursor), false, zoom);
  }

  private void paintRectangle(
      final Graphics2D graphics,
      final int imageWidth,
      final int imageHeight,
      final Color haloColor,
      final Color strokeColor,
      final Color fillColor,
      final AnnotationCoords coords,
      final boolean filled,
      final boolean selected,
      final boolean locked,
      final double zoom) {
    final Rectangle2D.Double rect = new Rectangle2D.Double(
        coords.x() * imageWidth,
        coords.y() * imageHeight,
        coords.width() * imageWidth,
        coords.height() * imageHeight);
    if (filled) {
      graphics.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, FILL_ALPHA));
      graphics.setColor(fillColor);
      graphics.fill(rect);
    }
    this.paintHighContrastOutline(graphics, rect, haloColor, strokeColor, selected, locked, zoom);
  }

  private void paintPolygon(
      final Graphics2D graphics,
      final int imageWidth,
      final int imageHeight,
      final Color haloColor,
      final Color strokeColor,
      final Color fillColor,
      final List<NormPoint> points,
      final boolean filled,
      final boolean selected,
      final boolean locked,
      final double zoom) {
    if (points.size() < 2) {
      return;
    }
    final Path2D.Double path = this.toPath(points, imageWidth, imageHeight, true);
    if (filled && points.size() >= 3) {
      graphics.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, FILL_ALPHA));
      graphics.setColor(fillColor);
      graphics.fill(path);
    }
    this.paintHighContrastOutline(graphics, path, haloColor, strokeColor, selected, locked, zoom);
  }

  private void paintHighContrastOutline(
      final Graphics2D graphics,
      final Shape shape,
      final Color haloColor,
      final Color strokeColor,
      final boolean selected,
      final boolean locked,
      final double zoom) {
    if (selected) {
      final float outerWidth = (float) (5.8 / zoom);
      final float innerWidth = (float) (2.8 / zoom);
      graphics.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, HALO_ALPHA));
      graphics.setStroke(
          new BasicStroke(outerWidth, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
      graphics.setColor(Color.BLACK);
      graphics.draw(shape);

      graphics.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, STROKE_ALPHA));
      graphics.setStroke(
          new BasicStroke(innerWidth, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
      graphics.setColor(Color.WHITE);
      graphics.draw(shape);

      graphics.setStroke(this.dashedStroke((float) (2.4 / zoom), zoom, 8.0f, 8.0f));
      graphics.setColor(locked ? SELECTED_LOCKED_ACCENT : SELECTED_ACCENT);
      graphics.draw(shape);
      return;
    }

    final float outerWidth = (float) (4.4 / zoom);
    final float innerWidth = (float) (2.0 / zoom);
    graphics.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, HALO_ALPHA));
    graphics.setStroke(new BasicStroke(outerWidth, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
    graphics.setColor(haloColor);
    graphics.draw(shape);

    graphics.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, STROKE_ALPHA));
    graphics.setStroke(new BasicStroke(innerWidth, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
    graphics.setColor(strokeColor);
    graphics.draw(shape);
  }

  public void paintDraftRectangle(
      final Graphics2D graphics,
      final int imageWidth,
      final int imageHeight,
      final NormPoint from,
      final NormPoint to,
      final double zoom) {
    final double x = min(from.x(), to.x());
    final double y = min(from.y(), to.y());
    final double width = abs(to.x() - from.x());
    final double height = abs(to.y() - from.y());
    final AnnotationCoords coords = AnnotationCoords.rectangle(x, y, width, height);
    this.paintDraftFilledShape(graphics, imageWidth, imageHeight, coords, zoom, true);
  }

  public void paintDraftPolyline(
      final Graphics2D graphics,
      final int imageWidth,
      final int imageHeight,
      final List<NormPoint> points,
      final boolean closed,
      final double zoom) {
    this.paintDraftPolyline(
        graphics, imageWidth, imageHeight, points, closed, Optional.empty(), false, zoom);
  }

  public void paintDraftPolyline(
      final Graphics2D graphics,
      final int imageWidth,
      final int imageHeight,
      final List<NormPoint> points,
      final boolean closed,
      final Optional<NormPoint> cursor,
      final double zoom) {
    this.paintDraftPolyline(
        graphics, imageWidth, imageHeight, points, closed, cursor, false, zoom);
  }

  public void paintDraftPolyline(
      final Graphics2D graphics,
      final int imageWidth,
      final int imageHeight,
      final List<NormPoint> points,
      final boolean closed,
      final Optional<NormPoint> cursor,
      final boolean closingSnap,
      final double zoom) {
    if (points.isEmpty()) {
      return;
    }
    if (points.size() >= 3) {
      graphics.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, DRAFT_FILL_ALPHA));
      graphics.setColor(DRAFT_COLOR);
      graphics.fill(this.toPath(points, imageWidth, imageHeight, true));
    }
    if (points.size() >= 2) {
      this.paintDraftStroke(graphics, imageWidth, imageHeight, points, closed, zoom);
    }
    if (!closed) {
      this.paintOpenDraftPreview(graphics, imageWidth, imageHeight, points, cursor, closingSnap,
          zoom);
    }
    for (int i = 0; i < points.size(); i++) {
      final boolean highlightClose = closingSnap && i == 0;
      this.paintDraftVertex(graphics, imageWidth, imageHeight, points.get(i), zoom, highlightClose);
    }
  }

  private void paintOpenDraftPreview(
      final Graphics2D graphics,
      final int imageWidth,
      final int imageHeight,
      final List<NormPoint> points,
      final Optional<NormPoint> cursor,
      final boolean closingSnap,
      final double zoom) {
    final NormPoint last = points.getLast();
    final NormPoint first = points.getFirst();
    if (cursor.isPresent()) {
      final NormPoint target = closingSnap ? first : cursor.get();
      this.paintDraftSegment(
          graphics, imageWidth, imageHeight, last, target, zoom, !closingSnap,
          closingSnap ? DRAFT_CLOSE_SNAP_COLOR : DRAFT_COLOR);
      if (!closingSnap && points.size() >= 2) {
        this.paintDraftSegment(
            graphics, imageWidth, imageHeight, target, first, zoom, true, DRAFT_COLOR);
      }
    } else if (points.size() >= 3) {
      this.paintDraftSegment(
          graphics, imageWidth, imageHeight, last, first, zoom, true, DRAFT_COLOR);
    }
  }

  private void paintDraftFilledShape(
      final Graphics2D graphics,
      final int imageWidth,
      final int imageHeight,
      final AnnotationCoords coords,
      final double zoom,
      final boolean dashedOutline) {
    final double effectiveZoom = safeZoom(zoom);
    graphics.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, DRAFT_FILL_ALPHA));
    graphics.setColor(DRAFT_COLOR);
    final Rectangle2D.Double rect = new Rectangle2D.Double(
        coords.x() * imageWidth,
        coords.y() * imageHeight,
        coords.width() * imageWidth,
        coords.height() * imageHeight);
    graphics.fill(rect);
    final float strokeWidth = this.draftStrokeWidth(effectiveZoom);
    final float haloWidth = strokeWidth + (float) (2.0 / effectiveZoom);
    final BasicStroke outlineStroke = dashedOutline
        ? this.dashedStroke(strokeWidth, effectiveZoom, 9.0f, 6.0f)
        : new BasicStroke(strokeWidth, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
    graphics.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 1.0f));
    graphics.setStroke(new BasicStroke(haloWidth, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
    graphics.setColor(DRAFT_OUTLINE);
    graphics.draw(rect);
    graphics.setStroke(outlineStroke);
    graphics.setColor(DRAFT_COLOR);
    graphics.draw(rect);
  }

  private void paintDraftStroke(
      final Graphics2D graphics,
      final int imageWidth,
      final int imageHeight,
      final List<NormPoint> points,
      final boolean closed,
      final double zoom) {
    final double effectiveZoom = safeZoom(zoom);
    final Path2D.Double path = this.toPath(points, imageWidth, imageHeight, closed);
    final float strokeWidth = this.draftStrokeWidth(effectiveZoom);
    final float haloWidth = strokeWidth + (float) (2.0 / effectiveZoom);
    graphics.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 1.0f));
    graphics.setStroke(new BasicStroke(haloWidth, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
    graphics.setColor(DRAFT_OUTLINE);
    graphics.draw(path);
    graphics.setStroke(new BasicStroke(strokeWidth, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
    graphics.setColor(DRAFT_COLOR);
    graphics.draw(path);
  }

  private void paintDraftSegment(
      final Graphics2D graphics,
      final int imageWidth,
      final int imageHeight,
      final NormPoint from,
      final NormPoint to,
      final double zoom,
      final boolean dashed,
      final Color color) {
    final double effectiveZoom = safeZoom(zoom);
    final Line2D.Double line = new Line2D.Double(
        from.x() * imageWidth,
        from.y() * imageHeight,
        to.x() * imageWidth,
        to.y() * imageHeight);
    final float strokeWidth = this.draftStrokeWidth(effectiveZoom);
    final float haloWidth = strokeWidth + (float) (2.0 / effectiveZoom);
    final BasicStroke stroke = dashed
        ? this.dashedStroke(strokeWidth, effectiveZoom, 8.0f, 6.0f)
        : new BasicStroke(strokeWidth, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
    graphics.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 1.0f));
    graphics.setStroke(new BasicStroke(haloWidth, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
    graphics.setColor(DRAFT_OUTLINE);
    graphics.draw(line);
    graphics.setStroke(stroke);
    graphics.setColor(color);
    graphics.draw(line);
  }

  private void paintDraftVertex(
      final Graphics2D graphics,
      final int imageWidth,
      final int imageHeight,
      final NormPoint point,
      final double zoom,
      final boolean highlightClose) {
    final double effectiveZoom = safeZoom(zoom);
    final double px = point.x() * imageWidth;
    final double py = point.y() * imageHeight;
    final double baseRadius = this.draftVertexRadius(effectiveZoom);
    final double radius = highlightClose ? baseRadius * 1.45 : baseRadius;
    final double outlinePad = 1.2 / effectiveZoom;
    graphics.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 1.0f));
    graphics.setColor(DRAFT_OUTLINE);
    graphics.fill(new Ellipse2D.Double(
        px - radius - outlinePad,
        py - radius - outlinePad,
        (radius + outlinePad) * 2.0,
        (radius + outlinePad) * 2.0));
    graphics.setColor(Color.WHITE);
    graphics.fill(new Ellipse2D.Double(px - radius, py - radius, radius * 2.0, radius * 2.0));
    graphics.setColor(highlightClose ? DRAFT_CLOSE_SNAP_COLOR : DRAFT_COLOR);
    graphics.fill(new Ellipse2D.Double(
        px - radius * 0.6,
        py - radius * 0.6,
        radius * 1.2,
        radius * 1.2));
  }

  private Path2D.Double toPath(
      final List<NormPoint> points,
      final int imageWidth,
      final int imageHeight,
      final boolean closed) {
    final Path2D.Double path = new Path2D.Double();
    final NormPoint first = points.getFirst();
    path.moveTo(first.x() * imageWidth, first.y() * imageHeight);
    for (int i = 1; i < points.size(); i++) {
      final NormPoint point = points.get(i);
      path.lineTo(point.x() * imageWidth, point.y() * imageHeight);
    }
    if (closed && points.size() >= 3) {
      path.closePath();
    }
    return path;
  }

  private BasicStroke dashedStroke(
      final float strokeWidth,
      final double zoom,
      final float dashScreenPx,
      final float gapScreenPx) {
    return new BasicStroke(
        strokeWidth,
        BasicStroke.CAP_ROUND,
        BasicStroke.JOIN_ROUND,
        0.0f,
        new float[] {(float) (dashScreenPx / zoom), (float) (gapScreenPx / zoom)},
        0.0f);
  }

  private float draftStrokeWidth(final double zoom) {
    return (float) (2.5 / zoom);
  }

  private double draftVertexRadius(final double zoom) {
    return 5.0 / zoom;
  }

  private void paintKeypoints(
      final Graphics2D graphics,
      final int imageWidth,
      final int imageHeight,
      final Color haloColor,
      final Color strokeColor,
      final List<NormPoint> points,
      final double zoom) {
    final double radius = 4.5 / zoom;
    final double haloPad = 1.4 / zoom;
    for (final NormPoint point : points) {
      if (point.visibility() == 0) {
        continue;
      }
      final double px = point.x() * imageWidth;
      final double py = point.y() * imageHeight;
      graphics.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, HALO_ALPHA));
      graphics.setColor(haloColor);
      graphics.fill(new Ellipse2D.Double(
          px - radius - haloPad,
          py - radius - haloPad,
          (radius + haloPad) * 2.0,
          (radius + haloPad) * 2.0));
      graphics.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, STROKE_ALPHA));
      graphics.setColor(strokeColor);
      graphics.fill(new Ellipse2D.Double(px - radius, py - radius, radius * 2.0, radius * 2.0));
    }
  }
}
