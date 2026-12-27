package com.igormaznitsa.annotator.ui;

import com.igormaznitsa.annotator.api.json.AnnotationJsonCodec;
import com.igormaznitsa.annotator.api.model.AnnotationDocument;
import com.igormaznitsa.annotator.api.model.ClassNames;
import com.igormaznitsa.annotator.api.model.NormPoint;
import com.igormaznitsa.annotator.api.png.AnnotatedPng;
import com.igormaznitsa.annotator.api.service.AllowedImageFiles;
import com.igormaznitsa.annotator.api.service.EditorSession;
import com.igormaznitsa.annotator.api.service.ImageCropper;
import com.igormaznitsa.annotator.api.service.ImageResizer;
import com.igormaznitsa.annotator.exporters.api.AnnotatedImagesExporter;
import com.igormaznitsa.annotator.exporters.api.AnnotatedImagesExporter.SplitSummary;
import com.igormaznitsa.annotator.exporters.api.ExportProgress;
import com.igormaznitsa.annotator.exporters.boundingyolo.BoundingYoloImageExporter;
import com.igormaznitsa.annotator.exporters.boundingyolo.ObbYoloImageExporter;
import com.igormaznitsa.annotator.exporters.boundingyolo.SegmentYoloImageExporter;
import com.igormaznitsa.annotator.exporters.common.ExporterFileNames;
import com.igormaznitsa.annotator.exporters.json.AnnotationJsonImageExporter;
import com.igormaznitsa.annotator.exporters.svg.SvgEditorExporter;
import com.igormaznitsa.annotator.exporters.svg.SvgExportTarget;
import com.igormaznitsa.annotator.ui.api.TreeOperationContext;
import com.igormaznitsa.annotator.ui.component.ProgressGlassPane;
import com.igormaznitsa.annotator.ui.dialog.ResizeImageDialog;
import com.igormaznitsa.annotator.ui.dialog.SettingsDialog;
import com.igormaznitsa.annotator.ui.dialog.ShowJsonDialog;
import com.igormaznitsa.annotator.ui.editor.EditorTabbedPane;
import com.igormaznitsa.annotator.ui.editor.EditorWorkspace;
import com.igormaznitsa.annotator.ui.editor.ImageCanvas;
import com.igormaznitsa.annotator.ui.editor.ImageToolBar;
import com.igormaznitsa.annotator.ui.editor.ShapeClipboard;
import com.igormaznitsa.annotator.ui.editor.ShapeClipboardOperations;
import com.igormaznitsa.annotator.ui.icons.IconService;
import com.igormaznitsa.annotator.ui.operations.DeleteTreeOperation;
import com.igormaznitsa.annotator.ui.operations.EditTreeOperation;
import com.igormaznitsa.annotator.ui.operations.RefreshTreeOperation;
import com.igormaznitsa.annotator.ui.tools.AddVertexAction;
import com.igormaznitsa.annotator.ui.tools.ClassNameToggle;
import com.igormaznitsa.annotator.ui.tools.CropTool;
import com.igormaznitsa.annotator.ui.tools.GridToggle;
import com.igormaznitsa.annotator.ui.tools.GroupLinkTool;
import com.igormaznitsa.annotator.ui.tools.LockSelectedToggle;
import com.igormaznitsa.annotator.ui.tools.MagicWandTool;
import com.igormaznitsa.annotator.ui.tools.MaskColorTool;
import com.igormaznitsa.annotator.ui.tools.ObboxTool;
import com.igormaznitsa.annotator.ui.tools.PolygonTool;
import com.igormaznitsa.annotator.ui.tools.RectangleTool;
import com.igormaznitsa.annotator.ui.tools.RemoveVertexAction;
import com.igormaznitsa.annotator.ui.tools.SelectTool;
import com.igormaznitsa.annotator.ui.tools.ZoomInAction;
import com.igormaznitsa.annotator.ui.tools.ZoomOutAction;
import com.igormaznitsa.annotator.ui.tree.FileTreePanel;
import com.igormaznitsa.annotator.ui.tree.TreeOperationBar;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.KeyboardFocusManager;
import java.awt.Toolkit;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;
import java.util.stream.Stream;
import javax.imageio.ImageIO;
import javax.swing.AbstractAction;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JRootPane;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTextArea;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.event.MenuEvent;
import javax.swing.event.MenuListener;
import javax.swing.filechooser.FileFilter;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.text.JTextComponent;

public final class MainFrame extends JFrame implements TreeOperationContext {

  private static final String APP_TITLE = "IAM Image Annotator";
  private static final String VERSION = "1.0-SNAPSHOT";
  private static final String AUTHOR = "Igor Maznitsa";
  private static final int UNSAVED_FILES_VISIBLE_ROWS = 10;
  private static final int UNSAVED_FILES_VISIBLE_COLUMNS = 44;

  private final IconService icons = new IconService();
  private final EditorWorkspace workspace = new EditorWorkspace();
  private final LastFileChooserFolder fileChooserFolders = new LastFileChooserFolder();
  private final int menuShortcutMask = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
  private final FileTreePanel fileTree = new FileTreePanel(this.icons);
  private final TreeOperationBar treeOperations = new TreeOperationBar(this.icons, List.of(
      new DeleteTreeOperation(),
      new EditTreeOperation(),
      new RefreshTreeOperation()));
  private final List<AnnotatedImagesExporter> annotatedImageExporters =
      List.of(
          new BoundingYoloImageExporter(0),
          new ObbYoloImageExporter(0),
          new SegmentYoloImageExporter(0),
          new AnnotationJsonImageExporter(this::openSessionForExport));
  private final List<com.igormaznitsa.annotator.ui.api.ImageViewAction> viewActions = List.of(
      new ZoomInAction(),
      new ZoomOutAction());
  private final List<com.igormaznitsa.annotator.ui.api.ImageViewToggle> shapeToggles =
      List.of(new LockSelectedToggle());
  private final List<com.igormaznitsa.annotator.ui.api.ImageViewAction> shapeActions = List.of(
      new AddVertexAction(),
      new RemoveVertexAction());
  private final List<com.igormaznitsa.annotator.ui.api.ImageViewToggle> viewToggles =
      List.of(new GridToggle(), new ClassNameToggle());
  private final EditorTabbedPane editorTabs;
  private final ShapeClipboard shapeClipboard = new ShapeClipboard();
  private final ProgressGlassPane progressGlassPane = new ProgressGlassPane();
  private final JLabel statusLabel = new JLabel("Ready");
  private int progressTaskCount;

  private final JMenuItem saveItem = new JMenuItem("Save");
  private final JMenuItem saveAsItem = new JMenuItem("Save as...");
  private final JMenuItem saveAllItem = new JMenuItem("Save All");
  private final JMenuItem exportAsItem = new JMenuItem("Export as...");
  private final JMenuItem exportImageAsItem = new JMenuItem("Export image as...");
  private final SvgEditorExporter svgEditorExporter = new SvgEditorExporter();
  private final JMenuItem exitItem = new JMenuItem("Exit");
  private final JMenuItem undoItem = new JMenuItem("Undo");
  private final JMenuItem redoItem = new JMenuItem("Redo");
  private final JMenuItem copyShapeItem = new JMenuItem("Copy Shape");
  private final JMenuItem pasteShapeItem = new JMenuItem("Paste Shape");
  private final JMenuItem selectNonAnnotatedItem = new JMenuItem("Select all non annotated");
  private final JMenuItem selectByClassItem = new JMenuItem("Select images by class...");
  private final JMenuItem searchAllClassesItem = new JMenuItem("Search all classes");
  private final JMenuItem showJsonItem = new JMenuItem("Show JSON");
  private final JMenuItem cropItem = new JMenuItem("Crop");
  private final JMenuItem resizeItem = new JMenuItem("Resize");
  private final JMenu recentFoldersMenu = new JMenu("Open Recent Folder");
  private final CropTool cropTool;

