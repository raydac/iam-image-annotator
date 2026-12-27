package com.igormaznitsa.annotator.ui.editor;

import static java.util.Objects.requireNonNull;
import static java.util.Optional.ofNullable;
import static java.util.stream.Collectors.joining;

import com.igormaznitsa.annotator.api.service.EditorSession;
import com.igormaznitsa.annotator.ui.icons.IconService;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Frame;
import java.awt.Insets;
import java.awt.Point;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.stream.IntStream;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.border.EmptyBorder;

public final class EditorTabbedPane extends JTabbedPane {

  private static final int UNSAVED_FILES_VISIBLE_ROWS = 10;
  private static final int UNSAVED_FILES_VISIBLE_COLUMNS = 44;

  private final IconService icons;
  private final ImageToolBarFactory toolBarFactory;
  private final Frame frame;
  private final Map<Path, ImageCanvas> canvases = new LinkedHashMap<>();
  private final Map<Path, ImageToolBar> toolBars = new LinkedHashMap<>();
  private Consumer<Path> revealInTreeListener = ignored -> {
  };
  private Consumer<Path> reloadSessionListener = ignored -> {
  };
  private Consumer<Path> sessionClosedListener = ignored -> {
  };
  private Runnable stateChangeListener = () -> {
  };

  public EditorTabbedPane(
      final IconService icons,
      final ImageToolBarFactory toolBarFactory,
      final Frame frame) {
    this.icons = requireNonNull(icons, "icons");
    this.toolBarFactory = requireNonNull(toolBarFactory, "toolBarFactory");
    this.frame = requireNonNull(frame, "frame");
    this.addMouseListener(new TabPopupMouseListener(this::showTabPopupIfTriggered));
    this.addChangeListener(event -> {
      final ImageToolBar toolBar = this.activeToolBar();
      if (toolBar != null) {
        toolBar.refreshToolbarState();
      }
      final ImageCanvas canvas = this.activeCanvas();
      if (canvas != null) {
        canvas.requestFocusInWindow();
      }
      this.stateChangeListener.run();
    });
  }

  public void setRevealInTreeListener(final Consumer<Path> listener) {
    this.revealInTreeListener = requireNonNull(listener, "listener");
  }

  public void setReloadSessionListener(final Consumer<Path> listener) {
    this.reloadSessionListener = requireNonNull(listener, "listener");
  }

  public void setSessionClosedListener(final Consumer<Path> listener) {
    this.sessionClosedListener = requireNonNull(listener, "listener");
  }

  public void setStateChangeListener(final Runnable listener) {
    this.stateChangeListener = requireNonNull(listener, "listener");
  }

  public boolean hasOpenTab(final Path path) {
    return this.canvases.containsKey(path);
  }

  public void openSession(final EditorSession session, final Consumer<String> statusConsumer) {
    if (this.canvases.containsKey(session.filePath())) {
      this.selectSession(session.filePath());
      return;
    }
    final EditorTabContent content = this.createEditorTabContent(session, statusConsumer, null);
    this.canvases.put(session.filePath(), content.canvas());
    this.toolBars.put(session.filePath(), content.toolBar());
    final String title = this.formatTitle(session);
    this.addTab(title, content.panel());
    final int index = this.indexOfComponent(content.panel());
    this.setTabComponentAt(index, this.createTabComponent(session, title));
    this.setSelectedComponent(content.panel());
    this.notifyStateChanged();
    content.canvas().requestFocusInWindow();
  }

  public boolean replaceSession(
      final EditorSession session,
      final Consumer<String> statusConsumer) {
    requireNonNull(session, "session");
    requireNonNull(statusConsumer, "statusConsumer");
    final Path path = session.filePath();
    final int tabIndex = this.indexOfSession(path);
    if (tabIndex < 0) {
      return false;
    }
    final ImageCanvas previousCanvas = this.canvases.get(path);
    final boolean wasSelected = this.getSelectedIndex() == tabIndex;
    final EditorTabContent content =
        this.createEditorTabContent(session, statusConsumer, previousCanvas);
    this.canvases.put(path, content.canvas());
    this.toolBars.put(path, content.toolBar());
    final String title = this.formatTitle(session);
    this.setComponentAt(tabIndex, content.panel());
    this.setTitleAt(tabIndex, title);
    this.setTabComponentAt(tabIndex, this.createTabComponent(session, title));
    this.notifyStateChanged();
    if (wasSelected) {
      content.toolBar().refreshToolbarState();
      content.canvas().requestFocusInWindow();
    }
    return true;
  }

