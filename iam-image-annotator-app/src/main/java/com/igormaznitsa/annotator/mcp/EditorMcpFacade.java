package com.igormaznitsa.annotator.mcp;

import static java.lang.Math.clamp;
import static java.lang.Math.floor;
import static java.util.Objects.requireNonNull;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.igormaznitsa.annotator.api.json.AnnotationJsonCodec;
import com.igormaznitsa.annotator.api.model.AnnotationCoords;
import com.igormaznitsa.annotator.api.model.AnnotationDocument;
import com.igormaznitsa.annotator.api.model.AnnotationDocumentSnapshot;
import com.igormaznitsa.annotator.api.model.AnnotationEntry;
import com.igormaznitsa.annotator.api.model.AnnotationGroup;
import com.igormaznitsa.annotator.api.model.AnnotationType;
import com.igormaznitsa.annotator.api.model.ClassNameSuggester;
import com.igormaznitsa.annotator.api.model.ClassNames;
import com.igormaznitsa.annotator.api.model.NormPoint;
import com.igormaznitsa.annotator.api.png.AnnotatedPng;
import com.igormaznitsa.annotator.api.service.AllowedImageFiles;
import com.igormaznitsa.annotator.api.service.EditorSession;
import com.igormaznitsa.annotator.exporters.api.AnnotatedImagesExporter;
import com.igormaznitsa.annotator.exporters.api.AnnotatedImagesExporter.SplitSummary;
import com.igormaznitsa.annotator.exporters.boundingyolo.BoundingYoloImageExporter;
import com.igormaznitsa.annotator.exporters.boundingyolo.ObbYoloImageExporter;
import com.igormaznitsa.annotator.exporters.boundingyolo.SegmentYoloImageExporter;
import com.igormaznitsa.annotator.exporters.json.AnnotationJsonImageExporter;
import com.igormaznitsa.annotator.mcp.EditorMcpHost.CanvasViewState;
import com.igormaznitsa.annotator.mcp.EditorMcpHost.LookAndFeelEntry;
import com.igormaznitsa.annotator.mcp.EditorMcpHost.OpenSessionSummary;
import com.igormaznitsa.annotator.mcp.EditorMcpHost.SettingsSnapshot;
import com.igormaznitsa.annotator.ui.editor.AnnotationSelectionEditor;
import com.igormaznitsa.annotator.ui.editor.Geometry;
import com.igormaznitsa.annotator.ui.editor.ShapeTransformResult;
import com.igormaznitsa.annotator.ui.selection.MagicWandMode;
import com.igormaznitsa.annotator.ui.selection.MagicWandSelector;
import com.igormaznitsa.annotator.ui.selection.MagicWandSettings;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.imageio.ImageIO;

public final class EditorMcpFacade {

  private final EditorMcpHost host;
  private final AnnotationJsonCodec jsonCodec = new AnnotationJsonCodec();
  private final McpImageRenderer imageRenderer = new McpImageRenderer();

  public EditorMcpFacade(final EditorMcpHost host) {
    this.host = requireNonNull(host, "host");
  }

  public JsonObject getWorkspaceState(final boolean includeAnnotationSummary) throws IOException {
    final Optional<Path> openedFolder = this.host.openedFolder();
    final Optional<Path> focusedPath = this.host.focusedImagePath();
    final List<OpenSessionSummary> openSummaries = this.host.allSessionSummaries();
    final List<Path> selectedPaths = this.host.selectedTreePaths();
    final List<Path> folderImages = this.host.folderImagePaths();

    final Map<Path, OpenSessionSummary> openByPath = openSummaries.stream()
        .collect(Collectors.toMap(
            summary -> summary.path().toAbsolutePath().normalize(),
            Function.identity(),
            (first, second) -> first));
    final Set<Path> selectedSet = selectedPaths.stream()
        .map(path -> path.toAbsolutePath().normalize())
        .collect(Collectors.toSet());
    final Map<Path, AnnotationDocumentSnapshot> openDocs = includeAnnotationSummary
        ? this.host.snapshotOpenDocuments()
        : Map.of();

    final JsonObject result = new JsonObject();
    this.addOptionalString(result, "openedFolder", openedFolder.map(Path::toString));
    result.addProperty("headless", this.host.isHeadless());

    final Optional<OpenSessionSummary> focusedSummary = focusedPath
        .map(path -> openByPath.get(path.toAbsolutePath().normalize()));
    result.add("focusedImage", focusedSummary
        .<JsonElement>map(this::toSessionSummaryJson)
        .orElse(JsonNull.INSTANCE));

    final JsonArray openArray = new JsonArray();
    openSummaries.stream().map(this::toSessionSummaryJson).forEach(openArray::add);
    result.add("openImages", openArray);

    result.add("selectedTreePaths", this.toPathStringArray(selectedPaths));
    result.addProperty("folderImageCount", folderImages.size());

    int annotatedCount = 0;
    final JsonArray folderArray = new JsonArray();
    for (final Path imagePath : folderImages) {
      final JsonObject item = this.toFolderImageJson(
          imagePath,
          openedFolder,
          focusedPath,
          openByPath,
          selectedSet,
          openDocs,
          includeAnnotationSummary);
      if (includeAnnotationSummary && item.get("annotated").getAsBoolean()) {
        annotatedCount++;
      }
      folderArray.add(item);
    }
    if (includeAnnotationSummary) {
      result.addProperty("annotatedImageCount", annotatedCount);
      result.addProperty("nonAnnotatedImageCount", folderImages.size() - annotatedCount);
    }
    result.add("folderImages", folderArray);
    return result;
  }

  public JsonObject openFolder(final String rawPath, final boolean includeAnnotationSummary)
      throws IOException {
    final Path folder = this.resolvePath(rawPath);
    this.host.openFolder(folder);
    return this.getWorkspaceState(includeAnnotationSummary);
  }

  public JsonObject listFolderImages(final String rawFilter, final Optional<List<String>> rawPaths)
      throws IOException {
    final String filter = rawFilter.strip().toLowerCase(Locale.ROOT);
    if (!"all".equals(filter) && !"annotated".equals(filter) && !"non_annotated".equals(filter)) {
      throw new IllegalArgumentException(
          "Unknown filter: " + rawFilter + " (expected 'all', 'annotated', or 'non_annotated')");
    }

    final Optional<Path> openedFolder = this.host.openedFolder();
    final List<Path> imagePaths = rawPaths.isPresent() && !rawPaths.get().isEmpty()
        ? this.expandImagePaths(rawPaths.get().stream().map(this::resolvePath).toList())
        : this.requireOpenedFolderImages();

    final Optional<Path> focusedPath = this.host.focusedImagePath();
    final Map<Path, OpenSessionSummary> openByPath = this.host.allSessionSummaries().stream()
        .collect(Collectors.toMap(
            summary -> summary.path().toAbsolutePath().normalize(),
            Function.identity(),
            (first, second) -> first));
    final Set<Path> selectedSet = this.host.selectedTreePaths().stream()
        .map(path -> path.toAbsolutePath().normalize())
        .collect(Collectors.toSet());
    final Map<Path, AnnotationDocumentSnapshot> openDocs = this.host.snapshotOpenDocuments();

    final SortedSet<String> allClasses = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
    final JsonArray matchedImages = new JsonArray();
    int annotatedCount = 0;

    for (final Path imagePath : imagePaths) {
      final JsonObject item = this.toFolderImageJson(
          imagePath,
          openedFolder,
          focusedPath,
          openByPath,
          selectedSet,
          openDocs,
          true);
      final boolean annotated = item.get("annotated").getAsBoolean();
      if (annotated) {
        annotatedCount++;
        item.getAsJsonArray("classes")
            .forEach(element -> allClasses.add(element.getAsString()));
      }
      if (this.matchesAnnotationFilter(filter, annotated)) {
        matchedImages.add(item);
      }
    }

    final JsonObject result = new JsonObject();
    this.addOptionalString(result, "openedFolder", openedFolder.map(Path::toString));
    result.addProperty("filter", filter);
    result.addProperty("totalCount", imagePaths.size());
    result.addProperty("annotatedCount", annotatedCount);
    result.addProperty("nonAnnotatedCount", imagePaths.size() - annotatedCount);
    result.addProperty("returnedCount", matchedImages.size());
    final JsonArray classArray = new JsonArray();
    allClasses.forEach(classArray::add);
    result.add("allClasses", classArray);
    result.add("images", matchedImages);
    return result;
  }

  public JsonObject refreshTree() throws IOException {
    this.host.refreshTree();
    return this.getWorkspaceState(false);
  }

  public JsonObject selectTreePaths(final List<String> rawPaths) {
    final List<Path> resolved = rawPaths.stream().map(this::resolvePath).toList();
    this.host.selectTreePaths(resolved);
    final JsonObject result = new JsonObject();
    result.add("selectedTreePaths", this.toPathStringArray(this.host.selectedTreePaths()));
    return result;
  }

  public JsonObject revealInTree(final Optional<String> rawPath) {
    final Path target = rawPath.map(this::resolvePath)
        .orElseGet(this::requireFocusedPath);
    this.host.revealInTree(target);
    final JsonObject result = new JsonObject();
    result.addProperty("revealedPath", target.toString());
    result.add("selectedTreePaths", this.toPathStringArray(this.host.selectedTreePaths()));
    return result;
  }

