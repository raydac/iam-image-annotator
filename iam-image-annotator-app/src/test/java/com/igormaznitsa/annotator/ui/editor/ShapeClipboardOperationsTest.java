package com.igormaznitsa.annotator.ui.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.igormaznitsa.annotator.api.model.AnnotationCoords;
import com.igormaznitsa.annotator.api.model.AnnotationEntry;
import com.igormaznitsa.annotator.api.model.AnnotationType;
import com.igormaznitsa.annotator.api.model.NormPoint;
import com.igormaznitsa.annotator.api.service.EditorSession;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

final class ShapeClipboardOperationsTest {

  @Test
  void copyRequiresSelectedShapeAndPasteRequiresClipboardContent() {
    final ImageCanvas canvas = this.canvas("source.png", 1000, 1000);
    final ShapeClipboard clipboard = new ShapeClipboard();

    assertFalse(ShapeClipboardOperations.canCopy(canvas));
    assertFalse(ShapeClipboardOperations.copySelected(clipboard, canvas));
    assertFalse(ShapeClipboardOperations.canPaste(clipboard, canvas));
    assertTrue(ShapeClipboardOperations.paste(clipboard, canvas).isEmpty());
  }

  @Test
  void pasteIntoAnotherEditorKeepsNormalizedGeometryClassAndColor() {
    final ImageCanvas source = this.canvas("source.png", 1000, 800);
    final AnnotationEntry original = source.session().document().create(
        "wheel",
        AnnotationType.RECTANGLE,
        "#336699",
        AnnotationCoords.rectangle(0.2, 0.25, 0.3, 0.2));
    source.selectAnnotation(original.key());
    final ShapeClipboard clipboard = new ShapeClipboard();
    assertTrue(ShapeClipboardOperations.copySelected(clipboard, source));

    final ImageCanvas target = this.canvas("target.png", 640, 480);
    final AnnotationEntry pasted =
        ShapeClipboardOperations.paste(clipboard, target).orElseThrow();

    assertEquals(1, target.session().document().entries().size());
    assertNotEquals(original.key(), pasted.key());
    assertEquals("wheel", pasted.id());
    assertEquals("#336699", pasted.fillColorHex());
    assertEquals(AnnotationType.RECTANGLE, pasted.type());
    assertEquals(0.2, pasted.coords().x(), 1e-9);
    assertEquals(0.25, pasted.coords().y(), 1e-9);
    assertEquals(0.3, pasted.coords().width(), 1e-9);
    assertEquals(0.2, pasted.coords().height(), 1e-9);
    assertEquals(pasted.key(), target.selectedAnnotation().orElseThrow());
    assertTrue(target.session().isDirty());
    assertTrue(target.session().canUndo());
  }

  @Test
  void repeatedPasteIntoSameEditorOffsetsEachCopyAndSupportsUndo() {
    final ImageCanvas canvas = this.canvas("same.png", 1000, 1000);
    final AnnotationEntry original = canvas.session().document().create(
        "coin",
        AnnotationType.POLYGON,
        "#FF0000",
        AnnotationCoords.polygon(List.of(
            NormPoint.of(0.2, 0.2),
            NormPoint.of(0.4, 0.2),
            NormPoint.of(0.3, 0.4))));
    canvas.selectAnnotation(original.key());
    final ShapeClipboard clipboard = new ShapeClipboard();
    assertTrue(ShapeClipboardOperations.copySelected(clipboard, canvas));

    final AnnotationEntry firstPaste =
        ShapeClipboardOperations.paste(clipboard, canvas).orElseThrow();
    final AnnotationEntry secondPaste =
        ShapeClipboardOperations.paste(clipboard, canvas).orElseThrow();

    assertEquals(3, canvas.session().document().entries().size());
    assertEquals(0.216, firstPaste.coords().points().getFirst().x(), 1e-9);
    assertEquals(0.216, firstPaste.coords().points().getFirst().y(), 1e-9);
    assertEquals(0.232, secondPaste.coords().points().getFirst().x(), 1e-9);
    assertEquals(0.232, secondPaste.coords().points().getFirst().y(), 1e-9);
    assertEquals(original.key(), canvas.session().document().entries().getFirst().key());

    assertTrue(canvas.session().undo());
    assertEquals(2, canvas.session().document().entries().size());
    assertTrue(canvas.session().undo());
    assertEquals(1, canvas.session().document().entries().size());
    assertEquals(original.key(), canvas.session().document().entries().getFirst().key());
  }

  @Test
  void pastePreservesPoseAndObbGeometryAcrossEditors() {
    final ImageCanvas source = this.canvas("pose-source.png", 500, 500);
    source.session().document().create(
        "person",
        AnnotationType.POSE2D,
        "#00AA00",
        AnnotationCoords.pose(
            0.1, 0.2, 0.3, 0.4, List.of(new NormPoint(0.2, 0.3, 1))));
    final AnnotationEntry obb = source.session().document().create(
        "sign",
        AnnotationType.OBB,
        "#0000FF",
        AnnotationCoords.obb(List.of(
            NormPoint.of(0.5, 0.5),
            NormPoint.of(0.7, 0.52),
            NormPoint.of(0.68, 0.72),
            NormPoint.of(0.48, 0.7))));
    source.selectAnnotation(obb.key());
    final ShapeClipboard clipboard = new ShapeClipboard();
    assertTrue(ShapeClipboardOperations.copySelected(clipboard, source));

    final ImageCanvas target = this.canvas("pose-target.png", 500, 500);
    final AnnotationEntry pasted =
        ShapeClipboardOperations.paste(clipboard, target).orElseThrow();
    assertEquals(AnnotationType.OBB, pasted.type());
    assertEquals(obb.coords().corners(), pasted.coords().corners());
  }

  private ImageCanvas canvas(final String fileName, final int width, final int height) {
    final EditorSession session = EditorSession.fromImage(
        Path.of(fileName), new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB));
    return new ImageCanvas(session, ignored -> {
    }, () -> {
    });
  }
}