  public ImageToolBar activeToolBar() {
    final ImageCanvas canvas = this.activeCanvas();
    return canvas == null ? null : this.toolBars.get(canvas.session().filePath());
  }

  public ImageCanvas activeCanvas() {
    final int index = this.getSelectedIndex();
    return index < 0 ? null : this.canvasAt(index);
  }

  public Optional<ImageCanvas> canvasFor(final Path path) {
    return ofNullable(this.canvases.get(path));
  }

  public Optional<ImageToolBar> toolBarFor(final Path path) {
    return ofNullable(this.toolBars.get(path));
  }

  public List<Path> openTabPaths() {
    return List.copyOf(this.canvases.keySet());
  }

  public void selectSession(final Path path) {
    final int index = this.indexOfSession(path);
    if (index >= 0) {
      this.setSelectedIndex(index);
    }
  }

  public void refreshTitles() {
    for (int i = 0; i < this.getTabCount(); i++) {
      final EditorSession session = this.sessionAt(i);
      if (session == null) {
        continue;
      }
      final String title = this.formatTitle(session);
      this.setTitleAt(i, title);
      if (this.getTabComponentAt(i) instanceof JPanel panel) {
        for (final Component component : panel.getComponents()) {
          if (component instanceof JLabel label) {
            label.setText(title);
          }
        }
      }
    }
  }

  public void rekeySession(final Path oldPath, final Path newPath) {
    final ImageCanvas canvas = this.canvases.remove(oldPath);
    final ImageToolBar toolBar = this.toolBars.remove(oldPath);
    if (canvas == null) {
      return;
    }
    this.canvases.put(newPath, canvas);
    if (toolBar != null) {
      this.toolBars.put(newPath, toolBar);
    }
    this.notifyStateChanged();
  }

  public boolean closeSession(final Path path) {
    final ImageCanvas canvas = this.canvases.get(path);
    if (canvas == null) {
      return false;
    }
    if (canvas.session().isDirty()) {
      final int choice = JOptionPane.showConfirmDialog(
          this.frame,
          "Discard unsaved changes?",
          "Unsaved changes",
          JOptionPane.OK_CANCEL_OPTION);
      if (choice != JOptionPane.OK_OPTION) {
        return false;
      }
    }
    return this.closeSessionWithoutPrompt(path);
  }

  public boolean closeSessionWithoutPrompt(final Path path) {
    if (!this.canvases.containsKey(path)) {
      return false;
    }
    final int index = this.indexOfSession(path);
    if (index >= 0) {
      this.removeTabAt(index);
    }
    this.canvases.remove(path);
    this.toolBars.remove(path);
    this.sessionClosedListener.accept(path);
    this.notifyStateChanged();
    return true;
  }

  public boolean closeOtherSessions(final Path keepPath) {
    requireNonNull(keepPath, "keepPath");
    if (!this.canvases.containsKey(keepPath)) {
      return false;
    }
    final List<Path> otherPaths = this.otherOpenPaths(keepPath);
    if (otherPaths.isEmpty()) {
      return false;
    }
    final List<EditorSession> dirtyOthers = this.dirtySessionsOf(otherPaths);
    if (!dirtyOthers.isEmpty() && !this.confirmDiscardOtherChanges(dirtyOthers)) {
      return false;
    }
    return this.closeOtherSessionsWithoutPrompt(keepPath);
  }

  public boolean closeOtherSessionsWithoutPrompt(final Path keepPath) {
    requireNonNull(keepPath, "keepPath");
    if (!this.canvases.containsKey(keepPath)) {
      return false;
    }
    final List<Path> otherPaths = this.otherOpenPaths(keepPath);
    if (otherPaths.isEmpty()) {
      return false;
    }
    this.selectSession(keepPath);
    otherPaths.forEach(this::closeSessionWithoutPrompt);
    return true;
  }

