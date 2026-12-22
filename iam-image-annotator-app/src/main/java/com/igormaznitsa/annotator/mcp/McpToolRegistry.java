package com.igormaznitsa.annotator.mcp;

import static java.util.Objects.requireNonNull;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.igormaznitsa.annotator.mcp.EditorMcpFacade.PurePngResult;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;

public final class McpToolRegistry {

  private final EditorMcpFacade facade;
  private final Map<String, RegisteredTool> tools = new LinkedHashMap<>();

  public McpToolRegistry(final EditorMcpFacade facade) {
    this.facade = requireNonNull(facade, "facade");
    this.registerWorkspaceTools();
    this.registerImageLifecycleTools();
    this.registerInspectionTools();
    this.registerZoneTools();
    this.registerEditorAndMenuTools();
  }

  private static SchemaBuilder schema() {
    return new SchemaBuilder();
  }

  public List<McpToolDefinition> definitions() {
    return this.tools.values().stream().map(RegisteredTool::definition).toList();
  }

  public boolean hasTool(final String name) {
    return this.tools.containsKey(name);
  }

  public McpToolResult call(final String name, final JsonObject arguments) {
    final RegisteredTool tool = this.tools.get(name);
    if (tool == null) {
      throw new IllegalArgumentException("Unknown tool: " + name);
    }
    try {
      return tool.handler().handle(arguments == null ? new JsonObject() : arguments);
    } catch (final Exception exception) {
      final String message = exception.getMessage() == null
          ? exception.getClass().getSimpleName()
          : exception.getMessage();
      return McpToolResult.error(message);
    }
  }

  private void registerWorkspaceTools() {
    this.register(
        "get_workspace_state",
        "Get currently opened folder, full folder image list, selected file tree paths, open tabs, and currently focused image.",
        schema()
            .boolProp("includeAnnotationSummary",
                "If true, scans images to include annotated flag, annotationCount, classes list, classCounts per image, plus annotatedImageCount/nonAnnotatedImageCount (default false).")
            .build(),
        args -> McpToolResult.okJson(this.facade.getWorkspaceState(
            McpZoneParser.optionalBoolean(args, "includeAnnotationSummary").orElse(false))));

    this.register(
        "open_folder",
        "Open a directory in the editor file tree (File > Open Folder).",
        schema()
            .stringProp("path", "Absolute or relative directory path.")
            .boolProp("includeAnnotationSummary",
                "If true, also scans images to include marked/unmarked status and per-image class lists (default false).")
            .required("path")
            .build(),
        args -> McpToolResult.okJson(this.facade.openFolder(
            McpZoneParser.requireString(args, "path"),
            McpZoneParser.optionalBoolean(args, "includeAnnotationSummary").orElse(false))));

    this.register(
        "list_folder_images",
        "List images in the opened file tree with marked/unmarked status (annotated), zone counts, and per-image class name lists (includes unsaved edits of open tabs).",
        schema()
            .enumProp("filter",
                "Filter images: 'all' (default), 'annotated' (marked only), or 'non_annotated' (unmarked only).",
                List.of("all", "annotated", "non_annotated"))
            .stringArrayProp("paths",
                "Optional image or subfolder paths to inspect; defaults to all images in the opened folder.")
            .build(),
        args -> McpToolResult.okJson(this.facade.listFolderImages(
            McpZoneParser.optionalString(args, "filter").orElse("all"),
            this.optionalStringList(args, "paths"))));

    this.register(
        "refresh_tree",
        "Refresh the opened root folder file tree from disk while preserving expansions and valid selections.",
        schema().build(),
        args -> McpToolResult.okJson(this.facade.refreshTree()));

    this.register(
        "select_tree_paths",
        "Select one or more image or folder paths in the file tree.",
        schema()
            .stringArrayProp("paths", "List of file or folder paths to select.")
            .required("paths")
            .build(),
        args -> McpToolResult.okJson(this.facade.selectTreePaths(
            this.requireStringList(args, "paths"))));

    this.register(
        "reveal_in_tree",
        "Reveal and select the focused or specified image in the file tree.",
        schema()
            .stringProp("path", "Optional image path; defaults to focused image.")
            .build(),
        args -> McpToolResult.okJson(this.facade.revealInTree(
            McpZoneParser.optionalString(args, "path"))));

    this.register(
        "select_non_annotated_images",
        "Scan all images in the opened folder, select images without annotations in the tree, and return matching paths (Edit > Select all non annotated).",
        schema().build(),
        args -> McpToolResult.okJson(this.facade.selectNonAnnotatedImages()));

    this.register(
        "select_images_by_class",
        "Scan all images in the opened folder case-insensitively for a class name, select matches in the tree, and return matching paths (Edit > Select images by class).",
        schema()
            .stringProp("className", "Class name to match (alphanumeric, _, ., -).")
            .required("className")
            .build(),
        args -> McpToolResult.okJson(this.facade.selectImagesByClass(
            McpZoneParser.requireString(args, "className"))));

    this.register(
        "search_all_classes",
        "Collect all unique annotation class names across specified paths, selected tree paths, or the opened folder (Edit > Search all classes).",
        schema()
            .stringArrayProp("paths",
                "Optional image/folder paths to scan; defaults to selected tree items or opened folder.")
            .build(),
        args -> McpToolResult.okJson(this.facade.searchAllClasses(
            this.optionalStringList(args, "paths"))));
  }

