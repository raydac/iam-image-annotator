package com.igormaznitsa.annotator.api.service;

import static java.lang.Math.abs;
import static java.lang.Math.ceil;
import static java.lang.Math.floor;
import static java.lang.Math.max;
import static java.lang.Math.min;
import static java.util.Objects.requireNonNull;

import com.igormaznitsa.annotator.api.model.AnnotationCoords;
import com.igormaznitsa.annotator.api.model.AnnotationDocument;
import com.igormaznitsa.annotator.api.model.AnnotationEntry;
import com.igormaznitsa.annotator.api.model.AnnotationType;
import com.igormaznitsa.annotator.api.model.NormPoint;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public final class ImageCropper {

  private static final double MIN_CROP_SIDE_PX = 2.0;
  private static final double MIN_NORM_SPAN = 1e-6;

  private ImageCropper() {
  }

  public static Optional<CropResult> crop(
      final BufferedImage sourceImage,
      final AnnotationDocument sourceDocument,
      final NormPoint dragStart,
      final NormPoint dragEnd) {
    requireNonNull(sourceImage, "sourceImage");
    requireNonNull(sourceDocument, "sourceDocument");
    requireNonNull(dragStart, "dragStart");
    requireNonNull(dragEnd, "dragEnd");

    final int imageWidth = sourceImage.getWidth();
    final int imageHeight = sourceImage.getHeight();
    final PixelRect cropPixels = resolveCropPixels(dragStart, dragEnd, imageWidth, imageHeight);
    if (cropPixels.width() < MIN_CROP_SIDE_PX || cropPixels.height() < MIN_CROP_SIDE_PX) {
      return Optional.empty();
    }

    final BufferedImage cropped = copyRegion(sourceImage, cropPixels);
    final AnnotationDocument croppedDocument = transformDocument(
        sourceDocument, cropPixels, imageWidth, imageHeight);
    return Optional.of(new CropResult(cropped, croppedDocument));
  }

  private static PixelRect resolveCropPixels(
      final NormPoint dragStart,
      final NormPoint dragEnd,
      final int imageWidth,
      final int imageHeight) {
    final double normX = min(dragStart.x(), dragEnd.x());
    final double normY = min(dragStart.y(), dragEnd.y());
    final double normW = abs(dragEnd.x() - dragStart.x());
    final double normH = abs(dragEnd.y() - dragStart.y());
    int x1 = (int) floor(normX * imageWidth);
    int y1 = (int) floor(normY * imageHeight);
    int x2 = (int) ceil((normX + normW) * imageWidth);
    int y2 = (int) ceil((normY + normH) * imageHeight);
    x1 = max(0, min(x1, imageWidth - 1));
    y1 = max(0, min(y1, imageHeight - 1));
    x2 = max(x1 + 1, min(x2, imageWidth));
    y2 = max(y1 + 1, min(y2, imageHeight));
    return new PixelRect(x1, y1, x2 - x1, y2 - y1);
  }

  private static BufferedImage copyRegion(final BufferedImage source, final PixelRect region) {
    final BufferedImage sub = source.getSubimage(
        region.x(), region.y(), region.width(), region.height());
    final int imageType = source.getType() == 0
        ? BufferedImage.TYPE_INT_ARGB
        : source.getType();
    final BufferedImage copy = new BufferedImage(region.width(), region.height(), imageType);
    final Graphics2D graphics = copy.createGraphics();
    try {
      graphics.drawImage(sub, 0, 0, null);
    } finally {
      graphics.dispose();
    }
    return copy;
  }

  private static AnnotationDocument transformDocument(
      final AnnotationDocument source,
      final PixelRect crop,
      final int imageWidth,
      final int imageHeight) {
    final CropFrame frame = new CropFrame(crop, imageWidth, imageHeight);
    final List<AnnotationEntry> transformed = new ArrayList<>();
    for (final AnnotationEntry entry : source.entries()) {
      transformEntry(entry, frame).ifPresent(transformed::add);
    }
    final AnnotationDocument document = new AnnotationDocument();
    document.replaceAll(transformed, source.snapshotGroups());
    return document;
  }

  private static Optional<AnnotationEntry> transformEntry(
      final AnnotationEntry entry,
      final CropFrame frame) {
    return switch (entry.type()) {
      case RECTANGLE -> transformRectangle(entry, frame);
      case POLYGON ->
          transformPointsShape(entry, frame, entry.coords().points(), AnnotationType.POLYGON);
      case OBB -> transformPointsShape(entry, frame, entry.coords().corners(), AnnotationType.OBB);
      case POSE2D -> transformPose(entry, frame);
    };
  }

  private static Optional<AnnotationEntry> transformRectangle(
      final AnnotationEntry entry,
      final CropFrame frame) {
    final AnnotationCoords coords = entry.coords();
    if (coords.x() == null || coords.y() == null || coords.width() == null ||
        coords.height() == null) {
      return Optional.empty();
    }
    final double left = coords.x() * frame.origWidth();
    final double top = coords.y() * frame.origHeight();
    final double right = left + coords.width() * frame.origWidth();
    final double bottom = top + coords.height() * frame.origHeight();
    return intersectedRectangle(entry, frame, left, top, right, bottom);
  }

  private static Optional<AnnotationEntry> transformPose(
      final AnnotationEntry entry,
      final CropFrame frame) {
    final Optional<AnnotationEntry> box = transformRectangle(entry, frame);
    if (box.isEmpty()) {
      return Optional.empty();
    }
    final List<NormPoint> keypoints = entry.coords().points().stream()
        .filter(point -> CropPolygonClipper.isPixelInsideCrop(
            point,
            frame.origWidth(),
            frame.origHeight(),
            frame.cropLeftPx(),
            frame.cropTopPx(),
            frame.cropRightPx(),
            frame.cropBottomPx()))
        .map(point -> remapPointToCrop(point, frame))
        .toList();
    final AnnotationCoords coords = box.get().coords();
    return Optional.of(box.get().withCoords(AnnotationCoords.pose(
        coords.x(),
        coords.y(),
        coords.width(),
        coords.height(),
        keypoints)));
  }

  private static Optional<AnnotationEntry> transformPointsShape(
      final AnnotationEntry entry,
      final CropFrame frame,
      final List<NormPoint> points,
      final AnnotationType type) {
    final Optional<List<NormPoint>> clipped = CropPolygonClipper.clipNormPolygonToCrop(
        points,
        frame.origWidth(),
        frame.origHeight(),
        frame.cropLeftPx(),
        frame.cropTopPx(),
        frame.cropRightPx(),
        frame.cropBottomPx());
    if (clipped.isEmpty()) {
      return Optional.empty();
    }
    final List<NormPoint> remapped = clipped.get();
    if (type == AnnotationType.OBB && remapped.size() == 4) {
      return Optional.of(entry.withCoords(AnnotationCoords.obb(remapped)));
    }
    final AnnotationEntry result = type == AnnotationType.OBB
        ? entry.withType(AnnotationType.POLYGON)
        : entry;
    return Optional.of(result.withCoords(AnnotationCoords.polygon(remapped)));
  }

  private static NormPoint remapPointToCrop(final NormPoint point, final CropFrame frame) {
    final double px = point.x() * frame.origWidth();
    final double py = point.y() * frame.origHeight();
    return new NormPoint(
        (px - frame.cropX()) / frame.cropWidth(),
        (py - frame.cropY()) / frame.cropHeight(),
        point.visibility());
  }

  private static Optional<AnnotationEntry> intersectedRectangle(
      final AnnotationEntry entry,
      final CropFrame frame,
      final double left,
      final double top,
      final double right,
      final double bottom) {
    final double intersectLeft = max(left, frame.cropLeftPx());
    final double intersectTop = max(top, frame.cropTopPx());
    final double intersectRight = min(right, frame.cropRightPx());
    final double intersectBottom = min(bottom, frame.cropBottomPx());
    if (intersectRight - intersectLeft < MIN_CROP_SIDE_PX
        || intersectBottom - intersectTop < MIN_CROP_SIDE_PX) {
      return Optional.empty();
    }
    final double normX = (intersectLeft - frame.cropLeftPx()) / frame.cropWidth();
    final double normY = (intersectTop - frame.cropTopPx()) / frame.cropHeight();
    final double normW = (intersectRight - intersectLeft) / frame.cropWidth();
    final double normH = (intersectBottom - intersectTop) / frame.cropHeight();
    if (normW < MIN_NORM_SPAN || normH < MIN_NORM_SPAN) {
      return Optional.empty();
    }
    return Optional.of(entry.withCoords(AnnotationCoords.rectangle(normX, normY, normW, normH)));
  }

  public record CropResult(BufferedImage image, AnnotationDocument document) {
  }

  private record PixelRect(int x, int y, int width, int height) {
  }

  private record CropFrame(
      int cropX,
      int cropY,
      int cropWidth,
      int cropHeight,
      int origWidth,
      int origHeight) {

    CropFrame(final PixelRect crop, final int origWidth, final int origHeight) {
      this(crop.x(), crop.y(), crop.width(), crop.height(), origWidth, origHeight);
    }

    double cropLeftPx() {
      return this.cropX;
    }

    double cropTopPx() {
      return this.cropY;
    }

    double cropRightPx() {
      return this.cropX + this.cropWidth;
    }

    double cropBottomPx() {
      return this.cropY + this.cropHeight;
    }
  }
}