---
name: iam-annotator-mcp
description: Controls IAM Image Annotator over its stdio MCP server (--mcp) to inspect opened folders, image lists, focused images, pure Base64 PNG rasters without zones, and separate JSON annotation zones. Use when annotating images, editing or replacing zones and class names, running Magic Wand segmentation, adjusting editor tools/view options, or saving/closing annotated PNGs via the iam-image-annotator MCP server.
---

# IAM Image Annotator MCP

Operate the live IAM Image Annotator editor over stdio MCP (`--mcp`).

## Launching the Server

- **Localhost Streamable HTTP (attach AI to your running desktop editor):** start the editor with `--mcp-http` (optional
  `--mcp-port <PORT>`, default `39271`, and `--mcp-token <TOKEN>`) via JAR, Maven, or Windows GUI `.exe`, then point the
  MCP client to `http://127.0.0.1:<port>/mcp`.
- **Shaded JAR stdio (cross-platform):**
  `java -Xmx4g -jar iam-image-annotator-app/target/iam-image-annotator-app-1.0.0-SNAPSHOT.jar --mcp [-f <DIR>] [-i <FILE>] [--headless]`
- **Maven stdio (from source):** compile first (`mvn -pl iam-image-annotator-app compile`), then run
  `mvn -q -Pmcp -pl iam-image-annotator-app exec:java` (pass flags via `-Dmcp.args="--mcp -f <DIR>"`; set
  `MAVEN_OPTS=-Xmx4g`). Always use `-q -Pmcp` with `exec:java`, never `exec:exec`.
- **Windows CLI EXE stdio (`mvn -Ppublish install`):** use the **console** launcher
  `iam-image-annotator-app-1.0.0-SNAPSHOT-cli.exe --mcp [-f <DIR>] [--headless]` (never the GUI `.exe` for `--mcp`,
  though the GUI `.exe` works with `--mcp-http`).

## Core Invariants

1. **Pure PNG and JSON zones are strictly separate:**
    - Call `get_image_png` to retrieve the original, unannotated Base64 PNG (`image/png`, zero overlays baked in).
    - Call `get_zones` to retrieve all zones, `key`s, `className`s, states (`locked`, `visible`, `selected`,
      `fillColor`), layer order, and normalized coordinates.
2. **All zone coordinates are normalized `[0.0, 1.0]`:**
    - `x = pixelX / width`, `y = pixelY / height`, `width = pixelW / width`, `height = pixelH / height`.
    - Never pass raw pixel coordinates to `add_zone`, `update_zone`, `replace_zones`, or `edit_zone_vertex`; convert
      using `width` and `height` from `get_image_png` or `get_zones`.
3. **Target individual zones by `key`, not `className`:**
    - Multiple zones on one image may share the same `className`. Always pass `zoneKey` (from `get_zones` or `add_zone`)
      to `update_zone`, `delete_zone`, `select_zone`, `translate_zone`, `rotate_zone`, `edit_zone_vertex`, and
      `reorder_zone`.
4. **Class names match `[A-Za-z0-9_.-]+` and colors match `#RRGGBB`.**
5. **JPEG sources save as PNG:**
    - `.jpg`/`.jpeg` files can be opened and edited, but `save_image` and `save_all_images` always write an annotated
      `.png` with embedded `iANN` + `iBSE` chunks.
6. **Respect locks and unsaved changes:**
    - Locked zones block geometry/rename/color edits and deletion unless unlocked (`update_zone` with `locked: false`)
      or forced (`delete_zone` with `force: true`).
    - `close_image` refuses to close dirty tabs unless saved first or called with `discardUnsaved: true`.

## Standard Image Annotation Workflow

```
Task Progress:
- [ ] Step 1: Inspect workspace state (folder, image list, focused image)
- [ ] Step 2: Open or focus target image
- [ ] Step 3: Fetch pure PNG (get_image_png) and existing zones JSON (get_zones)
- [ ] Step 4: Create, edit, or replace zones and class names
- [ ] Step 5: Verify final zones with get_zones
- [ ] Step 6: Save (save_image) and optionally close (close_image)
```

### Step 1 — Inspect Current Editor State

Call `get_workspace_state` or `list_folder_images` first to see:

- `openedFolder`: current tree root (or `null` — open one with `open_folder`)
- `folderImages` / `images`: all allowed images in the file tree (`fileName`, `relativePath`, `path`, `open`, `focused`,
  `dirty`, `selected`, and with `list_folder_images` or `includeAnnotationSummary: true`: `annotated`,
  `annotationCount`, per-image `classes[]`, and `classCounts{}`)