  private void registerImageLifecycleTools() {
    this.register(
        "open_image",
        "Open a PNG/JPG/JPEG image in the editor and focus its tab (File > Open File).",
        schema()
            .stringProp("path", "Absolute path or path relative to opened folder.")
            .required("path")
            .build(),
        args -> McpToolResult.okJson(this.facade.openImage(
            McpZoneParser.requireString(args, "path"))));

    this.register(
        "focus_image",
        "Switch editor focus to an already-open image tab.",
        schema()
            .stringProp("path", "Path of an open image.")
            .required("path")
            .build(),
        args -> McpToolResult.okJson(this.facade.focusImage(
            McpZoneParser.requireString(args, "path"))));

    this.register(
        "save_image",
        "Save the focused or specified open image with embedded annotations as PNG (File > Save).",
        schema()
            .stringProp("path", "Optional open image path; defaults to focused image.")
            .build(),
        args -> McpToolResult.okJson(this.facade.saveImage(
            McpZoneParser.optionalString(args, "path"))));

    this.register(
        "save_image_as",
        "Save the focused or specified open image with embedded annotations to a new PNG path (File > Save as...).",
        schema()
            .stringProp("targetPath", "Destination PNG file path.")
            .stringProp("path", "Optional open source image path; defaults to focused image.")
            .required("targetPath")
            .build(),
        args -> McpToolResult.okJson(this.facade.saveImageAs(
            McpZoneParser.requireString(args, "targetPath"),
            McpZoneParser.optionalString(args, "path"))));

    this.register(
        "save_all_images",
        "Save all dirty open images to their annotated PNG paths (File > Save All).",
        schema().build(),
        args -> McpToolResult.okJson(this.facade.saveAllImages()));

    this.register(
        "close_image",
        "Close the focused or specified open image tab.",
        schema()
            .stringProp("path", "Optional open image path; defaults to focused image.")
            .boolProp("discardUnsaved",
                "If true, closes even when unsaved changes exist (default false).")
            .build(),
        args -> McpToolResult.okJson(this.facade.closeImage(
            McpZoneParser.optionalString(args, "path"),
            McpZoneParser.optionalBoolean(args, "discardUnsaved").orElse(false))));

    this.register(
        "close_all_images",
        "Close all open image tabs.",
        schema()
            .boolProp("discardUnsaved",
                "If true, closes all tabs even when unsaved changes exist (default false).")
            .build(),
        args -> McpToolResult.okJson(this.facade.closeAllImages(
            McpZoneParser.optionalBoolean(args, "discardUnsaved").orElse(false))));

    this.register(
        "delete_paths",
        "Delete files or subfolders inside the currently opened folder and close any affected tabs (Tree > Delete).",
        schema()
            .stringArrayProp("paths", "Paths inside the opened folder to delete.")
            .boolProp("confirm", "Must be true to execute deletion.")
            .required("paths", "confirm")
            .build(),
        args -> McpToolResult.okJson(this.facade.deletePaths(
            this.requireStringList(args, "paths"),
            McpZoneParser.optionalBoolean(args, "confirm").orElse(false))));
  }

