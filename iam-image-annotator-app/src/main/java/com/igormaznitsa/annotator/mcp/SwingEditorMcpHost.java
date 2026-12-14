package com.igormaznitsa.annotator.mcp;

import static java.util.Objects.requireNonNull;

import com.igormaznitsa.annotator.api.model.AnnotationDocument;
import com.igormaznitsa.annotator.api.model.AnnotationDocumentSnapshot;
import com.igormaznitsa.annotator.api.png.AnnotatedPng;
import com.igormaznitsa.annotator.api.service.AllowedImageFiles;
import com.igormaznitsa.annotator.api.service.EditorSession;
import com.igormaznitsa.annotator.ui.MainFrame;
import com.igormaznitsa.annotator.ui.dialog.SettingsDialog;
import com.igormaznitsa.annotator.ui.editor.ImageCanvas;
import com.igormaznitsa.annotator.ui.editor.ImageToolBar;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.OutputStream;
import java.lang.reflect.InvocationTargetException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import org.apache.commons.io.FileUtils;

public final class SwingEditorMcpHost implements EditorMcpHost {

  private static final Set<String> VALID_TOOL_IDS =
      Set.of("select", "rectangle", "polygon", "obbox", "group-link", "mask-color", "magic-wand");

  private final MainFrame frame;

  public SwingEditorMcpHost(final MainFrame frame) {
    this.frame = requireNonNull(frame, "frame");
  }

  @Override
  public boolean isHeadless() {
    return false;
  }

  @Override
  public String appTitle() {
    return MainFrame.appTitle();
  }

  @Override
  public String appVersion() {
    return MainFrame.appVersion();
  }

  @Override
  public String appAuthor() {
    return MainFrame.appAuthor();
  }

  @Override
  public Optional<Path> openedFolder() {
    return this.runOnEdtUnchecked(this.frame::openedFolder);
  }

  @Override
  public void openFolder(final Path folder) throws IOException {
    final Path normalized = requireNonNull(folder, "folder").toAbsolutePath().normalize();
    this.runOnEdt(() -> {
      this.frame.openFolderProgrammatically(normalized);
      return null;
    });
  }

  @Override
  public void refreshTree() {
    this.runOnEdtUnchecked(() -> {
      this.frame.refreshTree();
      return null;
    });
  }

  @Override
  public List<Path> folderImagePaths() {
    return this.runOnEdtUnchecked(this.frame::treeImagePaths);
  }

  @Override
  public List<Path> selectedTreePaths() {
    return this.runOnEdtUnchecked(this.frame::selectedPaths);
  }

  @Override
  public void selectTreePaths(final List<Path> paths) {
    final List<Path> copy = List.copyOf(requireNonNull(paths, "paths"));
    this.runOnEdtUnchecked(() -> {
      this.frame.selectTreePathsProgrammatically(copy);
      return null;
    });
  }

  @Override
  public void revealInTree(final Path path) {
    requireNonNull(path, "path");
    this.runOnEdtUnchecked(() -> {
      this.frame.revealInTreeProgrammatically(path);
      return null;
    });
  }

  @Override
  public List<Path> deletePaths(final List<Path> paths) throws IOException {
    final List<Path> copy = List.copyOf(requireNonNull(paths, "paths"));
    final List<Path> deleted = new ArrayList<>();
    for (final Path path : copy) {
      this.runOnEdtUnchecked(() -> {
        this.closeOpenSessionsUnder(path);
        return null;
      });
      if (Files.isDirectory(path)) {
        FileUtils.deleteDirectory(path.toFile());
        deleted.add(path);
      } else if (Files.exists(path)) {
        Files.deleteIfExists(path);
        deleted.add(path);
      }
    }
    this.refreshTree();
    return List.copyOf(deleted);
  }

  @Override
  public Optional<Path> focusedImagePath() {
    return this.runOnEdtUnchecked(this.frame::focusedImagePath);
  }

  @Override
  public List<Path> openImagePaths() {
    return this.runOnEdtUnchecked(this.frame::openImagePaths);
  }

