package com.igormaznitsa.annotator.mcp;

import com.igormaznitsa.annotator.api.model.AnnotationDocumentSnapshot;
import com.igormaznitsa.annotator.api.service.EditorSession;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;

public interface EditorMcpHost {

  boolean isHeadless();

  String appTitle();

  String appVersion();

  String appAuthor();

  Optional<Path> openedFolder();

  void openFolder(Path folder) throws IOException;

  void refreshTree();

  List<Path> folderImagePaths();

  List<Path> selectedTreePaths();

  void selectTreePaths(List<Path> paths);

  void revealInTree(Path path);

  List<Path> deletePaths(List<Path> paths) throws IOException;

  Optional<Path> focusedImagePath();

  List<Path> openImagePaths();

  OpenSessionSummary openImage(Path path) throws IOException;

  void focusImage(Path path);

  Path saveImage(Path sessionPath) throws IOException;

  Path saveImageAs(Path sessionPath, Path targetPath) throws IOException;

  List<Path> saveAllImages() throws IOException;

  boolean closeImage(Path path, boolean discardUnsaved);

  List<Path> closeAllImages(boolean discardUnsaved);

  Optional<OpenSessionSummary> sessionSummary(Path path);

  List<OpenSessionSummary> allSessionSummaries();

  <T> T readSession(Path path, SessionTask<T> task) throws IOException;

  <T> T mutateSession(Path path, String statusText, SessionTask<T> task) throws IOException;

  Map<Path, EditorSession> snapshotOpenSessions();

  Map<Path, AnnotationDocumentSnapshot> snapshotOpenDocuments();

  CanvasViewState viewState(Path path);

  CanvasViewState updateViewOptions(
      Path path,
      Double zoom,
      String zoomAction,
      Boolean gridVisible,
      Boolean classNamesVisible);

  String activateTool(Path path, String toolId, boolean cancelDrawing);

  boolean undo(Path path);

  boolean redo(Path path);

  SettingsSnapshot settings();

  LookAndFeelEntry setLookAndFeel(String nameOrClassName);

  void setStatusText(String text);

  void dispose();

  @FunctionalInterface
  interface SessionTask<T> {

    T execute(EditorSession session) throws IOException;
  }

  record CanvasViewState(
      double zoom,
      boolean gridVisible,
      boolean classNamesVisible,
      String activeToolId,
      boolean hasDraft,
      boolean addVertexPending) {
  }

  record OpenSessionSummary(
      Path path,
      int width,
      int height,
      boolean dirty,
      boolean focused,
      int annotationCount,
      boolean canUndo,
      boolean canRedo,
      Optional<String> selectedZoneKey,
      OptionalInt selectedVertexIndex,
      Optional<String> lastClassId,
      CanvasViewState view) {
  }

  record LookAndFeelEntry(String name, String className) {
  }

  record SettingsSnapshot(
      String currentName,
      String currentClassName,
      List<LookAndFeelEntry> availableLookAndFeels) {
  }
}
