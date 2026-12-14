package com.igormaznitsa.annotator.mcp;

import static java.lang.Math.clamp;
import static java.util.Objects.requireNonNull;

import com.igormaznitsa.annotator.api.model.AnnotationDocumentSnapshot;
import com.igormaznitsa.annotator.api.png.AnnotatedPng;
import com.igormaznitsa.annotator.api.service.AllowedImageFiles;
import com.igormaznitsa.annotator.api.service.EditorSession;
import com.igormaznitsa.annotator.ui.MainFrame;
import com.igormaznitsa.annotator.ui.editor.EditorWorkspace;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.Stream;
import javax.imageio.ImageIO;
import javax.swing.UIManager;
import org.apache.commons.io.FileUtils;

public final class HeadlessEditorMcpHost implements EditorMcpHost {

  private static final double MIN_ZOOM = 0.1;
  private static final double MAX_ZOOM = 8.0;
  private static final Set<String> VALID_TOOL_IDS =
      Set.of("select", "rectangle", "polygon", "obbox", "group-link", "mask-color", "magic-wand");

  private final ReentrantLock stateLock = new ReentrantLock();
  private final EditorWorkspace workspace = new EditorWorkspace();
  private final Map<Path, MutableViewState> viewStates = new LinkedHashMap<>();
  private Path openedFolder;
  private List<Path> selectedTreePaths = List.of();
  private String currentLookAndFeelName;
  private String currentLookAndFeelClassName;

  public HeadlessEditorMcpHost() {
    final javax.swing.LookAndFeel current = UIManager.getLookAndFeel();
    this.currentLookAndFeelName = current == null ? "Headless" : current.getName();
    this.currentLookAndFeelClassName = current == null ? "" : current.getClass().getName();
  }

  @Override
  public boolean isHeadless() {
    return true;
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
    this.stateLock.lock();
    try {
      return Optional.ofNullable(this.openedFolder);
    } finally {
      this.stateLock.unlock();
    }
  }

  @Override
  public void openFolder(final Path folder) throws IOException {
    final Path normalized = requireNonNull(folder, "folder").toAbsolutePath().normalize();
    if (!Files.isDirectory(normalized)) {
      throw new IOException("Not a directory: " + normalized);
    }
    this.stateLock.lock();
    try {
      this.openedFolder = normalized;
      this.selectedTreePaths = List.of();
    } finally {
      this.stateLock.unlock();
    }
  }

  @Override
  public void refreshTree() {
    this.stateLock.lock();
    try {
      if (this.openedFolder == null || !Files.isDirectory(this.openedFolder)) {
        this.selectedTreePaths = List.of();
        return;
      }
      this.selectedTreePaths = this.selectedTreePaths.stream()
          .filter(Files::exists)
          .toList();
    } finally {
      this.stateLock.unlock();
    }
  }

  @Override
  public List<Path> folderImagePaths() {
    final Path root = this.openedFolder().orElse(null);
    if (root == null || !Files.isDirectory(root)) {
      return List.of();
    }
    final List<Path> result = new ArrayList<>();
    this.collectTreeImages(root, result);
    return List.copyOf(result);
  }

  @Override
  public List<Path> selectedTreePaths() {
    this.stateLock.lock();
    try {
      return this.selectedTreePaths;
    } finally {
      this.stateLock.unlock();
    }
  }

  @Override
  public void selectTreePaths(final List<Path> paths) {
    final List<Path> normalized = requireNonNull(paths, "paths").stream()
        .map(path -> path.toAbsolutePath().normalize())
        .filter(Files::exists)
        .distinct()
        .toList();
    this.stateLock.lock();
    try {
      this.selectedTreePaths = normalized;
    } finally {
      this.stateLock.unlock();
    }
  }

  @Override
  public void revealInTree(final Path path) {
    final Path normalized = requireNonNull(path, "path").toAbsolutePath().normalize();
    this.stateLock.lock();
    try {
      if (this.openedFolder != null && normalized.startsWith(this.openedFolder)
          && Files.exists(normalized)) {
        this.selectedTreePaths = List.of(normalized);
      }
    } finally {
      this.stateLock.unlock();
    }
  }

  @Override
  public List<Path> deletePaths(final List<Path> paths) throws IOException {
    final List<Path> deleted = new ArrayList<>();
    for (final Path path : requireNonNull(paths, "paths")) {
      final Path normalized = path.toAbsolutePath().normalize();
      this.stateLock.lock();
      try {
        final List<Path> affected = this.workspace.allSessions().stream()
            .map(EditorSession::filePath)
            .filter(open -> open.equals(normalized) || open.startsWith(normalized))
            .toList();
        for (final Path open : affected) {
          this.workspace.close(open);
          this.viewStates.remove(open);
        }
      } finally {
        this.stateLock.unlock();
      }
      if (Files.isDirectory(normalized)) {
        FileUtils.deleteDirectory(normalized.toFile());
        deleted.add(normalized);
      } else if (Files.exists(normalized)) {
        Files.deleteIfExists(normalized);
        deleted.add(normalized);
      }
    }
    this.refreshTree();
    return List.copyOf(deleted);
  }

