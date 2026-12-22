package com.igormaznitsa.annotator.api.service;

import static java.util.Objects.requireNonNull;

import com.igormaznitsa.annotator.api.model.AnnotationCoords;
import com.igormaznitsa.annotator.api.model.AnnotationDocument;
import com.igormaznitsa.annotator.api.model.AnnotationEntry;
import com.igormaznitsa.annotator.api.model.NormPoint;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

public final class ImageResizer {

  private ImageResizer() {
  }

  public static ResizeResult resize(
      final BufferedImage sourceImage,
      final AnnotationDocument sourceDocument,
      final int targetWidth,
      final int targetHeight) {
    requireNonNull(sourceImage, "sourceImage");
    requireNonNull(sourceDocument, "sourceDocument");
    final BufferedImage scaled = ImageScaler.scale(sourceImage, targetWidth, targetHeight);
    final AnnotationDocument scaledDocument = scaleDocument(
        sourceDocument,
        sourceImage.getWidth(),
        sourceImage.getHeight(),
        targetWidth,
        targetHeight);
    return new ResizeResult(scaled, scaledDocument);
  }

  private static AnnotationDocument scaleDocument(
      final AnnotationDocument source,
      final int sourceWidth,
      final int sourceHeight,
      final int targetWidth,
      final int targetHeight) {
    final double scaleX = (double) targetWidth / sourceWidth;
    final double scaleY = (double) targetHeight / sourceHeight;
    final List<AnnotationEntry> scaledEntries = new ArrayList<>();
    for (final AnnotationEntry entry : source.entries()) {
      scaledEntries.add(scaleEntry(
          entry, scaleX, scaleY, sourceWidth, sourceHeight, targetWidth, targetHeight));
    }
    final AnnotationDocument document = new AnnotationDocument();
    document.replaceAll(scaledEntries, source.snapshotGroups());
    return document;
  }

  private static AnnotationEntry scaleEntry(
      final AnnotationEntry entry,
      final double scaleX,
      final double scaleY,
      final int sourceWidth,
      final int sourceHeight,
      final int targetWidth,
      final int targetHeight) {
    final AnnotationCoords coords = entry.coords();
    return entry.withCoords(switch (entry.type()) {
      case RECTANGLE -> scaleRectangle(
          coords, scaleX, scaleY, sourceWidth, sourceHeight, targetWidth, targetHeight);
      case POLYGON -> AnnotationCoords.polygon(scalePoints(
          coords.points(), scaleX, scaleY, sourceWidth, sourceHeight, targetWidth, targetHeight));
      case OBB -> AnnotationCoords.obb(scalePoints(
          coords.corners(), scaleX, scaleY, sourceWidth, sourceHeight, targetWidth, targetHeight));
      case POSE2D -> scalePose(
          coords, scaleX, scaleY, sourceWidth, sourceHeight, targetWidth, targetHeight);
    });
  }

  private static AnnotationCoords scaleRectangle(
      final AnnotationCoords coords,
      final double scaleX,
      final double scaleY,
      final int sourceWidth,
      final int sourceHeight,
      final int targetWidth,
      final int targetHeight) {
    final double left = coords.x() * sourceWidth;
    final double top = coords.y() * sourceHeight;
    final double width = coords.width() * sourceWidth;
    final double height = coords.height() * sourceHeight;
    return AnnotationCoords.rectangle(
        (left * scaleX) / targetWidth,
        (top * scaleY) / targetHeight,
        (width * scaleX) / targetWidth,
        (height * scaleY) / targetHeight);
  }

  private static AnnotationCoords scalePose(
      final AnnotationCoords coords,
      final double scaleX,
      final double scaleY,
      final int sourceWidth,
      final int sourceHeight,
      final int targetWidth,
      final int targetHeight) {
    final AnnotationCoords box = scaleRectangle(
        coords, scaleX, scaleY, sourceWidth, sourceHeight, targetWidth, targetHeight);
    final List<NormPoint> keypoints = scalePoints(
        coords.points(), scaleX, scaleY, sourceWidth, sourceHeight, targetWidth, targetHeight);
    return AnnotationCoords.pose(
        box.x(),
        box.y(),
        box.width(),
        box.height(),
        keypoints);
  }

  private static List<NormPoint> scalePoints(
      final List<NormPoint> points,
      final double scaleX,
      final double scaleY,
      final int sourceWidth,
      final int sourceHeight,
      final int targetWidth,
      final int targetHeight) {
    return points.stream()
        .map(point -> new NormPoint(
            (point.x() * sourceWidth * scaleX) / targetWidth,
            (point.y() * sourceHeight * scaleY) / targetHeight,
            point.visibility()))
        .toList();
  }

  public record ResizeResult(BufferedImage image, AnnotationDocument document) {
  }
}