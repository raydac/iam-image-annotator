package com.igormaznitsa.annotator.exporters.boundingyolo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.igormaznitsa.annotator.api.model.AnnotationCoords;
import com.igormaznitsa.annotator.api.model.AnnotationEntry;
import com.igormaznitsa.annotator.api.model.AnnotationType;
import com.igormaznitsa.annotator.api.model.NormPoint;
import com.igormaznitsa.annotator.api.service.EditorSession;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class YoloGroupExportTest {

  @TempDir
  private Path tempDir;

  @Test
  void segmentExporterMergesDisjointGroupedShapesIntoSingleUltralyticsRow() throws IOException {
    final Path image = this.writeImage("disjoint.png", 200, 100);
    final Path dataset = this.tempDir.resolve("seg-disjoint");
    final EditorSession session = EditorSession.fromImage(image, this.solidImage(200, 100));

    final AnnotationEntry left = session.document().create(
        "p_left", AnnotationType.RECTANGLE, "#FF0000",
        AnnotationCoords.rectangle(0.1, 0.2, 0.15, 0.4));
    final AnnotationEntry right = session.document().create(
        "p_right", AnnotationType.RECTANGLE, "#00FF00",
        AnnotationCoords.rectangle(0.75, 0.2, 0.15, 0.4));
    final AnnotationEntry middle = session.document().create(
        "p_mid", AnnotationType.RECTANGLE, "#0000FF",
        AnnotationCoords.rectangle(0.4, 0.2, 0.15, 0.4));
    session.document().createGroup(
        List.of(left.key(), right.key(), middle.key()),
        Optional.of("Occluded-Car"));

    new SegmentYoloImageExporter(2, ignored -> true, path -> Optional.of(session))
        .exportImages(List.of(image), dataset, ignored -> {
        });

    final List<String> lines = Files.readAllLines(
        dataset.resolve("labels").resolve("train").resolve("disjoint.txt"));
    assertEquals(1, lines.size());
    assertTrue(lines.getFirst().startsWith("2 "));

    final List<NormPoint> poly = this.parsePolygonRow(lines.getFirst());
    final BufferedImage mask = this.rasterizeEvenOdd(poly, 200, 100);
    assertTrue(this.isFilled(mask, 35, 40));
    assertTrue(this.isFilled(mask, 95, 40));
    assertTrue(this.isFilled(mask, 165, 40));
    assertFalse(this.isFilled(mask, 65, 40));
    assertFalse(this.isFilled(mask, 130, 40));
  }

  @Test
  void segmentExporterUnionsOverlappingGroupedShapesWithoutXorHoles() throws IOException {
    final Path image = this.writeImage("overlap.png", 200, 200);
    final Path dataset = this.tempDir.resolve("seg-overlap");
    final EditorSession session = EditorSession.fromImage(image, this.solidImage(200, 200));

    final AnnotationEntry topBar = session.document().create(
        "a", AnnotationType.RECTANGLE, "#FF0000",
        AnnotationCoords.rectangle(0.1, 0.1, 0.5, 0.2));
    final AnnotationEntry leftBar = session.document().create(
        "b", AnnotationType.RECTANGLE, "#00FF00",
        AnnotationCoords.rectangle(0.1, 0.1, 0.2, 0.6));
    session.document().createGroup(List.of(topBar.key(), leftBar.key()), Optional.of("L_Shape"));

    new SegmentYoloImageExporter(0, ignored -> true, path -> Optional.of(session))
        .exportImages(List.of(image), dataset, ignored -> {
        });

    final List<String> lines = Files.readAllLines(
        dataset.resolve("labels").resolve("train").resolve("overlap.txt"));
    assertEquals(1, lines.size());

    final List<NormPoint> poly = this.parsePolygonRow(lines.getFirst());
    assertEquals(6, poly.size());
    final BufferedImage mask = this.rasterizeEvenOdd(poly, 200, 200);
    assertTrue(this.isFilled(mask, 40, 40));
    assertTrue(this.isFilled(mask, 100, 40));
    assertTrue(this.isFilled(mask, 40, 120));
    assertFalse(this.isFilled(mask, 100, 120));
  }

  @Test
  void obbExporterMergesGroupedObbsIntoSingleMinimumAreaOrientedBox() throws IOException {
    final Path image = this.writeImage("obb-group.png", 400, 200);
    final Path dataset = this.tempDir.resolve("obb-merged");
    final EditorSession session = EditorSession.fromImage(image, this.solidImage(400, 200));

    final AnnotationEntry part1 = session.document().create(
        "wing_l", AnnotationType.OBB, "#FF0000", AnnotationCoords.obb(List.of(
            NormPoint.of(0.15, 0.20),
            NormPoint.of(0.35, 0.20),
            NormPoint.of(0.35, 0.50),
            NormPoint.of(0.15, 0.50))));
    final AnnotationEntry part2 = session.document().create(
        "wing_r", AnnotationType.OBB, "#00FF00", AnnotationCoords.obb(List.of(
            NormPoint.of(0.55, 0.20),
            NormPoint.of(0.75, 0.20),
            NormPoint.of(0.75, 0.50),
            NormPoint.of(0.55, 0.50))));
    session.document().createGroup(List.of(part1.key(), part2.key()), Optional.of("Aircraft"));

    new ObbYoloImageExporter(0, ignored -> true, path -> Optional.of(session))
        .exportImages(List.of(image), dataset, ignored -> {
        });

    final List<String> lines = Files.readAllLines(
        dataset.resolve("labels").resolve("train").resolve("obb-group.txt"));
    assertEquals(1, lines.size());
    assertEquals(
        "0 0.150000 0.200000 0.750000 0.200000 0.750000 0.500000 0.150000 0.500000",
        lines.getFirst());
  }

  @Test
  void obbMergerComputesTightRotatedBoxForTiltedGroupInPixelSpace() {
    final List<NormPoint> tiltedPartA = List.of(
        NormPoint.of(0.20, 0.30),
        NormPoint.of(0.30, 0.20),
        NormPoint.of(0.36, 0.26),
        NormPoint.of(0.26, 0.36));
    final List<NormPoint> tiltedPartB = List.of(
        NormPoint.of(0.50, 0.60),
        NormPoint.of(0.60, 0.50),
        NormPoint.of(0.66, 0.56),
        NormPoint.of(0.56, 0.66));
    final List<NormPoint> all = new ArrayList<>(tiltedPartA);
    all.addAll(tiltedPartB);

    final List<NormPoint> obb = YoloGroupObbMerger.minimumAreaObb(all, 1000, 1000).orElseThrow();
    assertEquals(4, obb.size());

    final double obbArea = this.polygonArea(obb);
    final double aabbArea = (0.66 - 0.20) * (0.66 - 0.20);
    assertTrue(obbArea < aabbArea * 0.55);
  }

  @Test
  void boundingExporterSkipsHiddenMembersAndEmitsSingleUnionBoxPerGroup() throws IOException {
    final Path image = this.writeImage("bbox-group.png", 100, 100);
    final Path dataset = this.tempDir.resolve("bbox-merged");
    final EditorSession session = EditorSession.fromImage(image, this.solidImage(100, 100));

    final AnnotationEntry a = session.document().create(
        "a", AnnotationType.RECTANGLE, "#FF0000", AnnotationCoords.rectangle(0.1, 0.1, 0.2, 0.2));
    final AnnotationEntry b = session.document().create(
        "b", AnnotationType.RECTANGLE, "#00FF00", AnnotationCoords.rectangle(0.5, 0.5, 0.2, 0.2));
    final AnnotationEntry hidden = session.document().create(
        "c", AnnotationType.RECTANGLE, "#0000FF", AnnotationCoords.rectangle(0.8, 0.8, 0.2, 0.2));
    session.document().setVisible(hidden.key(), false);
    session.document().createGroup(List.of(a.key(), b.key(), hidden.key()), Optional.of("Multi"));

    new BoundingYoloImageExporter(0, ignored -> true, path -> Optional.of(session))
        .exportImages(List.of(image), dataset, ignored -> {
        });

    assertEquals(
        List.of("0 0.400000 0.400000 0.600000 0.600000"),
        Files.readAllLines(dataset.resolve("labels").resolve("train").resolve("bbox-group.txt")));
  }

  private List<NormPoint> parsePolygonRow(final String line) {
    final String[] tokens = line.strip().split("\\s+");
    final List<NormPoint> points = new ArrayList<>((tokens.length - 1) / 2);
    for (int i = 1; i + 1 < tokens.length; i += 2) {
      points.add(NormPoint.of(Double.parseDouble(tokens[i]), Double.parseDouble(tokens[i + 1])));
    }
    return points;
  }

  private BufferedImage rasterizeEvenOdd(
      final List<NormPoint> poly,
      final int width,
      final int height) {
    final BufferedImage mask = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
    final Graphics2D g2 = mask.createGraphics();
    try {
      g2.setColor(Color.BLACK);
      g2.fillRect(0, 0, width, height);
      final Path2D.Double path = new Path2D.Double(Path2D.WIND_EVEN_ODD);
      path.moveTo(poly.getFirst().x() * width, poly.getFirst().y() * height);
      for (int i = 1; i < poly.size(); i++) {
        path.lineTo(poly.get(i).x() * width, poly.get(i).y() * height);
      }
      path.closePath();
      g2.setColor(Color.WHITE);
      g2.fill(path);
    } finally {
      g2.dispose();
    }
    return mask;
  }

  private boolean isFilled(final BufferedImage mask, final int x, final int y) {
    return (mask.getRGB(x, y) & 0xFFFFFF) != 0;
  }

  private double polygonArea(final List<NormPoint> points) {
    double sum = 0.0;
    for (int i = 0; i < points.size(); i++) {
      final NormPoint a = points.get(i);
      final NormPoint b = points.get((i + 1) % points.size());
      sum += a.x() * b.y() - b.x() * a.y();
    }
    return Math.abs(sum) * 0.5;
  }

  private Path writeImage(final String name, final int width, final int height) throws IOException {
    final Path path = this.tempDir.resolve(name);
    ImageIO.write(this.solidImage(width, height), "png", path.toFile());
    return path;
  }

  private BufferedImage solidImage(final int width, final int height) {
    final BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
    final Graphics2D g2 = image.createGraphics();
    try {
      g2.setColor(Color.BLUE);
      g2.fillRect(0, 0, width, height);
    } finally {
      g2.dispose();
    }
    return image;
  }
}