  public JsonObject selectNonAnnotatedImages() throws IOException {
    final List<Path> imagePaths = this.requireOpenedFolderImages();
    final Map<Path, AnnotationDocumentSnapshot> openDocs = this.host.snapshotOpenDocuments();
    final List<Path> nonAnnotated = new ArrayList<>();
    for (final Path path : imagePaths) {
      if (this.readDocumentForScan(path, openDocs).entries().isEmpty()) {
        nonAnnotated.add(path);
      }
    }
    this.host.selectTreePaths(nonAnnotated);
    this.host.setStatusText("Selected " + nonAnnotated.size() + " non annotated image(s)");

    final JsonObject result = new JsonObject();
    result.addProperty("scannedCount", imagePaths.size());
    result.addProperty("matchedCount", nonAnnotated.size());
    result.add("paths", this.toPathStringArray(nonAnnotated));
    return result;
  }

  public JsonObject selectImagesByClass(final String rawClassName) throws IOException {
    final String normalizedClass = ClassNames.normalize(rawClassName);
    final List<Path> imagePaths = this.requireOpenedFolderImages();
    final Map<Path, AnnotationDocumentSnapshot> openDocs = this.host.snapshotOpenDocuments();
    final List<Path> matched = new ArrayList<>();
    for (final Path path : imagePaths) {
      final boolean hasMatch = this.readDocumentForScan(path, openDocs).effectiveClassNames()
          .stream()
          .anyMatch(name -> ClassNames.matchesIgnoreCase(name, normalizedClass));
      if (hasMatch) {
        matched.add(path);
      }
    }
    this.host.selectTreePaths(matched);
    this.host.setStatusText(
        "Selected " + matched.size() + " image(s) with class " + normalizedClass);

    final JsonObject result = new JsonObject();
    result.addProperty("className", normalizedClass);
    result.addProperty("scannedCount", imagePaths.size());
    result.addProperty("matchedCount", matched.size());
    result.add("paths", this.toPathStringArray(matched));
    return result;
  }

  public JsonObject searchAllClasses(final Optional<List<String>> rawPaths) throws IOException {
    final List<Path> imagePaths = this.resolveBatchImagePaths(rawPaths);
    final Map<Path, AnnotationDocumentSnapshot> openDocs = this.host.snapshotOpenDocuments();
    final SortedSet<String> classes = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
    for (final Path path : imagePaths) {
      classes.addAll(this.readDocumentForScan(path, openDocs).effectiveClassNames());
    }
    this.host.setStatusText("Found " + classes.size() + " class(es)");

    final JsonObject result = new JsonObject();
    result.addProperty("scannedCount", imagePaths.size());
    result.addProperty("classCount", classes.size());
    final JsonArray classArray = new JsonArray();
    classes.forEach(classArray::add);
    result.add("classes", classArray);
    return result;
  }

  public JsonObject openImage(final String rawPath) throws IOException {
    final Path target = this.resolvePath(rawPath);
    final OpenSessionSummary summary = this.host.openImage(target);
    return this.toSessionSummaryJson(summary);
  }

  public JsonObject focusImage(final String rawPath) {
    final Path target = this.resolvePath(rawPath);
    this.host.focusImage(target);
    return this.host.sessionSummary(target)
        .map(this::toSessionSummaryJson)
        .orElseThrow(() -> new IllegalStateException("Focused session unavailable: " + target));
  }

  public JsonObject saveImage(final Optional<String> rawPath) throws IOException {
    final Path target = this.resolveTargetOpenImage(rawPath);
    final Path savedPath = this.host.saveImage(target);
    final JsonObject result = new JsonObject();
    result.addProperty("sourcePath", target.toString());
    result.addProperty("savedPath", savedPath.toString());
    this.host.sessionSummary(savedPath)
        .ifPresent(summary -> result.add("session", this.toSessionSummaryJson(summary)));
    return result;
  }

  public JsonObject saveImageAs(final String rawTargetPath, final Optional<String> rawSourcePath)
      throws IOException {
    final Path source = this.resolveTargetOpenImage(rawSourcePath);
    final Path target = this.resolvePath(rawTargetPath);
    final Path savedPath = this.host.saveImageAs(source, target);
    final JsonObject result = new JsonObject();
    result.addProperty("sourcePath", source.toString());
    result.addProperty("savedPath", savedPath.toString());
    this.host.sessionSummary(savedPath)
        .ifPresent(summary -> result.add("session", this.toSessionSummaryJson(summary)));
    return result;
  }

  public JsonObject saveAllImages() throws IOException {
    final List<Path> saved = this.host.saveAllImages();
    final JsonObject result = new JsonObject();
    result.addProperty("savedCount", saved.size());
    result.add("savedPaths", this.toPathStringArray(saved));
    return result;
  }

  public JsonObject closeImage(final Optional<String> rawPath, final boolean discardUnsaved) {
    final Path target = this.resolveTargetOpenImage(rawPath);
    final boolean closed = this.host.closeImage(target, discardUnsaved);
    final JsonObject result = new JsonObject();
    result.addProperty("closedPath", target.toString());
    result.addProperty("closed", closed);
    this.addOptionalString(result, "focusedImagePath",
        this.host.focusedImagePath().map(Path::toString));
    return result;
  }

  public JsonObject closeAllImages(final boolean discardUnsaved) {
    final List<Path> closed = this.host.closeAllImages(discardUnsaved);
    final JsonObject result = new JsonObject();
    result.addProperty("closedCount", closed.size());
    result.add("closedPaths", this.toPathStringArray(closed));
    return result;
  }

  public JsonObject deletePaths(final List<String> rawPaths, final boolean confirm)
      throws IOException {
    if (!confirm) {
      throw new IllegalArgumentException(
          "Refusing to delete files without explicit confirm=true");
    }
    if (rawPaths.isEmpty()) {
      throw new IllegalArgumentException("At least one path is required");
    }
    final Path root = this.host.openedFolder()
        .orElseThrow(() -> new IllegalStateException("No folder is currently opened"));
    final Path realRoot = root.toRealPath();

    final List<Path> validated = new ArrayList<>(rawPaths.size());
    for (final String raw : rawPaths) {
      final Path candidate = this.resolvePath(raw);
      if (!Files.exists(candidate)) {
        throw new IllegalArgumentException("Path does not exist: " + candidate);
      }
      final Path realCandidate = candidate.toRealPath();
      if (realCandidate.equals(realRoot) || !realCandidate.startsWith(realRoot)) {
        throw new IllegalArgumentException(
            "Refusing to delete path outside opened folder: " + candidate);
      }
      validated.add(candidate);
    }

    final List<Path> deleted = this.host.deletePaths(validated);
    final JsonObject result = new JsonObject();
    result.addProperty("deletedCount", deleted.size());
    result.add("deletedPaths", this.toPathStringArray(deleted));
    return result;
  }

  public PurePngResult getPureImagePng(
      final Optional<String> rawPath,
      final boolean includeBase64InJson) throws IOException {
    return this.getPureImagePng(
        rawPath,
        OptionalInt.empty(),
        Optional.empty(),
        Optional.empty(),
        McpImageRenderer.DEFAULT_ZONE_PADDING,
        includeBase64InJson);
  }

  public PurePngResult getPureImagePng(
      final Optional<String> rawPath,
      final OptionalInt maxDimension,
      final Optional<JsonObject> rawCrop,
      final Optional<String> zoneKey,
      final double padding,
      final boolean includeBase64InJson) throws IOException {
    final LoadedImageContext context = this.loadImageContext(rawPath);
    final Optional<McpImageRenderer.NormalizedCrop> resolvedCrop =
        this.resolveRequestedCrop(context.document(), rawCrop, zoneKey, padding);
    final McpImageRenderer.RenderedPng rendered = this.imageRenderer.renderPure(
        context.baseImage(),
        new McpImageRenderer.RenderOptions(maxDimension, resolvedCrop));

    final String base64 = Base64.getEncoder().encodeToString(rendered.pngBytes());
    final JsonObject metadata = this.buildImageMetadata(
        context, rendered, true, false,
        includeBase64InJson ? Optional.of(base64) : Optional.empty());
    return new PurePngResult(base64, metadata);
  }

  public PurePngResult getAnnotatedPreviewPng(final JsonObject args) throws IOException {
    final LoadedImageContext context =
        this.loadImageContext(McpZoneParser.optionalString(args, "path"));
    final OptionalInt maxDimension = McpZoneParser.optionalInt(args, "maxDimension")
        .map(OptionalInt::of)
        .orElseGet(OptionalInt::empty);
    final Optional<JsonObject> rawCrop = args.has("crop") && !args.get("crop").isJsonNull()
        ? Optional.of(McpZoneParser.requireObject(args, "crop"))
        : Optional.empty();
    final Optional<String> zoneKey = McpZoneParser.optionalString(args, "zoneKey");
    final double padding = McpZoneParser.optionalDouble(args, "padding")
        .orElse(McpImageRenderer.DEFAULT_ZONE_PADDING);
    final boolean showLabels = McpZoneParser.optionalBoolean(args, "showLabels").orElse(true);
    final boolean showVertexIndices =
        McpZoneParser.optionalBoolean(args, "showVertexIndices").orElse(false);
    final boolean showCoordinateGrid =
        McpZoneParser.optionalBoolean(args, "showCoordinateGrid").orElse(false);
    final boolean showHidden = McpZoneParser.optionalBoolean(args, "showHidden").orElse(true);
    final Optional<String> highlightZoneKey =
        McpZoneParser.optionalString(args, "highlightZoneKey").or(() -> zoneKey);
    final boolean includeBase64InJson =
        McpZoneParser.optionalBoolean(args, "includeBase64InJson").orElse(false);

    if (highlightZoneKey.isPresent()) {
      this.requireEntry(context.document(), highlightZoneKey.get());
    }

    final Optional<McpImageRenderer.NormalizedCrop> resolvedCrop =
        this.resolveRequestedCrop(context.document(), rawCrop, zoneKey, padding);
    final McpImageRenderer.RenderedPng rendered = this.imageRenderer.renderAnnotatedPreview(
        context.baseImage(),
        context.document(),
        new McpImageRenderer.RenderOptions(maxDimension, resolvedCrop),
        new McpImageRenderer.PreviewOptions(
            showLabels, showVertexIndices, showCoordinateGrid, showHidden, highlightZoneKey));

    final String base64 = Base64.getEncoder().encodeToString(rendered.pngBytes());
    final JsonObject metadata = this.buildImageMetadata(
        context, rendered, false, true,
        includeBase64InJson ? Optional.of(base64) : Optional.empty());
    metadata.addProperty("zoneCount", context.document().entries().size());
    metadata.addProperty("showLabels", showLabels);
    metadata.addProperty("showVertexIndices", showVertexIndices);
    metadata.addProperty("showCoordinateGrid", showCoordinateGrid);
    metadata.addProperty("showHidden", showHidden);
    this.addOptionalString(metadata, "highlightZoneKey", highlightZoneKey);
    if (rendered.coordinateGridStep().isPresent()) {
      metadata.addProperty("coordinateGridStep", rendered.coordinateGridStep().getAsDouble());
    }
    return new PurePngResult(base64, metadata);
  }