  private void registerInspectionTools() {
    this.register(
        "get_image_png",
        "Return the pure original PNG image WITHOUT any annotation zones drawn, encoded as Base64 (MCP image block + JSON metadata). Supports optional maxDimension downscaling and normalized crop or zoneKey zoom-in.",
        schema()
            .stringProp("path", "Optional image path; defaults to focused image.")
            .intProp("maxDimension",
                "Optional max output width/height in pixels (64..16384) to downscale large images while keeping normalized [0..1] coordinates identical.")
            .objectProp("crop",
                "Optional normalized crop region {x, y, width, height} in [0..1] to inspect a region at native detail.")
            .stringProp("zoneKey",
                "Optional zone key to automatically crop around that zone at native detail (mutually exclusive with crop).")
            .numberProp("padding",
                "Padding ratio around zoneKey bounds when zooming into a zone (0.0..2.0, default 0.15).")
            .boolProp("includeBase64InJson",
                "If true, also includes pngBase64 string inside the JSON text metadata block (default false).")
            .build(),
        args -> {
          final Optional<JsonObject> crop = args.has("crop") && !args.get("crop").isJsonNull()
              ? Optional.of(McpZoneParser.requireObject(args, "crop"))
              : Optional.empty();
          final PurePngResult png = this.facade.getPureImagePng(
              McpZoneParser.optionalString(args, "path"),
              McpZoneParser.optionalInt(args, "maxDimension")
                  .map(OptionalInt::of)
                  .orElseGet(OptionalInt::empty),
              crop,
              McpZoneParser.optionalString(args, "zoneKey"),
              McpZoneParser.optionalDouble(args, "padding")
                  .orElse(McpImageRenderer.DEFAULT_ZONE_PADDING),
              McpZoneParser.optionalBoolean(args, "includeBase64InJson").orElse(false));
          return McpToolResult.okPngImage(png.base64Png(), png.metadata());
        });

    this.register(
        "get_annotated_preview_png",
        "Render a visual QA PNG preview WITH annotation overlays, optional #index class labels, vertex indices, and normalized coordinate ruler grid (supports maxDimension, crop, and zoneKey zoom). Does not modify the image; use get_image_png for the pure unannotated image.",
        schema()
            .stringProp("path", "Optional image path; defaults to focused image.")
            .intProp("maxDimension",
                "Optional max output width/height in pixels (64..16384) to downscale large previews.")
            .objectProp("crop",
                "Optional normalized crop region {x, y, width, height} in [0..1].")
            .stringProp("zoneKey",
                "Optional zone key to crop and highlight that zone for tight alignment QA (mutually exclusive with crop).")
            .numberProp("padding",
                "Padding ratio around zoneKey bounds (0.0..2.0, default 0.15).")
            .boolProp("showLabels", "Draw '#index className' badges on zones (default true).")
            .boolProp("showVertexIndices",
                "Draw numbered vertex/handle indices (0, 1, 2, ...) for precise edit_zone_vertex targeting (default false).")
            .boolProp("showCoordinateGrid",
                "Draw adaptive normalized coordinate grid lines with full-image [0..1] ruler labels (default false).")
            .boolProp("showHidden", "Render hidden zones as dashed gray outlines (default true).")
            .stringProp("highlightZoneKey",
                "Optional zone key to emphasize with selected outline (and restrict vertex indices to that zone).")
            .boolProp("includeBase64InJson",
                "If true, also includes pngBase64 string inside the JSON text metadata block (default false).")
            .build(),
        args -> {
          final PurePngResult preview = this.facade.getAnnotatedPreviewPng(args);
          return McpToolResult.okPngImage(preview.base64Png(), preview.metadata());
        });

    this.register(
        "get_zones",
        "Return all annotation zones, class names, states (locked, visible, selected, fillColor), layer order, and normalized [0..1] coords as separate JSON objects.",
        schema()
            .stringProp("path", "Optional image path; defaults to focused image.")
            .build(),
        args -> McpToolResult.okJson(this.facade.getZones(
            McpZoneParser.optionalString(args, "path"))));

    this.register(
        "get_annotations_json",
        "Return the exact pretty-printed iANN annotation document JSON (Edit > Show JSON).",
        schema()
            .stringProp("path", "Optional image path; defaults to focused image.")
            .build(),
        args -> McpToolResult.okJson(this.facade.getAnnotationsJson(
            McpZoneParser.optionalString(args, "path"))));
  }

