package com.igormaznitsa.annotator.ui.tools;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.igormaznitsa.annotator.api.model.AnnotationCoords;
import com.igormaznitsa.annotator.api.model.AnnotationEntry;
import com.igormaznitsa.annotator.api.model.AnnotationGroup;
import com.igormaznitsa.annotator.api.model.AnnotationType;
import com.igormaznitsa.annotator.api.model.NormPoint;
import com.igormaznitsa.annotator.api.png.AnnotatedPng;
import com.igormaznitsa.annotator.api.service.EditorSession;
import com.igormaznitsa.annotator.exporters.boundingyolo.BoundingYoloImageExporter;
import com.igormaznitsa.annotator.ui.editor.AnnotationSelectionEditor;
import com.igormaznitsa.annotator.ui.editor.ImageCanvas;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class GroupLinkToolTest {

  @Test
  void selectsShapesCreatesGroupWithFirstShapeClassSupportsUndoAndEscape() {
    final ImageCanvas canvas = this.canvas(1000, 1000);
    final AnnotationEntry first = canvas.session().document().create(
        "wheel", AnnotationType.RECTANGLE, "#FF0000",
        AnnotationCoords.rectangle(0.1, 0.1, 0.2, 0.2));
    final AnnotationEntry second = canvas.session().document().create(
        "body", AnnotationType.RECTANGLE, "#00FF00",
        AnnotationCoords.rectangle(0.5, 0.5, 0.2, 0.2));
    final AnnotationEntry third = canvas.session().document().create(
        "mirror", AnnotationType.RECTANGLE, "#0000FF",
        AnnotationCoords.rectangle(0.7, 0.1, 0.2, 0.2));

    final GroupLinkTool tool = new GroupLinkTool();
    tool.activate(canvas);

    this.click(canvas, 200, 200);
    assertTrue(canvas.hasDraft());
    assertTrue(tool.completeDrawing(canvas));
    assertTrue(canvas.session().document().groups().isEmpty());

    assertTrue(tool.cancelDrawing(canvas));
    assertFalse(canvas.hasDraft());
    assertFalse(canvas.session().canUndo());

    this.click(canvas, 600, 600);
    this.click(canvas, 200, 200);
    this.click(canvas, 800, 200);
    assertTrue(tool.onKeyPress(canvas, KeyEvent.VK_BACK_SPACE));
    assertTrue(tool.completeDrawing(canvas));

    assertEquals(1, canvas.session().document().groups().size());
    final AnnotationGroup group = canvas.session().document().groups().getFirst();
    assertEquals("body", group.id());
    assertEquals(List.of(second.key(), first.key()), group.memberKeys());
    assertTrue(canvas.session().isDirty());
    assertTrue(canvas.session().canUndo());

    final NormPoint center = AnnotationSelectionEditor.groupGeometricCenter(
        canvas.session().document(), group.memberKeys()).orElseThrow();
    assertEquals(0.4, center.x(), 1e-6);
    assertEquals(0.4, center.y(), 1e-6);

    final Optional<AnnotationGroup> hit = AnnotationSelectionEditor.hitGroupCenter(
        canvas.session().document(), 0.4, 0.4, 1000, 1000, 1.0);
    assertEquals(group.key(), hit.orElseThrow().key());
    assertTrue(AnnotationSelectionEditor.hitGroupCenter(
        canvas.session().document(), 0.1, 0.9, 1000, 1000, 1.0).isEmpty());

    this.click(canvas, 400, 400);
    assertFalse(canvas.hasDraft());
    final SelectTool selectTool = new SelectTool();
    selectTool.activate(canvas);
    this.click(canvas, 400, 400);
    assertTrue(canvas.selectedAnnotation().isEmpty());

    assertTrue(canvas.session().undo());
    assertTrue(canvas.session().document().groups().isEmpty());
    assertTrue(canvas.session().redo());
    assertEquals(1, canvas.session().document().groups().size());

    canvas.session().document().remove(first.key());
    assertTrue(canvas.session().document().groups().isEmpty());
    assertEquals(2, canvas.session().document().entries().size());
    assertEquals(third.key(), canvas.session().document().entries().get(1).key());
  }

  @Test
  void annotatedPngRoundTripAndYoloBoundingUnionForGroupedShapes(@TempDir final Path tempDir)
      throws IOException {
    final BufferedImage base = new BufferedImage(100, 100, BufferedImage.TYPE_INT_RGB);
    final Graphics2D g2 = base.createGraphics();
    try {
      g2.setColor(Color.DARK_GRAY);
      g2.fillRect(0, 0, 100, 100);
    } finally {
      g2.dispose();
    }

    final Path pngFile = tempDir.resolve("grouped.png");
    final EditorSession session = EditorSession.fromImage(pngFile, base);
    final AnnotationEntry partA = session.document().create(
        "part_a", AnnotationType.RECTANGLE, "#FF0000",
        AnnotationCoords.rectangle(0.1, 0.2, 0.2, 0.2));
    final AnnotationEntry partB = session.document().create(
        "part_b", AnnotationType.RECTANGLE, "#00FF00",
        AnnotationCoords.rectangle(0.5, 0.4, 0.2, 0.2));
    session.document().createGroup(List.of(partA.key(), partB.key()), Optional.of("car"));
    session.save(pngFile);

    final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    new AnnotatedPng(base, session.document()).write(bytes);
    final AnnotatedPng reloaded = AnnotatedPng.read(new ByteArrayInputStream(bytes.toByteArray()));
    assertEquals(2, reloaded.document().entries().size());
    assertEquals(1, reloaded.document().groups().size());
    assertEquals("car", reloaded.document().groups().getFirst().id());

    final Path exportDir = tempDir.resolve("yolo_out");
    final BoundingYoloImageExporter exporter = new BoundingYoloImageExporter(0);
    exporter.exportImages(List.of(pngFile), exportDir, progress -> {
    });

    final String dataYaml =
        Files.readString(exportDir.resolve("data.yaml"), StandardCharsets.UTF_8);
    assertTrue(dataYaml.contains("0: car"));
    assertFalse(dataYaml.contains("part_a"));

    final Path trainLabel = exportDir.resolve("labels").resolve("train").resolve("grouped.txt");
    final List<String> lines = Files.readAllLines(trainLabel, StandardCharsets.UTF_8);
    assertEquals(1, lines.size());
    assertTrue(lines.getFirst().startsWith("0 0.400000 0.400000 0.600000 0.400000"));
  }

  private ImageCanvas canvas(final int width, final int height) {
    final EditorSession session = EditorSession.fromImage(
        Path.of("test.png"), new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB));
    final ImageCanvas canvas = new ImageCanvas(session, ignored -> {
    }, () -> {
    });
    canvas.setSize(width, height);
    return canvas;
  }

  private void click(final ImageCanvas canvas, final int x, final int y) {
    final MouseEvent press = new MouseEvent(
        canvas, MouseEvent.MOUSE_PRESSED, System.currentTimeMillis(),
        0, x, y, 1, false, MouseEvent.BUTTON1);
    canvas.dispatchEvent(press);
  }
}