  public JsonObject getZones(final Optional<String> rawPath) throws IOException {
    final Path target = rawPath.map(this::resolvePath).orElseGet(this::requireFocusedPath);
    final Optional<OpenSessionSummary> openSummary = this.host.sessionSummary(target);
    if (openSummary.isPresent()) {
      return this.buildOpenZonesJson(openSummary.get());
    }
    return this.buildDiskZonesJson(target);
  }

  public JsonObject getAnnotationsJson(final Optional<String> rawPath) throws IOException {
    final Path target = rawPath.map(this::resolvePath).orElseGet(this::requireFocusedPath);
    final Optional<OpenSessionSummary> openSummary = this.host.sessionSummary(target);
    final String prettyJson;
    final Path resolvedPath;
    if (openSummary.isPresent()) {
      resolvedPath = openSummary.get().path();
      prettyJson = this.host.readSession(
          resolvedPath,
          session -> this.jsonCodec.encodePretty(session.document()));
    } else {
      resolvedPath = target;
      final AnnotationDocument document = this.readDocumentFromDisk(target);
      prettyJson = this.jsonCodec.encodePretty(document);
    }
    final JsonObject result = new JsonObject();
    result.addProperty("path", resolvedPath.toString());
    result.addProperty("json", prettyJson);
    return result;
  }

  public JsonObject addZone(final JsonObject args) throws IOException {
    final Path target = this.resolveTargetOpenImage(McpZoneParser.optionalString(args, "path"));
    final boolean select = McpZoneParser.optionalBoolean(args, "select").orElse(true);

    return this.host.mutateSession(target, "Zone added via MCP", session -> {
      final AnnotationEntry entry = McpZoneParser.parseNewZone(
          args, session.document(), session.lastClassId());
      session.recordUndoCheckpoint();
      session.document().add(entry);
      session.rememberClassId(entry.id());
      if (select && entry.visible()) {
        session.selectAnnotation(entry.key());
      }
      session.markDirty();

      final int index = session.document().entries().size() - 1;
      final boolean isSelected =
          session.selectedAnnotation().map(entry.key()::equals).orElse(false);
      final JsonObject result = new JsonObject();
      result.addProperty("path", session.filePath().toString());
      result.addProperty("zoneCount", session.document().entries().size());
      result.add("zone", McpZoneParser.toZoneJson(
          entry, index, isSelected, session.baseImage().getWidth(),
          session.baseImage().getHeight()));
      return result;
    });
  }

  public JsonObject updateZone(final JsonObject args) throws IOException {
    final Path target = this.resolveTargetOpenImage(McpZoneParser.optionalString(args, "path"));
    final String zoneKey = McpZoneParser.requireString(args, "zoneKey");

    return this.host.mutateSession(target, "Zone updated via MCP", session -> {
      final AnnotationDocument document = session.document();
      final AnnotationEntry current = this.requireEntry(document, zoneKey);

      final Optional<String> newClassName = McpZoneParser.optionalClassName(args)
          .map(ClassNames::normalize);
      final Optional<AnnotationType> newType = McpZoneParser.optionalString(args, "type")
          .map(McpZoneParser::parseType);
      final Optional<JsonObject> newCoordsJson =
          args.has("coords") && !args.get("coords").isJsonNull()
              ? Optional.of(McpZoneParser.requireObject(args, "coords"))
              : Optional.empty();
      final Optional<String> newFillColor = McpZoneParser.optionalString(args, "fillColor")
          .map(ClassNames::normalizeColor);
      final Optional<Boolean> newLocked = McpZoneParser.optionalBoolean(args, "locked")
          .or(() -> McpZoneParser.optionalBoolean(args, "lock"));
      final Optional<Boolean> newVisible = McpZoneParser.optionalBoolean(args, "visible");

      if (newType.isPresent() && !newType.get().equals(current.type()) && newCoordsJson.isEmpty()) {
        throw new IllegalArgumentException(
            "coords is required when changing zone type from "
                + current.type().jsonName() + " to " + newType.get().jsonName());
      }

      final AnnotationType effectiveType = newType.orElse(current.type());
      final Optional<AnnotationCoords> parsedCoords = newCoordsJson
          .map(coordsJson -> McpZoneParser.parseCoords(effectiveType, coordsJson));

      final boolean editsLockedFields = newClassName.isPresent()
          || newType.isPresent()
          || parsedCoords.isPresent()
          || newFillColor.isPresent();
      final boolean unlocking = newLocked.map(locked -> !locked).orElse(false);
      if (current.locked() && editsLockedFields && !unlocking) {
        throw new IllegalStateException(
            "Annotation is locked: " + current.id()
                + " (unlock first or pass locked=false)");
      }

      session.recordUndoCheckpoint();
      if (unlocking) {
        document.setLocked(zoneKey, false);
      }
      if (newClassName.isPresent()) {
        document.rename(zoneKey, newClassName.get());
        session.rememberClassId(newClassName.get());
      }
      if (parsedCoords.isPresent()) {
        if (effectiveType != current.type()) {
          document.updateAnnotation(zoneKey, effectiveType, parsedCoords.get());
        } else {
          document.updateCoords(zoneKey, parsedCoords.get());
        }
      }
      if (newFillColor.isPresent()) {
        document.updateFillColor(zoneKey, newFillColor.get());
      }
      if (newVisible.isPresent()) {
        document.setVisible(zoneKey, newVisible.get());
        if (!newVisible.get() && session.selectedAnnotation().map(zoneKey::equals).orElse(false)) {
          session.clearSelection();
        }
      }
      if (newLocked.isPresent() && newLocked.get()) {
        document.setLocked(zoneKey, true);
        if (session.selectedAnnotation().map(zoneKey::equals).orElse(false)) {
          session.clearVertexSelection();
        }
      }
      session.markDirty();

      final AnnotationEntry updated = this.requireEntry(document, zoneKey);
      final int index = this.indexOfKey(document, zoneKey);
      final boolean selected = session.selectedAnnotation().map(zoneKey::equals).orElse(false);
      final JsonObject result = new JsonObject();
      result.addProperty("path", session.filePath().toString());
      result.add("zone", McpZoneParser.toZoneJson(
          updated, index, selected, session.baseImage().getWidth(),
          session.baseImage().getHeight()));
      return result;
    });
  }

  public JsonObject deleteZone(
      final String zoneKey,
      final boolean force,
      final Optional<String> rawPath) throws IOException {
    final Path target = this.resolveTargetOpenImage(rawPath);
    return this.host.mutateSession(target, "Zone deleted via MCP", session -> {
      final AnnotationEntry entry = this.requireEntry(session.document(), zoneKey);
      if (entry.locked() && !force) {
        throw new IllegalStateException(
            "Annotation is locked: " + entry.id() + " (unlock first or pass force=true)");
      }
      session.recordUndoCheckpoint();
      session.document().remove(zoneKey);
      if (session.selectedAnnotation().map(zoneKey::equals).orElse(false)) {
        session.clearSelection();
      }
      session.markDirty();

      final JsonObject result = new JsonObject();
      result.addProperty("path", session.filePath().toString());
      result.addProperty("deletedZoneKey", zoneKey);
      result.addProperty("deletedClassName", entry.id());
      result.addProperty("zoneCount", session.document().entries().size());
      return result;
    });
  }

  public JsonObject replaceZones(
      final JsonArray zonesArray,
      final boolean preserveLocked,
      final Optional<String> rawPath) throws IOException {
    final Path target = this.resolveTargetOpenImage(rawPath);
    return this.host.mutateSession(target, "Zones replaced via MCP", session -> {
      final AnnotationDocument staging = new AnnotationDocument();
      if (preserveLocked) {
        session.document().entries().stream()
            .filter(AnnotationEntry::locked)
            .forEach(staging::add);
      }

      Optional<String> lastClass = session.lastClassId();
      final List<AnnotationEntry> parsedNew = new ArrayList<>(zonesArray.size());
      for (int i = 0; i < zonesArray.size(); i++) {
        final JsonElement element = zonesArray.get(i);
        if (element == null || !element.isJsonObject()) {
          throw new IllegalArgumentException("zones[" + i + "] must be an object");
        }
        final AnnotationEntry created = McpZoneParser.parseNewZone(
            element.getAsJsonObject(), staging, lastClass);
        staging.add(created);
        parsedNew.add(created);
        lastClass = Optional.of(created.id());
      }

      session.recordUndoCheckpoint();
      session.document().replaceAll(staging.entries());
      session.clearSelection();
      if (!parsedNew.isEmpty()) {
        session.rememberClassId(parsedNew.getLast().id());
      }
      session.markDirty();

      final JsonObject result = new JsonObject();
      result.addProperty("path", session.filePath().toString());
      result.addProperty("zoneCount", session.document().entries().size());
      result.add("zones", this.toZonesArray(
          session.document(),
          session.selectedAnnotation(),
          session.baseImage().getWidth(),
          session.baseImage().getHeight()));
      return result;
    });
  }