  private void registerZoneTools() {
    this.register(
        "add_zone",
        "Add a new annotation zone (rectangle, polygon, obb, or pose2d) in normalized [0..1] coordinates with undo checkpoint.",
        schema()
            .stringProp("type", "Zone type: rectangle, polygon, obb, or pose2d.")
            .objectProp("coords",
                "Normalized [0..1] coords: rectangle={x,y,width,height}; polygon={points:[{x,y}]}; obb={corners:[4x{x,y}]}; pose2d={x,y,width,height,points:[{x,y,v?}]}.")
            .stringProp("className",
                "Optional class name ([A-Za-z0-9_.-]+); auto-suggested if omitted.")
            .stringProp("fillColor",
                "Optional #RRGGBB fill color; auto-assigned from palette if omitted.")
            .boolProp("locked", "Initial locked state (default false).")
            .boolProp("visible", "Initial visible state (default true).")
            .boolProp("select", "Select newly created zone (default true).")
            .stringProp("path", "Optional open image path; defaults to focused image.")
            .required("type", "coords")
            .build(),
        args -> McpToolResult.okJson(this.facade.addZone(args)));

    this.register(
        "update_zone",
        "Edit an existing zone's className, type, coords, fillColor, locked, or visible state by zoneKey with undo checkpoint.",
        schema()
            .stringProp("zoneKey", "Unique internal key of the zone from get_zones.")
            .stringProp("className", "New class name ([A-Za-z0-9_.-]+).")
            .stringProp("type",
                "New type (requires coords if changed): rectangle, polygon, obb, pose2d.")
            .objectProp("coords", "New normalized [0..1] coords matching zone type.")
            .stringProp("fillColor", "New #RRGGBB fill color.")
            .boolProp("locked", "Set locked state.")
            .boolProp("visible", "Set visibility state.")
            .stringProp("path", "Optional open image path; defaults to focused image.")
            .required("zoneKey")
            .build(),
        args -> McpToolResult.okJson(this.facade.updateZone(args)));

    this.register(
        "delete_zone",
        "Delete an annotation zone by zoneKey with undo checkpoint.",
        schema()
            .stringProp("zoneKey", "Unique internal key of the zone to delete.")
            .boolProp("force", "If true, deletes even if zone is locked (default false).")
            .stringProp("path", "Optional open image path; defaults to focused image.")
            .required("zoneKey")
            .build(),
        args -> McpToolResult.okJson(this.facade.deleteZone(
            McpZoneParser.requireString(args, "zoneKey"),
            McpZoneParser.optionalBoolean(args, "force").orElse(false),
            McpZoneParser.optionalString(args, "path"))));

    this.register(
        "replace_zones",
        "Atomically replace all annotation zones on an image with a new list of zone objects (single undo checkpoint).",
        schema()
            .objectArrayProp("zones",
                "Complete replacement list of zone objects ({className/id?, type, coords, fillColor?, locked?, visible?}).")
            .boolProp("preserveLocked",
                "If true, keeps existing locked zones and appends new zones (default false).")
            .stringProp("path", "Optional open image path; defaults to focused image.")
            .required("zones")
            .build(),
        args -> McpToolResult.okJson(this.facade.replaceZones(
            McpZoneParser.requireArray(args, "zones"),
            McpZoneParser.optionalBoolean(args, "preserveLocked").orElse(false),
            McpZoneParser.optionalString(args, "path"))));

    this.register(
        "rename_class",
        "Rename all zones matching oldClassName (case-insensitive) to newClassName, preserving fill colors.",
        schema()
            .stringProp("oldClassName", "Existing class name to match case-insensitively.")
            .stringProp("newClassName", "New class name ([A-Za-z0-9_.-]+).")
            .enumProp("scope",
                "Target scope: 'image' (focused/path) or 'open' (all open images). Default 'image'.",
                List.of("image", "open"))
            .boolProp("includeLocked", "If true, also renames locked zones (default false).")
            .stringProp("path", "Optional open image path when scope='image'.")
            .required("oldClassName", "newClassName")
            .build(),
        args -> McpToolResult.okJson(this.facade.renameClass(
            McpZoneParser.requireString(args, "oldClassName"),
            McpZoneParser.requireString(args, "newClassName"),
            McpZoneParser.optionalString(args, "scope").orElse("image"),
            McpZoneParser.optionalBoolean(args, "includeLocked").orElse(false),
            McpZoneParser.optionalString(args, "path"))));

    this.register(
        "select_zone",
        "Select a visible zone (and optional vertex handle) on the canvas, or clear selection if zoneKey is omitted.",
        schema()
            .stringProp("zoneKey", "Zone key to select; omit to clear selection.")
            .intProp("vertexIndex", "Optional handle/vertex index to select.")
            .stringProp("path", "Optional open image path; defaults to focused image.")
            .build(),
        args -> McpToolResult.okJson(this.facade.selectZone(
            McpZoneParser.optionalString(args, "zoneKey"),
            McpZoneParser.optionalInt(args, "vertexIndex"),
            McpZoneParser.optionalString(args, "path"))));

    this.register(
        "translate_zone",
        "Translate an unlocked zone by normalized (dx, dy) offsets constrained within [0..1] image bounds.",
        schema()
            .stringProp("zoneKey", "Zone key to move.")
            .numberProp("dx", "Normalized horizontal delta.")
            .numberProp("dy", "Normalized vertical delta.")
            .stringProp("path", "Optional open image path; defaults to focused image.")
            .required("zoneKey", "dx", "dy")
            .build(),
        args -> McpToolResult.okJson(this.facade.translateZone(
            McpZoneParser.requireString(args, "zoneKey"),
            McpZoneParser.requireDouble(args, "dx"),
            McpZoneParser.requireDouble(args, "dy"),
            McpZoneParser.optionalString(args, "path"))));

    this.register(
        "rotate_zone",
        "Rotate an unlocked zone around its centroid by angleDegrees (rotating a rectangle converts it to OBB).",
        schema()
            .stringProp("zoneKey", "Zone key to rotate.")
            .numberProp("angleDegrees", "Clockwise rotation angle in degrees.")
            .stringProp("path", "Optional open image path; defaults to focused image.")
            .required("zoneKey", "angleDegrees")
            .build(),
        args -> McpToolResult.okJson(this.facade.rotateZone(
            McpZoneParser.requireString(args, "zoneKey"),
            McpZoneParser.requireDouble(args, "angleDegrees"),
            McpZoneParser.optionalString(args, "path"))));

    this.register(
        "edit_zone_vertex",
        "Move, add, or remove a vertex/handle on an unlocked zone (Toolbar Add/Remove Point & handle drag).",
        schema()
            .stringProp("zoneKey", "Zone key to modify.")
            .enumProp("action", "Vertex operation: move, add, or remove.",
                List.of("move", "add", "remove"))
            .intProp("vertexIndex",
                "Handle index (required for move/remove; optional insertion index for add).")
            .numberProp("x",
                "Normalized x coordinate in [0..1] (required for move; optional for add).")
            .numberProp("y",
                "Normalized y coordinate in [0..1] (required for move; optional for add).")
            .stringProp("path", "Optional open image path; defaults to focused image.")
            .required("zoneKey", "action")
            .build(),
        args -> McpToolResult.okJson(this.facade.editZoneVertex(
            McpZoneParser.requireString(args, "zoneKey"),
            McpZoneParser.requireString(args, "action"),
            McpZoneParser.optionalInt(args, "vertexIndex"),
            McpZoneParser.optionalDouble(args, "x"),
            McpZoneParser.optionalDouble(args, "y"),
            McpZoneParser.optionalString(args, "path"))));

    this.register(
        "create_group",
        "Link 2 or more existing shapes into a single class group (defaults className to the first shape's class name; records undo checkpoint).",
        schema()
            .stringArrayProp("memberKeys", "Ordered list of 2+ zone keys to link into the group.")
            .stringProp("className",
                "Optional group class name ([A-Za-z0-9_.-]+); defaults to first member's class name.")
            .stringProp("path", "Optional open image path; defaults to focused image.")
            .required("memberKeys")
            .build(),
        args -> McpToolResult.okJson(this.facade.createGroup(
            this.requireStringList(args, "memberKeys"),
            McpZoneParser.optionalClassName(args),
            McpZoneParser.optionalString(args, "path"))));

    this.register(
        "rename_group",
        "Change the class name of an existing shape group by groupKey (equivalent to double-clicking the group's geometric center circle).",
        schema()
            .stringProp("groupKey", "Unique key of the group from get_zones.")
            .stringProp("className", "New group class name ([A-Za-z0-9_.-]+).")
            .stringProp("path", "Optional open image path; defaults to focused image.")
            .required("groupKey", "className")
            .build(),
        args -> McpToolResult.okJson(this.facade.renameGroup(
            McpZoneParser.requireString(args, "groupKey"),
            McpZoneParser.requireString(args, "className"),
            McpZoneParser.optionalString(args, "path"))));

    this.register(
        "delete_group",
        "Dissolve (ungroup) a shape group while keeping all member shapes intact (records undo checkpoint).",
        schema()
            .stringProp("groupKey", "Unique key of the group to dissolve.")
            .stringProp("path", "Optional open image path; defaults to focused image.")
            .required("groupKey")
            .build(),
        args -> McpToolResult.okJson(this.facade.deleteGroup(
            McpZoneParser.requireString(args, "groupKey"),
            McpZoneParser.optionalString(args, "path"))));

    this.register(
        "reorder_zone",
        "Change a zone's layer/draw order (Layer stack dialog Up, Down, or move to explicit index).",
        schema()
            .stringProp("zoneKey", "Zone key to reorder.")
            .enumProp("action",
                "Move direction: up (towards index 0), down (towards end), or to_index.",
                List.of("up", "down", "to_index"))
            .intProp("targetIndex", "0-based destination index when action='to_index'.")
            .stringProp("path", "Optional open image path; defaults to focused image.")
            .required("zoneKey", "action")
            .build(),
        args -> McpToolResult.okJson(this.facade.reorderZone(
            McpZoneParser.requireString(args, "zoneKey"),
            McpZoneParser.requireString(args, "action"),
            McpZoneParser.optionalInt(args, "targetIndex"),
            McpZoneParser.optionalString(args, "path"))));

    this.register(
        "magic_wand_select",
        "Run the Magic Wand flood-fill contour detector from a seed point to preview or create a polygon zone.",
        schema()
            .numberProp("x",
                "Seed X coordinate (normalized [0..1] by default, or pixel if coordinateSpace='pixel').")
            .numberProp("y",
                "Seed Y coordinate (normalized [0..1] by default, or pixel if coordinateSpace='pixel').")
            .enumProp("coordinateSpace",
                "Coordinate units for x/y: normalized or pixel (default normalized).",
                List.of("normalized", "pixel"))
            .enumProp("mode", "Matching mode: color (RGB) or luminance (default color).",
                List.of("color", "luminance"))
            .numberProp("tolerance", "Tolerance in [0.0, 1.0] (default 0.3).")
            .numberProp("smoothness", "Contour smoothness in [0.0, 1.0] (default 0.35).")
            .boolProp("createZone",
                "If true, creates the polygon zone on the image; if false, preview only (default true).")
            .stringProp("className", "Optional class name when createZone=true.")
            .stringProp("fillColor", "Optional #RRGGBB fill color when createZone=true.")
            .stringProp("path", "Optional open image path; defaults to focused image.")
            .required("x", "y")
            .build(),
        args -> McpToolResult.okJson(this.facade.magicWandSelect(args)));
  }

