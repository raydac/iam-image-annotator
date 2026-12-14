package com.igormaznitsa.annotator.api.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.igormaznitsa.annotator.api.model.AnnotationCoords;
import com.igormaznitsa.annotator.api.model.AnnotationEntry;
import com.igormaznitsa.annotator.api.model.AnnotationType;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class EditorSessionTest {

  @Test
  void undoRedoRestoresDocumentClearsSelectionAndTracksDirtyState() {
    final EditorSession session = EditorSession.fromImage(
        Path.of("sample.png"), this.solidImage(Color.DARK_GRAY));

    assertFalse(session.isDirty());
    assertFalse(session.canUndo());
    assertFalse(session.canRedo());
    assertFalse(session.undo());
    assertFalse(session.redo());

    session.recordUndoCheckpoint();
    final AnnotationEntry entry = session.document().create(
        "box", AnnotationType.RECTANGLE, "#FF0000", AnnotationCoords.rectangle(0.1, 0.1, 0.3, 0.3));
    session.selectAnnotation(entry.key());
    session.selectVertex(2);
    session.markDirty();

    assertTrue(session.canUndo());
    assertEquals(entry.key(), session.selectedAnnotation().orElseThrow());
    assertEquals(2, session.selectedVertexIndex().orElseThrow());

    assertTrue(session.undo());
    assertTrue(session.document().entries().isEmpty());
    assertTrue(session.selectedAnnotation().isEmpty());
    assertTrue(session.selectedVertexIndex().isEmpty());
    assertTrue(session.isDirty());
    assertTrue(session.canRedo());

    assertTrue(session.redo());
    assertEquals(1, session.document().entries().size());
    assertEquals("box", session.document().entries().getFirst().id());
    assertFalse(session.canRedo());
  }

  @Test
  void saveWritesAnnotatedPngResetsHistoryAndRekeysFilePath(@TempDir final Path tempDir)
      throws IOException {
    final Path source = tempDir.resolve("input.jpg");
    final Path target = tempDir.resolve("nested").resolve("input.png");
    final EditorSession session = EditorSession.fromImage(source, this.solidImage(Color.BLUE));

    session.recordUndoCheckpoint();
    session.document().create(
        "sky", AnnotationType.RECTANGLE, "#00FF00", AnnotationCoords.rectangle(0.2, 0.2, 0.5, 0.5));
    session.markDirty();

    session.save(target);

    assertTrue(Files.isRegularFile(target));
    assertEquals(target, session.filePath());
    assertFalse(session.isDirty());
    assertFalse(session.canUndo());
    assertFalse(session.canRedo());

    final EditorSession reopened = EditorSession.open(target);
    assertEquals(64, reopened.baseImage().getWidth());
    assertEquals(48, reopened.baseImage().getHeight());
    assertEquals(Color.BLUE.getRGB(), reopened.baseImage().getRGB(32, 24));
    assertEquals(1, reopened.document().entries().size());
    assertEquals("sky", reopened.document().entries().getFirst().id());
  }

  @Test
  void managesSelectionClassMemoryAndRekey() {
    final EditorSession session = EditorSession.fromImage(
        Path.of("a.png"), this.solidImage(Color.BLACK));

    session.selectAnnotation("key-1");
    session.selectVertex(3);
    session.clearVertexSelection();
    assertEquals("key-1", session.selectedAnnotation().orElseThrow());
    assertTrue(session.selectedVertexIndex().isEmpty());

    session.rememberClassId("  Coin_1 ");
    assertEquals("Coin_1", session.lastClassId().orElseThrow());

    session.rekey(Path.of("b.png"));
    assertEquals(Path.of("b.png"), session.filePath());
    assertThrows(NullPointerException.class, () -> session.rekey(null));
  }

  private BufferedImage solidImage(final Color color) {
    final BufferedImage image = new BufferedImage(64, 48, BufferedImage.TYPE_INT_RGB);
    final Graphics2D g2 = image.createGraphics();
    try {
      g2.setColor(color);
      g2.fillRect(0, 0, 64, 48);
    } finally {
      g2.dispose();
    }
    return image;
  }
}
