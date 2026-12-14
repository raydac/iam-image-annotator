package com.igormaznitsa.annotator.ui.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.igormaznitsa.annotator.api.model.AnnotationCoords;
import com.igormaznitsa.annotator.api.model.AnnotationType;
import com.igormaznitsa.annotator.api.service.EditorSession;
import com.igormaznitsa.annotator.ui.icons.IconService;
import com.igormaznitsa.annotator.ui.tools.SelectTool;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Frame;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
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
        final EditorTabbedPane tabs = this.createTabs(owner);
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

  @Test
  void popupMenuClosesOtherTabsAndTriggersReload() throws Exception {
    Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());

    SwingUtilities.invokeAndWait(() -> {
      final Frame owner = new Frame();
      try {
        final EditorTabbedPane tabs = this.createTabs(owner);
        final List<Path> closedEvents = new ArrayList<>();
        final List<Path> reloadEvents = new ArrayList<>();
        tabs.setSessionClosedListener(closedEvents::add);
        tabs.setReloadSessionListener(reloadEvents::add);

        final Path firstPath = Path.of("first.png");
        final Path secondPath = Path.of("second.png");
        final Path thirdPath = Path.of("third.png");

        final EditorSession first = this.session(firstPath);
        tabs.openSession(first, ignored -> {
        });

        final JPopupMenu singleTabMenu = tabs.createTabPopupMenu(first);
        assertEquals(2, singleTabMenu.getComponentCount());
        final JMenuItem singleCloseOthers = (JMenuItem) singleTabMenu.getComponent(0);
        final JMenuItem singleReload = (JMenuItem) singleTabMenu.getComponent(1);
        assertEquals("Close all but this", singleCloseOthers.getText());
        assertFalse(singleCloseOthers.isEnabled());
        assertNotNull(singleCloseOthers.getIcon());
        assertEquals("Reload", singleReload.getText());
        assertTrue(singleReload.isEnabled());
        assertNotNull(singleReload.getIcon());

        final EditorSession second = this.session(secondPath);
        final EditorSession third = this.session(thirdPath);
        tabs.openSession(second, ignored -> {
        });
        tabs.openSession(third, ignored -> {
        });

        second.markDirty();
        tabs.refreshTitles();
        tabs.selectSession(firstPath);

        final JPopupMenu multiTabMenu = tabs.createTabPopupMenu(second);
        final JMenuItem closeOthersItem = (JMenuItem) multiTabMenu.getComponent(0);
        final JMenuItem reloadItem = (JMenuItem) multiTabMenu.getComponent(1);
        assertTrue(closeOthersItem.isEnabled());
        assertTrue(reloadItem.isEnabled());

        reloadItem.doClick();
        assertEquals(List.of(secondPath), reloadEvents);

        closeOthersItem.doClick();
        assertEquals(List.of(firstPath, thirdPath), closedEvents);
        assertEquals(List.of(secondPath), tabs.openTabPaths());
        assertEquals(secondPath, tabs.activeCanvas().session().filePath());
        assertTrue(tabs.activeCanvas().session().isDirty());
        assertFalse(tabs.closeOtherSessions(secondPath));
        assertFalse(tabs.closeOtherSessions(Path.of("missing.png")));
      } finally {
        owner.dispose();
      }
    });
  }

  @Test
  void closeOtherSessionsWithoutPromptClosesDirtyOthersAndKeepsTarget() throws Exception {
    Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());

    SwingUtilities.invokeAndWait(() -> {
      final Frame owner = new Frame();
      try {
        final EditorTabbedPane tabs = this.createTabs(owner);
        final List<Path> closedEvents = new ArrayList<>();
        tabs.setSessionClosedListener(closedEvents::add);

        final Path firstPath = Path.of("a.png");
        final Path secondPath = Path.of("b.png");
        final Path thirdPath = Path.of("c.png");

        final EditorSession first = this.session(firstPath);
        final EditorSession second = this.session(secondPath);
        final EditorSession third = this.session(thirdPath);
        first.markDirty();
        third.markDirty();

        tabs.openSession(first, ignored -> {
        });
        tabs.openSession(second, ignored -> {
        });
        tabs.openSession(third, ignored -> {
        });

        assertTrue(tabs.closeOtherSessionsWithoutPrompt(secondPath));
        assertEquals(List.of(firstPath, thirdPath), closedEvents);
        assertEquals(List.of(secondPath), tabs.openTabPaths());
        assertEquals(secondPath, tabs.activeCanvas().session().filePath());
      } finally {
        owner.dispose();
      }
    });
  }

  @Test
  void replaceSessionPreservesTabOrderSelectionAndViewOptions() throws Exception {
    Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());

    SwingUtilities.invokeAndWait(() -> {
      final Frame owner = new Frame();
      try {
        final EditorTabbedPane tabs = this.createTabs(owner);
        final Path firstPath = Path.of("first.png");
        final Path secondPath = Path.of("second.png");

        final EditorSession first = this.session(firstPath);
        first.document().create(
            "temp",
            AnnotationType.RECTANGLE,
            "#FF0000",
            AnnotationCoords.rectangle(0.1, 0.1, 0.2, 0.2));
        first.markDirty();
        final EditorSession second = this.session(secondPath);

        tabs.openSession(first, ignored -> {
        });
        tabs.openSession(second, ignored -> {
        });

        final ImageCanvas oldFirstCanvas = tabs.canvasFor(firstPath).orElseThrow();
        oldFirstCanvas.setGridVisible(true);
        oldFirstCanvas.setClassNamesVisible(true);
        oldFirstCanvas.setZoom(2.0);
        tabs.selectSession(secondPath);

        final EditorSession reloadedFirst = this.session(firstPath);
        assertTrue(tabs.replaceSession(reloadedFirst, ignored -> {
        }));

        assertEquals(List.of(firstPath, secondPath), tabs.openTabPaths());
        assertEquals(1, tabs.getSelectedIndex());
        assertEquals(secondPath, tabs.activeCanvas().session().filePath());
        assertEquals("first.png", tabs.getTitleAt(0));

        final ImageCanvas newFirstCanvas = tabs.canvasFor(firstPath).orElseThrow();
        assertNotSame(oldFirstCanvas, newFirstCanvas);
        assertSame(reloadedFirst, newFirstCanvas.session());
        assertTrue(newFirstCanvas.session().document().entries().isEmpty());
        assertFalse(newFirstCanvas.session().isDirty());
        assertTrue(newFirstCanvas.isGridVisible());
        assertTrue(newFirstCanvas.isClassNamesVisible());
        assertEquals(2.0, newFirstCanvas.zoom(), 1e-6);

        final EditorSession reloadedSecond = this.session(secondPath);
        assertTrue(tabs.replaceSession(reloadedSecond, ignored -> {
        }));
        assertEquals(1, tabs.getSelectedIndex());
        assertSame(reloadedSecond, tabs.activeCanvas().session());

        assertFalse(tabs.replaceSession(this.session(Path.of("missing.png")), ignored -> {
        }));
      } finally {
        owner.dispose();
      }
    });
  }

  @Test
  void resolvesPopupMenuFromTabBoundsAndTabHeaderChildren() throws Exception {
    Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());

    SwingUtilities.invokeAndWait(() -> {
      final Frame owner = new Frame();
      try {
        final EditorTabbedPane tabs = this.createTabs(owner);
        final List<Path> reloadEvents = new ArrayList<>();
        tabs.setReloadSessionListener(reloadEvents::add);

        final Path firstPath = Path.of("first.png");
        final Path secondPath = Path.of("second.png");
        tabs.openSession(this.session(firstPath), ignored -> {
        });
        tabs.openSession(this.session(secondPath), ignored -> {
        });

        owner.setLayout(new BorderLayout());
        owner.add(tabs, BorderLayout.CENTER);
        owner.setSize(520, 320);
        owner.doLayout();
        tabs.doLayout();

        final Rectangle firstTabBounds = tabs.getBoundsAt(0);
        assertNotNull(firstTabBounds);
        final Point firstTabCenter = new Point(
            firstTabBounds.x + firstTabBounds.width / 2,
            firstTabBounds.y + firstTabBounds.height / 2);
        final JPopupMenu fromTab = tabs.popupMenuAt(tabs, firstTabCenter).orElseThrow();
        ((JMenuItem) fromTab.getComponent(1)).doClick();
        assertEquals(List.of(firstPath), reloadEvents);

        final Component tabComponent = tabs.getTabComponentAt(1);
        assertTrue(tabComponent instanceof JPanel);
        final JPanel headerPanel = (JPanel) tabComponent;
        assertEquals(0, headerPanel.getMouseListeners().length);
        for (final Component child : headerPanel.getComponents()) {
          if (child instanceof JLabel label) {
            assertEquals(0, label.getMouseListeners().length);
          } else if (child instanceof JPanel buttonPanel) {
            for (final Component button : buttonPanel.getComponents()) {
              assertTrue(button instanceof JButton);
              assertTrue(button.getMouseListeners().length >= 2);
            }
          }
        }

        assertTrue(tabs.popupMenuAt(tabs, new Point(510, 310)).isEmpty());
      } finally {
        owner.dispose();
      }
    });
  }

  private EditorTabbedPane createTabs(final Frame owner) {
    final IconService icons = new IconService();
    return new EditorTabbedPane(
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
  }

  private EditorSession session(final Path path) {
    return EditorSession.fromImage(path, new BufferedImage(32, 32, BufferedImage.TYPE_INT_RGB));
  }
}