  @Override
  public Optional<Path> focusedImagePath() {
    this.stateLock.lock();
    try {
      return Optional.ofNullable(this.workspace.activePath());
    } finally {
      this.stateLock.unlock();
    }
  }

  @Override
  public List<Path> openImagePaths() {
    this.stateLock.lock();
    try {
      return this.workspace.allSessions().stream().map(EditorSession::filePath).toList();
    } finally {
      this.stateLock.unlock();
    }
  }

  @Override
  public OpenSessionSummary openImage(final Path path) throws IOException {
    final Path normalized = requireNonNull(path, "path").toAbsolutePath().normalize();
    this.stateLock.lock();
    try {
      final Optional<EditorSession> existing = this.findSessionLocked(normalized);
      if (existing.isPresent()) {
        this.workspace.setActive(existing.get().filePath());
        return this.toSummaryLocked(existing.get());
      }
    } finally {
      this.stateLock.unlock();
    }

    final EditorSession loaded = this.loadSessionFromDisk(normalized);
    this.stateLock.lock();
    try {
      this.workspace.open(loaded);
      this.viewStates.putIfAbsent(loaded.filePath(), new MutableViewState());
      return this.toSummaryLocked(loaded);
    } finally {
      this.stateLock.unlock();
    }
  }

  @Override
  public void focusImage(final Path path) {
    final Path normalized = requireNonNull(path, "path").toAbsolutePath().normalize();
    this.stateLock.lock();
    try {
      final EditorSession session = this.requireSessionLocked(normalized);
      this.workspace.setActive(session.filePath());
    } finally {
      this.stateLock.unlock();
    }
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
    this.stateLock.lock();
    try {
      final EditorSession session = this.requireSessionLocked(normalizedSource);
      final Path oldKey = session.filePath();
      this.workspace.saveAs(oldKey, normalizedTarget);
      if (!oldKey.equals(normalizedTarget)) {
        final MutableViewState state = this.viewStates.remove(oldKey);
        this.viewStates.put(normalizedTarget, state == null ? new MutableViewState() : state);
      }
      return normalizedTarget;
    } finally {
      this.stateLock.unlock();
    }
  }

  @Override
  public List<Path> saveAllImages() throws IOException {
    this.stateLock.lock();
    try {
      final List<EditorSession> dirty = this.workspace.dirtySessions();
      final List<Path> saved = new ArrayList<>(dirty.size());
      for (final EditorSession session : dirty) {
        final Path oldKey = session.filePath();
        final Path target = AllowedImageFiles.toAnnotatedPngPath(oldKey);
        this.workspace.saveAs(oldKey, target);
        if (!oldKey.equals(target)) {
          final MutableViewState state = this.viewStates.remove(oldKey);
          this.viewStates.put(target, state == null ? new MutableViewState() : state);
        }
        saved.add(target);
      }
      return List.copyOf(saved);
    } finally {
      this.stateLock.unlock();
    }
  }

  @Override
  public boolean closeImage(final Path path, final boolean discardUnsaved) {
    final Path normalized = requireNonNull(path, "path").toAbsolutePath().normalize();
    this.stateLock.lock();
    try {
      final EditorSession session = this.requireSessionLocked(normalized);
      if (session.isDirty() && !discardUnsaved) {
        throw new IllegalStateException(
            "Image has unsaved changes: " + session.filePath()
                + " (save first or pass discardUnsaved=true)");
      }
      final Path key = session.filePath();
      this.viewStates.remove(key);
      return this.workspace.close(key);
    } finally {
      this.stateLock.unlock();
    }
  }

  @Override
  public List<Path> closeAllImages(final boolean discardUnsaved) {
    this.stateLock.lock();
    try {
      if (!discardUnsaved) {
        final List<Path> dirty = this.workspace.dirtySessions().stream()
            .map(EditorSession::filePath)
            .toList();
        if (!dirty.isEmpty()) {
          throw new IllegalStateException(
              "Unsaved changes exist in " + dirty.size() + " image(s): " + dirty
                  + " (save first or pass discardUnsaved=true)");
        }
      }
      final List<Path> openPaths = this.workspace.allSessions().stream()
          .map(EditorSession::filePath)
          .toList();
      for (final Path openPath : openPaths) {
        this.workspace.close(openPath);
        this.viewStates.remove(openPath);
      }
      return openPaths;
    } finally {
      this.stateLock.unlock();
    }
  }