- `list_folder_images` also accepts `filter`: `"all"` (default), `"annotated"` (marked only), or `"non_annotated"`
  (unmarked only), and returns `totalCount`, `annotatedCount`, `nonAnnotatedCount`, and `allClasses[]`
- `openImages` and `focusedImage`: currently open tabs and the active tab

### Step 2 — Open or Focus an Image

- If the target image is not open: call `open_image` with an absolute path or a path relative to `openedFolder`.
- If already open in another tab: call `focus_image`.
- Most editing tools omit `path` to operate directly on the focused image.

### Step 3 — Inspect Image and Zones Separately

Call both:

- `get_image_png` — returns the pure Base64 PNG (`image` content block) plus `width`, `height`, `originalWidth`,
  `originalHeight`, `crop`, and `cropPixels` in metadata.
    - On high-res (4K+) images, pass `maxDimension` (e.g., `1280`) to avoid oversized payloads while keeping normalized
      `[0..1]` coordinates unchanged.
    - For small objects, pass `crop: { x, y, width, height }` or `zoneKey` (+ optional `padding`, default `0.15`) to
      zoom into a region at full native resolution.
    - Pass `includeBase64InJson: true` only when a script requires the Base64 string inside the JSON text payload.
- `get_zones` — returns `zones[]` with `key`, `index`, `className`, `type`, `fillColor`, `locked`, `visible`,
  `selected`, `handleCount`, `areaRatio`, `bounds`, `pixelBounds`, and `coords`.

### Visual QA Verification Loop (Recommended for Accuracy)

After creating or refining annotations (or when auditing already-marked images):

1. Call `get_annotated_preview_png` with `showLabels: true`, `showCoordinateGrid: true` (and `showVertexIndices: true` +
   `zoneKey` when tightening individual polygon/OBB vertices).
2. Inspect the rendered alignment against the adaptive `[0..1]` coordinate ruler and numbered vertex markers (`0`, `1`,
   `2`, ...).
3. Refine any drifted vertex or box with `edit_zone_vertex` or `update_zone`, then re-verify before saving.

### Step 4 — Edit or Replace Zones

Choose the operation that matches the task:

- **Replace all zones atomically (one undo checkpoint):** `replace_zones` with `zones: [...]` (and
  `preserveLocked: true` to keep existing locked zones).
- **Add one shape:** `add_zone` with `type` (`rectangle`, `polygon`, `obb`, `pose2d`), normalized `coords`, optional
  `className`, `fillColor`, `locked`, `visible`.
- **Edit one shape:** `update_zone` with `zoneKey` and any subset of `className`, `type`, `coords`, `fillColor`,
  `locked`, `visible`.
- **Rename a class across an image or all open tabs:** `rename_class` with `oldClassName`, `newClassName`, and `scope`
  (`image` or `open`). Preserves fill colors.
- **Transform geometry:** `translate_zone`, `rotate_zone` (note: rotating a `rectangle` converts it to `obb`),
  `edit_zone_vertex` (`move`, `add`, `remove`).
- **Auto-segment uniform regions:** `magic_wand_select` with seed `(x, y)` (default normalized `[0..1]`, or
  `coordinateSpace: "pixel"`), `mode` (`color` or `luminance`), `tolerance`, `smoothness`, and `createZone` (`true` to
  create polygon, `false` to preview points).
- **Layer order:** `reorder_zone` with `action` (`up`, `down`, or `to_index` + `targetIndex`).
- **Mistake recovery:** every mutation records an undo checkpoint — call `undo` or `redo`.

### Step 5 — View, Tool, and Menu Controls

- **Canvas view:** `set_view_options` (`zoom`, `zoomAction`: `in`/`out`/`reset`, `gridVisible`, `classNamesVisible`).
- **Toolbar tool:** `set_active_tool` (`select`, `rectangle`, `polygon`, `obbox`, `mask-color`, `magic-wand`, optional
  `cancelDrawing: true`).
- **Raw `iANN` JSON:** `get_annotations_json` (matches `Edit > Show JSON`).
- **Settings / Look & Feel:** `get_settings`, `set_look_and_feel`.

### Step 6 — Save and Close

- Save focused image: `save_image` (or `save_image_as` to write to another `.png` path, or `save_all_images` for all
  dirty tabs).
- Close tab: `close_image` (or `close_all_images`).

## Additional Resources

- For the full tool catalog, parameter schemas, and shape coordinate formats, see [reference.md](reference.md).
