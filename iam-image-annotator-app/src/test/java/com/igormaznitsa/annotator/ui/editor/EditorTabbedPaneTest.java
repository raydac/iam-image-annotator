package com.igormaznitsa.annotator.ui.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.igormaznitsa.annotator.api.service.EditorSession;
import com.igormaznitsa.annotator.ui.icons.IconService;
import com.igormaznitsa.annotator.ui.tools.SelectTool;
import java.awt.Frame;
import java.awt.GraphicsEnvironment;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

final class EditorTabbedPaneTest {

  @Test
  void managesTabsDirtyTitlesRekeyAndPromptlessClose() throws Exception {
    Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());

    SwingUtilities.invokeAndWait(() -> {
      final Frame owner = new Frame();
      try {
        final IconService icons = new IconService();
        final EditorTabbedPane tabs = new EditorTabbedPane(
            icons,
            (canvas, frame) -> new ImageToolBar(
                icons,
                List.of(new SelectTool()),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                canvas,
                frame),
            owner);
        final List<Path> closedEvents = new ArrayList<>();
        tabs.setSessionClosedListener(closedEvents::add);

        final Path jpgPath = Path.of("photo.jpg");
        final Path pngPath = Path.of("photo.png");
        final Path secondPath = Path.of("second.png");

        final EditorSession first = this.session(jpgPath);
        final EditorSession second = this.session(secondPath);

        tabs.openSession(first, ignored -> {
        });
        tabs.openSession(second, ignored -> {
        });

        assertTrue(tabs.hasOpenTab(jpgPath));
        assertTrue(tabs.hasOpenTab(secondPath));
        assertEquals(secondPath, tabs.activeCanvas().session().filePath());
        assertNotNull(tabs.activeToolBar());
        assertEquals(List.of(jpgPath, secondPath), tabs.openTabPaths());

        tabs.selectSession(jpgPath);
        assertEquals(jpgPath, tabs.activeCanvas().session().filePath());

        first.markDirty();
        tabs.refreshTitles();
        assertEquals("* photo.jpg", tabs.getTitleAt(0));

        first.rekey(pngPath);
        first.markClean();
        tabs.rekeySession(jpgPath, pngPath);
        assertFalse(tabs.hasOpenTab(jpgPath));
        assertTrue(tabs.hasOpenTab(pngPath));
        assertEquals("photo.png", tabs.getTitleAt(0));

        assertTrue(tabs.closeSessionWithoutPrompt(pngPath));
        assertEquals(List.of(pngPath), closedEvents);
        assertFalse(tabs.hasOpenTab(pngPath));
        assertEquals(List.of(secondPath), tabs.openTabPaths());

        assertTrue(tabs.closeSessionWithoutPrompt(secondPath));
        assertNull(tabs.activeCanvas());
      } finally {
        owner.dispose();
      }
    });
  }

  private EditorSession session(final Path path) {
    return EditorSession.fromImage(path, new BufferedImage(32, 32, BufferedImage.TYPE_INT_RGB));
  }
}