  @Override
  public Optional<OpenSessionSummary> sessionSummary(final Path path) {
    final Path normalized = requireNonNull(path, "path").toAbsolutePath().normalize();
    this.stateLock.lock();
    try {
      return this.findSessionLocked(normalized).map(this::toSummaryLocked);
    } finally {
      this.stateLock.unlock();
    }
  }

  @Override
  public List<OpenSessionSummary> allSessionSummaries() {
    this.stateLock.lock();
    try {
      return this.workspace.allSessions().stream()
          .map(this::toSummaryLocked)
          .toList();
    } finally {
      this.stateLock.unlock();
    }
  }

  @Override
  public <T> T readSession(final Path path, final SessionTask<T> task) throws IOException {
    final Path normalized = requireNonNull(path, "path").toAbsolutePath().normalize();
    this.stateLock.lock();
    try {
      return task.execute(this.requireSessionLocked(normalized));
    } finally {
      this.stateLock.unlock();
    }
  }

  @Override
  public <T> T mutateSession(
      final Path path,
      final String statusText,
      final SessionTask<T> task) throws IOException {
    return this.readSession(path, task);
  }

  @Override
  public Map<Path, EditorSession> snapshotOpenSessions() {
    this.stateLock.lock();
    try {
      final Map<Path, EditorSession> snapshots = new LinkedHashMap<>();
      for (final EditorSession open : this.workspace.allSessions()) {
        final EditorSession copy = EditorSession.fromImage(open.filePath(), open.baseImage());
        copy.document().restore(open.document().snapshot());
        snapshots.put(open.filePath(), copy);
      }
      return Map.copyOf(snapshots);
    } finally {
      this.stateLock.unlock();
    }
  }

  @Override
  public Map<Path, AnnotationDocumentSnapshot> snapshotOpenDocuments() {
    this.stateLock.lock();
    try {
      final Map<Path, AnnotationDocumentSnapshot> snapshots = new LinkedHashMap<>();
      for (final EditorSession open : this.workspace.allSessions()) {
        snapshots.put(open.filePath(), open.document().snapshot());
      }
      return Map.copyOf(snapshots);
    } finally {
      this.stateLock.unlock();
    }
  }

  @Override
  public CanvasViewState viewState(final Path path) {
    final Path normalized = requireNonNull(path, "path").toAbsolutePath().normalize();
    this.stateLock.lock();
    try {
      final EditorSession session = this.requireSessionLocked(normalized);
      return this.viewStateLocked(session.filePath());
    } finally {
      this.stateLock.unlock();
    }
  }

  @Override
  public CanvasViewState updateViewOptions(
      final Path path,
      final Double zoom,
      final String zoomAction,
      final Boolean gridVisible,
      final Boolean classNamesVisible) {
    final Path normalized = requireNonNull(path, "path").toAbsolutePath().normalize();
    this.stateLock.lock();
    try {
      final EditorSession session = this.requireSessionLocked(normalized);
      final MutableViewState state = this.viewStates.computeIfAbsent(
          session.filePath(), ignored -> new MutableViewState());
      if (zoomAction != null) {
        switch (zoomAction.strip().toLowerCase(Locale.ROOT)) {
          case "in" -> state.zoom = clamp(state.zoom * 1.25, MIN_ZOOM, MAX_ZOOM);
          case "out" -> state.zoom = clamp(state.zoom * 0.8, MIN_ZOOM, MAX_ZOOM);
          case "reset" -> state.zoom = 1.0;
          default -> throw new IllegalArgumentException(
              "Unknown zoomAction: " + zoomAction + " (expected in, out, reset)");
        }
      }
      if (zoom != null) {
        if (!Double.isFinite(zoom) || zoom <= 0.0) {
          throw new IllegalArgumentException("zoom must be a positive finite number");
        }
        state.zoom = clamp(zoom, MIN_ZOOM, MAX_ZOOM);
      }
      if (gridVisible != null) {
        state.gridVisible = gridVisible;
      }
      if (classNamesVisible != null) {
        state.classNamesVisible = classNamesVisible;
      }
      return state.snapshot();
    } finally {
      this.stateLock.unlock();
    }
  }

  @Override
  public String activateTool(final Path path, final String toolId, final boolean cancelDrawing) {
    final Path normalized = requireNonNull(path, "path").toAbsolutePath().normalize();
    this.stateLock.lock();
    try {
      final EditorSession session = this.requireSessionLocked(normalized);
      final MutableViewState state = this.viewStates.computeIfAbsent(
          session.filePath(), ignored -> new MutableViewState());
      if (toolId != null) {
        final String requested = toolId.strip().toLowerCase(Locale.ROOT);
        if (!VALID_TOOL_IDS.contains(requested)) {
          throw new IllegalArgumentException(
              "Unknown toolId: " + toolId + " (allowed: " + VALID_TOOL_IDS + ")");
        }
        state.activeToolId = requested;
      }
      return state.activeToolId;
    } finally {
      this.stateLock.unlock();
    }
  }