  public MainFrame() {
    super(APP_TITLE);
    this.cropTool = new CropTool(this::applyCropOnCanvas);
    this.setIconImage(this.icons.icon("appicon.png").getImage());
    this.editorTabs = new EditorTabbedPane(
        this.icons,
        (canvas, frame) -> new ImageToolBar(
            this.icons,
            List.of(
                new SelectTool(),
                new RectangleTool(),
                new PolygonTool(),
                new ObboxTool(),
                new GroupLinkTool(),
                new MaskColorTool(),
                new MagicWandTool()),
            this.shapeToggles,
            this.shapeActions,
            this.viewActions,
            this.viewToggles,
            canvas,
            frame),
        this);
    this.setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
    this.setMinimumSize(new Dimension(1100, 700));
    this.setJMenuBar(this.buildMenuBar());
    this.setContentPane(this.buildContent());
    this.setGlassPane(this.progressGlassPane);
    this.wireEvents();
    this.treeOperations.bind(this);
    this.updateMenuItems();
  }

  @Override
  public boolean hasOpenFolder() {
    return this.fileTree.hasOpenFolder();
  }

  @Override
  public List<Path> selectedPaths() {
    return this.fileTree.selectedPaths();
  }

  @Override
  public void refreshTree() {
    this.fileTree.refresh();
    this.treeOperations.refreshState(this);
    this.updateMenuItems();
  }

  @Override
  public EditorWorkspace editorWorkspace() {
    return this.workspace;
  }

  @Override
  public void closeEditorTabs(final Path path) {
    this.editorTabs.closeSession(path);
  }

  @Override
  public void showError(final String message) {
    JOptionPane.showMessageDialog(this, message, APP_TITLE, JOptionPane.ERROR_MESSAGE);
  }

  @Override
  public void showInfo(final String message) {
    JOptionPane.showMessageDialog(this, message, APP_TITLE, JOptionPane.INFORMATION_MESSAGE);
  }

  @Override
  public boolean confirm(final String title, final String message) {
    return JOptionPane.showConfirmDialog(this, message, title, JOptionPane.YES_NO_OPTION)
        == JOptionPane.YES_OPTION;
  }

  @Override
  public Component dialogParent() {
    return this;
  }

  @Override
  public void runWithProgress(final String title, final Runnable task,
                              final Consumer<Exception> onError) {
    this.runWithProgress(title, () -> {
      task.run();
      return null;
    }, ignored -> {
    }, onError);
  }

  private JMenuBar buildMenuBar() {
    final JMenuBar bar = new JMenuBar();
    bar.add(this.buildFileMenu());
    bar.add(this.buildEditMenu());
    bar.add(this.buildHelpMenu());
    return bar;
  }

  private JMenu buildFileMenu() {
    final JMenu file = new JMenu("File");
    final JMenuItem openFolder = new JMenuItem("Open Folder");
    final JMenuItem openFile = new JMenuItem("Open File");
    openFolder.setAccelerator(this.menuShortcut(KeyEvent.VK_O));
    this.saveItem.setAccelerator(this.menuShortcut(KeyEvent.VK_S));
    this.saveAsItem.setAccelerator(this.menuShortcut(KeyEvent.VK_S, InputEvent.SHIFT_DOWN_MASK));
    this.saveAllItem.setAccelerator(this.menuShortcut(KeyEvent.VK_S, InputEvent.ALT_DOWN_MASK));
    this.exitItem.setAccelerator(this.exitShortcut());
    openFolder.addActionListener(event -> this.chooseFolder());
    openFile.addActionListener(event -> this.chooseFile());
    this.recentFoldersMenu.addMenuListener(new MenuListener() {
      @Override
      public void menuSelected(final MenuEvent event) {
        MainFrame.this.refreshRecentFoldersMenu();
      }

      @Override
      public void menuDeselected(final MenuEvent event) {
      }

      @Override
      public void menuCanceled(final MenuEvent event) {
      }
    });
    this.saveItem.addActionListener(event -> this.saveActive());
    this.saveAsItem.addActionListener(event -> this.saveActiveAs());
    this.saveAllItem.addActionListener(event -> this.saveAll());
    this.exportAsItem.addActionListener(event -> this.exportAs());
    this.exportImageAsItem.addActionListener(event -> this.exportActiveImageAs());
    this.exitItem.addActionListener(event -> this.requestExit());
    file.add(openFolder);
    file.add(this.recentFoldersMenu);
    this.refreshRecentFoldersMenu();
    file.add(openFile);
    file.add(this.exportAsItem);
    file.addSeparator();
    file.add(this.saveItem);
    file.add(this.saveAsItem);
    file.add(this.saveAllItem);
    file.add(this.exportImageAsItem);
    file.addSeparator();
    file.add(this.exitItem);
    return file;
  }

  private JMenu buildEditMenu() {
    final JMenu edit = new JMenu("Edit");
    this.undoItem.setAccelerator(this.menuShortcut(KeyEvent.VK_Z));
    this.redoItem.setAccelerator(this.menuShortcut(KeyEvent.VK_Y));
    this.copyShapeItem.setAccelerator(this.menuShortcut(KeyEvent.VK_C));
    this.pasteShapeItem.setAccelerator(this.menuShortcut(KeyEvent.VK_V));
    this.undoItem.addActionListener(event -> this.undoActive());
    this.redoItem.addActionListener(event -> this.redoActive());
    this.copyShapeItem.addActionListener(event -> this.copyActiveShape());
    this.pasteShapeItem.addActionListener(event -> this.pasteShapeIntoActiveEditor());
    this.selectNonAnnotatedItem.addActionListener(event -> this.selectNonAnnotatedImages());
    this.selectByClassItem.addActionListener(event -> this.selectImagesByClass());
    this.searchAllClassesItem.addActionListener(event -> this.searchAllClasses());
    final JMenuItem settings = new JMenuItem("Settings");
    settings.addActionListener(event -> SettingsDialog.show(this));
    this.showJsonItem.addActionListener(event -> this.showActiveJson());
    this.cropItem.addActionListener(event -> this.startCropOnActiveEditor());
    this.resizeItem.addActionListener(event -> this.startResizeOnActiveEditor());
    edit.add(this.undoItem);
    edit.add(this.redoItem);
    edit.addSeparator();
    edit.add(this.copyShapeItem);
    edit.add(this.pasteShapeItem);
    edit.addSeparator();
    edit.add(this.cropItem);
    edit.add(this.resizeItem);
    edit.addSeparator();
    edit.add(this.selectNonAnnotatedItem);
    edit.add(this.selectByClassItem);
    edit.add(this.searchAllClassesItem);
    edit.addSeparator();
    edit.add(this.showJsonItem);
    edit.add(settings);
    return edit;
  }

  public static String appTitle() {
    return APP_TITLE;
  }