  private void registerEditorAndMenuTools() {
    this.register(
        "undo",
        "Undo the last annotation change on the focused or specified open image (Edit > Undo).",
        schema()
            .stringProp("path", "Optional open image path; defaults to focused image.")
            .build(),
        args -> McpToolResult.okJson(this.facade.undo(
            McpZoneParser.optionalString(args, "path"))));

    this.register(
        "redo",
        "Redo the previously undone annotation change on the focused or specified open image (Edit > Redo).",
        schema()
            .stringProp("path", "Optional open image path; defaults to focused image.")
            .build(),
        args -> McpToolResult.okJson(this.facade.redo(
            McpZoneParser.optionalString(args, "path"))));

    this.register(
        "set_view_options",
        "Control canvas zoom, grid overlay, and class-name labels (Toolbar Zoom In/Out, Grid toggle, Class names toggle).",
        schema()
            .numberProp("zoom", "Explicit zoom factor in [0.1, 8.0].")
            .enumProp("zoomAction", "Relative zoom step: in (*1.25), out (*0.8), or reset (1.0).",
                List.of("in", "out", "reset"))
            .boolProp("gridVisible", "Toggle canvas grid visibility.")
            .boolProp("classNamesVisible", "Toggle class-name labels on canvas.")
            .stringProp("path", "Optional open image path; defaults to focused image.")
            .build(),
        args -> McpToolResult.okJson(this.facade.setViewOptions(
            McpZoneParser.optionalDouble(args, "zoom"),
            McpZoneParser.optionalString(args, "zoomAction"),
            McpZoneParser.optionalBoolean(args, "gridVisible"),
            McpZoneParser.optionalBoolean(args, "classNamesVisible"),
            McpZoneParser.optionalString(args, "path"))));

    this.register(
        "set_active_tool",
        "Select an editor toolbar tool and optionally cancel any in-progress drawing (Esc).",
        schema()
            .enumProp("toolId", "Toolbar tool id.",
                List.of("select", "rectangle", "polygon", "obbox", "group-link", "mask-color",
                    "magic-wand"))
            .boolProp("cancelDrawing",
                "If true, cancels any active draft or pending add-vertex mode (default false).")
            .stringProp("path", "Optional open image path; defaults to focused image.")
            .build(),
        args -> McpToolResult.okJson(this.facade.setActiveTool(
            McpZoneParser.optionalString(args, "toolId"),
            McpZoneParser.optionalBoolean(args, "cancelDrawing").orElse(false),
            McpZoneParser.optionalString(args, "path"))));

    this.register(
        "export_dataset",
        "Export annotated images to YOLO bounding, YOLO OBB, YOLO segmentation, or JSON files (File > Export as...).",
        schema()
            .enumProp("format", "Exporter format.",
                List.of("yolo_bounding", "yolo_obb", "yolo_segment", "json"))
            .stringProp("destinationFolder",
                "Output directory. YOLO requires empty or absent train/val image and label folders.")
            .stringArrayProp("paths",
                "Optional image/folder paths to export; defaults to tree selection, opened folder, or open images.")
            .intProp("firstClassId", "Starting class ID integer >= 0 for YOLO formats (default 0).")
            .required("format", "destinationFolder")
            .build(),
        args -> McpToolResult.okJson(this.facade.exportDataset(
            McpZoneParser.requireString(args, "format"),
            McpZoneParser.requireString(args, "destinationFolder"),
            this.optionalStringList(args, "paths"),
            McpZoneParser.optionalInt(args, "firstClassId").orElse(0))));

    this.register(
        "get_settings",
        "Get application metadata (Help > About) and current/available Swing Look & Feel settings (Edit > Settings).",
        schema().build(),
        args -> McpToolResult.okJson(this.facade.getSettings()));

    this.register(
        "set_look_and_feel",
        "Apply and persist an installed Swing Look & Feel by display name or class name (Edit > Settings).",
        schema()
            .stringProp("lookAndFeel",
                "Installed Look & Feel name or class name from get_settings.")
            .required("lookAndFeel")
            .build(),
        args -> McpToolResult.okJson(this.facade.setLookAndFeel(
            McpZoneParser.requireString(args, "lookAndFeel"))));
  }