  @Override
  public OpenSessionSummary openImage(final Path path) throws IOException {
    final Path normalized = requireNonNull(path, "path").toAbsolutePath().normalize();
    final Optional<OpenSessionSummary> alreadyOpen = this.runOnEdtUnchecked(() -> {
      final Optional<Path> existing = this.findMatchingOpenPathOnEdt(normalized);
      if (existing.isEmpty()) {
        return Optional.empty();
      }
      this.frame.focusImageProgrammatically(existing.get());
      return this.summaryOnEdt(existing.get());
    });
    if (alreadyOpen.isPresent()) {
      return alreadyOpen.get();
    }

    final EditorSession loaded = this.frame.loadSessionFromDisk(normalized);
    return this.runOnEdtUnchecked(() -> {
      this.frame.attachLoadedSession(loaded);
      return this.summaryOnEdt(loaded.filePath())
          .orElseThrow(() -> new IllegalStateException("Unable to open image: " + normalized));
    });
  }

  @Override
  public void focusImage(final Path path) {
    final Path normalized = requireNonNull(path, "path").toAbsolutePath().normalize();
    this.runOnEdtUnchecked(() -> {
      final Path existing = this.requireOpenPathOnEdt(normalized);
      this.frame.focusImageProgrammatically(existing);
      return null;
    });
  }

  @Override
  public Path saveImage(final Path sessionPath) throws IOException {
    final Path target = AllowedImageFiles.toAnnotatedPngPath(
        requireNonNull(sessionPath, "sessionPath").toAbsolutePath().normalize());
    return this.saveImageAs(sessionPath, target);
  }

  @Override
  public Path saveImageAs(final Path sessionPath, final Path targetPath) throws IOException {
    final Path normalizedSource = requireNonNull(sessionPath, "sessionPath")
        .toAbsolutePath().normalize();
    final Path normalizedTarget = AllowedImageFiles.toAnnotatedPngPath(
        requireNonNull(targetPath, "targetPath").toAbsolutePath().normalize());

    final SaveSnapshot snapshot = this.runOnEdtUnchecked(() -> {
      final Path openKey = this.requireOpenPathOnEdt(normalizedSource);
      final EditorSession session = this.requireCanvasOnEdt(openKey).session();
      this.frame.setStatusText("Saving " + normalizedTarget.getFileName() + "...");
      return new SaveSnapshot(
          openKey,
          session,
          session.baseImage(),
          session.document().snapshot());
    });

    this.writeAnnotatedPngSafely(snapshot.baseImage(), snapshot.documentSnapshot(),
        normalizedTarget);

    this.runOnEdtUnchecked(() -> {
      final boolean unchanged =
          snapshot.session().document().snapshot().equals(snapshot.documentSnapshot());
      this.frame.completeProgrammaticSave(
          snapshot.sourcePath(),
          normalizedTarget,
          snapshot.session(),
          unchanged,
          "Saved " + normalizedTarget.getFileName());
      return null;
    });
    return normalizedTarget;
  }

  @Override
  public List<Path> saveAllImages() throws IOException {
    final List<Path> dirtyPaths = this.runOnEdtUnchecked(() ->
        this.frame.editorWorkspace().dirtySessions().stream()
            .map(EditorSession::filePath)
            .toList());
    final List<Path> saved = new ArrayList<>(dirtyPaths.size());
    for (final Path dirtyPath : dirtyPaths) {
      saved.add(this.saveImage(dirtyPath));
    }
    return List.copyOf(saved);
  }

  @Override
  public boolean closeImage(final Path path, final boolean discardUnsaved) {
    final Path normalized = requireNonNull(path, "path").toAbsolutePath().normalize();
    return this.runOnEdtUnchecked(() -> {
      final Path openKey = this.requireOpenPathOnEdt(normalized);
      final EditorSession session = this.requireCanvasOnEdt(openKey).session();
      if (session.isDirty() && !discardUnsaved) {
        throw new IllegalStateException(
            "Image has unsaved changes: " + openKey
                + " (save first or pass discardUnsaved=true)");
      }
      return this.frame.closeSessionWithoutPrompt(openKey);
    });
  }

