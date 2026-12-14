package com.igormaznitsa.annotator.ui.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.igormaznitsa.annotator.api.model.AnnotationCoords;
import com.igormaznitsa.annotator.api.model.AnnotationType;
import com.igormaznitsa.annotator.api.service.EditorSession;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class EditorWorkspaceTest {

  @Test
  void tracksActiveSessionFallbackCloseAllUnderAndChangeNotifications(@TempDir final Path tempDir) {
    final EditorWorkspace workspace = new EditorWorkspace();
    final AtomicInteger changes = new AtomicInteger();
    workspace.setChangeListener(ignored -> changes.incrementAndGet());

    final Path sub = tempDir.resolve("sub");
    final Path a = sub.resolve("a.png");
    final Path b = sub.resolve("b.png");
    final Path outside = tempDir.resolve("outside.png");

    workspace.open(this.session(a));
    workspace.open(this.session(b));
    workspace.open(this.session(outside));

    assertEquals(outside, workspace.activePath());
    assertEquals(3, workspace.allSessions().size());
    assertEquals(3, changes.get());

    workspace.setActive(a);
    assertEquals(a, workspace.activePath());
    workspace.setActive(tempDir.resolve("not-open.png"));
    assertEquals(a, workspace.activePath());

    assertTrue(workspace.close(a));
    assertEquals(b, workspace.activePath());
    assertFalse(workspace.close(a));

    workspace.closeAllUnder(sub);
    assertEquals(1, workspace.allSessions().size());
    assertEquals(outside, workspace.activePath());

    assertTrue(workspace.close(outside));
    assertNull(workspace.activePath());
    assertTrue(workspace.activeSession().isEmpty());
  }

  @Test
  void saveSaveAsAndSaveAllPersistSessionsAndClearDirtyFlags(@TempDir final Path tempDir)
      throws IOException {
    final EditorWorkspace workspace = new EditorWorkspace();
    final Path firstPath = tempDir.resolve("first.png");
    final Path secondSource = tempDir.resolve("second.jpg");
    final Path secondTarget = tempDir.resolve("second.png");

    final EditorSession first = this.session(firstPath);
    first.document().create(
        "one", AnnotationType.RECTANGLE, "#FF0000", AnnotationCoords.rectangle(0.1, 0.1, 0.2, 0.2));
    first.markDirty();

    final EditorSession second = this.session(secondSource);
    second.document().create(
        "two", AnnotationType.RECTANGLE, "#00FF00", AnnotationCoords.rectangle(0.3, 0.3, 0.2, 0.2));
    second.markDirty();

    workspace.open(first);
    workspace.open(second);
    assertTrue(workspace.hasDirtySessions());
    assertEquals(2, workspace.dirtySessions().size());

    workspace.saveAs(secondSource, secondTarget);
    assertEquals(secondTarget, workspace.activePath());
    assertTrue(Files.isRegularFile(secondTarget));
    assertFalse(second.isDirty());
    assertEquals(1, workspace.dirtySessions().size());

    workspace.saveAll();
    assertTrue(Files.isRegularFile(firstPath));
    assertFalse(workspace.hasDirtySessions());
  }

  @Test
  void replaceUpdatesSessionInPlaceWithoutChangingActivePath(@TempDir final Path tempDir) {
    final EditorWorkspace workspace = new EditorWorkspace();
    final AtomicInteger changes = new AtomicInteger();
    workspace.setChangeListener(ignored -> changes.incrementAndGet());

    final Path firstPath = tempDir.resolve("first.png");
    final Path secondPath = tempDir.resolve("second.png");
    final EditorSession first = this.session(firstPath);
    first.markDirty();
    final EditorSession second = this.session(secondPath);

    workspace.open(first);
    workspace.open(second);
    assertEquals(secondPath, workspace.activePath());
    final int changesBeforeReplace = changes.get();

    final EditorSession reloadedFirst = this.session(firstPath);
    workspace.replace(reloadedFirst);

    assertEquals(secondPath, workspace.activePath());
    assertEquals(2, workspace.allSessions().size());
    assertEquals(reloadedFirst, workspace.allSessions().getFirst());
    assertFalse(workspace.hasDirtySessions());
    assertEquals(changesBeforeReplace + 1, changes.get());
  }

  private EditorSession session(final Path path) {
    return EditorSession.fromImage(path, new BufferedImage(32, 32, BufferedImage.TYPE_INT_RGB));
  }
}