  private void register(
      final String name,
      final String description,
      final JsonObject inputSchema,
      final ToolHandler handler) {
    this.tools.put(name, new RegisteredTool(
        new McpToolDefinition(name, description, inputSchema), handler));
  }

  private List<String> requireStringList(final JsonObject object, final String key) {
    final JsonArray array = McpZoneParser.requireArray(object, key);
    final List<String> result = new ArrayList<>(array.size());
    for (int i = 0; i < array.size(); i++) {
      final JsonElement element = array.get(i);
      if (element == null || !element.isJsonPrimitive() ||
          !element.getAsJsonPrimitive().isString()) {
        throw new IllegalArgumentException(key + "[" + i + "] must be a string");
      }
      result.add(element.getAsString());
    }
    return List.copyOf(result);
  }

  private Optional<List<String>> optionalStringList(final JsonObject object, final String key) {
    if (object == null || !object.has(key) || object.get(key).isJsonNull()) {
      return Optional.empty();
    }
    return Optional.of(this.requireStringList(object, key));
  }

  @FunctionalInterface
  private interface ToolHandler {

    McpToolResult handle(JsonObject arguments) throws IOException;
  }

  private record RegisteredTool(McpToolDefinition definition, ToolHandler handler) {
  }

  private static final class SchemaBuilder {