  @Override
  public List<Path> closeAllImages(final boolean discardUnsaved) {
    return this.runOnEdtUnchecked(() -> {
      final List<Path> openPaths = this.frame.openImagePaths();
      if (!discardUnsaved) {
        final List<Path> dirty = this.frame.editorWorkspace().dirtySessions().stream()
            .map(EditorSession::filePath)
            .toList();
        if (!dirty.isEmpty()) {
          throw new IllegalStateException(
              "Unsaved changes exist in " + dirty.size() + " image(s): " + dirty
                  + " (save first or pass discardUnsaved=true)");
        }
      }
      final List<Path> closed = new ArrayList<>(openPaths.size());
      for (final Path openPath : openPaths) {
        if (this.frame.closeSessionWithoutPrompt(openPath)) {
          closed.add(openPath);
        }
      }
      return List.copyOf(closed);
    });
  }

  @Override
  public Optional<OpenSessionSummary> sessionSummary(final Path path) {
    final Path normalized = requireNonNull(path, "path").toAbsolutePath().normalize();
    return this.runOnEdtUnchecked(() ->
        this.findMatchingOpenPathOnEdt(normalized).flatMap(this::summaryOnEdt));
  }

  @Override
  public List<OpenSessionSummary> allSessionSummaries() {
    return this.runOnEdtUnchecked(() -> this.frame.openImagePaths().stream()
        .map(this::summaryOnEdt)
        .flatMap(Optional::stream)
        .toList());
  }

  @Override
  public <T> T readSession(final Path path, final SessionTask<T> task) throws IOException {
    final Path normalized = requireNonNull(path, "path").toAbsolutePath().normalize();
    requireNonNull(task, "task");
    return this.runOnEdt(() -> {
      final Path openKey = this.requireOpenPathOnEdt(normalized);
      return task.execute(this.requireCanvasOnEdt(openKey).session());
    });
  }

  @Override
  public <T> T mutateSession(
      final Path path,
      final String statusText,
      final SessionTask<T> task) throws IOException {
    final Path normalized = requireNonNull(path, "path").toAbsolutePath().normalize();
    requireNonNull(task, "task");
    return this.runOnEdt(() -> {
      final Path openKey = this.requireOpenPathOnEdt(normalized);
      final EditorSession session = this.requireCanvasOnEdt(openKey).session();
      final T result = task.execute(session);
      this.frame.refreshSessionCanvas(openKey, statusText);
      return result;
    });
  }

  @Override
  public Map<Path, EditorSession> snapshotOpenSessions() {
    return this.runOnEdtUnchecked(() -> {
      final Map<Path, EditorSession> snapshots = new LinkedHashMap<>();
      for (final EditorSession open : this.frame.editorWorkspace().allSessions()) {
        final EditorSession copy = EditorSession.fromImage(open.filePath(), open.baseImage());
        copy.document().restore(open.document().snapshot());
        snapshots.put(open.filePath(), copy);
      }
      return Map.copyOf(snapshots);
    });
  }

  @Override
  public Map<Path, AnnotationDocumentSnapshot> snapshotOpenDocuments() {
    return this.runOnEdtUnchecked(() -> {
      final Map<Path, AnnotationDocumentSnapshot> snapshots = new LinkedHashMap<>();
      for (final EditorSession open : this.frame.editorWorkspace().allSessions()) {
        snapshots.put(open.filePath(), open.document().snapshot());
      }
      return Map.copyOf(snapshots);
    });
  }

  @Override
  public CanvasViewState viewState(final Path path) {
    final Path normalized = requireNonNull(path, "path").toAbsolutePath().normalize();
    return this.runOnEdtUnchecked(() -> {
      final Path openKey = this.requireOpenPathOnEdt(normalized);
      return this.viewStateOnEdt(openKey);
    });
  }

