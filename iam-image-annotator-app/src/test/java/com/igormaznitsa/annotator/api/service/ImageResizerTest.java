package com.igormaznitsa.annotator.api.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.igormaznitsa.annotator.api.model.AnnotationCoords;
import com.igormaznitsa.annotator.api.model.AnnotationDocument;
import com.igormaznitsa.annotator.api.model.AnnotationEntry;
import com.igormaznitsa.annotator.api.model.AnnotationType;
import java.awt.image.BufferedImage;
import org.junit.jupiter.api.Test;

class ImageResizerTest {

  @Test
  void resizeScalesRasterAndKeepsNormalizedAnnotationsAligned() {
    final BufferedImage image = new BufferedImage(100, 50, BufferedImage.TYPE_INT_RGB);
    final AnnotationDocument document = new AnnotationDocument();
    document.create(
        "box",
        AnnotationType.RECTANGLE,
        "#FF0000",
        AnnotationCoords.rectangle(0.1, 0.2, 0.5, 0.4));

    final ImageResizer.ResizeResult result = ImageResizer.resize(image, document, 200, 100);

    assertEquals(200, result.image().getWidth());
    assertEquals(100, result.image().getHeight());
    final AnnotationEntry scaled = result.document().entries().getFirst();
    assertEquals(0.1, scaled.coords().x(), 1e-6);
    assertEquals(0.2, scaled.coords().y(), 1e-6);
    assertEquals(0.5, scaled.coords().width(), 1e-6);
    assertEquals(0.4, scaled.coords().height(), 1e-6);
  }

  @Test
  void resizeWithIndependentAxesStretchesNormalizedGeometry() {
    final BufferedImage image = new BufferedImage(100, 100, BufferedImage.TYPE_INT_RGB);
    final AnnotationDocument document = new AnnotationDocument();
    document.create(
        "box",
        AnnotationType.RECTANGLE,
        "#FF0000",
        AnnotationCoords.rectangle(0.0, 0.0, 0.5, 0.5));

    final ImageResizer.ResizeResult result = ImageResizer.resize(image, document, 200, 100);

    final AnnotationEntry scaled = result.document().entries().getFirst();
    assertEquals(0.0, scaled.coords().x(), 1e-6);
    assertEquals(0.0, scaled.coords().y(), 1e-6);
    assertEquals(0.5, scaled.coords().width(), 1e-6);
    assertEquals(0.5, scaled.coords().height(), 1e-6);
  }
}