  public JsonObject renameClass(
      final String rawOldClassName,
      final String rawNewClassName,
      final String scope,
      final boolean includeLocked,
      final Optional<String> rawPath) throws IOException {
    final String oldClass = ClassNames.normalize(rawOldClassName);
    final String newClass = ClassNames.normalize(rawNewClassName);
    final String normalizedScope = scope.strip().toLowerCase(Locale.ROOT);
    final List<Path> targets = switch (normalizedScope) {
      case "image", "focused" -> List.of(this.resolveTargetOpenImage(rawPath));
      case "open" -> this.host.openImagePaths();
      default -> throw new IllegalArgumentException(
          "Unknown scope: " + scope + " (expected 'image' or 'open')");
    };

    int updatedZones = 0;
    int skippedLocked = 0;
    final List<Path> modifiedImages = new ArrayList<>();

    for (final Path target : targets) {
      final RenameOutcome outcome = this.host.mutateSession(
          target,
          "Renamed class " + oldClass + " -> " + newClass,
          session -> this.renameClassInSession(session, oldClass, newClass, includeLocked));
      updatedZones += outcome.updatedCount();
      skippedLocked += outcome.skippedLockedCount();
      if (outcome.updatedCount() > 0) {
        modifiedImages.add(target);
      }
    }

    final JsonObject result = new JsonObject();
    result.addProperty("oldClassName", oldClass);
    result.addProperty("newClassName", newClass);
    result.addProperty("scope", normalizedScope);
    result.addProperty("updatedZonesCount", updatedZones);
    result.addProperty("skippedLockedCount", skippedLocked);
    result.add("modifiedImages", this.toPathStringArray(modifiedImages));
    return result;
  }

  public JsonObject selectZone(
      final Optional<String> zoneKey,
      final Optional<Integer> vertexIndex,
      final Optional<String> rawPath) throws IOException {
    final Path target = this.resolveTargetOpenImage(rawPath);
    return this.host.mutateSession(target, "Selection updated via MCP", session -> {
      if (zoneKey.isEmpty()) {
        session.clearSelection();
      } else {
        final AnnotationEntry entry = this.requireEntry(session.document(), zoneKey.get());
        if (!entry.visible()) {
          throw new IllegalStateException("Cannot select hidden zone: " + entry.id());
        }
        session.selectAnnotation(entry.key());
        if (vertexIndex.isPresent()) {
          final int handleCount = AnnotationSelectionEditor.handlePositions(entry).size();
          final int idx = vertexIndex.get();
          if (idx < 0 || idx >= handleCount) {
            throw new IllegalArgumentException(
                "vertexIndex out of bounds: " + idx + " (handles: " + handleCount + ")");
          }
          session.selectVertex(idx);
        }
      }
      final JsonObject result = new JsonObject();
      result.addProperty("path", session.filePath().toString());
      this.addOptionalString(result, "selectedZoneKey", session.selectedAnnotation());
      if (session.selectedVertexIndex().isPresent()) {
        result.addProperty("selectedVertexIndex", session.selectedVertexIndex().getAsInt());
      } else {
        result.add("selectedVertexIndex", JsonNull.INSTANCE);
      }
      return result;
    });
  }

  public JsonObject translateZone(
      final String zoneKey,
      final double dx,
      final double dy,
      final Optional<String> rawPath) throws IOException {
    if (!Double.isFinite(dx) || !Double.isFinite(dy)) {
      throw new IllegalArgumentException("dx and dy must be finite numbers");
    }
    final Path target = this.resolveTargetOpenImage(rawPath);
    return this.host.mutateSession(target, "Zone moved via MCP", session -> {
      final AnnotationEntry entry = this.requireUnlockedEntry(session.document(), zoneKey);
      final AnnotationCoords moved =
          AnnotationSelectionEditor.translate(entry.coords(), entry.type(), dx, dy);
      session.recordUndoCheckpoint();
      session.document().updateCoords(zoneKey, moved);
      session.markDirty();
      return this.zoneMutationResult(session, zoneKey);
    });
  }

  public JsonObject rotateZone(
      final String zoneKey,
      final double angleDegrees,
      final Optional<String> rawPath) throws IOException {
    if (!Double.isFinite(angleDegrees)) {
      throw new IllegalArgumentException("angleDegrees must be finite");
    }
    final Path target = this.resolveTargetOpenImage(rawPath);
    return this.host.mutateSession(target, "Zone rotated via MCP", session -> {
      final AnnotationEntry entry = this.requireUnlockedEntry(session.document(), zoneKey);
      final ShapeTransformResult rotated = AnnotationSelectionEditor.tryRotate(
              entry.type(),
              entry.coords(),
              Math.toRadians(angleDegrees),
              session.baseImage().getWidth(),
              session.baseImage().getHeight())
          .orElseThrow(() -> new IllegalArgumentException("Rotated shape is degenerate"));
      session.recordUndoCheckpoint();
      if (rotated.type() == entry.type()) {
        session.document().updateCoords(zoneKey, rotated.coords());
      } else {
        session.document().updateAnnotation(zoneKey, rotated.type(), rotated.coords());
      }
      session.markDirty();
      return this.zoneMutationResult(session, zoneKey);
    });
  }

  public JsonObject editZoneVertex(
      final String zoneKey,
      final String action,
      final Optional<Integer> vertexIndex,
      final Optional<Double> xOpt,
      final Optional<Double> yOpt,
      final Optional<String> rawPath) throws IOException {
    final Path target = this.resolveTargetOpenImage(rawPath);
    final String normalizedAction = action.strip().toLowerCase(Locale.ROOT);

    return this.host.mutateSession(target, "Vertex edited via MCP", session -> {
      final AnnotationEntry entry = this.requireUnlockedEntry(session.document(), zoneKey);
      switch (normalizedAction) {
        case "move" -> this.moveVertexInSession(session, entry, vertexIndex, xOpt, yOpt);
        case "add" -> this.addVertexInSession(session, entry, vertexIndex, xOpt, yOpt);
        case "remove" -> this.removeVertexInSession(session, entry, vertexIndex);
        default -> throw new IllegalArgumentException(
            "Unknown vertex action: " + action + " (expected 'move', 'add', or 'remove')");
      }
      return this.zoneMutationResult(session, zoneKey);
    });
  }

  public JsonObject createGroup(
      final List<String> memberKeys,
      final Optional<String> className,
      final Optional<String> rawPath) throws IOException {
    final Path target = this.resolveTargetOpenImage(rawPath);
    return this.host.mutateSession(target, "Group created via MCP", session -> {
      session.recordUndoCheckpoint();
      final AnnotationGroup created = session.document().createGroup(memberKeys, className);
      session.rememberClassId(created.id());
      session.markDirty();

      final JsonObject result = new JsonObject();
      result.addProperty("path", session.filePath().toString());
      result.addProperty("groupCount", session.document().groups().size());
      result.add("group", this.toGroupJson(
          session.document(),
          created,
          session.baseImage().getWidth(),
          session.baseImage().getHeight()));
      return result;
    });
  }

  public JsonObject renameGroup(
      final String groupKey,
      final String newClassName,
      final Optional<String> rawPath) throws IOException {
    final Path target = this.resolveTargetOpenImage(rawPath);
    final String normalized = ClassNames.normalize(newClassName);
    return this.host.mutateSession(target, "Group renamed via MCP", session -> {
      session.document().findGroupByKey(groupKey)
          .orElseThrow(() -> new IllegalArgumentException("Unknown group key: " + groupKey));
      session.recordUndoCheckpoint();
      session.document().renameGroup(groupKey, normalized);
      session.rememberClassId(normalized);
      session.markDirty();

      final AnnotationGroup updated = session.document().findGroupByKey(groupKey).orElseThrow();
      final JsonObject result = new JsonObject();
      result.addProperty("path", session.filePath().toString());
      result.add("group", this.toGroupJson(
          session.document(),
          updated,
          session.baseImage().getWidth(),
          session.baseImage().getHeight()));
      return result;
    });
  }

  public JsonObject deleteGroup(
      final String groupKey,
      final Optional<String> rawPath) throws IOException {
    final Path target = this.resolveTargetOpenImage(rawPath);
    return this.host.mutateSession(target, "Group dissolved via MCP", session -> {
      final AnnotationGroup existing = session.document().findGroupByKey(groupKey)
          .orElseThrow(() -> new IllegalArgumentException("Unknown group key: " + groupKey));
      session.recordUndoCheckpoint();
      session.document().removeGroup(groupKey);
      session.markDirty();

      final JsonObject result = new JsonObject();
      result.addProperty("path", session.filePath().toString());
      result.addProperty("deletedGroupKey", groupKey);
      result.addProperty("deletedClassName", existing.id());
      result.addProperty("groupCount", session.document().groups().size());
      return result;
    });
  }

  public JsonObject reorderZone(
      final String zoneKey,
      final String action,
      final Optional<Integer> targetIndex,
      final Optional<String> rawPath) throws IOException {
    final Path target = this.resolveTargetOpenImage(rawPath);
    final String normalizedAction = action.strip().toLowerCase(Locale.ROOT);

    return this.host.mutateSession(target, "Layer order updated via MCP", session -> {
      final AnnotationDocument document = session.document();
      this.requireEntry(document, zoneKey);
      session.recordUndoCheckpoint();
      switch (normalizedAction) {
        case "up" -> document.moveUp(zoneKey);
        case "down" -> document.moveDown(zoneKey);
        case "to_index" -> document.moveToIndex(
            zoneKey,
            targetIndex.orElseThrow(() ->
                new IllegalArgumentException("targetIndex is required when action='to_index'")));
        default -> throw new IllegalArgumentException(
            "Unknown reorder action: " + action + " (expected 'up', 'down', or 'to_index')");
      }
      session.markDirty();

      final JsonObject result = new JsonObject();
      result.addProperty("path", session.filePath().toString());
      result.add("zones", this.toZonesArray(
          document,
          session.selectedAnnotation(),
          session.baseImage().getWidth(),
          session.baseImage().getHeight()));
      return result;
    });
  }