    private final JsonObject properties = new JsonObject();
    private final List<String> requiredFields = new ArrayList<>();

    private SchemaBuilder stringProp(final String name, final String description) {
      return this.addProp(name, "string", description);
    }

    private SchemaBuilder boolProp(final String name, final String description) {
      return this.addProp(name, "boolean", description);
    }

    private SchemaBuilder numberProp(final String name, final String description) {
      return this.addProp(name, "number", description);
    }

    private SchemaBuilder intProp(final String name, final String description) {
      return this.addProp(name, "integer", description);
    }

    private SchemaBuilder objectProp(final String name, final String description) {
      return this.addProp(name, "object", description);
    }

    private SchemaBuilder enumProp(
        final String name,
        final String description,
        final List<String> values) {
      final JsonObject prop = new JsonObject();
      prop.addProperty("type", "string");
      prop.addProperty("description", description);
      final JsonArray enumValues = new JsonArray();
      values.forEach(enumValues::add);
      prop.add("enum", enumValues);
      this.properties.add(name, prop);
      return this;
    }

    private SchemaBuilder stringArrayProp(final String name, final String description) {
      return this.arrayProp(name, "string", description);
    }

    private SchemaBuilder objectArrayProp(final String name, final String description) {
      return this.arrayProp(name, "object", description);
    }

    private SchemaBuilder arrayProp(
        final String name,
        final String itemType,
        final String description) {
      final JsonObject items = new JsonObject();
      items.addProperty("type", itemType);
      final JsonObject prop = new JsonObject();
      prop.addProperty("type", "array");
      prop.addProperty("description", description);
      prop.add("items", items);
      this.properties.add(name, prop);
      return this;
    }

    private SchemaBuilder addProp(
        final String name,
        final String type,
        final String description) {
      final JsonObject prop = new JsonObject();
      prop.addProperty("type", type);
      prop.addProperty("description", description);
      this.properties.add(name, prop);
      return this;
    }

    private SchemaBuilder required(final String... names) {
      this.requiredFields.addAll(List.of(names));
      return this;
    }

    private JsonObject build() {
      final JsonObject root = new JsonObject();
      root.addProperty("type", "object");
      root.add("properties", this.properties);
      if (!this.requiredFields.isEmpty()) {
        final JsonArray req = new JsonArray();
        this.requiredFields.forEach(req::add);
        root.add("required", req);
      }
      root.addProperty("additionalProperties", false);
      return root;
    }
  }
}