  @Override
  public CanvasViewState updateViewOptions(
      final Path path,
      final Double zoom,
      final String zoomAction,
      final Boolean gridVisible,
      final Boolean classNamesVisible) {
    final Path normalized = requireNonNull(path, "path").toAbsolutePath().normalize();
    return this.runOnEdtUnchecked(() -> {
      final Path openKey = this.requireOpenPathOnEdt(normalized);
      final ImageCanvas canvas = this.requireCanvasOnEdt(openKey);
      if (zoomAction != null) {
        switch (zoomAction.strip().toLowerCase(Locale.ROOT)) {
          case "in" -> canvas.adjustZoom(1.25);
          case "out" -> canvas.adjustZoom(0.8);
          case "reset" -> canvas.resetZoom();
          default -> throw new IllegalArgumentException(
              "Unknown zoomAction: " + zoomAction + " (expected in, out, reset)");
        }
      }
      if (zoom != null) {
        if (!Double.isFinite(zoom) || zoom <= 0.0) {
          throw new IllegalArgumentException("zoom must be a positive finite number");
        }
        canvas.setZoom(zoom);
      }
      if (gridVisible != null) {
        canvas.setGridVisible(gridVisible);
      }
      if (classNamesVisible != null) {
        canvas.setClassNamesVisible(classNamesVisible);
      }
      canvas.refreshToolbarState();
      return this.viewStateOnEdt(openKey);
    });
  }

  @Override
  public String activateTool(final Path path, final String toolId, final boolean cancelDrawing) {
    final Path normalized = requireNonNull(path, "path").toAbsolutePath().normalize();
    return this.runOnEdtUnchecked(() -> {
      final Path openKey = this.requireOpenPathOnEdt(normalized);
      final ImageCanvas canvas = this.requireCanvasOnEdt(openKey);
      if (cancelDrawing) {
        canvas.cancelActiveDrawing();
      }
      if (toolId != null) {
        final String requested = toolId.strip().toLowerCase(Locale.ROOT);
        if (!VALID_TOOL_IDS.contains(requested)) {
          throw new IllegalArgumentException(
              "Unknown toolId: " + toolId + " (allowed: " + VALID_TOOL_IDS + ")");
        }
        final ImageToolBar toolBar = this.frame.toolBarForPath(openKey)
            .orElseThrow(() -> new IllegalStateException("Toolbar missing for: " + openKey));
        if (!toolBar.activateToolSilently(requested)) {
          throw new IllegalArgumentException("Unsupported toolId: " + requested);
        }
      }
      return this.viewStateOnEdt(openKey).activeToolId();
    });
  }

  @Override
  public boolean undo(final Path path) {
    final Path normalized = requireNonNull(path, "path").toAbsolutePath().normalize();
    return this.runOnEdtUnchecked(() -> {
      final Path openKey = this.requireOpenPathOnEdt(normalized);
      return this.frame.undoSession(openKey);
    });
  }

  @Override
  public boolean redo(final Path path) {
    final Path normalized = requireNonNull(path, "path").toAbsolutePath().normalize();
    return this.runOnEdtUnchecked(() -> {
      final Path openKey = this.requireOpenPathOnEdt(normalized);
      return this.frame.redoSession(openKey);
    });
  }

  @Override
  public SettingsSnapshot settings() {
    return this.runOnEdtUnchecked(() -> new SettingsSnapshot(
        SettingsDialog.currentLookAndFeelName(),
        SettingsDialog.currentLookAndFeelClassName(),
        SettingsDialog.availableLookAndFeels().stream()
            .map(info -> new LookAndFeelEntry(info.getName(), info.getClassName()))
            .toList()));
  }

  @Override
  public LookAndFeelEntry setLookAndFeel(final String nameOrClassName) {
    return this.runOnEdtUnchecked(() -> {
      final UIManager.LookAndFeelInfo applied =
          SettingsDialog.applyAndRememberLookAndFeel(nameOrClassName);
      return new LookAndFeelEntry(applied.getName(), applied.getClassName());
    });
  }

  @Override
  public void setStatusText(final String text) {
    this.runOnEdtUnchecked(() -> {
      this.frame.setStatusText(requireNonNull(text, "text"));
      return null;
    });
  }

  @Override
  public void dispose() {
    this.runOnEdtUnchecked(() -> {
      this.frame.dispose();
      return null;
    });
  }

  private void closeOpenSessionsUnder(final Path target) {
    final List<Path> affected = this.frame.openImagePaths().stream()
        .filter(open -> open.equals(target) || open.startsWith(target))
        .toList();
    affected.forEach(this.frame::closeSessionWithoutPrompt);
  }

  private Optional<Path> findMatchingOpenPathOnEdt(final Path normalized) {
    return this.frame.openImagePaths().stream()
        .filter(open -> open.toAbsolutePath().normalize().equals(normalized))
        .findFirst();
  }