  public JsonObject magicWandSelect(final JsonObject args) throws IOException {
    final Path target = this.resolveTargetOpenImage(McpZoneParser.optionalString(args, "path"));
    final double rawX = McpZoneParser.requireDouble(args, "x");
    final double rawY = McpZoneParser.requireDouble(args, "y");
    final String coordinateSpace = McpZoneParser.optionalString(args, "coordinateSpace")
        .orElse("normalized")
        .toLowerCase(Locale.ROOT);
    final MagicWandMode mode = switch (McpZoneParser.optionalString(args, "mode")
        .orElse("color")
        .toLowerCase(Locale.ROOT)) {
      case "color" -> MagicWandMode.COLOR;
      case "luminance" -> MagicWandMode.LUMINANCE;
      default -> throw new IllegalArgumentException("mode must be 'color' or 'luminance'");
    };
    final double tolerance = McpZoneParser.optionalDouble(args, "tolerance").orElse(0.3);
    final double smoothness = McpZoneParser.optionalDouble(args, "smoothness").orElse(0.35);
    final boolean createZone = McpZoneParser.optionalBoolean(args, "createZone").orElse(true);

    final BufferedImage baseImage = this.host.readSession(target, EditorSession::baseImage);
    final int seedX = this.toSeedPixel(rawX, baseImage.getWidth(), coordinateSpace, "x");
    final int seedY = this.toSeedPixel(rawY, baseImage.getHeight(), coordinateSpace, "y");
    final MagicWandSettings settings = new MagicWandSettings(tolerance, mode, smoothness, false);

    final Optional<List<NormPoint>> polygon =
        MagicWandSelector.selectPolygon(baseImage, seedX, seedY, settings);
    if (polygon.isEmpty()) {
      final JsonObject notFound = new JsonObject();
      notFound.addProperty("found", false);
      notFound.addProperty("path", target.toString());
      notFound.addProperty("seedPixelX", seedX);
      notFound.addProperty("seedPixelY", seedY);
      notFound.addProperty("message",
          "No region found — increase tolerance or try another seed point");
      return notFound;
    }

    if (!createZone) {
      final JsonObject preview = new JsonObject();
      preview.addProperty("found", true);
      preview.addProperty("created", false);
      preview.addProperty("path", target.toString());
      preview.addProperty("seedPixelX", seedX);
      preview.addProperty("seedPixelY", seedY);
      preview.addProperty("pointCount", polygon.get().size());
      preview.add("coords", McpZoneParser.toCoordsJson(
          AnnotationType.POLYGON, AnnotationCoords.polygon(polygon.get())));
      return preview;
    }

    final Optional<String> className = McpZoneParser.optionalClassName(args)
        .map(ClassNames::normalize);
    final Optional<String> fillColor = McpZoneParser.optionalString(args, "fillColor")
        .map(ClassNames::normalizeColor);

    return this.host.mutateSession(target, "Magic wand zone created via MCP", session -> {
      final String resolvedClass = className.orElseGet(() ->
          ClassNameSuggester.suggest(session.document(), session.lastClassId()));
      final String resolvedColor = fillColor.orElseGet(session.document()::nextFillColor);
      session.recordUndoCheckpoint();
      final AnnotationEntry created = session.document().create(
          resolvedClass,
          AnnotationType.POLYGON,
          resolvedColor,
          AnnotationCoords.polygon(polygon.get()));
      session.rememberClassId(created.id());
      session.selectAnnotation(created.key());
      session.markDirty();

      final JsonObject result = new JsonObject();
      result.addProperty("found", true);
      result.addProperty("created", true);
      result.addProperty("path", session.filePath().toString());
      result.addProperty("seedPixelX", seedX);
      result.addProperty("seedPixelY", seedY);
      result.add("zone", McpZoneParser.toZoneJson(
          created,
          session.document().entries().size() - 1,
          true,
          session.baseImage().getWidth(),
          session.baseImage().getHeight()));
      return result;
    });
  }

  public JsonObject undo(final Optional<String> rawPath) {
    final Path target = this.resolveTargetOpenImage(rawPath);
    final boolean applied = this.host.undo(target);
    return this.historyActionResult(target, "undo", applied);
  }

  public JsonObject redo(final Optional<String> rawPath) {
    final Path target = this.resolveTargetOpenImage(rawPath);
    final boolean applied = this.host.redo(target);
    return this.historyActionResult(target, "redo", applied);
  }

  public JsonObject setViewOptions(
      final Optional<Double> zoom,
      final Optional<String> zoomAction,
      final Optional<Boolean> gridVisible,
      final Optional<Boolean> classNamesVisible,
      final Optional<String> rawPath) {
    final Path target = this.resolveTargetOpenImage(rawPath);
    final CanvasViewState updated = this.host.updateViewOptions(
        target,
        zoom.orElse(null),
        zoomAction.orElse(null),
        gridVisible.orElse(null),
        classNamesVisible.orElse(null));
    final JsonObject result = new JsonObject();
    result.addProperty("path", target.toString());
    result.add("view", this.toViewStateJson(updated));
    return result;
  }

  public JsonObject setActiveTool(
      final Optional<String> toolId,
      final boolean cancelDrawing,
      final Optional<String> rawPath) {
    final Path target = this.resolveTargetOpenImage(rawPath);
    final String active = this.host.activateTool(target, toolId.orElse(null), cancelDrawing);
    final JsonObject result = new JsonObject();
    result.addProperty("path", target.toString());
    result.addProperty("activeToolId", active);
    result.add("view", this.toViewStateJson(this.host.viewState(target)));
    return result;
  }

  public JsonObject exportDataset(
      final String rawFormat,
      final String rawDestinationFolder,
      final Optional<List<String>> rawPaths,
      final int firstClassId) throws IOException {
    final String format = rawFormat.strip().toLowerCase(Locale.ROOT);
    final Path destination = this.resolvePath(rawDestinationFolder);
    final List<Path> candidates = this.resolveBatchImagePaths(rawPaths);
    if (candidates.isEmpty()) {
      throw new IllegalArgumentException(
          "No candidate images found to export (select images, open a folder, or pass paths)");
    }

    final Map<Path, EditorSession> openSnapshots = this.host.snapshotOpenSessions();
    final Function<Path, Optional<EditorSession>> resolver =
        path -> Optional.ofNullable(openSnapshots.get(path.toAbsolutePath().normalize()))
            .or(() -> Optional.ofNullable(openSnapshots.get(path)));
    final AtomicReference<Map<String, Integer>> detectedClasses = new AtomicReference<>();

    final AnnotatedImagesExporter exporter = switch (format) {
      case "yolo_bounding" -> new BoundingYoloImageExporter(
          firstClassId,
          classIds -> {
            detectedClasses.set(Map.copyOf(classIds));
            return true;
          },
          resolver);
      case "yolo_obb" -> new ObbYoloImageExporter(
          firstClassId,
          classIds -> {
            detectedClasses.set(Map.copyOf(classIds));
            return true;
          },
          resolver);
      case "yolo_segment" -> new SegmentYoloImageExporter(
          firstClassId,
          classIds -> {
            detectedClasses.set(Map.copyOf(classIds));
            return true;
          },
          resolver);
      case "json" -> new AnnotationJsonImageExporter(resolver);
      default -> throw new IllegalArgumentException(
          "Unknown export format: " + rawFormat
              + " (expected yolo_bounding, yolo_obb, yolo_segment, or json)");
    };

    final Optional<SplitSummary> summary =
        exporter.exportWithSummary(candidates, destination, ignored -> {
        });
    this.host.setStatusText("Exported " + exporter.title() + " via MCP");

    final JsonObject result = new JsonObject();
    result.addProperty("format", format);
    result.addProperty("exporterTitle", exporter.title());
    result.addProperty("destinationFolder", destination.toString());
    result.addProperty("scannedImageCount", candidates.size());
    summary.ifPresent(split -> {
      result.addProperty("trainImageCount", split.trainImageCount());
      result.addProperty("validationImageCount", split.validationImageCount());
      result.addProperty("validationGroupCount", split.validationGroupCount());
      result.addProperty("validationTarget", split.validationTarget());
      result.addProperty("splitSummary", split.description());
    });
    if (detectedClasses.get() != null) {
      final JsonObject classMap = new JsonObject();
      detectedClasses.get().entrySet().stream()
          .sorted(Map.Entry.comparingByValue())
          .forEach(entry -> classMap.addProperty(entry.getKey(), entry.getValue()));
      result.add("detectedClassIds", classMap);
    }
    return result;
  }

  public JsonObject getSettings() {
    final SettingsSnapshot snapshot = this.host.settings();
    final JsonObject result = new JsonObject();
    result.addProperty("appTitle", this.host.appTitle());
    result.addProperty("appVersion", this.host.appVersion());
    result.addProperty("appAuthor", this.host.appAuthor());
    result.addProperty("headless", this.host.isHeadless());

    final JsonObject current = new JsonObject();
    current.addProperty("name", snapshot.currentName());
    current.addProperty("className", snapshot.currentClassName());
    result.add("currentLookAndFeel", current);

    final JsonArray available = new JsonArray();
    for (final LookAndFeelEntry entry : snapshot.availableLookAndFeels()) {
      final JsonObject item = new JsonObject();
      item.addProperty("name", entry.name());
      item.addProperty("className", entry.className());
      available.add(item);
    }
    result.add("availableLookAndFeels", available);
    return result;
  }