  JPopupMenu createTabPopupMenu(final EditorSession session) {
    requireNonNull(session, "session");
    final JPopupMenu menu = new JPopupMenu();

    final JMenuItem closeOthersItem =
        new JMenuItem("Close all but this", this.icons.icon16("cross.png"));
    closeOthersItem.setEnabled(this.getTabCount() > 1);
    closeOthersItem.addActionListener(event -> this.closeOtherSessions(session.filePath()));
    menu.add(closeOthersItem);

    final JMenuItem reloadItem =
        new JMenuItem("Reload", this.icons.icon16("arrow_refresh.png"));
    reloadItem.addActionListener(event -> this.reloadSessionListener.accept(session.filePath()));
    menu.add(reloadItem);

    return menu;
  }

  private EditorTabContent createEditorTabContent(
      final EditorSession session,
      final Consumer<String> statusConsumer,
      final ImageCanvas previousCanvas) {
    final ImageCanvas canvas = new ImageCanvas(session, statusConsumer, this::notifyStateChanged);
    if (previousCanvas != null) {
      canvas.setGridVisible(previousCanvas.isGridVisible());
      canvas.setClassNamesVisible(previousCanvas.isClassNamesVisible());
      canvas.setZoom(previousCanvas.zoom());
    }
    final ImageToolBar toolBar = this.toolBarFactory.create(canvas, this.frame);
    canvas.setSelectionListener(() -> {
      toolBar.refreshToolbarState();
      this.notifyStateChanged();
    });
    canvas.setSelectToolActivator(() -> toolBar.activateTool("select"));
    canvas.addFocusListener(new FocusAdapter() {
      @Override
      public void focusGained(final FocusEvent event) {
        toolBar.refreshToolbarState();
      }
    });
    toolBar.selectDefaultTool();
    final JPanel editorPanel = new JPanel(new BorderLayout(4, 0));
    editorPanel.add(toolBar, BorderLayout.WEST);
    editorPanel.add(new JScrollPane(canvas), BorderLayout.CENTER);
    return new EditorTabContent(canvas, toolBar, editorPanel);
  }

  Optional<JPopupMenu> popupMenuAt(final Component source, final Point sourcePoint) {
    requireNonNull(source, "source");
    requireNonNull(sourcePoint, "sourcePoint");
    final Point point = SwingUtilities.convertPoint(source, sourcePoint, this);
    final int tabIndex = this.indexAtLocation(point.x, point.y);
    if (tabIndex < 0) {
      return Optional.empty();
    }
    return ofNullable(this.sessionAt(tabIndex)).map(this::createTabPopupMenu);
  }

  private void showTabPopupIfTriggered(final MouseEvent event) {
    if (!event.isPopupTrigger()) {
      return;
    }
    final Point point = SwingUtilities.convertPoint(event.getComponent(), event.getPoint(), this);
    this.popupMenuAt(this, point).ifPresent(menu -> menu.show(this, point.x, point.y));
  }

  private List<Path> otherOpenPaths(final Path keepPath) {
    return this.canvases.keySet().stream()
        .filter(path -> !path.equals(keepPath))
        .toList();
  }

  private List<EditorSession> dirtySessionsOf(final List<Path> paths) {
    return paths.stream()
        .map(this.canvases::get)
        .filter(Objects::nonNull)
        .map(ImageCanvas::session)
        .filter(EditorSession::isDirty)
        .toList();
  }

  private boolean confirmDiscardOtherChanges(final List<EditorSession> dirtyOthers) {
    final Object message = dirtyOthers.size() == 1
        ? "Discard unsaved changes in \"" + dirtyOthers.getFirst().filePath().getFileName() + "\"?"
        : this.createDirtySessionsPanel(dirtyOthers);
    final int choice = JOptionPane.showConfirmDialog(
        this.frame,
        message,
        "Unsaved changes",
        JOptionPane.OK_CANCEL_OPTION,
        JOptionPane.WARNING_MESSAGE);
    return choice == JOptionPane.OK_OPTION;
  }

