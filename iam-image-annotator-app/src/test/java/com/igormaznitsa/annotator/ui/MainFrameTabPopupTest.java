package com.igormaznitsa.annotator.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.igormaznitsa.annotator.api.model.AnnotationCoords;
import com.igormaznitsa.annotator.api.model.AnnotationType;
import com.igormaznitsa.annotator.api.service.EditorSession;
import com.igormaznitsa.annotator.ui.editor.ImageCanvas;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class MainFrameTabPopupTest {

  @Test
  void reloadDiscardsUnsavedChangesAndRestoresSavedAnnotatedImage(@TempDir final Path tempDir)
      throws Exception {
    Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());

    final Path annotatedPath = tempDir.resolve("annotated.png");
    final Path otherPath = tempDir.resolve("other.png");
    final EditorSession initial = EditorSession.fromImage(
        annotatedPath, this.solidImage(80, 60, Color.BLUE));
    initial.document().create(
        "saved_box",
        AnnotationType.RECTANGLE,
        "#00FF00",
        AnnotationCoords.rectangle(0.1, 0.1, 0.4, 0.4));
    initial.save(annotatedPath);
    ImageIO.write(this.solidImage(40, 40, Color.RED), "png", otherPath.toFile());

    final AtomicReference<MainFrame> frameRef = new AtomicReference<>();
    SwingUtilities.invokeAndWait(() -> frameRef.set(new MainFrame()));
    final MainFrame frame = frameRef.get();
    try {
      final EditorSession loadedAnnotated = frame.loadSessionFromDisk(annotatedPath);
      final EditorSession loadedOther = frame.loadSessionFromDisk(otherPath);
      SwingUtilities.invokeAndWait(() -> {
        frame.attachLoadedSession(loadedAnnotated);
        frame.attachLoadedSession(loadedOther);
        frame.focusImageProgrammatically(annotatedPath);

        final ImageCanvas canvas = frame.canvasForPath(annotatedPath).orElseThrow();
        canvas.setGridVisible(true);
        canvas.setClassNamesVisible(true);
        canvas.setZoom(1.5);
        canvas.session().recordUndoCheckpoint();
        canvas.session().document().create(
            "unsaved_box",
            AnnotationType.RECTANGLE,
            "#FF0000",
            AnnotationCoords.rectangle(0.5, 0.5, 0.3, 0.3));
        canvas.markDirty();

        assertEquals(2, canvas.session().document().entries().size());
        assertTrue(canvas.session().isDirty());
        assertTrue(canvas.session().canUndo());
        assertTrue(frame.editorWorkspace().hasDirtySessions());
      });

      final EditorSession reloaded = frame.loadSessionFromDisk(annotatedPath);
      SwingUtilities.invokeAndWait(() -> {
        assertTrue(frame.applyReloadedSession(reloaded));

        final ImageCanvas canvas = frame.canvasForPath(annotatedPath).orElseThrow();
        assertEquals(1, canvas.session().document().entries().size());
        assertEquals("saved_box", canvas.session().document().entries().getFirst().id());
        assertFalse(canvas.session().isDirty());
        assertFalse(canvas.session().canUndo());
        assertFalse(canvas.session().canRedo());
        assertFalse(frame.editorWorkspace().hasDirtySessions());
        assertEquals(List.of(annotatedPath, otherPath), frame.openImagePaths());
        assertEquals(annotatedPath, frame.focusedImagePath().orElseThrow());
        assertTrue(canvas.isGridVisible());
        assertTrue(canvas.isClassNamesVisible());
        assertEquals(1.5, canvas.zoom(), 1e-6);

        assertTrue(frame.closeOtherSessionsWithoutPrompt(otherPath));
        assertEquals(List.of(otherPath), frame.openImagePaths());
        assertEquals(otherPath, frame.focusedImagePath().orElseThrow());
        assertEquals(1, frame.editorWorkspace().allSessions().size());
        assertEquals(otherPath, frame.editorWorkspace().activePath());
      });
    } finally {
      SwingUtilities.invokeAndWait(frame::dispose);
    }
  }

  @Test
  void reloadInactiveTabPicksUpExternalDiskUpdateWithoutSwitchingActiveTab(
      @TempDir final Path tempDir) throws Exception {
    Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());

    final Path firstPath = tempDir.resolve("first.png");
    final Path secondPath = tempDir.resolve("second.png");
    ImageIO.write(this.solidImage(40, 30, Color.GRAY), "png", firstPath.toFile());
    ImageIO.write(this.solidImage(50, 50, Color.YELLOW), "png", secondPath.toFile());

    final AtomicReference<MainFrame> frameRef = new AtomicReference<>();
    SwingUtilities.invokeAndWait(() -> frameRef.set(new MainFrame()));
    final MainFrame frame = frameRef.get();
    try {
      final EditorSession first = frame.loadSessionFromDisk(firstPath);
      final EditorSession second = frame.loadSessionFromDisk(secondPath);
      SwingUtilities.invokeAndWait(() -> {
        frame.attachLoadedSession(first);
        frame.attachLoadedSession(second);
        assertEquals(secondPath, frame.focusedImagePath().orElseThrow());
      });

      this.overwriteWithAnnotatedPng(firstPath, 120, 90, "external_class");

      final EditorSession reloadedFirst = frame.loadSessionFromDisk(firstPath);
      SwingUtilities.invokeAndWait(() -> {
        assertTrue(frame.applyReloadedSession(reloadedFirst));
        assertEquals(secondPath, frame.focusedImagePath().orElseThrow());
        assertEquals(secondPath, frame.editorWorkspace().activePath());

        final ImageCanvas updatedFirst = frame.canvasForPath(firstPath).orElseThrow();
        assertEquals(120, updatedFirst.image().getWidth());
        assertEquals(90, updatedFirst.image().getHeight());
        assertEquals(1, updatedFirst.session().document().entries().size());
        assertEquals("external_class", updatedFirst.session().document().entries().getFirst().id());
      });
    } finally {
      SwingUtilities.invokeAndWait(frame::dispose);
    }
  }

  private void overwriteWithAnnotatedPng(
      final Path target,
      final int width,
      final int height,
      final String className) throws IOException {
    final EditorSession updated = EditorSession.fromImage(
        target, this.solidImage(width, height, Color.CYAN));
    updated.document().create(
        className,
        AnnotationType.RECTANGLE,
        "#0000FF",
        AnnotationCoords.rectangle(0.2, 0.2, 0.3, 0.3));
    updated.save(target);
  }

  private BufferedImage solidImage(final int width, final int height, final Color color) {
    final BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
    final Graphics2D g2 = image.createGraphics();
    try {
      g2.setColor(color);
      g2.fillRect(0, 0, width, height);
    } finally {
      g2.dispose();
    }
    return image;
  }
}
