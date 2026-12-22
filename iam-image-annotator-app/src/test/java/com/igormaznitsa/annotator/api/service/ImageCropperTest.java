package com.igormaznitsa.annotator.api.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.igormaznitsa.annotator.api.model.AnnotationCoords;
import com.igormaznitsa.annotator.api.model.AnnotationDocument;
import com.igormaznitsa.annotator.api.model.AnnotationEntry;
import com.igormaznitsa.annotator.api.model.AnnotationGroup;
import com.igormaznitsa.annotator.api.model.AnnotationType;
import com.igormaznitsa.annotator.api.model.NormPoint;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class ImageCropperTest {

  @Test
  void cropResizesImageAndRemapsRectangleAnnotations() {
    final BufferedImage image = new BufferedImage(100, 100, BufferedImage.TYPE_INT_RGB);
    image.setRGB(10, 10, Color.RED.getRGB());
    final AnnotationDocument document = new AnnotationDocument();
    document.create(
        "box",
        AnnotationType.RECTANGLE,
        "#FF0000",
        AnnotationCoords.rectangle(0.3, 0.3, 0.4, 0.4));

    final var result = ImageCropper.crop(
        image,
        document,
        NormPoint.of(0.25, 0.25),
        NormPoint.of(0.75, 0.75));

    assertTrue(result.isPresent());
    assertEquals(50, result.get().image().getWidth());
    assertEquals(50, result.get().image().getHeight());
    assertEquals(1, result.get().document().entries().size());
    final AnnotationEntry cropped = result.get().document().entries().getFirst();
    assertEquals(0.1, cropped.coords().x(), 1e-6);
    assertEquals(0.1, cropped.coords().y(), 1e-6);
    assertEquals(0.8, cropped.coords().width(), 1e-6);
    assertEquals(0.8, cropped.coords().height(), 1e-6);
  }

  @Test
  void cropRemovesAnnotationsFullyOutsideAndClipsPartialRectangles() {
    final BufferedImage image = new BufferedImage(100, 100, BufferedImage.TYPE_INT_RGB);
    final AnnotationDocument document = new AnnotationDocument();
    document.create(
        "outside",
        AnnotationType.RECTANGLE,
        "#FF0000",
        AnnotationCoords.rectangle(0.02, 0.02, 0.1, 0.1));
    document.create(
        "partial",
        AnnotationType.RECTANGLE,
        "#00FF00",
        AnnotationCoords.rectangle(0.4, 0.4, 0.5, 0.5));

    final var result = ImageCropper.crop(
        image,
        document,
        NormPoint.of(0.5, 0.5),
        NormPoint.of(1.0, 1.0));

    assertTrue(result.isPresent());
    assertEquals(1, result.get().document().entries().size());
    assertEquals("partial", result.get().document().entries().getFirst().id());
    assertEquals(0.0, result.get().document().entries().getFirst().coords().x(), 1e-6);
    assertEquals(0.0, result.get().document().entries().getFirst().coords().y(), 1e-6);
  }

  @Test
  void cropClipsPolygonToVisibleCropRegion() {
    final BufferedImage image = new BufferedImage(100, 100, BufferedImage.TYPE_INT_RGB);
    final AnnotationDocument document = new AnnotationDocument();
    document.create(
        "tri",
        AnnotationType.POLYGON,
        "#FF0000",
        AnnotationCoords.polygon(List.of(
            NormPoint.of(0.1, 0.5),
            NormPoint.of(0.5, 0.1),
            NormPoint.of(0.9, 0.5))));

    final var result = ImageCropper.crop(
        image,
        document,
        NormPoint.of(0.25, 0.25),
        NormPoint.of(0.75, 0.75));

    assertTrue(result.isPresent());
    assertEquals(1, result.get().document().entries().size());
    assertTrue(result.get().document().entries().getFirst().coords().points().size() >= 3);
  }

  @Test
  void cropPrunesGroupsWhenMembersRemovedAndDropsSingletonGroups() {
    final BufferedImage image = new BufferedImage(100, 100, BufferedImage.TYPE_INT_RGB);
    final AnnotationDocument document = new AnnotationDocument();
    final AnnotationEntry insideA = document.create(
        "in_a",
        AnnotationType.RECTANGLE,
        "#FF0000",
        AnnotationCoords.rectangle(0.3, 0.3, 0.1, 0.1));
    final AnnotationEntry insideB = document.create(
        "in_b",
        AnnotationType.RECTANGLE,
        "#00FF00",
        AnnotationCoords.rectangle(0.5, 0.5, 0.1, 0.1));
    final AnnotationEntry outside = document.create(
        "out",
        AnnotationType.RECTANGLE,
        "#0000FF",
        AnnotationCoords.rectangle(0.02, 0.02, 0.1, 0.1));
    document.createGroup(
        List.of(insideA.key(), insideB.key(), outside.key()),
        Optional.of("pair_plus"));

    final var result = ImageCropper.crop(
        image,
        document,
        NormPoint.of(0.2, 0.2),
        NormPoint.of(0.8, 0.8));

    assertTrue(result.isPresent());
    assertEquals(2, result.get().document().entries().size());
    assertEquals(1, result.get().document().groups().size());
    final AnnotationGroup group = result.get().document().groups().getFirst();
    assertEquals(2, group.memberKeys().size());
    assertTrue(group.memberKeys().contains(insideA.key()));
    assertTrue(group.memberKeys().contains(insideB.key()));
  }

  @Test
  void cropRejectsTinyRegion() {
    final BufferedImage image = new BufferedImage(20, 20, BufferedImage.TYPE_INT_RGB);
    final AnnotationDocument document = new AnnotationDocument();
    assertTrue(ImageCropper.crop(
        image,
        document,
        NormPoint.of(0.4, 0.4),
        NormPoint.of(0.41, 0.41)).isEmpty());
  }
}