  private JPanel createDirtySessionsPanel(final List<EditorSession> dirtySessions) {
    final JTextArea files = new JTextArea(
        this.formatDirtySessionList(dirtySessions),
        Math.min(UNSAVED_FILES_VISIBLE_ROWS, dirtySessions.size()),
        UNSAVED_FILES_VISIBLE_COLUMNS);
    files.setEditable(false);
    files.setCaretPosition(0);

    final JScrollPane scrollPane = new JScrollPane(files);
    scrollPane.setPreferredSize(new Dimension(
        scrollPane.getPreferredSize().width,
        Math.min(220, scrollPane.getPreferredSize().height)));

    final JPanel panel = new JPanel(new BorderLayout(0, 8));
    panel.add(new JLabel("Discard unsaved changes in:"), BorderLayout.NORTH);
    panel.add(scrollPane, BorderLayout.CENTER);
    return panel;
  }

  private String formatDirtySessionList(final List<EditorSession> dirtySessions) {
    return dirtySessions.stream()
        .map(session -> "• " + session.filePath().getFileName())
        .collect(joining("\n"));
  }

  private int indexOfSession(final Path path) {
    return IntStream.range(0, this.getTabCount())
        .filter(index -> {
          final EditorSession session = this.sessionAt(index);
          return session != null && session.filePath().equals(path);
        })
        .findFirst()
        .orElse(-1);
  }

  private void notifyStateChanged() {
    this.refreshTitles();
    this.stateChangeListener.run();
  }

  private JPanel createTabComponent(final EditorSession session, final String title) {
    final JPanel panel = new JPanel(new BorderLayout(6, 0));
    panel.setOpaque(false);
    final JLabel label = new JLabel(title);
    label.setBorder(new EmptyBorder(0, 0, 0, 6));
    panel.add(label, BorderLayout.CENTER);

    final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
    buttons.setOpaque(false);
    final JButton reveal = this.createTabButton("find.png");
    reveal.setToolTipText("Reveal in file tree");
    reveal.addActionListener(event -> this.revealInTreeListener.accept(session.filePath()));
    buttons.add(reveal);
    final JButton close = this.createTabButton("cross.png");
    close.setToolTipText("Close");
    close.addActionListener(event -> this.closeSession(session.filePath()));
    buttons.add(close);
    panel.add(buttons, BorderLayout.EAST);
    return panel;
  }

  private JButton createTabButton(final String iconFileName) {
    final JButton button = new JButton(this.icons.icon16(iconFileName));
    button.setBorderPainted(false);
    button.setContentAreaFilled(false);
    button.setFocusable(false);
    button.setMargin(new Insets(0, 0, 0, 0));
    button.setBorder(new EmptyBorder(0, 1, 0, 1));
    button.addMouseListener(new TabPopupMouseListener(this::showTabPopupIfTriggered));
    return button;
  }

  private EditorSession sessionAt(final int index) {
    final ImageCanvas canvas = this.canvasAt(index);
    return canvas == null ? null : canvas.session();
  }

  private ImageCanvas canvasAt(final int index) {
    if (this.getComponentAt(index) instanceof JPanel panel) {
      for (final Component child : panel.getComponents()) {
        if (child instanceof JScrollPane scroll
            && scroll.getViewport().getView() instanceof ImageCanvas canvas) {
          return canvas;
        }
      }
    }
    return null;
  }

  private String formatTitle(final EditorSession session) {
    return (session.isDirty() ? "* " : "") + session.filePath().getFileName();
  }

  private record EditorTabContent(ImageCanvas canvas, ImageToolBar toolBar, JPanel panel) {
  }

  private static final class TabPopupMouseListener extends MouseAdapter {

    private final Consumer<MouseEvent> popupHandler;

    private TabPopupMouseListener(final Consumer<MouseEvent> popupHandler) {
      this.popupHandler = popupHandler;
    }

    @Override
    public void mousePressed(final MouseEvent event) {
      this.popupHandler.accept(event);
    }

    @Override
    public void mouseReleased(final MouseEvent event) {
      this.popupHandler.accept(event);
    }
  }
}