  private JPanel buildContent() {
    final JPanel left = new JPanel(new BorderLayout(4, 4));
    left.add(this.treeOperations, BorderLayout.NORTH);
    left.add(this.fileTree, BorderLayout.CENTER);
    left.setPreferredSize(new Dimension(280, 600));

    final JPanel status = new JPanel(new BorderLayout());
    status.add(this.statusLabel, BorderLayout.WEST);

    final JPanel right = new JPanel(new BorderLayout());
    right.add(this.editorTabs, BorderLayout.CENTER);
    right.add(status, BorderLayout.SOUTH);

    final JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, left, right);
    split.setResizeWeight(0.22);
    final JPanel root = new JPanel(new BorderLayout());
    root.add(split, BorderLayout.CENTER);
    return root;
  }

  public static String appVersion() {
    return VERSION;
  }

  private void registerExitConfirmation() {
    this.addWindowListener(new WindowAdapter() {
      @Override
      public void windowClosing(final WindowEvent event) {
        MainFrame.this.requestExit();
      }
    });
  }

  private void requestExit() {
    final List<EditorSession> dirtySessions = this.workspace.dirtySessions();
    if (dirtySessions.isEmpty()) {
      this.exitApplication();
      return;
    }
    final Object[] options = {"Save All", "Don't Save", "Cancel"};
    final int choice = JOptionPane.showOptionDialog(
        this,
        this.createUnsavedChangesPanel(dirtySessions),
        "Unsaved changes",
        JOptionPane.DEFAULT_OPTION,
        JOptionPane.WARNING_MESSAGE,
        null,
        options,
        options[0]);
    if (choice == JOptionPane.CLOSED_OPTION || choice == 2) {
      return;
    }
    if (choice == 0) {
      this.saveDirtySessionsWithProgress(this::exitApplication);
      return;
    }
    this.exitApplication();
  }

  private void exitApplication() {
    this.dispose();
    System.exit(0);
  }

  private JPanel createUnsavedChangesPanel(final List<EditorSession> dirtySessions) {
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
    panel.add(new JLabel("You have unsaved changes in:"), BorderLayout.NORTH);
    panel.add(scrollPane, BorderLayout.CENTER);
    panel.add(new JLabel("Save before closing?"), BorderLayout.SOUTH);
    return panel;
  }

  private String formatDirtySessionList(final List<EditorSession> dirtySessions) {
    final StringBuilder builder = new StringBuilder();
    for (final EditorSession session : dirtySessions) {
      if (!builder.isEmpty()) {
        builder.append('\n');
      }
      builder.append("• ").append(session.filePath().getFileName());
    }
    return builder.toString();
  }

  private void registerGlobalEditorShortcuts() {
    final JRootPane root = this.getRootPane();
    final int when = JRootPane.WHEN_IN_FOCUSED_WINDOW;
    root.getInputMap(when).put(this.menuShortcut(KeyEvent.VK_Z), "undo");
    root.getInputMap(when).put(this.menuShortcut(KeyEvent.VK_Y), "redo");
    root.getInputMap(when).put(this.menuShortcut(KeyEvent.VK_C), "copyShape");
    root.getInputMap(when).put(this.menuShortcut(KeyEvent.VK_V), "pasteShape");
    root.getInputMap(when).put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "cancelDrawing");
    root.getActionMap().put("undo", new AbstractAction() {
      @Override
      public void actionPerformed(final java.awt.event.ActionEvent event) {
        MainFrame.this.undoActive();
      }
    });
    root.getActionMap().put("redo", new AbstractAction() {
      @Override
      public void actionPerformed(final java.awt.event.ActionEvent event) {
        MainFrame.this.redoActive();
      }
    });
    root.getActionMap().put("copyShape", new AbstractAction() {
      @Override
      public void actionPerformed(final java.awt.event.ActionEvent event) {
        if (!MainFrame.this.textComponentHasFocus()) {
          MainFrame.this.copyActiveShape();
        }
      }
    });
    root.getActionMap().put("pasteShape", new AbstractAction() {
      @Override
      public void actionPerformed(final java.awt.event.ActionEvent event) {
        if (!MainFrame.this.textComponentHasFocus()) {
          MainFrame.this.pasteShapeIntoActiveEditor();
        }
      }
    });
    root.getActionMap().put("cancelDrawing", new AbstractAction() {
      @Override
      public void actionPerformed(final java.awt.event.ActionEvent event) {
        MainFrame.this.cancelActiveEditorDrawing();
      }
    });
  }

  private void cancelActiveEditorDrawing() {
    final ImageCanvas canvas = this.editorTabs.activeCanvas();
    if (canvas != null) {
      canvas.cancelActiveDrawing();
    }
  }

  private void startCropOnActiveEditor() {
    final ImageCanvas canvas = this.editorTabs.activeCanvas();
    final ImageToolBar toolBar = this.editorTabs.activeToolBar();
    if (canvas == null || toolBar == null) {
      return;
    }
    if (canvas.isAddVertexPending()) {
      canvas.cancelActiveDrawing();
    }
    toolBar.activateTransientTool(this.cropTool);
    canvas.requestFocusInWindow();
  }

  private void startResizeOnActiveEditor() {
    final ImageCanvas canvas = this.editorTabs.activeCanvas();
    final ImageToolBar toolBar = this.editorTabs.activeToolBar();
    if (canvas == null || toolBar == null) {
      return;
    }
    if (canvas.isAddVertexPending()) {
      canvas.cancelActiveDrawing();
    }
    toolBar.deactivateAllTools();
    final int imageWidth = canvas.session().baseImage().getWidth();
    final int imageHeight = canvas.session().baseImage().getHeight();
    final var targetSize = ResizeImageDialog.show(this, imageWidth, imageHeight);
    if (targetSize.isEmpty()) {
      return;
    }
    final int targetWidth = targetSize.get().width();
    final int targetHeight = targetSize.get().height();
    if (targetWidth == imageWidth && targetHeight == imageHeight) {
      return;
    }
    this.applyResizeOnCanvas(canvas, targetWidth, targetHeight);
  }

  private void applyResizeOnCanvas(
      final ImageCanvas canvas,
      final int targetWidth,
      final int targetHeight) {
    final EditorSession session = canvas.session();
    try {
      final ImageResizer.ResizeResult result = ImageResizer.resize(
          session.baseImage(),
          session.document(),
          targetWidth,
          targetHeight);
      session.applyResize(result.image(), result.document());
    } catch (final IllegalArgumentException exception) {
      JOptionPane.showMessageDialog(
          this,
          exception.getMessage(),
          "Resize failed",
          JOptionPane.ERROR_MESSAGE);
      return;
    }
    canvas.revalidate();
    canvas.repaintCanvas();
    canvas.refreshToolbarState();
    this.onEditorStateChanged();
    this.statusLabel.setText(
        "Resized to "
            + session.baseImage().getWidth()
            + "×"
            + session.baseImage().getHeight());
  }

  private void applyCropOnCanvas(final ImageCanvas canvas, final NormPoint[] bounds) {
    final EditorSession session = canvas.session();
    final var cropResult = ImageCropper.crop(
        session.baseImage(),
        session.document(),
        bounds[0],
        bounds[1]);
    if (cropResult.isEmpty()) {
      canvas.updateStatus("Crop area too small");
      return;
    }
    session.applyCrop(cropResult.get().image(), cropResult.get().document());
    canvas.revalidate();
    canvas.repaintCanvas();
    canvas.refreshToolbarState();
    this.onEditorStateChanged();
    this.statusLabel.setText(
        "Cropped to "
            + session.baseImage().getWidth()
            + "×"
            + session.baseImage().getHeight());
  }

  @SuppressWarnings("MagicConstant")
  private KeyStroke menuShortcut(final int keyCode, final int... modifiers) {
    int mask = this.menuShortcutMask;
    for (final int modifier : modifiers) {
      mask |= modifier;
    }
    return KeyStroke.getKeyStroke(keyCode, mask);
  }

  private KeyStroke exitShortcut() {
    return this.isMacOs()
        ? this.menuShortcut(KeyEvent.VK_Q)
        : KeyStroke.getKeyStroke(KeyEvent.VK_F4, InputEvent.ALT_DOWN_MASK);
  }

  private boolean isMacOs() {
    return System.getProperty("os.name", "")
        .toLowerCase(Locale.ROOT)
        .contains("mac");
  }

  private void chooseFolder() {
    final JFileChooser chooser =
        this.fileChooserFolders.createDirectoryChooser(LastFileChooserFolder.Dialog.OPEN_FOLDER);
    chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
    chooser.setDialogTitle("Open folder");
    if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
      try {
        this.openWorkspaceFolder(this.selectedFolder(chooser));
      } catch (final IOException exception) {
        this.showError(exception.getMessage());
      }
    }
  }

  private void refreshRecentFoldersMenu() {
    this.recentFoldersMenu.removeAll();
    final List<Path> folders = RecentFoldersPreferences.recentFolders();
    if (folders.isEmpty()) {
      final JMenuItem empty = new JMenuItem("(No recent folders)");
      empty.setEnabled(false);
      this.recentFoldersMenu.add(empty);
      return;
    }
    folders.forEach(folder -> {
      final JMenuItem item = new JMenuItem(this.recentFolderMenuLabel(folder));
      item.setToolTipText(folder.toString());
      item.addActionListener(event -> this.openRecentFolder(folder));
      this.recentFoldersMenu.add(item);
    });
  }

  private String recentFolderMenuLabel(final Path folder) {
    final Path normalized = folder.toAbsolutePath().normalize();
    final Path parent = normalized.getParent();
    if (parent != null && parent.getFileName() != null && normalized.getFileName() != null) {
      return parent.getFileName() + " / " + normalized.getFileName();
    }
    return normalized.toString();
  }

  private void openRecentFolder(final Path folder) {
    try {
      this.openWorkspaceFolder(folder);
    } catch (final IOException exception) {
      RecentFoldersPreferences.forgetFolder(folder);
      this.refreshRecentFoldersMenu();
      this.showError(exception.getMessage());
    }
  }

  private void openWorkspaceFolder(final Path folder) throws IOException {
    if (!Files.isDirectory(folder)) {
      RecentFoldersPreferences.forgetFolder(folder);
      throw new IOException("Folder not found: " + folder);
    }
    final Path normalized = folder.toAbsolutePath().normalize();
    this.fileTree.openFolder(normalized);
    this.fileChooserFolders.rememberFolder(LastFileChooserFolder.Dialog.OPEN_FOLDER, normalized);
    RecentFoldersPreferences.rememberOpenedFolder(normalized);
    this.treeOperations.refreshState(this);
    this.updateMenuItems();
    this.statusLabel.setText("Opened folder " + normalized.getFileName());
  }

  private Path selectedFolder(final JFileChooser chooser) {
    final Path selected = Optional.ofNullable(chooser.getSelectedFile())
        .map(File::toPath)
        .orElseGet(() -> chooser.getCurrentDirectory().toPath());
    final Path current = chooser.getCurrentDirectory().toPath();
    if (Files.isDirectory(current)
        && !Files.isDirectory(selected)
        && current.getFileName() != null
        && current.getFileName().equals(selected.getFileName())) {
      return current;
    }
    return selected;
  }

  private void chooseFile() {
    final JFileChooser chooser =
        this.fileChooserFolders.createChooser(LastFileChooserFolder.Dialog.OPEN_IMAGE);
    chooser.setFileFilter(new FileNameExtensionFilter("Images", "png", "jpg", "jpeg"));
    if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
      this.fileChooserFolders.rememberSelectedFileFolder(
          LastFileChooserFolder.Dialog.OPEN_IMAGE,
          chooser);
      this.openPath(chooser.getSelectedFile().toPath());
    }
  }

  private void exportAs() {
    final List<Path> imageFiles = this.selectedExportableImages();
    if (imageFiles.isEmpty()) {
      this.showError("Select one or more images or folders to export.");
      return;
    }

    final JFileChooser chooser =
        this.fileChooserFolders.createDirectoryChooser(LastFileChooserFolder.Dialog.EXPORT_IMAGES);
    chooser.setDialogTitle("Export annotated images as...");
    chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
    chooser.setAcceptAllFileFilterUsed(false);
    this.annotatedImageExporters.forEach(exporter -> chooser.addChoosableFileFilter(
        exporter.fileFilter()));
    chooser.setFileFilter(this.annotatedImageExporters.getFirst().fileFilter());
    if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
      return;
    }

    final AnnotatedImagesExporter selected = this.selectedExporter(chooser.getFileFilter());
    final Path folder = this.selectedFolder(chooser);
    this.fileChooserFolders.rememberFolder(LastFileChooserFolder.Dialog.EXPORT_IMAGES, folder);
    this.configuredExporter(selected).ifPresent(exporter -> this.exportImagesWithProgress(
        exporter,
        imageFiles,
        folder));
  }

  private boolean canExportAs() {
    if (!this.fileTree.hasOpenFolder()) {
      return false;
    }
    return this.fileTree.selectedPaths().stream().anyMatch(this::isExportSelection);
  }

  private boolean isExportSelection(final Path path) {
    return Files.isDirectory(path)
        || (Files.isRegularFile(path) && AllowedImageFiles.isAllowed(path));
  }

  private List<Path> selectedExportableImages() {
    final Set<Path> result = new LinkedHashSet<>();
    for (final Path path : this.fileTree.selectedPaths()) {
      if (Files.isRegularFile(path) && AllowedImageFiles.isAllowed(path)) {
        result.add(path);
      } else if (Files.isDirectory(path)) {
        this.collectExportableImages(path, result);
      }
    }
    return result.stream().sorted(Comparator.comparing(Path::toString)).toList();
  }

  private void collectExportableImages(final Path folder, final Set<Path> result) {
    try (Stream<Path> walk = Files.walk(folder)) {
      walk.filter(Files::isRegularFile)
          .filter(AllowedImageFiles::isAllowed)
          .forEach(result::add);
    } catch (final IOException ignored) {
      // skip unreadable folder branch
    }
  }

  private AnnotatedImagesExporter selectedExporter(final FileFilter selectedFilter) {
    return this.annotatedImageExporters.stream()
        .filter(exporter -> exporter.fileFilter().equals(selectedFilter))
        .findFirst()
        .orElse(this.annotatedImageExporters.getFirst());
  }

  private Optional<AnnotatedImagesExporter> configuredExporter(
      final AnnotatedImagesExporter exporter) {
    if (exporter instanceof BoundingYoloImageExporter) {
      return this.promptYoloDatasetExporter(YoloDatasetExportType.BOUNDING);
    }
    if (exporter instanceof ObbYoloImageExporter) {
      return this.promptYoloDatasetExporter(YoloDatasetExportType.OBB);
    }
    if (exporter instanceof SegmentYoloImageExporter) {
      return this.promptYoloDatasetExporter(YoloDatasetExportType.SEGMENT);
    }
    return Optional.of(exporter);
  }

  private Optional<AnnotatedImagesExporter> promptYoloDatasetExporter(
      final YoloDatasetExportType type) {
    while (true) {
      final String value = JOptionPane.showInputDialog(
          this,
          "First YOLO class id:",
          "0");
      if (value == null) {
        return Optional.empty();
      }
      try {
        return Optional.of(this.createYoloDatasetExporter(
            type,
            Integer.parseInt(value.strip())));
      } catch (final IllegalArgumentException exception) {
        this.showError("Class id must be a non-negative integer.");
      }
    }
  }

  private AnnotatedImagesExporter createYoloDatasetExporter(
      final YoloDatasetExportType type,
      final int firstClassId) {
    return switch (type) {
      case BOUNDING -> new BoundingYoloImageExporter(
          firstClassId,
          this::confirmDetectedClasses,
          this::openSessionForExport);
      case OBB -> new ObbYoloImageExporter(
          firstClassId,
          this::confirmDetectedClasses,
          this::openSessionForExport);
      case SEGMENT -> new SegmentYoloImageExporter(
          firstClassId,
          this::confirmDetectedClasses,
          this::openSessionForExport);
    };
  }

  private Optional<EditorSession> openSessionForExport(final Path path) {
    return this.workspace.allSessions().stream()
        .filter(open -> open.filePath().equals(path))
        .findFirst();
  }

  private boolean confirmDetectedClasses(final Map<String, Integer> classIds) {
    if (SwingUtilities.isEventDispatchThread()) {
      return this.showDetectedClassesDialog(classIds);
    }
    final boolean[] confirmed = {false};
    try {
      SwingUtilities.invokeAndWait(() -> confirmed[0] = this.showDetectedClassesDialog(classIds));
      return confirmed[0];
    } catch (final InterruptedException exception) {
      Thread.currentThread().interrupt();
      return false;
    } catch (final InvocationTargetException exception) {
      throw new IllegalStateException("Unable to confirm detected classes", exception.getCause());
    }
  }

  private boolean showDetectedClassesDialog(final Map<String, Integer> classIds) {
    final JTextArea classes = new JTextArea(this.formatDetectedClasses(classIds), 12, 36);
    classes.setEditable(false);
    classes.setCaretPosition(0);
    final int choice = JOptionPane.showConfirmDialog(
        this,
        new JScrollPane(classes),
        "Confirm detected classes",
        JOptionPane.OK_CANCEL_OPTION,
        JOptionPane.QUESTION_MESSAGE);
    return choice == JOptionPane.OK_OPTION;
  }

  private String formatDetectedClasses(final Map<String, Integer> classIds) {
    final StringBuilder builder = new StringBuilder();
    classIds.entrySet().stream()
        .sorted(Map.Entry.comparingByValue())
        .forEach(entry -> {
          if (!builder.isEmpty()) {
            builder.append('\n');
          }
          builder.append(entry.getValue()).append(": ").append(entry.getKey());
        });
    return builder.toString();
  }

  private enum YoloDatasetExportType {
    BOUNDING,
    OBB,
    SEGMENT
  }

  private void exportImagesWithProgress(
      final AnnotatedImagesExporter exporter,
      final List<Path> imageFiles,
      final Path destinationFolder) {
    this.showProgressOverlay("Exporting annotated images...");
    final SwingWorker<Optional<SplitSummary>, ExportProgress> worker = new SwingWorker<>() {
      @Override
      protected Optional<SplitSummary> doInBackground() throws Exception {
        return exporter.exportWithSummary(imageFiles, destinationFolder, this::publish);
      }

      @Override
      protected void process(final List<ExportProgress> chunks) {
        final ExportProgress progress = chunks.getLast();
        MainFrame.this.updateExportProgress(progress);
      }

      @Override
      protected void done() {
        MainFrame.this.completeExportTask(this, exporter, destinationFolder);
      }
    };
    worker.execute();
  }

  private void updateExportProgress(final ExportProgress progress) {
    final String message = progress.stage() + " (" + progress.percent() + "%)";
    this.progressGlassPane.setMessage(message);
    this.statusLabel.setText(message);
  }

  private void completeExportTask(
      final SwingWorker<Optional<SplitSummary>, ExportProgress> worker,
      final AnnotatedImagesExporter exporter,
      final Path destinationFolder) {
    try {
      final String summary = worker.get().map(split -> "\n\n" + split.description()).orElse("");
      this.hideProgressOverlay();
      this.statusLabel.setText("Exported " + exporter.title());
      this.showInfo("Exported " + exporter.title() + " to " + destinationFolder + summary);
    } catch (final InterruptedException exception) {
      Thread.currentThread().interrupt();
      this.hideProgressOverlay();
      this.showError("Export interrupted: " + exception.getMessage());
    } catch (final ExecutionException exception) {
      this.hideProgressOverlay();
      if (exception.getCause() instanceof CancellationException) {
        this.statusLabel.setText("Export cancelled");
        return;
      }
      this.showError("Export failed: " + this.toException(exception.getCause()).getMessage());
    }
  }

  private void openPath(final Path path) {
    try {
      if (this.editorTabs.hasOpenTab(path)) {
        this.showSession(this.openSessionForExistingTab(path));
        return;
      }

      this.openNewSessionWithProgress(path);
    } catch (final Exception exception) {
      this.showError("Open failed: " + exception.getMessage());
    }
  }

  private EditorSession openSessionForExistingTab(final Path path) {
    return this.workspace.allSessions().stream()
        .filter(open -> open.filePath().equals(path))
        .findFirst()
        .orElseThrow(
            () -> new IllegalStateException("Open tab without workspace session: " + path));
  }

  private void openNewSessionWithProgress(final Path path) {
    this.workspace.close(path);
    this.runWithProgress(
        "Opening " + path.getFileName() + "...",
        () -> this.loadSession(path),
        this::showSession,
        exception -> this.showError("Open failed: " + exception.getMessage()));
  }

  private void showSession(final EditorSession session) {
    this.workspace.open(session);
    this.editorTabs.openSession(session, this.statusLabel::setText);
    this.editorTabs.selectSession(session.filePath());
  }

  private void reloadPath(final Path path) {
    final Optional<EditorSession> openSession = this.editorTabs.canvasFor(path)
        .map(ImageCanvas::session);
    if (openSession.isEmpty()) {
      return;
    }
    if (openSession.get().isDirty() && !this.confirmDiscardChangesForReload(path)) {
      return;
    }
    this.reloadSessionWithProgress(path);
  }

  private boolean confirmDiscardChangesForReload(final Path path) {
    final int choice = JOptionPane.showConfirmDialog(
        this,
        "Discard unsaved changes and reload \"" + path.getFileName() + "\"?",
        "Unsaved changes",
        JOptionPane.OK_CANCEL_OPTION,
        JOptionPane.WARNING_MESSAGE);
    return choice == JOptionPane.OK_OPTION;
  }

  private void reloadSessionWithProgress(final Path path) {
    this.statusLabel.setText("Reloading " + path.getFileName() + "...");
    this.runWithProgress(
        "Reloading " + path.getFileName() + "...",
        () -> this.loadSession(path),
        this::applyReloadedSession,
        exception -> {
          this.statusLabel.setText("Reload failed");
          this.showError("Reload failed: " + exception.getMessage());
        });
  }

  boolean applyReloadedSession(final EditorSession reloaded) {
    if (!this.editorTabs.hasOpenTab(reloaded.filePath())) {
      return false;
    }
    this.workspace.replace(reloaded);
    final boolean replaced = this.editorTabs.replaceSession(reloaded, this.statusLabel::setText);
    if (replaced) {
      this.statusLabel.setText("Reloaded " + reloaded.filePath().getFileName());
    }
    return replaced;
  }

  private EditorSession loadSession(final Path path) throws IOException {
    if (!AllowedImageFiles.isAllowed(path)) {
      throw new IOException("Unsupported file: " + path);
    }
    if (AllowedImageFiles.isPng(path) && AnnotatedPng.hasAnnotationChunks(path)) {
      return EditorSession.open(path);
    }
    final BufferedImage image = ImageIO.read(path.toFile());
    if (image == null) {
      throw new IOException("Unable to decode image: " + path);
    }
    return EditorSession.fromImage(path, image);
  }

  private <T> void runWithProgress(final String message,
                                   final Callable<T> task,
                                   final Consumer<T> onSuccess,
                                   final Consumer<Exception> onError) {
    this.showProgressOverlay(message);
    final SwingWorker<T, Void> worker = new SwingWorker<>() {
      @Override
      protected T doInBackground() throws Exception {
        return task.call();
      }

      @Override
      protected void done() {
        MainFrame.this.completeProgressTask(this, onSuccess, onError);
      }
    };
    worker.execute();
  }

  private <T> void completeProgressTask(final SwingWorker<T, Void> worker,
                                        final Consumer<T> onSuccess,
                                        final Consumer<Exception> onError) {
    try {
      final T result = worker.get();
      this.hideProgressOverlay();
      onSuccess.accept(result);
    } catch (final InterruptedException exception) {
      Thread.currentThread().interrupt();
      this.hideProgressOverlay();
      onError.accept(exception);
    } catch (final ExecutionException exception) {
      this.hideProgressOverlay();
      onError.accept(this.toException(exception.getCause()));
    }
  }

  private Exception toException(final Throwable cause) {
    return cause instanceof Exception exception ? exception : new Exception(cause);
  }

  private void showProgressOverlay(final String message) {
    this.progressTaskCount++;
    this.progressGlassPane.start(message);
  }

  private void hideProgressOverlay() {
    this.progressTaskCount = Math.max(0, this.progressTaskCount - 1);
    if (this.progressTaskCount == 0) {
      this.progressGlassPane.stop();
    }
  }

  private SaveResult saveSessionToTarget(final EditorSession session) throws IOException {
    final Path source = session.filePath();
    final Path target = AllowedImageFiles.toAnnotatedPngPath(source);
    session.save(target);
    return new SaveResult(source, target, session);
  }

  private void saveActive() {
    final ImageCanvas canvas = this.editorTabs.activeCanvas();
    if (canvas == null) {
      return;
    }
    final EditorSession session = canvas.session();
    final Path target = AllowedImageFiles.toAnnotatedPngPath(session.filePath());
    this.statusLabel.setText("Saving " + target.getFileName() + "...");
    this.runWithProgress(
        "Saving " + target.getFileName() + "...",
        () -> this.saveSessionToTarget(session),
        saved -> this.afterSave(saved, "Saved " + saved.target().getFileName()),
        exception -> this.showError("Save failed: " + exception.getMessage()));
  }

  private void saveActiveAs() {
    final ImageCanvas canvas = this.editorTabs.activeCanvas();
    if (canvas == null) {
      return;
    }
    final JFileChooser chooser =
        this.fileChooserFolders.createChooser(LastFileChooserFolder.Dialog.SAVE_IMAGE_AS);
    chooser.setSelectedFile(this.suggestedSaveAsPath(canvas.session()).toFile());
    chooser.setFileFilter(new FileNameExtensionFilter("PNG images", "png"));
    if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
      return;
    }
    this.fileChooserFolders.rememberSelectedFileFolder(
        LastFileChooserFolder.Dialog.SAVE_IMAGE_AS,
        chooser);
    final EditorSession session = canvas.session();
    final Path source = session.filePath();
    final Path target = AllowedImageFiles.toAnnotatedPngPath(chooser.getSelectedFile().toPath());
    this.statusLabel.setText("Saving " + target.getFileName() + "...");
    this.runWithProgress(
        "Saving " + target.getFileName() + "...",
        () -> {
          session.save(target);
          return new SaveResult(source, target, session);
        },
        saved -> this.afterSave(saved, "Saved " + saved.target().getFileName()),
        exception -> this.showError("Save failed: " + exception.getMessage()));
  }

  private void exportActiveImageAs() {
    final ImageCanvas canvas = this.editorTabs.activeCanvas();
    if (canvas == null) {
      return;
    }
    final EditorSession session = canvas.session();
    final JFileChooser chooser =
        this.fileChooserFolders.createChooser(LastFileChooserFolder.Dialog.EXPORT_IMAGE_AS);
    chooser.setDialogTitle("Export image as...");
    chooser.setSelectedFile(this.suggestedSvgExportPath(session).toFile());
    chooser.setAcceptAllFileFilterUsed(true);
    chooser.setFileFilter(new FileNameExtensionFilter("SVG", "svg"));
    if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
      return;
    }
    this.fileChooserFolders.rememberSelectedFileFolder(
        LastFileChooserFolder.Dialog.EXPORT_IMAGE_AS,
        chooser);
    final Path target = SvgExportTarget.resolve(chooser.getSelectedFile().toPath());
    if (Files.exists(target)
        && !this.confirm(
        "Export image as...",
        "Replace existing file " + target.getFileName() + "?")) {
      return;
    }
    this.statusLabel.setText("Exporting " + target.getFileName() + "...");
    this.runWithProgress(
        "Exporting " + target.getFileName() + "...",
        () -> {
          this.svgEditorExporter.export(session, target);
          return target;
        },
        exported -> this.statusLabel.setText("Exported " + exported.getFileName()),
        exception -> this.showError("Export failed: " + exception.getMessage()));
  }

  private Path suggestedSvgExportPath(final EditorSession session) {
    final Path defaultTarget = session.filePath().resolveSibling(
        ExporterFileNames.replaceExtension(session.filePath(), ".svg"));
    return this.fileChooserFolders.rememberedFolder(LastFileChooserFolder.Dialog.EXPORT_IMAGE_AS)
        .map(folder -> folder.resolve(defaultTarget.getFileName()))
        .orElse(defaultTarget);
  }

  private Path suggestedSaveAsPath(final EditorSession session) {
    final Path defaultTarget = AllowedImageFiles.toAnnotatedPngPath(session.filePath());
    return this.fileChooserFolders.rememberedFolder(LastFileChooserFolder.Dialog.SAVE_IMAGE_AS)
        .map(folder -> folder.resolve(defaultTarget.getFileName()))
        .orElse(defaultTarget);
  }

  private void saveAll() {
    this.saveDirtySessionsWithProgress(() -> {
    });
  }

  private void saveDirtySessionsWithProgress(final Runnable onSuccess) {
    final List<EditorSession> dirtySessions = this.workspace.dirtySessions();
    if (dirtySessions.isEmpty()) {
      onSuccess.run();
      return;
    }
    this.statusLabel.setText("Saving " + dirtySessions.size() + " file(s)...");
    this.runWithProgress(
        "Saving " + dirtySessions.size() + " file(s)...",
        () -> {
          final List<SaveResult> results = new ArrayList<>();
          for (final EditorSession session : dirtySessions) {
            results.add(this.saveSessionToTarget(session));
          }
          return List.copyOf(results);
        },
        results -> {
          this.afterSave(results, "Saved " + results.size() + " file(s)");
          onSuccess.run();
        },
        exception -> this.showError("Save failed: " + exception.getMessage()));
  }

  private void afterSave(final List<SaveResult> results, final String statusText) {
    results.forEach(this::rekeySavedSession);
    this.afterSave(statusText);
  }

  private void afterSave(final SaveResult result, final String statusText) {
    this.rekeySavedSession(result);
    this.afterSave(statusText);
  }

  private void afterSave(final String statusText) {
    this.fileTree.refresh();
    this.statusLabel.setText(statusText);
    this.onEditorStateChanged();
  }

  private void rekeySavedSession(final SaveResult result) {
    if (result.source().equals(result.target())) {
      return;
    }
    this.workspace.close(result.source());
    this.editorTabs.rekeySession(result.source(), result.target());
    this.workspace.open(result.session());
  }

  private void onEditorStateChanged() {
    this.editorTabs.refreshTitles();
    this.updateMenuItems();
  }

  private void copyActiveShape() {
    if (this.textComponentHasFocus()) {
      return;
    }
    final ImageCanvas canvas = this.editorTabs.activeCanvas();
    if (canvas == null) {
      return;
    }
    ShapeClipboardOperations.copySelected(this.shapeClipboard, canvas);
    this.updateMenuItems();
  }

  private void pasteShapeIntoActiveEditor() {
    if (this.textComponentHasFocus()) {
      return;
    }
    final ImageCanvas canvas = this.editorTabs.activeCanvas();
    if (canvas == null) {
      return;
    }
    if (canvas.isAddVertexPending() || canvas.hasDraft()) {
      canvas.cancelActiveDrawing();
    }
    if (ShapeClipboardOperations.paste(this.shapeClipboard, canvas).isPresent()) {
      canvas.requestFocusInWindow();
      this.onEditorStateChanged();
    }
  }

  private boolean textComponentHasFocus() {
    return KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner()
        instanceof JTextComponent;
  }

  private void undoActive() {
    final ImageCanvas canvas = this.editorTabs.activeCanvas();
    if (canvas == null) {
      return;
    }
    if (canvas.isAddVertexPending() || canvas.hasDraft()) {
      canvas.cancelActiveDrawing();
    }
    if (canvas.session().undo()) {
      canvas.clearHoveredHandle();
      canvas.repaintCanvas();
      canvas.refreshToolbarState();
      this.statusLabel.setText("Undo");
      this.onEditorStateChanged();
      return;
    }
    this.statusLabel.setText("Nothing to undo");
  }

  private void redoActive() {
    final ImageCanvas canvas = this.editorTabs.activeCanvas();
    if (canvas == null) {
      return;
    }
    if (canvas.isAddVertexPending() || canvas.hasDraft()) {
      canvas.cancelActiveDrawing();
    }
    if (canvas.session().redo()) {
      canvas.clearHoveredHandle();
      canvas.repaintCanvas();
      canvas.refreshToolbarState();
      this.statusLabel.setText("Redo");
      this.onEditorStateChanged();
      return;
    }
    this.statusLabel.setText("Nothing to redo");
  }

  private void selectNonAnnotatedImages() {
    final List<Path> imagePaths = this.fileTree.imagePaths();
    if (imagePaths.isEmpty()) {
      this.statusLabel.setText("No images in tree");
      return;
    }
    this.runWithProgress(
        "Searching non annotated images...",
        () -> this.findNonAnnotatedImages(imagePaths),
        found -> this.selectNonAnnotatedImages(found, imagePaths.size()),
        exception -> this.showError("Non annotated image scan failed: " + exception.getMessage()));
  }

  private List<Path> findNonAnnotatedImages(final List<Path> imagePaths) throws IOException {
    final List<Path> result = new ArrayList<>();
    for (final Path path : imagePaths) {
      if (!this.hasInternalAnnotations(path)) {
        result.add(path);
      }
    }
    return List.copyOf(result);
  }

  private boolean hasInternalAnnotations(final Path path) throws IOException {
    return this.readAnnotationDocument(path)
        .map(document -> !document.entries().isEmpty())
        .orElse(false);
  }

  private void selectNonAnnotatedImages(final List<Path> imagePaths, final int scannedCount) {
    final String message = String.format(
        Locale.ROOT,
        "Found %d non annotated image(s) out of %d scanned image(s).",
        imagePaths.size(),
        scannedCount);
    this.fileTree.selectPaths(imagePaths);
    this.statusLabel.setText("Selected " + imagePaths.size() + " non annotated image(s)");
    this.updateMenuItems();
    this.showInfo(message);
  }

  private void selectImagesByClass() {
    this.promptClassName().ifPresent(this::selectImagesByClass);
  }

  private Optional<String> promptClassName() {
    while (true) {
      final String value = JOptionPane.showInputDialog(this, "Class name:", APP_TITLE,
          JOptionPane.QUESTION_MESSAGE);
      if (value == null) {
        return Optional.empty();
      }
      try {
        return Optional.of(ClassNames.normalize(value));
      } catch (final IllegalArgumentException exception) {
        this.showError(exception.getMessage());
      }
    }
  }

  private void selectImagesByClass(final String className) {
    final List<Path> imagePaths = this.fileTree.imagePaths();
    if (imagePaths.isEmpty()) {
      this.statusLabel.setText("No images in tree");
      this.showInfo("No images in tree.");
      return;
    }
    this.runWithProgress(
        "Searching images by class...",
        () -> this.findImagesWithClass(imagePaths, className),
        found -> this.selectImagesByClass(found, imagePaths.size(), className),
        exception -> this.showError("Image class scan failed: " + exception.getMessage()));
  }

  private List<Path> findImagesWithClass(final List<Path> imagePaths, final String className)
      throws IOException {
    final List<Path> result = new ArrayList<>();
    for (final Path path : imagePaths) {
      if (this.hasInternalClass(path, className)) {
        result.add(path);
      }
    }
    return List.copyOf(result);
  }

  private boolean hasInternalClass(final Path path, final String className) throws IOException {
    return this.readAnnotationDocument(path)
        .map(document -> this.hasClass(document, className))
        .orElse(false);
  }

  private Optional<AnnotationDocument> readAnnotationDocument(final Path path) throws IOException {
    final Optional<EditorSession> openSession = this.workspace.allSessions().stream()
        .filter(session -> session.filePath().equals(path))
        .findFirst();
    if (openSession.isPresent()) {
      return Optional.of(openSession.get().document());
    }
    if (!AllowedImageFiles.isPng(path)) {
      return Optional.empty();
    }
    return Optional.of(AnnotatedPng.readDocument(path));
  }

  public static String appAuthor() {
    return AUTHOR;
  }

  private void selectImagesByClass(
      final List<Path> imagePaths,
      final int scannedCount,
      final String className) {
    final String message = String.format(
        Locale.ROOT,
        "Found %d image(s) with class \"%s\" out of %d scanned image(s).",
        imagePaths.size(),
        className,
        scannedCount);
    this.fileTree.selectPaths(imagePaths);
    this.statusLabel.setText("Selected " + imagePaths.size() + " image(s) with class " + className);
    this.updateMenuItems();
    this.showInfo(message);
  }

  private void searchAllClasses() {
    final List<Path> imagePaths = this.selectedExportableImages();
    if (imagePaths.isEmpty()) {
      this.statusLabel.setText("No images selected");
      this.showInfo("Select one or more images or folders to search.");
      return;
    }
    this.runWithProgress(
        "Searching classes...",
        () -> this.findAllClasses(imagePaths),
        classes -> this.showFoundClasses(classes, imagePaths.size()),
        exception -> this.showError("Class search failed: " + exception.getMessage()));
  }

  private JMenu buildHelpMenu() {
    final JMenu help = new JMenu("Help");
    final JMenuItem about = new JMenuItem("About");
    about.addActionListener(event -> JOptionPane.showMessageDialog(
        this,
        APP_TITLE + "\nVersion " + VERSION + "\nAuthor: " + AUTHOR,
        "About",
        JOptionPane.INFORMATION_MESSAGE,
        this.icons.icon("appicon32x32.png")));
    help.add(about);
    return help;
  }

  private void showFoundClasses(final List<String> classes, final int scannedCount) {
    if (classes.isEmpty()) {
      this.statusLabel.setText("No classes found");
      this.showInfo(String.format(
          Locale.ROOT,
          "No classes found in %d scanned image(s).",
          scannedCount));
      return;
    }
    final JTextArea area = new JTextArea(String.join("\n", classes), 12, 36);
    area.setEditable(false);
    area.setCaretPosition(0);
    this.statusLabel.setText("Found " + classes.size() + " class(es)");
    JOptionPane.showMessageDialog(
        this,
        new JScrollPane(area),
        String.format(Locale.ROOT, "Found classes (%d)", classes.size()),
        JOptionPane.INFORMATION_MESSAGE);
  }

  private void showActiveJson() {
    final ImageCanvas canvas = this.editorTabs.activeCanvas();
    if (canvas == null) {
      return;
    }
    final String json = new AnnotationJsonCodec().encodePretty(canvas.session().document());
    final String title = "Annotations JSON — " + canvas.session().filePath().getFileName();
    ShowJsonDialog.show(this, title, json);
  }

  private void wireEvents() {
    this.registerExitConfirmation();
    this.registerGlobalEditorShortcuts();
    this.workspace.setChangeListener(ignored -> this.onEditorStateChanged());
    this.editorTabs.setStateChangeListener(this::onTabStateChanged);
    this.editorTabs.setRevealInTreeListener(this.fileTree::reveal);
    this.editorTabs.setReloadSessionListener(this::reloadPath);
    this.editorTabs.setSessionClosedListener(this.workspace::close);
    this.fileTree.setFileOpenListener(this::openPath);
    this.fileTree.addSelectionListener(event -> {
      this.treeOperations.refreshState(this);
      this.updateMenuItems();
    });
  }

  private boolean hasClass(final AnnotationDocument document, final String className) {
    return document.effectiveClassNames().stream()
        .anyMatch(name -> ClassNames.matchesIgnoreCase(name, className));
  }

  private List<String> findAllClasses(final List<Path> imagePaths) throws IOException {
    final SortedSet<String> classes = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
    for (final Path path : imagePaths) {
      this.readAnnotationDocument(path).ifPresent(document ->
          classes.addAll(document.effectiveClassNames()));
    }
    return List.copyOf(classes);
  }

  private void onTabStateChanged() {
    final ImageCanvas active = this.editorTabs.activeCanvas();
    if (active != null && !active.session().filePath().equals(this.workspace.activePath())) {
      this.workspace.setActive(active.session().filePath());
      return;
    }
    this.updateMenuItems();
  }

  public Optional<Path> openedFolder() {
    return this.fileTree.rootFolder();
  }

  public void openFolderProgrammatically(final Path folder) throws IOException {
    this.openWorkspaceFolder(folder);
  }

  public List<Path> treeImagePaths() {
    return this.fileTree.imagePaths();
  }

  public void selectTreePathsProgrammatically(final List<Path> paths) {
    this.fileTree.selectPaths(paths);
    this.treeOperations.refreshState(this);
    this.updateMenuItems();
  }

  public void revealInTreeProgrammatically(final Path path) {
    this.fileTree.reveal(path);
    this.treeOperations.refreshState(this);
    this.updateMenuItems();
  }

  public Optional<Path> focusedImagePath() {
    return Optional.ofNullable(this.editorTabs.activeCanvas())
        .map(canvas -> canvas.session().filePath());
  }

  public List<Path> openImagePaths() {
    return this.editorTabs.openTabPaths();
  }

  public Optional<ImageCanvas> canvasForPath(final Path path) {
    return this.editorTabs.canvasFor(path);
  }

  public Optional<ImageToolBar> toolBarForPath(final Path path) {
    return this.editorTabs.toolBarFor(path);
  }

  public EditorSession loadSessionFromDisk(final Path path) throws IOException {
    return this.loadSession(path);
  }

  public void attachLoadedSession(final EditorSession session) {
    this.showSession(session);
  }

  public void focusImageProgrammatically(final Path path) {
    this.editorTabs.selectSession(path);
    this.workspace.setActive(path);
    this.updateMenuItems();
  }

  public void completeProgrammaticSave(
      final Path source,
      final Path target,
      final EditorSession session,
      final boolean unchangedDuringWrite,
      final String statusText) {
    session.rekey(target);
    if (unchangedDuringWrite) {
      session.markClean();
      session.clearHistory();
    }
    this.afterSave(new SaveResult(source, target, session), statusText);
  }

  public boolean closeSessionWithoutPrompt(final Path path) {
    return this.editorTabs.closeSessionWithoutPrompt(path);
  }

  public boolean closeOtherSessionsWithoutPrompt(final Path keepPath) {
    return this.editorTabs.closeOtherSessionsWithoutPrompt(keepPath);
  }

  public void refreshSessionCanvas(final Path path, final String statusText) {
    this.editorTabs.canvasFor(path).ifPresent(canvas -> {
      canvas.clearHoveredHandle();
      canvas.repaintCanvas();
      canvas.refreshToolbarState();
    });
    if (statusText != null) {
      this.statusLabel.setText(statusText);
    }
    this.onEditorStateChanged();
  }

  public boolean undoSession(final Path path) {
    final ImageCanvas canvas = this.editorTabs.canvasFor(path).orElse(null);
    if (canvas == null) {
      return false;
    }
    if (canvas.isAddVertexPending() || canvas.hasDraft()) {
      canvas.cancelActiveDrawing();
    }
    if (!canvas.session().undo()) {
      this.statusLabel.setText("Nothing to undo");
      return false;
    }
    this.refreshSessionCanvas(path, "Undo");
    return true;
  }

  public boolean redoSession(final Path path) {
    final ImageCanvas canvas = this.editorTabs.canvasFor(path).orElse(null);
    if (canvas == null) {
      return false;
    }
    if (canvas.isAddVertexPending() || canvas.hasDraft()) {
      canvas.cancelActiveDrawing();
    }
    if (!canvas.session().redo()) {
      this.statusLabel.setText("Nothing to redo");
      return false;
    }
    this.refreshSessionCanvas(path, "Redo");
    return true;
  }

  public void setStatusText(final String text) {
    this.statusLabel.setText(text);
  }

  private void updateMenuItems() {
    final ImageCanvas canvas = this.editorTabs.activeCanvas();
    final boolean hasActiveEditor = canvas != null;
    final boolean dirtyActive = hasActiveEditor && canvas.session().isDirty();
    this.saveItem.setEnabled(dirtyActive);
    this.saveAsItem.setEnabled(hasActiveEditor);
    this.saveAllItem.setEnabled(this.workspace.hasDirtySessions());
    this.exportAsItem.setEnabled(this.canExportAs());
    this.exportImageAsItem.setEnabled(hasActiveEditor);
    this.undoItem.setEnabled(hasActiveEditor && canvas.session().canUndo());
    this.redoItem.setEnabled(hasActiveEditor && canvas.session().canRedo());
    this.copyShapeItem.setEnabled(hasActiveEditor && ShapeClipboardOperations.canCopy(canvas));
    this.pasteShapeItem.setEnabled(
        hasActiveEditor && ShapeClipboardOperations.canPaste(this.shapeClipboard, canvas));
    this.selectNonAnnotatedItem.setEnabled(this.fileTree.hasOpenFolder());
    this.selectByClassItem.setEnabled(this.fileTree.hasOpenFolder());
    this.searchAllClassesItem.setEnabled(this.canExportAs());
    this.showJsonItem.setEnabled(hasActiveEditor);
    this.cropItem.setEnabled(hasActiveEditor);
    this.resizeItem.setEnabled(hasActiveEditor);
  }

  private record SaveResult(Path source, Path target, EditorSession session) {
  }
}