  @Override
  public boolean undo(final Path path) {
    final Path normalized = requireNonNull(path, "path").toAbsolutePath().normalize();
    this.stateLock.lock();
    try {
      return this.requireSessionLocked(normalized).undo();
    } finally {
      this.stateLock.unlock();
    }
  }

  @Override
  public boolean redo(final Path path) {
    final Path normalized = requireNonNull(path, "path").toAbsolutePath().normalize();
    this.stateLock.lock();
    try {
      return this.requireSessionLocked(normalized).redo();
    } finally {
      this.stateLock.unlock();
    }
  }

  @Override
  public SettingsSnapshot settings() {
    this.stateLock.lock();
    try {
      final List<LookAndFeelEntry> available = Arrays.stream(UIManager.getInstalledLookAndFeels())
          .map(info -> new LookAndFeelEntry(info.getName(), info.getClassName()))
          .toList();
      return new SettingsSnapshot(
          this.currentLookAndFeelName,
          this.currentLookAndFeelClassName,
          available);
    } finally {
      this.stateLock.unlock();
    }
  }

  @Override
  public LookAndFeelEntry setLookAndFeel(final String nameOrClassName) {
    final String query = requireNonNull(nameOrClassName, "lookAndFeel").strip();
    final UIManager.LookAndFeelInfo matched = Arrays.stream(UIManager.getInstalledLookAndFeels())
        .filter(info -> info.getClassName().equals(query) || info.getName().equalsIgnoreCase(query))
        .findFirst()
        .orElseThrow(() -> new IllegalArgumentException("Unknown Look & Feel: " + nameOrClassName));
    this.stateLock.lock();
    try {
      this.currentLookAndFeelName = matched.getName();
      this.currentLookAndFeelClassName = matched.getClassName();
      return new LookAndFeelEntry(matched.getName(), matched.getClassName());
    } finally {
      this.stateLock.unlock();
    }
  }

  @Override
  public void setStatusText(final String text) {
    requireNonNull(text, "text");
  }

  @Override
  public void dispose() {
    this.stateLock.lock();
    try {
      this.viewStates.clear();
    } finally {
      this.stateLock.unlock();
    }
  }

  private EditorSession loadSessionFromDisk(final Path path) throws IOException {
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

  private void collectTreeImages(final Path dir, final List<Path> result) {
    try (Stream<Path> children = Files.list(dir)) {
      final List<Path> sorted = children
          .sorted(Comparator.comparing(
              child -> child.getFileName().toString().toLowerCase(Locale.ROOT)))
          .toList();
      for (final Path child : sorted) {
        if (Files.isDirectory(child)) {
          this.collectTreeImages(child, result);
        } else if (AllowedImageFiles.isAllowed(child)) {
          result.add(child.toAbsolutePath().normalize());
        }
      }
    } catch (final IOException exception) {
      System.err.println("Skipping unreadable directory " + dir + ": " + exception.getMessage());
    }
  }

  private Optional<EditorSession> findSessionLocked(final Path normalized) {
    return this.workspace.allSessions().stream()
        .filter(session -> session.filePath().toAbsolutePath().normalize().equals(normalized))
        .findFirst();
  }

  private EditorSession requireSessionLocked(final Path normalized) {
    return this.findSessionLocked(normalized)
        .orElseThrow(() -> new IllegalArgumentException("Image is not open: " + normalized));
  }

  private OpenSessionSummary toSummaryLocked(final EditorSession session) {
    final Path key = session.filePath();
    return new OpenSessionSummary(
        key,
        session.baseImage().getWidth(),
        session.baseImage().getHeight(),
        session.isDirty(),
        key.equals(this.workspace.activePath()),
        session.document().entries().size(),
        session.canUndo(),
        session.canRedo(),
        session.selectedAnnotation(),
        session.selectedVertexIndex(),
        session.lastClassId(),
        this.viewStateLocked(key));
  }

  private CanvasViewState viewStateLocked(final Path path) {
    return this.viewStates.computeIfAbsent(path, ignored -> new MutableViewState()).snapshot();
  }

  private static final class MutableViewState {

    private double zoom = 1.0;
    private boolean gridVisible;
    private boolean classNamesVisible;
    private String activeToolId = "select";

    private CanvasViewState snapshot() {
      return new CanvasViewState(
          this.zoom,
          this.gridVisible,
          this.classNamesVisible,
          this.activeToolId,
          false,
          false);
    }
  }
}