  public JsonObject setLookAndFeel(final String nameOrClassName) {
    final LookAndFeelEntry applied = this.host.setLookAndFeel(nameOrClassName);
    final JsonObject result = new JsonObject();
    result.addProperty("name", applied.name());
    result.addProperty("className", applied.className());
    return result;
  }

  private void moveVertexInSession(
      final EditorSession session,
      final AnnotationEntry entry,
      final Optional<Integer> vertexIndexOpt,
      final Optional<Double> xOpt,
      final Optional<Double> yOpt) {
    final int vertexIndex = vertexIndexOpt
        .orElseThrow(
            () -> new IllegalArgumentException("vertexIndex is required for action='move'"));
    final double x = McpZoneParser.requireNormalizedCoord(
        xOpt.orElseThrow(() -> new IllegalArgumentException("x is required for action='move'")),
        "x");
    final double y = McpZoneParser.requireNormalizedCoord(
        yOpt.orElseThrow(() -> new IllegalArgumentException("y is required for action='move'")),
        "y");

    AnnotationCoords moved = AnnotationSelectionEditor.tryMoveVertex(
            entry.type(), entry.coords(), vertexIndex, x, y)
        .orElseThrow(() -> new IllegalArgumentException(
            "Unable to move vertex " + vertexIndex + " to (" + x + ", " + y + ")"));
    int selectedVertex = vertexIndex;
    if (entry.type() == AnnotationType.OBB) {
      final AnnotationSelectionEditor.NormalizedObb normalized =
          AnnotationSelectionEditor.normalizeObbPreservingVertexIndex(moved, vertexIndex)
              .orElseThrow(() -> new IllegalArgumentException("OBB corners became degenerate"));
      moved = normalized.coords();
      selectedVertex = normalized.mappedVertexIndex();
    }
    session.recordUndoCheckpoint();
    session.document().updateCoords(entry.key(), moved);
    session.selectAnnotation(entry.key());
    session.selectVertex(selectedVertex);
    session.markDirty();
  }

  private void addVertexInSession(
      final EditorSession session,
      final AnnotationEntry entry,
      final Optional<Integer> vertexIndexOpt,
      final Optional<Double> xOpt,
      final Optional<Double> yOpt) {
    if (!AnnotationSelectionEditor.supportsMutableVertices(entry.type())) {
      throw new IllegalArgumentException(
          "Shape type '" + entry.type().jsonName() + "' does not support adding vertices");
    }
    final AnnotationSelectionEditor.VertexInsertion insertion;
    if (xOpt.isPresent() && yOpt.isPresent()) {
      final double x = McpZoneParser.requireNormalizedCoord(xOpt.get(), "x");
      final double y = McpZoneParser.requireNormalizedCoord(yOpt.get(), "y");
      final int insertIndex = vertexIndexOpt.orElseGet(() -> this.resolveNearestInsertionIndex(
          entry,
          x,
          y,
          session.baseImage().getWidth(),
          session.baseImage().getHeight()));
      insertion = new AnnotationSelectionEditor.VertexInsertion(insertIndex, NormPoint.of(x, y));
    } else if (vertexIndexOpt.isPresent()) {
      insertion = AnnotationSelectionEditor.vertexInsertionAfter(entry, vertexIndexOpt.get())
          .orElseThrow(() -> new IllegalArgumentException(
              "Cannot insert vertex after index " + vertexIndexOpt.get()));
    } else {
      throw new IllegalArgumentException(
          "Provide (x, y) or vertexIndex for action='add'");
    }

    final ShapeTransformResult result = AnnotationSelectionEditor.insertVertex(entry, insertion)
        .orElseThrow(() -> new IllegalArgumentException("Unable to insert vertex"));
    session.recordUndoCheckpoint();
    if (result.type() == entry.type()) {
      session.document().updateCoords(entry.key(), result.coords());
    } else {
      session.document().updateAnnotation(entry.key(), result.type(), result.coords());
    }
    session.selectAnnotation(entry.key());
    session.selectVertex(insertion.vertexIndex());
    session.markDirty();
  }

  private int resolveNearestInsertionIndex(
      final AnnotationEntry entry,
      final double normX,
      final double normY,
      final int imageWidth,
      final int imageHeight) {
    return switch (entry.type()) {
      case POLYGON -> this.nearestEdgeInsertionIndex(
          entry.coords().points(), normX, normY, imageWidth, imageHeight);
      case OBB -> this.nearestEdgeInsertionIndex(
          entry.coords().corners(), normX, normY, imageWidth, imageHeight);
      case POSE2D -> 4 + entry.coords().points().size();
      case RECTANGLE -> throw new IllegalArgumentException(
          "Shape type 'rectangle' does not support adding vertices");
    };
  }

  private int nearestEdgeInsertionIndex(
      final List<NormPoint> vertices,
      final double normX,
      final double normY,
      final int imageWidth,
      final int imageHeight) {
    if (vertices.size() < 2) {
      return vertices.size();
    }
    int bestIndex = vertices.size();
    double bestDistance = Double.POSITIVE_INFINITY;
    for (int i = 0; i < vertices.size(); i++) {
      final NormPoint start = vertices.get(i);
      final NormPoint end = vertices.get((i + 1) % vertices.size());
      final double distance = Geometry.projectToSegmentInImage(
          start, end, normX, normY, imageWidth, imageHeight).distancePixels();
      if (distance < bestDistance) {
        bestDistance = distance;
        bestIndex = i + 1;
      }
    }
    return bestIndex;
  }

  private void removeVertexInSession(
      final EditorSession session,
      final AnnotationEntry entry,
      final Optional<Integer> vertexIndexOpt) {
    final int vertexIndex = vertexIndexOpt
        .orElseThrow(() -> new IllegalArgumentException(
            "vertexIndex is required for action='remove'"));
    if (!AnnotationSelectionEditor.canRemoveVertex(entry, vertexIndex)) {
      throw new IllegalArgumentException(
          "Cannot remove vertex " + vertexIndex + " (invalid index or minimum vertices required)");
    }
    final ShapeTransformResult result = AnnotationSelectionEditor.removeVertex(entry, vertexIndex)
        .orElseThrow(() -> new IllegalArgumentException("Unable to remove vertex " + vertexIndex));
    session.recordUndoCheckpoint();
    if (result.type() == entry.type()) {
      session.document().updateCoords(entry.key(), result.coords());
    } else {
      session.document().updateAnnotation(entry.key(), result.type(), result.coords());
    }
    session.selectAnnotation(entry.key());
    session.clearVertexSelection();
    session.markDirty();
  }

  private RenameOutcome renameClassInSession(
      final EditorSession session,
      final String oldClass,
      final String newClass,
      final boolean includeLocked) {
    final AnnotationDocument document = session.document();
    final List<AnnotationEntry> matches = document.entries().stream()
        .filter(entry -> ClassNames.matchesIgnoreCase(entry.id(), oldClass))
        .filter(entry -> !entry.id().equals(newClass))
        .toList();
    if (matches.isEmpty()) {
      return new RenameOutcome(0, 0);
    }

    int skippedLocked = 0;
    final List<AnnotationEntry> editable = new ArrayList<>();
    for (final AnnotationEntry entry : matches) {
      if (entry.locked() && !includeLocked) {
        skippedLocked++;
      } else {
        editable.add(entry);
      }
    }
    if (editable.isEmpty()) {
      return new RenameOutcome(0, skippedLocked);
    }

    session.recordUndoCheckpoint();
    for (final AnnotationEntry entry : editable) {
      final boolean wasLocked = entry.locked();
      if (wasLocked) {
        document.setLocked(entry.key(), false);
      }
      document.rename(entry.key(), newClass);
      if (wasLocked) {
        document.setLocked(entry.key(), true);
      }
    }
    session.rememberClassId(newClass);
    session.markDirty();
    return new RenameOutcome(editable.size(), skippedLocked);
  }

  private JsonObject buildOpenZonesJson(final OpenSessionSummary summary) throws IOException {
    return this.host.readSession(summary.path(), session -> {
      final JsonObject result = new JsonObject();
      result.addProperty("path", session.filePath().toString());
      result.addProperty("fileName", session.filePath().getFileName().toString());
      result.addProperty("width", session.baseImage().getWidth());
      result.addProperty("height", session.baseImage().getHeight());
      result.addProperty("openInEditor", true);
      result.addProperty("focused", summary.focused());
      result.addProperty("dirty", session.isDirty());
      result.addProperty("canUndo", session.canUndo());
      result.addProperty("canRedo", session.canRedo());
      this.addOptionalString(result, "selectedZoneKey", session.selectedAnnotation());
      if (session.selectedVertexIndex().isPresent()) {
        result.addProperty("selectedVertexIndex", session.selectedVertexIndex().getAsInt());
      } else {
        result.add("selectedVertexIndex", JsonNull.INSTANCE);
      }
      this.addOptionalString(result, "lastClassId", session.lastClassId());
      result.addProperty("zoneCount", session.document().entries().size());
      result.add("zones", this.toZonesArray(
          session.document(),
          session.selectedAnnotation(),
          session.baseImage().getWidth(),
          session.baseImage().getHeight()));
      result.addProperty("groupCount", session.document().groups().size());
      result.add("groups", this.toGroupsArray(
          session.document(),
          session.baseImage().getWidth(),
          session.baseImage().getHeight()));
      return result;
    });
  }