  private Path requireOpenPathOnEdt(final Path normalized) {
    return this.findMatchingOpenPathOnEdt(normalized)
        .orElseThrow(() -> new IllegalArgumentException("Image is not open: " + normalized));
  }

  private ImageCanvas requireCanvasOnEdt(final Path openKey) {
    return this.frame.canvasForPath(openKey)
        .orElseThrow(() -> new IllegalStateException("Editor canvas not found: " + openKey));
  }

  private Optional<OpenSessionSummary> summaryOnEdt(final Path openKey) {
    return this.frame.canvasForPath(openKey).map(canvas -> {
      final EditorSession session = canvas.session();
      final boolean focused = this.frame.focusedImagePath().map(openKey::equals).orElse(false);
      return new OpenSessionSummary(
          openKey,
          session.baseImage().getWidth(),
          session.baseImage().getHeight(),
          session.isDirty(),
          focused,
          session.document().entries().size(),
          session.canUndo(),
          session.canRedo(),
          session.selectedAnnotation(),
          session.selectedVertexIndex(),
          session.lastClassId(),
          this.viewStateOnEdt(openKey));
    });
  }

  private CanvasViewState viewStateOnEdt(final Path openKey) {
    final ImageCanvas canvas = this.requireCanvasOnEdt(openKey);
    final String toolId = this.frame.toolBarForPath(openKey)
        .flatMap(ImageToolBar::activeToolId)
        .orElse("select");
    return new CanvasViewState(
        canvas.zoom(),
        canvas.isGridVisible(),
        canvas.isClassNamesVisible(),
        toolId,
        canvas.hasDraft(),
        canvas.isAddVertexPending());
  }

  private void writeAnnotatedPngSafely(
      final BufferedImage baseImage,
      final AnnotationDocumentSnapshot snapshot,
      final Path target) throws IOException {
    final AnnotationDocument copy = new AnnotationDocument();
    copy.restore(snapshot);
    AllowedImageFiles.ensureParentExists(target);
    final Path parent = target.getParent();
    final Path tempFile = Files.createTempFile(parent, ".iam-annotator-", ".png.tmp");
    try {
      final AnnotatedPng annotated = new AnnotatedPng(baseImage, copy);
      try (OutputStream output = Files.newOutputStream(tempFile)) {
        annotated.write(output);
      }
      Files.move(tempFile, target, StandardCopyOption.REPLACE_EXISTING);
    } finally {
      Files.deleteIfExists(tempFile);
    }
  }

  private <T> T runOnEdt(final EdtCallable<T> action) throws IOException {
    if (SwingUtilities.isEventDispatchThread()) {
      return action.call();
    }
    final AtomicReference<T> result = new AtomicReference<>();
    final AtomicReference<Throwable> failure = new AtomicReference<>();
    try {
      SwingUtilities.invokeAndWait(() -> {
        try {
          result.set(action.call());
        } catch (final Throwable throwable) {
          failure.set(throwable);
        }
      });
    } catch (final InterruptedException exception) {
      Thread.currentThread().interrupt();
      throw new IOException("Interrupted waiting for Swing EDT", exception);
    } catch (final InvocationTargetException exception) {
      failure.set(exception.getCause());
    }
    final Throwable error = failure.get();
    if (error != null) {
      if (error instanceof IOException ioException) {
        throw ioException;
      }
      if (error instanceof RuntimeException runtimeException) {
        throw runtimeException;
      }
      if (error instanceof Error err) {
        throw err;
      }
      throw new IllegalStateException(error.getMessage(), error);
    }
    return result.get();
  }

  private <T> T runOnEdtUnchecked(final EdtCallable<T> action) {
    try {
      return this.runOnEdt(action);
    } catch (final IOException exception) {
      throw new IllegalStateException(exception.getMessage(), exception);
    }
  }

  @FunctionalInterface
  private interface EdtCallable<T> {

    T call() throws IOException;
  }

  private record SaveSnapshot(
      Path sourcePath,
      EditorSession session,
      BufferedImage baseImage,
      AnnotationDocumentSnapshot documentSnapshot) {
  }
}
