package com.igormaznitsa.annotator.exporters.svg;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.igormaznitsa.annotator.api.model.AnnotationCoords;
import com.igormaznitsa.annotator.api.model.AnnotationDocument;
import com.igormaznitsa.annotator.api.model.AnnotationEntry;
import com.igormaznitsa.annotator.api.model.AnnotationType;
import com.igormaznitsa.annotator.api.model.NormPoint;
import com.igormaznitsa.annotator.api.service.EditorSession;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SvgEditorExporterTest {

  private static final Pattern JPEG_HREF =
      Pattern.compile("href=\"data:image/jpeg;base64,([A-Za-z0-9+/=]+)\"");
  private final SvgEditorExporter exporter = new SvgEditorExporter();
  @TempDir
  private Path tempDir;

  @Test
  void embedsJpegImageAndKeepsCanvasSize() throws IOException {
    final String svg =
        this.exporter.toSvg(this.solidImage(32, 24, Color.BLUE), new AnnotationDocument());

    assertTrue(svg.contains("width=\"32\""));
    assertTrue(svg.contains("height=\"24\""));
    assertTrue(svg.contains("viewBox=\"0 0 32 24\""));
    final BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(this.jpegBytes(svg)));
    assertEquals(32, decoded.getWidth());
    assertEquals(24, decoded.getHeight());
  }

  @Test
  void writesNamedTranslucentShapesWithoutVisibleLabels() throws IOException {
    final AnnotationDocument document = new AnnotationDocument();
    document.add(new AnnotationEntry(
        "wheel",
        AnnotationType.RECTANGLE,
        "#336699",
        AnnotationCoords.rectangle(0.25, 0.5, 0.5, 0.25)));
    document.add(new AnnotationEntry(
        "body",
        AnnotationType.POLYGON,
        "#FF0000",
        AnnotationCoords.polygon(List.of(
            NormPoint.of(0.0, 0.0),
            NormPoint.of(1.0, 0.0),
            NormPoint.of(0.5, 1.0)))));
    document.add(new AnnotationEntry(
        "plate",
        AnnotationType.OBB,
        "#00AA00",
        AnnotationCoords.obb(List.of(
            NormPoint.of(0.1, 0.1),
            NormPoint.of(0.4, 0.1),
            NormPoint.of(0.4, 0.3),
            NormPoint.of(0.1, 0.3)))));

    final String svg = this.exporter.toSvg(this.solidImage(100, 80, Color.WHITE), document);

    assertTrue(svg.contains("inkscape:label=\"wheel\""));
    assertTrue(svg.contains("inkscape:label=\"body\""));
    assertTrue(svg.contains("inkscape:label=\"plate\""));
    assertTrue(svg.contains("fill=\"#336699\""));
    assertTrue(svg.contains("fill=\"#FF0000\""));
    assertTrue(svg.contains("fill=\"#00AA00\""));
    assertTrue(svg.contains("fill-opacity=\"0.500\""));
    assertTrue(svg.contains("<rect"));
    assertTrue(svg.contains("<polygon"));
    assertFalse(svg.contains("<text"));
    assertFalse(svg.contains(">wheel<"));
    assertFalse(svg.contains(">body<"));
  }

  @Test
  void writesGroupedPartsAsOneNamedObject() throws IOException {
    final AnnotationDocument document = new AnnotationDocument();
    final AnnotationEntry left = document.add(new AnnotationEntry(
        "car_left",
        AnnotationType.RECTANGLE,
        "#112233",
        AnnotationCoords.rectangle(0.1, 0.1, 0.2, 0.2)));
    final AnnotationEntry right = document.add(new AnnotationEntry(
        "car_right",
        AnnotationType.POLYGON,
        "#445566",
        AnnotationCoords.polygon(List.of(
            NormPoint.of(0.6, 0.1),
            NormPoint.of(0.9, 0.1),
            NormPoint.of(0.75, 0.4)))));
    document.createGroup(List.of(left.key(), right.key()), Optional.of("car"));

    final String svg = this.exporter.toSvg(this.solidImage(100, 100, Color.GRAY), document);

    assertEquals(1, this.count(svg, "inkscape:label=\"car\""));
    assertFalse(svg.contains("inkscape:label=\"car_left\""));
    assertFalse(svg.contains("inkscape:label=\"car_right\""));
    assertTrue(svg.contains("<g id=\"car\" inkscape:label=\"car\">"));
    assertTrue(svg.contains("fill=\"#112233\""));
    assertTrue(svg.contains("fill=\"#445566\""));
    assertEquals(1, this.count(svg, "<g "));
  }

  @Test
  void skipsHiddenShapesAndKeepsDuplicateNamesUnique() throws IOException {
    final AnnotationDocument document = new AnnotationDocument();
    document.add(new AnnotationEntry(
        "coin",
        AnnotationType.RECTANGLE,
        "#ABCDEF",
        AnnotationCoords.rectangle(0.1, 0.1, 0.2, 0.2)));
    document.add(new AnnotationEntry(
        "coin",
        AnnotationType.RECTANGLE,
        "#ABCDEF",
        AnnotationCoords.rectangle(0.4, 0.4, 0.2, 0.2)));
    document.add(new AnnotationEntry(
        "hidden",
        AnnotationType.RECTANGLE,
        "#000000",
        AnnotationCoords.rectangle(0.7, 0.7, 0.2, 0.2),
        false,
        false));

    final String svg = this.exporter.toSvg(this.solidImage(50, 50, Color.WHITE), document);

    assertEquals(2, this.count(svg, "inkscape:label=\"coin\""));
    assertTrue(svg.contains("id=\"coin\""));
    assertTrue(svg.contains("id=\"coin_2\""));
    assertFalse(svg.contains("hidden"));
  }

  @Test
  void writesPoseAsOneNamedObjectWithKeypoints() throws IOException {
    final AnnotationDocument document = new AnnotationDocument();
    document.add(new AnnotationEntry(
        "person",
        AnnotationType.POSE2D,
        "#AA5500",
        AnnotationCoords.pose(
            0.1,
            0.2,
            0.3,
            0.4,
            List.of(NormPoint.of(0.2, 0.3), new NormPoint(0.25, 0.35, 0)))));

    final String svg = this.exporter.toSvg(this.solidImage(100, 100, Color.WHITE), document);

    assertTrue(svg.contains("<g id=\"person\" inkscape:label=\"person\">"));
    assertTrue(svg.contains("fill=\"none\""));
    assertEquals(1, this.count(svg, "<circle"));
    assertFalse(svg.contains("<text"));
  }

  @Test
  void exportWritesSvgFile() throws IOException {
    final Path imagePath = this.tempDir.resolve("source.png");
    final EditorSession session =
        EditorSession.fromImage(imagePath, this.solidImage(16, 16, Color.RED));
    session.document().add(new AnnotationEntry(
        "box",
        AnnotationType.RECTANGLE,
        "#010203",
        AnnotationCoords.rectangle(0.0, 0.0, 1.0, 1.0)));
    final Path target = this.tempDir.resolve("out").resolve("source.svg");

    this.exporter.export(session, target);

    final String svg = Files.readString(target);
    assertTrue(svg.startsWith("<?xml version=\"1.0\" encoding=\"UTF-8\"?>"));
    assertTrue(svg.contains("inkscape:label=\"box\""));
    assertTrue(svg.contains("data:image/jpeg;base64,"));
  }

  private byte[] jpegBytes(final String svg) {
    final Matcher matcher = JPEG_HREF.matcher(svg);
    assertTrue(matcher.find());
    return Base64.getDecoder().decode(matcher.group(1));
  }

  private int count(final String text, final String token) {
    int found = 0;
    int index = 0;
    while ((index = text.indexOf(token, index)) >= 0) {
      found++;
      index += token.length();
    }
    return found;
  }

  private BufferedImage solidImage(final int width, final int height, final Color color) {
    final BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
    final Graphics2D graphics = image.createGraphics();
    try {
      graphics.setColor(color);
      graphics.fillRect(0, 0, width, height);
    } finally {
      graphics.dispose();
    }
    return image;
  }
}