  private JsonObject buildDiskZonesJson(final Path target) throws IOException {
    final BufferedImage base = this.readPureBaseImageFromDisk(target);
    final AnnotationDocument document = this.readDocumentFromDisk(target);
    final JsonObject result = new JsonObject();
    result.addProperty("path", target.toString());
    result.addProperty("fileName", target.getFileName().toString());
    result.addProperty("width", base.getWidth());
    result.addProperty("height", base.getHeight());
    result.addProperty("openInEditor", false);
    result.addProperty("focused", false);
    result.addProperty("dirty", false);
    result.addProperty("canUndo", false);
    result.addProperty("canRedo", false);
    result.add("selectedZoneKey", JsonNull.INSTANCE);
    result.add("selectedVertexIndex", JsonNull.INSTANCE);
    result.add("lastClassId", JsonNull.INSTANCE);
    result.addProperty("zoneCount", document.entries().size());
    result.add("zones",
        this.toZonesArray(document, Optional.empty(), base.getWidth(), base.getHeight()));
    result.addProperty("groupCount", document.groups().size());
    result.add("groups", this.toGroupsArray(document, base.getWidth(), base.getHeight()));
    return result;
  }

  private JsonObject zoneMutationResult(final EditorSession session, final String zoneKey) {
    final AnnotationEntry updated = this.requireEntry(session.document(), zoneKey);
    final int index = this.indexOfKey(session.document(), zoneKey);
    final boolean selected = session.selectedAnnotation().map(zoneKey::equals).orElse(false);
    final JsonObject result = new JsonObject();
    result.addProperty("path", session.filePath().toString());
    result.add("zone", McpZoneParser.toZoneJson(
        updated, index, selected, session.baseImage().getWidth(), session.baseImage().getHeight()));
    return result;
  }

  private JsonObject historyActionResult(
      final Path target,
      final String action,
      final boolean applied) {
    final JsonObject result = new JsonObject();
    result.addProperty("path", target.toString());
    result.addProperty("action", action);
    result.addProperty("applied", applied);
    this.host.sessionSummary(target)
        .ifPresent(summary -> result.add("session", this.toSessionSummaryJson(summary)));
    return result;
  }

  private JsonArray toZonesArray(
      final AnnotationDocument document,
      final Optional<String> selectedKey,
      final int imageWidth,
      final int imageHeight) {
    final JsonArray array = new JsonArray();
    final List<AnnotationEntry> entries = document.entries();
    for (int i = 0; i < entries.size(); i++) {
      final AnnotationEntry entry = entries.get(i);
      final boolean selected = selectedKey.map(entry.key()::equals).orElse(false);
      final JsonObject zone = McpZoneParser.toZoneJson(entry, i, selected, imageWidth, imageHeight);
      final Optional<AnnotationGroup> group = document.findGroupContaining(entry.key());
      this.addOptionalString(zone, "groupKey", group.map(AnnotationGroup::key));
      zone.addProperty("effectiveClassName", group.map(AnnotationGroup::id).orElseGet(entry::id));
      array.add(zone);
    }
    return array;
  }

  private JsonArray toGroupsArray(
      final AnnotationDocument document,
      final int imageWidth,
      final int imageHeight) {
    final JsonArray array = new JsonArray();
    for (final AnnotationGroup group : document.groups()) {
      array.add(this.toGroupJson(document, group, imageWidth, imageHeight));
    }
    return array;
  }

  private JsonObject toGroupJson(
      final AnnotationDocument document,
      final AnnotationGroup group,
      final int imageWidth,
      final int imageHeight) {
    final JsonObject json = new JsonObject();
    json.addProperty("key", group.key());
    json.addProperty("className", group.id());
    final JsonArray members = new JsonArray();
    group.memberKeys().forEach(members::add);
    json.add("memberKeys", members);
    json.addProperty("memberCount", group.memberKeys().size());
    AnnotationSelectionEditor.groupGeometricCenter(document, group.memberKeys())
        .ifPresentOrElse(
            center -> {
              final JsonObject pt = new JsonObject();
              pt.addProperty("x", center.x());
              pt.addProperty("y", center.y());
              json.add("center", pt);
            },
            () -> json.add("center", JsonNull.INSTANCE));
    final List<McpZoneParser.NormalizedBounds> memberBounds = group.memberKeys().stream()
        .map(document::findByKey)
        .flatMap(Optional::stream)
        .map(McpZoneParser::normalizedBounds)
        .toList();
    if (!memberBounds.isEmpty()) {
      final double minX =
          memberBounds.stream().mapToDouble(McpZoneParser.NormalizedBounds::x).min().orElse(0.0);
      final double minY =
          memberBounds.stream().mapToDouble(McpZoneParser.NormalizedBounds::y).min().orElse(0.0);
      final double maxX = memberBounds.stream()
          .mapToDouble(b -> b.x() + b.width()).max().orElse(0.0);
      final double maxY = memberBounds.stream()
          .mapToDouble(b -> b.y() + b.height()).max().orElse(0.0);
      final JsonObject bounds = new JsonObject();
      bounds.addProperty("x", minX);
      bounds.addProperty("y", minY);
      bounds.addProperty("width", Math.max(0.0, maxX - minX));
      bounds.addProperty("height", Math.max(0.0, maxY - minY));
      json.add("bounds", bounds);
      if (imageWidth > 0 && imageHeight > 0) {
        final JsonObject px = new JsonObject();
        px.addProperty("x", (int) Math.round(minX * imageWidth));
        px.addProperty("y", (int) Math.round(minY * imageHeight));
        px.addProperty("width", (int) Math.round(Math.max(0.0, maxX - minX) * imageWidth));
        px.addProperty("height", (int) Math.round(Math.max(0.0, maxY - minY) * imageHeight));
        json.add("pixelBounds", px);
      }
    }
    return json;
  }

  private JsonObject toSessionSummaryJson(final OpenSessionSummary summary) {
    final JsonObject json = new JsonObject();
    json.addProperty("path", summary.path().toString());
    json.addProperty("fileName", summary.path().getFileName().toString());
    json.addProperty("width", summary.width());
    json.addProperty("height", summary.height());
    json.addProperty("dirty", summary.dirty());
    json.addProperty("focused", summary.focused());
    json.addProperty("annotationCount", summary.annotationCount());
    json.addProperty("canUndo", summary.canUndo());
    json.addProperty("canRedo", summary.canRedo());
    this.addOptionalString(json, "selectedZoneKey", summary.selectedZoneKey());
    if (summary.selectedVertexIndex().isPresent()) {
      json.addProperty("selectedVertexIndex", summary.selectedVertexIndex().getAsInt());
    } else {
      json.add("selectedVertexIndex", JsonNull.INSTANCE);
    }
    this.addOptionalString(json, "lastClassId", summary.lastClassId());
    json.add("view", this.toViewStateJson(summary.view()));
    return json;
  }

  private JsonObject toViewStateJson(final CanvasViewState view) {
    final JsonObject json = new JsonObject();
    json.addProperty("zoom", view.zoom());
    json.addProperty("gridVisible", view.gridVisible());
    json.addProperty("classNamesVisible", view.classNamesVisible());
    json.addProperty("activeToolId", view.activeToolId());
    json.addProperty("hasDraft", view.hasDraft());
    json.addProperty("addVertexPending", view.addVertexPending());
    return json;
  }

  private JsonObject toFolderImageJson(
      final Path imagePath,
      final Optional<Path> openedFolder,
      final Optional<Path> focusedPath,
      final Map<Path, OpenSessionSummary> openByPath,
      final Set<Path> selectedSet,
      final Map<Path, AnnotationDocumentSnapshot> openDocs,
      final boolean includeAnnotationSummary) throws IOException {
    final Path normalized = imagePath.toAbsolutePath().normalize();
    final OpenSessionSummary openSummary = openByPath.get(normalized);
    final JsonObject item = new JsonObject();
    item.addProperty("path", normalized.toString());
    openedFolder.ifPresent(root -> {
      if (normalized.startsWith(root)) {
        item.addProperty("relativePath",
            root.relativize(normalized).toString().replace('\\', '/'));
      }
    });
    item.addProperty("fileName", normalized.getFileName().toString());
    item.addProperty("open", openSummary != null);
    item.addProperty("focused", focusedPath
        .map(focused -> focused.toAbsolutePath().normalize().equals(normalized))
        .orElse(false));
    item.addProperty("dirty", openSummary != null && openSummary.dirty());
    item.addProperty("selected", selectedSet.contains(normalized));
    if (includeAnnotationSummary) {
      final AnnotationDocument doc = this.readDocumentForScan(normalized, openDocs);
      final SortedMap<String, Integer> classCounts = this.countClasses(doc.effectiveClassNames());
      item.addProperty("annotated", !doc.entries().isEmpty());
      item.addProperty("annotationCount", doc.entries().size());
      item.addProperty("groupCount", doc.groups().size());
      final JsonArray classesArray = new JsonArray();
      final JsonObject countsObject = new JsonObject();
      classCounts.forEach((className, count) -> {
        classesArray.add(className);
        countsObject.addProperty(className, count);
      });
      item.add("classes", classesArray);
      item.add("classCounts", countsObject);
    }
    return item;
  }

  private SortedMap<String, Integer> countClasses(final List<String> classNames) {
    final SortedMap<String, Integer> counts = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    for (final String className : classNames) {
      counts.merge(className, 1, Integer::sum);
    }
    return counts;
  }

  private boolean matchesAnnotationFilter(final String filter, final boolean annotated) {
    return switch (filter) {
      case "all" -> true;
      case "annotated" -> annotated;
      case "non_annotated" -> !annotated;
      default -> false;
    };
  }

  private List<Path> requireOpenedFolderImages() {
    if (this.host.openedFolder().isEmpty()) {
      throw new IllegalStateException("No folder is currently opened");
    }
    return this.host.folderImagePaths();
  }

