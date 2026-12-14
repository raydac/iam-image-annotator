package com.igormaznitsa.annotator.exporters.boundingyolo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.igormaznitsa.annotator.api.model.AnnotationCoords;
import com.igormaznitsa.annotator.api.model.AnnotationEntry;
import com.igormaznitsa.annotator.api.model.AnnotationType;
import com.igormaznitsa.annotator.api.model.NormPoint;
import com.igormaznitsa.annotator.api.service.EditorSession;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SegmentYoloImageExporterTest {

  @TempDir
  private Path tempDir;

  @Test
  void exportsPolygonRowsInUltralyticsSegmentationFormat() throws IOException {
    final Path image = this.writePlainImage("mask.png");
    final Path dataset = this.tempDir.resolve("dataset");
    final EditorSession session = EditorSession.fromImage(image, this.solidImage());
    session.document().add(new AnnotationEntry(
        "Wing-Part",
        AnnotationType.POLYGON,
        "#00FF00",
        AnnotationCoords.polygon(List.of(
            NormPoint.of(0.1, 0.2),
            NormPoint.of(0.4, 0.2),
            NormPoint.of(0.4, 0.6),
            NormPoint.of(0.1, 0.6)))));

    new SegmentYoloImageExporter(7, classIds -> {
      assertEquals(Map.of("wing_part", 7), classIds);
      return true;
    }, path -> path.equals(image) ? Optional.of(session) : Optional.empty())
        .exportImages(List.of(image), dataset, ignored -> {
        });

    assertEquals(
        List.of("7 0.100000 0.200000 0.400000 0.200000 0.400000 0.600000 0.100000 0.600000"),
        Files.readAllLines(dataset.resolve("labels").resolve("train").resolve("mask.txt")));
    assertTrue(Files.exists(dataset.resolve("images").resolve("train").resolve("mask.jpg")));
    assertEquals(
        List.of(
            "path: .",
            "train: images/train",
            "val: images/val",
            "task: segment",
            "nc: 1",
            "",
            "names:",
            "  7: wing_part"),
        Files.readAllLines(dataset.resolve("data.yaml")));
  }

  @Test
  void exportsRectangleAndObbAsFourPointPolygons() throws IOException {
    final Path image = this.writePlainImage("mixed.png");
    final Path dataset = this.tempDir.resolve("dataset");
    final EditorSession session = EditorSession.fromImage(image, this.solidImage());
    session.document().add(new AnnotationEntry(
        "box",
        AnnotationType.RECTANGLE,
        "#00FF00",
        AnnotationCoords.rectangle(0.1, 0.2, 0.3, 0.4)));
    session.document().add(new AnnotationEntry(
        "tile",
        AnnotationType.OBB,
        "#FF0000",
        AnnotationCoords.obb(List.of(
            NormPoint.of(0.5, 0.1),
            NormPoint.of(0.9, 0.1),
            NormPoint.of(0.9, 0.5),
            NormPoint.of(0.5, 0.5)))));

    new SegmentYoloImageExporter(0, ignored -> true, path -> Optional.of(session))
        .exportImages(List.of(image), dataset, ignored -> {
        });

    assertEquals(
        List.of(
            "0 0.100000 0.200000 0.400000 0.200000 0.400000 0.600000 0.100000 0.600000",
            "1 0.500000 0.100000 0.900000 0.100000 0.900000 0.500000 0.500000 0.500000"),
        Files.readAllLines(dataset.resolve("labels").resolve("train").resolve("mixed.txt")));
  }

  @Test
  void exportsPoseBoxInsteadOfKeypointPolygon() throws IOException {
    final Path image = this.writePlainImage("pose.png");
    final Path dataset = this.tempDir.resolve("dataset");
    final EditorSession session = EditorSession.fromImage(image, this.solidImage());
    session.document().add(new AnnotationEntry(
        "person",
        AnnotationType.POSE2D,
        "#00FF00",
        AnnotationCoords.pose(
            0.1,
            0.2,
            0.3,
            0.4,
            List.of(
                NormPoint.of(0.15, 0.25),
                NormPoint.of(0.2, 0.3),
                NormPoint.of(0.25, 0.35)))));

    new SegmentYoloImageExporter(4, ignored -> true, path -> Optional.of(session))
        .exportImages(List.of(image), dataset, ignored -> {
        });

    assertEquals(
        List.of("4 0.100000 0.200000 0.400000 0.200000 0.400000 0.600000 0.100000 0.600000"),
        Files.readAllLines(dataset.resolve("labels").resolve("train").resolve("pose.txt")));
  }

  @Test
  void skipsHiddenAnnotations() throws IOException {
    final Path image = this.writePlainImage("hidden.png");
    final Path dataset = this.tempDir.resolve("dataset");
    final EditorSession session = EditorSession.fromImage(image, this.solidImage());
    session.document().add(new AnnotationEntry(
        "visible",
        AnnotationType.RECTANGLE,
        "#00FF00",
        AnnotationCoords.rectangle(0.1, 0.1, 0.2, 0.2)));
    session.document().add(new AnnotationEntry(
        "hidden",
        AnnotationType.RECTANGLE,
        "#FF0000",
        AnnotationCoords.rectangle(0.5, 0.5, 0.2, 0.2),
        false,
        false));

    new SegmentYoloImageExporter(0, ignored -> true, path -> Optional.of(session))
        .exportImages(List.of(image), dataset, ignored -> {
        });

    assertEquals(
        List.of("0 0.100000 0.100000 0.300000 0.100000 0.300000 0.300000 0.100000 0.300000"),
        Files.readAllLines(dataset.resolve("labels").resolve("train").resolve("hidden.txt")));
  }

  @Test
  void skipsDegeneratePolygonsWithFewerThanThreePoints() throws IOException {
    final Path image = this.writePlainImage("line.png");
    final Path dataset = this.tempDir.resolve("dataset");
    final EditorSession session = EditorSession.fromImage(image, this.solidImage());
    session.document().add(new AnnotationEntry(
        "line",
        AnnotationType.POLYGON,
        "#00FF00",
        AnnotationCoords.polygon(List.of(
            NormPoint.of(0.1, 0.1),
            NormPoint.of(0.2, 0.2)))));

    assertThrows(
        IOException.class,
        () -> new SegmentYoloImageExporter(0, ignored -> true, path -> Optional.of(session))
            .exportImages(List.of(image), dataset, ignored -> {
            }));
  }

  @Test
  void skipsCollinearZeroAreaPolygonAndDeduplicatesRepeatedVertices() throws IOException {
    final Path image = this.writePlainImage("poly-clean.png");
    final Path dataset = this.tempDir.resolve("dataset-clean");
    final EditorSession session = EditorSession.fromImage(image, this.solidImage());
    session.document().add(new AnnotationEntry(
        "collinear",
        AnnotationType.POLYGON,
        "#FF0000",
        AnnotationCoords.polygon(List.of(
            NormPoint.of(0.1, 0.1),
            NormPoint.of(0.5, 0.5),
            NormPoint.of(0.9, 0.9)))));
    session.document().add(new AnnotationEntry(
        "valid_with_dups",
        AnnotationType.POLYGON,
        "#00FF00",
        AnnotationCoords.polygon(List.of(
            NormPoint.of(-0.0, 0.2),
            NormPoint.of(0.4, 0.2),
            NormPoint.of(0.4, 0.2),
            NormPoint.of(0.4, 0.6),
            NormPoint.of(0.0, 0.2)))));

    new SegmentYoloImageExporter(0, ignored -> true, path -> Optional.of(session))
        .exportImages(List.of(image), dataset, ignored -> {
        });

    assertEquals(
        List.of("0 0.000000 0.200000 0.400000 0.200000 0.400000 0.600000"),
        Files.readAllLines(dataset.resolve("labels").resolve("train").resolve("poly-clean.txt")));
  }

  private Path writePlainImage(final String fileName) throws IOException {
    final Path image = this.tempDir.resolve(fileName);
    ImageIO.write(this.solidImage(), "png", image.toFile());
    return image;
  }

  private BufferedImage solidImage() {
    final BufferedImage image = new BufferedImage(16, 16, BufferedImage.TYPE_INT_RGB);
    final Graphics2D graphics = image.createGraphics();
    try {
      graphics.setColor(Color.BLUE);
      graphics.fillRect(0, 0, image.getWidth(), image.getHeight());
    } finally {
      graphics.dispose();
    }
    return image;
  }
}