  private List<Path> resolveBatchImagePaths(final Optional<List<String>> rawPaths) {
    if (rawPaths.isPresent() && !rawPaths.get().isEmpty()) {
      return this.expandImagePaths(rawPaths.get().stream().map(this::resolvePath).toList());
    }
    final List<Path> selected = this.host.selectedTreePaths();
    if (!selected.isEmpty()) {
      return this.expandImagePaths(selected);
    }
    final List<Path> folderImages = this.host.folderImagePaths();
    if (!folderImages.isEmpty()) {
      return folderImages;
    }
    return this.host.openImagePaths();
  }

  private List<Path> expandImagePaths(final List<Path> inputs) {
    final Set<Path> result = new LinkedHashSet<>();
    for (final Path path : inputs) {
      if (Files.isRegularFile(path) && AllowedImageFiles.isAllowed(path)) {
        result.add(path.toAbsolutePath().normalize());
      } else if (Files.isDirectory(path)) {
        try (Stream<Path> walk = Files.walk(path)) {
          walk.filter(Files::isRegularFile)
              .filter(AllowedImageFiles::isAllowed)
              .map(found -> found.toAbsolutePath().normalize())
              .forEach(result::add);
        } catch (final IOException exception) {
          System.err.println(
              "Skipping unreadable directory " + path + ": " + exception.getMessage());
        }
      }
    }
    return result.stream().sorted(Comparator.comparing(Path::toString)).toList();
  }

  private AnnotationDocument readDocumentForScan(
      final Path path,
      final Map<Path, AnnotationDocumentSnapshot> openDocs) throws IOException {
    final Path normalized = path.toAbsolutePath().normalize();
    final AnnotationDocumentSnapshot fromOpen =
        openDocs.getOrDefault(normalized, openDocs.get(path));
    if (fromOpen != null) {
      final AnnotationDocument doc = new AnnotationDocument();
      doc.restore(fromOpen);
      return doc;
    }
    if (!AllowedImageFiles.isPng(normalized)) {
      return new AnnotationDocument();
    }
    return AnnotatedPng.readDocument(normalized);
  }

  private BufferedImage readPureBaseImageFromDisk(final Path path) throws IOException {
    if (!AllowedImageFiles.isAllowed(path)) {
      throw new IOException("Unsupported image file: " + path);
    }
    if (AllowedImageFiles.isPng(path) && AnnotatedPng.hasAnnotationChunks(path)) {
      try (InputStream input = Files.newInputStream(path)) {
        return AnnotatedPng.read(input).baseImage();
      }
    }
    final BufferedImage image = ImageIO.read(path.toFile());
    if (image == null) {
      throw new IOException("Unable to decode image: " + path);
    }
    return image;
  }

  private AnnotationDocument readDocumentFromDisk(final Path path) throws IOException {
    if (!AllowedImageFiles.isAllowed(path)) {
      throw new IOException("Unsupported image file: " + path);
    }
    if (!AllowedImageFiles.isPng(path)) {
      return new AnnotationDocument();
    }
    return AnnotatedPng.readDocument(path);
  }

  private LoadedImageContext loadImageContext(final Optional<String> rawPath) throws IOException {
    final Path target = rawPath.map(this::resolvePath).orElseGet(this::requireFocusedPath);
    final Optional<OpenSessionSummary> openSummary = this.host.sessionSummary(target);
    if (openSummary.isPresent()) {
      final Path openPath = openSummary.get().path();
      return this.host.readSession(openPath, session -> {
        final AnnotationDocument copy = new AnnotationDocument();
        copy.restore(session.document().snapshot());
        return new LoadedImageContext(
            openPath,
            session.baseImage(),
            copy,
            true,
            openSummary.get().focused());
      });
    }
    return new LoadedImageContext(
        target,
        this.readPureBaseImageFromDisk(target),
        this.readDocumentFromDisk(target),
        false,
        false);
  }

  private Optional<McpImageRenderer.NormalizedCrop> resolveRequestedCrop(
      final AnnotationDocument document,
      final Optional<JsonObject> rawCrop,
      final Optional<String> zoneKey,
      final double padding) {
    if (rawCrop.isPresent() && zoneKey.isPresent()) {
      throw new IllegalArgumentException("Specify either crop or zoneKey, not both");
    }
    if (rawCrop.isPresent()) {
      return Optional.of(McpZoneParser.parseCrop(rawCrop.get()));
    }
    if (zoneKey.isPresent()) {
      final AnnotationEntry entry = this.requireEntry(document, zoneKey.get());
      return Optional.of(McpImageRenderer.computeZoneCrop(entry, padding));
    }
    return Optional.empty();
  }

  private JsonObject buildImageMetadata(
      final LoadedImageContext context,
      final McpImageRenderer.RenderedPng rendered,
      final boolean pureBaseImage,
      final boolean annotatedPreview,
      final Optional<String> inlineBase64) {
    final JsonObject metadata = new JsonObject();
    metadata.addProperty("path", context.path().toString());
    metadata.addProperty("fileName", context.path().getFileName().toString());
    metadata.addProperty("width", rendered.width());
    metadata.addProperty("height", rendered.height());
    metadata.addProperty("originalWidth", rendered.originalWidth());
    metadata.addProperty("originalHeight", rendered.originalHeight());
    metadata.addProperty("scaleFactor", rendered.scaleFactor());
    metadata.addProperty("cropped", rendered.cropped());

    final JsonObject normCrop = new JsonObject();
    normCrop.addProperty("x", rendered.crop().x());
    normCrop.addProperty("y", rendered.crop().y());
    normCrop.addProperty("width", rendered.crop().width());
    normCrop.addProperty("height", rendered.crop().height());
    metadata.add("crop", normCrop);

    final JsonObject pixelCrop = new JsonObject();
    pixelCrop.addProperty("x", rendered.cropPixels().x());
    pixelCrop.addProperty("y", rendered.cropPixels().y());
    pixelCrop.addProperty("width", rendered.cropPixels().width());
    pixelCrop.addProperty("height", rendered.cropPixels().height());
    metadata.add("cropPixels", pixelCrop);

    metadata.addProperty("mimeType", "image/png");
    metadata.addProperty("byteLength", rendered.pngBytes().length);
    metadata.addProperty("pureBaseImage", pureBaseImage);
    metadata.addProperty("annotatedPreview", annotatedPreview);
    metadata.addProperty("openInEditor", context.openInEditor());
    metadata.addProperty("focused", context.focused());
    inlineBase64.ifPresent(b64 -> metadata.addProperty("pngBase64", b64));
    return metadata;
  }

  private Path resolveTargetOpenImage(final Optional<String> rawPath) {
    return rawPath.map(this::resolvePath).orElseGet(this::requireFocusedPath);
  }

  private Path requireFocusedPath() {
    return this.host.focusedImagePath()
        .orElseThrow(() -> new IllegalStateException(
            "No focused image in editor. Call open_image or pass path."));
  }

  private Path resolvePath(final String rawPath) {
    final String stripped = requireNonNull(rawPath, "path").strip();
    if (stripped.isEmpty()) {
      throw new IllegalArgumentException("path must not be empty");
    }
    final Path candidate = Path.of(stripped);
    if (candidate.isAbsolute()) {
      return candidate.normalize();
    }
    return this.host.openedFolder()
        .map(folder -> folder.resolve(candidate))
        .orElse(candidate)
        .toAbsolutePath()
        .normalize();
  }

  private int toSeedPixel(
      final double value,
      final int dimension,
      final String coordinateSpace,
      final String fieldName) {
    if (!Double.isFinite(value)) {
      throw new IllegalArgumentException(fieldName + " must be finite");
    }
    return switch (coordinateSpace) {
      case "normalized" -> {
        final double normalized = McpZoneParser.requireNormalizedCoord(value, fieldName);
        yield clamp((int) floor(normalized * dimension), 0, Math.max(0, dimension - 1));
      }
      case "pixel" -> {
        final int px = (int) floor(value);
        if (px < 0 || px >= dimension) {
          throw new IllegalArgumentException(
              fieldName + " pixel coordinate out of bounds [0, " + (dimension - 1) + "]: " + px);
        }
        yield px;
      }
      default -> throw new IllegalArgumentException(
          "Unknown coordinateSpace: " + coordinateSpace + " (expected 'normalized' or 'pixel')");
    };
  }

  private AnnotationEntry requireEntry(final AnnotationDocument document, final String key) {
    return document.findByKey(key)
        .orElseThrow(() -> new IllegalArgumentException("Unknown zone key: " + key));
  }

  private AnnotationEntry requireUnlockedEntry(final AnnotationDocument document,
                                               final String key) {
    final AnnotationEntry entry = this.requireEntry(document, key);
    if (entry.locked()) {
      throw new IllegalStateException("Annotation is locked: " + entry.id());
    }
    return entry;
  }

  private int indexOfKey(final AnnotationDocument document, final String key) {
    final List<AnnotationEntry> entries = document.entries();
    for (int i = 0; i < entries.size(); i++) {
      if (entries.get(i).key().equals(key)) {
        return i;
      }
    }
    return -1;
  }

  private JsonArray toPathStringArray(final List<Path> paths) {
    final JsonArray array = new JsonArray();
    paths.stream().map(Path::toString).forEach(array::add);
    return array;
  }

  private void addOptionalString(
      final JsonObject object,
      final String key,
      final Optional<String> value) {
    if (value.isPresent()) {
      object.addProperty(key, value.get());
    } else {
      object.add(key, JsonNull.INSTANCE);
    }
  }

  public record PurePngResult(String base64Png, JsonObject metadata) {
  }

  private record RenameOutcome(int updatedCount, int skippedLockedCount) {
  }

  private record LoadedImageContext(
      Path path,
      BufferedImage baseImage,
      AnnotationDocument document,
      boolean openInEditor,
      boolean focused) {
  }
}
