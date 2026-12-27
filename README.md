# IAM Image Annotator

[![License Apache 2.0](https://img.shields.io/badge/license-Apache%20License%202.0-green.svg)](LICENSE)
[![Java 21+](https://img.shields.io/badge/java-21%2b-green.svg)](https://bell-sw.com/pages/downloads/#jdk-21-lts)

**IAM Image Annotator** is a desktop application for labeling images and preparing training data. You draw shapes on
photos, keep the labels **inside the PNG file**, and export YOLO datasets or JSON when the set is ready. AI agents can
also drive the same editor through a built-in **Model Context Protocol (MCP)** server.

Repository: [github.com/raydac/iam-image-annotator](https://github.com/raydac/iam-image-annotator)

![IAM Image Annotator window](docs/iam_image_annotator_window.jpg)

The window above shows a typical session: a folder of images on the left, an open photo in the editor, and labeled
regions with class names, colors, and edit handles.

---

## What you can do

- **Label images visually** with rectangles, polygons, oriented boxes, and 2D pose keypoints.
- **Speed up tracing** with a magic-wand fill, vertex editing, shape grouping, crop, and resize.
- **Keep work portable**: annotations travel inside the PNG, so a labeled image is still a normal picture for other
  viewers.
- **Export training sets** for YOLO bounding boxes, YOLO OBB, YOLO segmentation, or plain JSON.
- **Review a folder quickly**: find unlabeled images, search by class name, and list every class used in a selection.
- **Work with AI tools** over MCP (`--mcp` or `--mcp-http`) while the desktop editor stays open.
- **Run on Windows, Linux, and macOS**, either with an installed JDK 21+ or from packages that bundle a Java runtime.

---

## Quick start

You need **JDK 21** or newer to run the JAR. Distribution packages can also bundle a compatible runtime.

Build the runnable JAR:

```bash
mvn clean package
```

Start the editor with a 4 GB heap:

```bash
java -Xmx4g -jar iam-image-annotator-app/target/iam-image-annotator-app-1.0.0-SNAPSHOT.jar
```

Open a folder of images immediately:

```bash
java -Xmx4g -jar iam-image-annotator-app/target/iam-image-annotator-app-1.0.0-SNAPSHOT.jar /path/to/images
```

Then:

1. Open a folder with **File → Open**.
2. Double-click an image to open it in a tab.
3. Choose a drawing tool and mark objects; double-click a shape to set its class name.
4. Save with **Ctrl+S** / **Cmd+S**. The labels are written into the PNG.
5. Select images or folders in the tree and use **File → Export as…** to write a YOLO or JSON dataset.

During development you can also start the GUI from Maven:

```bash
mvn -pl iam-image-annotator-app compile exec:exec
```

---

## Table of Contents

- [What you can do](#what-you-can-do)
- [Quick start](#quick-start)
- [Editor Overview](#editor-overview)
    - [Image Storage & Formats](#image-storage--formats)
    - [Supported Shape Types](#supported-shape-types)
    - [Drawing, Editing & Canvas Controls](#drawing-editing--canvas-controls)
    - [Class Labels, Layers & Workspace Tools](#class-labels-layers--workspace-tools)
- [Export Formats (`File → Export as…`)](#export-formats-file--export-as)
    - [Format Comparison](#format-comparison)
    - [YOLO Output Structure & Label Syntax](#yolo-output-structure--label-syntax)
    - [Train / Validation Splitting & Normalization](#train--validation-splitting--normalization)
    - [JSON Export](#json-export)
- [Command-Line Interface (Picocli)](#command-line-interface-picocli)
- [MCP Server (`--mcp` and `--mcp-http`)](#mcp-server---mcp-and---mcp-http)
    - [Launching MCP (JAR, Maven, or Windows EXE)](#launching-mcp-jar-maven-or-windows-exe)
    - [Image & Zone Data Model for AI](#image--zone-data-model-for-ai)
    - [Available MCP Tools & Resources](#available-mcp-tools--resources)
    - [Agent Skills (`SKILL/`)](#agent-skills-skill)
- [Requirements & Build](#requirements--build)
- [Running the Desktop GUI](#running-the-desktop-gui)
- [Documentation](#documentation)
- [License](#license)

---

## Editor Overview

### Image Storage & Formats

| Format                             | Role                                                                                      |
|------------------------------------|-------------------------------------------------------------------------------------------|
| **PNG** (`*.png`)                  | Open, edit, and save in place with embedded annotations                                   |
| **JPEG / JPG** (`*.jpg`, `*.jpeg`) | Open as source image; **Save / Save As** always write an annotated **PNG** (`<stem>.png`) |

File filtering allows plain single-extension image names (multi-dot names such as `image.extra.png` are ignored by the
file tree).

When saved, annotations are stored inside the PNG using two private ancillary chunks:

- **`iBSE`** — complete, lossless original base PNG image (never overwritten by rendered overlays).
- **`iANN`** — UTF-8 JSON document describing all shapes, normalized `[0.0, 1.0]` coordinates, class names, colors, lock
  flags, and visibility flags.
- **Display `IDAT`** — composed preview raster so standard OS viewers and thumbnails show the annotations (hidden zones
  render as dashed light-gray outlines; filled regions are posterized only in the preview to reduce file size while
  keeping `iBSE` lossless).

When reopening an annotated PNG, the editor decodes only `iBSE` + `iANN` (skipping the composed preview raster). Full
binary and JSON schema specification: [docs/annotated-png-format.md](docs/annotated-png-format.md).

### Supported Shape Types

All geometry is stored in **normalized `[0.0, 1.0]` image coordinates** (independent of image resolution):

| Shape Type (`type`) | Geometry                                             | Notes                                                                                                                              |
|---------------------|------------------------------------------------------|------------------------------------------------------------------------------------------------------------------------------------|
| **`rectangle`**     | `{ x, y, width, height }`                            | Axis-aligned bounding box; rotating a rectangle converts it into an `obb`                                                          |
| **`polygon`**       | `{ points: [{ x, y }, …] }`                          | Closed polygon (`>= 3` vertices); supports adding, moving, and removing vertices                                                   |
| **`obb`**           | `{ corners: [4 × { x, y }] }`                        | Oriented bounding box; corners normalized clockwise around centroid; adding/removing a corner converts between `obb` and `polygon` |
| **`pose2d`**        | `{ x, y, width, height, points: [{ x, y, v? }, …] }` | Bounding box (handles `0–3`) plus optional labeled keypoints (handles `4+`, visibility `v`: `0` = unlabeled, `2` = visible)        |

### Drawing, Editing & Canvas Controls

- **Select tool** — pick shapes, drag bodies, drag individual vertices/corners, rotate via centroid handle, double-click
  to edit class name & fill color; high-contrast dual-layer black/white casing keeps edges and handles visible on
  saturated backgrounds.
- **Rectangle tool** — click-drag axis-aligned bounding boxes.
- **Polygon tool** — click vertices with close-snap to first vertex, `Backspace` to undo the last placed point, `Enter`
  or right-click to finish, `Esc` to cancel.
- **OBB tool** — draw oriented 4-corner bounding boxes.
- **Group link tool** — click two or more shapes to link them into a single class group (draws lines from each shape's
  center to their geometric center); press `Enter` to confirm (`Esc` to cancel, `Backspace` to pop the last shape).
  Groups default to the first shape's class name; double-click the clickable circle at a group's geometric center (in
  Select or Group tool) to rename the group or ungroup it. Saved in `iANN` JSON under
  `"groups": [{ "id": "...", "annotations": [...] }]` with grouped shapes nested inside their group object.
- **Magic Wand tool** — flood-fill segmentation (`COLOR` RGB or `LUMINANCE` mode, configurable `tolerance`,
  `smoothness`, and optional live preview) traced into clean non-crossing polygon contours; mouse wheel adjusts
  tolerance live, `Shift+click` opens settings, `Esc` cancels.
- **Mask color tool** — toggle and double-click any zone to change its `#RRGGBB` fill color using quick pure-color
  swatches or the Swing color chooser (with undo).
- **Vertex controls** — **Add point** (click edge with live preview, press `Insert` after a selected vertex for one
  adjacent point, or `Shift+Insert` for points on both sides) and **Remove point / Delete shape** (`Delete` /
  `Backspace`, respecting minimum vertex counts and locked status).
- **Crop** (`Edit → Crop`) — drag a rectangle on the active image, press `Enter` to keep that region, or `Esc` to
  cancel. Shapes are clipped or remapped to the new image; undo history is cleared.
- **Resize** (`Edit → Resize`) — set a new width and height in pixels, optionally keeping the aspect ratio. The raster
  and annotations are scaled together; undo history is cleared.
- **Canvas navigation & overlays** — viewport-anchored zoom (`+`/`-`/`0`, toolbar buttons, or `Ctrl+Wheel` /
  `Cmd+Wheel`), middle-button pan, scroll-wheel forwarding, toggleable pixel grid, toggleable class-name labels, and
  checkerboard image-boundary background.
- **Undo / Redo** — full per-image checkpoint stack (`Ctrl+Z` / `Ctrl+Y` or `Cmd+Z` / `Cmd+Y`), including lazy drag
  checkpoints and `Esc` mid-drag cancel.

### Class Labels, Layers & Workspace Tools

- **Class names** match `[A-Za-z0-9_.-]+` and may repeat on the same image (each zone is addressed internally by a
  unique `key`).
- New shapes default to unique `class_N` names; user-chosen names (e.g., `coin`) stay sticky for subsequent shapes;
  renaming preserves existing fill colors.
- **Layer Stack dialog** — reorder draw order (`Up`/`Down`), rename unlocked zones, toggle per-zone **visibility**
  (hidden zones are not drawn or selectable), and focus visible zones on canvas.
- **Per-zone locking** — locks a zone against point edits, color edits, renaming, and deletion until unlocked.
- **File Tree & Edit menu tools**:
    - **File → Open Recent Folder** — up to five most recently opened workspace folders (stored in application
      preferences; stale paths are removed automatically).
    - Refresh tree from disk while preserving folder expansions and selections; reveal active tab in tree; delete
      selected files/folders.
    - `Edit → Select all non annotated` — scans the opened folder (open-session aware) and selects images with zero
      annotations.
    - `Edit → Select images by class…` — case-insensitive scan selecting all matching images in the tree.
    - `Edit → Search all classes` — scans selected tree images/folders and lists all unique class names.
    - `Edit → Show JSON` — displays pretty-printed `iANN` JSON for the active image.
    - `Edit → Settings` — switches and persists any installed Swing Look & Feel immediately across open windows.
- **Safe saves & exit** — `Save`, `Save as…`, `Save All`, and exit-time unsaved-changes confirmation all run with a
  non-blocking progress overlay.

---

## Export Formats (`File → Export as…`)

Select one or more images and/or folders in the file tree (folders are scanned recursively), then choose an exporter and
destination directory.

### Format Comparison

| Exporter                        | MCP `format` ID | Shapes Exported (visible only)                                                         | Output Files                                                                                |
|---------------------------------|-----------------|----------------------------------------------------------------------------------------|---------------------------------------------------------------------------------------------|
| **YOLO bounding boxes dataset** | `yolo_bounding` | `rectangle`, `polygon` (bbox), `obb` (bbox), `pose2d` (bbox)                           | `images/{train,val}/*.jpg`, `labels/{train,val}/*.txt`, `data.yaml`                         |
| **YOLO OBB dataset**            | `yolo_obb`      | `obb` (4 clockwise corners)                                                            | `images/{train,val}/*.jpg`, `labels/{train,val}/*.txt`, `data.yaml`                         |
| **YOLO segmentation dataset**   | `yolo_segment`  | `polygon` (vertices), `obb` (4 corners), `rectangle` & `pose2d` (4-corner box polygon) | `images/{train,val}/*.jpg`, `labels/{train,val}/*.txt`, `data.yaml` (`task: segment`, `nc`) |
| **Annotations JSON files**      | `json`          | All zones in the image (`rectangle`, `polygon`, `obb`, `pose2d`)                       | One `<stem>.json` per annotated image                                                       |

### YOLO Output Structure & Label Syntax

All three YOLO exporters generate a standard Ultralytics directory layout:

```text
<destination>/
├── data.yaml
├── images/
│   ├── train/   # Base images saved as JPEG (quality 95), without annotation overlays
│   └── val/
└── labels/
    ├── train/   # One UTF-8 .txt file per image (same stem as .jpg)
    └── val/
```

- **YOLO bounding (`yolo_bounding`)**: `<class_id> <cx> <cy> <w> <h>` (clamped normalized `[0, 1]`,
  degenerate/sub-precision `< 1e-6` boxes filtered). Linked shape groups export as **one single union bounding box**
  enclosing all visible members under the group's class name.
- **YOLO OBB (`yolo_obb`)**: `<class_id> <x1> <y1> <x2> <y2> <x3> <y3> <x4> <y4>` (clamped `[0, 1]` clockwise corners).
  Linked OBB groups export as **one single minimum-area oriented bounding box** (pixel-space convex hull + rotating
  calipers, equivalent to `cv2.minAreaRect`) under the group's class name.
- **YOLO segmentation (`yolo_segment`)**: `<class_id> <x1> <y1> <x2> <y2> <x3> <y3> …` (clamped `[0, 1]`, duplicate
  consecutive vertices deduplicated, collinear/zero-area polygons filtered; `data.yaml` adds `task: segment` and
  `nc: <N>`). Linked shape groups export as **one single instance polygon row** under the group's class name:
  overlapping parts are geometrically unioned first (`Area.add`, preventing even-odd XOR holes), and disjoint parts are
  connected along a nearest-neighbor chain via Ultralytics' official `merge_multi_segment` closest-vertex zero-width
  bridges.
- **`firstClassId`**: configurable starting integer `>= 0` (default `0`). In the GUI, a **Confirm detected classes**
  dialog shows the exact ID → class map before writing files.

### Train / Validation Splitting & Normalization

- **Open unsaved tabs** are included automatically alongside saved PNGs on disk.
- **Plain / unannotated images** and **hidden zones** (`visible: false`) are skipped.
- **Class normalization**: YOLO class names are normalized to `[a-z0-9_]+` (trimmed, lowercased, spaces/invalid runs
  replaced with `_`) strictly for export — source labels stored in PNGs are never rewritten.
- **Reproducible ~80/20 split**: VAL targets 20% of exportable images, rounded to the nearest image (minimum target
  of one for two or more images). For example, 25 independent images of one class normally produce 20 TRAIN and 5 VAL,
  even if every object looks different.
    - Whole-image near-duplicates detected by perceptual hashing stay together, even when their labels differ.
      Matching crops are kept together when possible, but a common object alone need not tie unrelated scenes together.
    - The splitter balances class presence across images, then considers object counts, appearance, size and position.
      TRAIN keeps a strict majority of both images and objects for each class. A class seen in only one or two images
      stays in TRAIN. These constraints and indivisible groups can shift the ratio or leave VAL empty.
    - The completion dialog and MCP `export_dataset` report the counts, VAL target and number of distinct VAL frame
      groups. A single image or one group of near-duplicates cannot provide reliable metrics. Add independent annotated
      examples if VAL is small or misses important classes. For video or repeated subjects, check that the same
      recording or subject does not appear in both splits; hashes cannot identify them reliably.
- **Use a fresh destination**: YOLO export refuses nonempty `images/{train,val}` or `labels/{train,val}` folders so
  files left from earlier runs cannot contaminate the new split.
- **Filename collision protection**: duplicate filenames from nested subdirectories are automatically disambiguated
  case-insensitively.

### JSON Export

Writes one UTF-8 `.json` file per annotated image matching the exact `iANN` root schema (`{ "annotations": [ … ] }`)
defined in [docs/annotated-png-format.md](docs/annotated-png-format.md). Includes open unsaved editor sessions and skips
images with zero annotations.

---

## Command-Line Interface (Picocli)

The CLI is implemented with **Picocli** (`-h`/`--help`, `-V`/`--version`, typo suggestions, exit code `2` on invalid
arguments):

```bash
java -Xmx4g -jar iam-image-annotator-app/target/iam-image-annotator-app-1.0.0-SNAPSHOT.jar [OPTIONS] [PATH]
```

| Option                | Description                                                                                                                                                     |
|-----------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `[PATH]`              | Optional initial directory or image file to open on startup (passing an image file also opens its parent directory in the file tree when `--folder` is omitted) |
| `-f, --folder <DIR>`  | Open the specified directory in the file tree on startup                                                                                                        |
| `-i, --image <FILE>`  | Open a PNG/JPG/JPEG image in an editor tab on startup (repeatable; relative paths resolve against `--folder`)                                                   |
| `--mcp`               | Enable the stdio JSON-RPC 2.0 Model Context Protocol (MCP) server                                                                                               |
| `--mcp-http`          | Start an embedded localhost Streamable HTTP MCP server (`http://127.0.0.1:<port>/mcp`) so AI clients can attach to a live running editor window                 |
| `--mcp-port <PORT>`   | Port for `--mcp-http` (`1..65535`, default `39271`; requires `--mcp-http`)                                                                                      |
| `--mcp-token <TOKEN>` | Optional Bearer token required in `Authorization: Bearer <TOKEN>` for `--mcp-http` requests                                                                     |
| `--headless`          | Run MCP mode without opening the Swing desktop window (requires `--mcp` or `--mcp-http`; also automatic in headless JVMs)                                       |
| `-h, --help`          | Show usage help and exit                                                                                                                                        |
| `-V, --version`       | Print application version and exit                                                                                                                              |

---

## MCP Server (`--mcp` and `--mcp-http`)

IAM Image Annotator embeds a lightweight, zero-SDK **Model Context Protocol (MCP)** server built directly on JSON-RPC
2.0 + Gson, supporting two transports:

- **Stdio (`--mcp`)** — AI client spawns the editor process and communicates over `stdin`/`stdout` (supports NDJSON and
  `Content-Length` framing; redirects `System.out` to `System.err` before Swing init).
- **Localhost Streamable HTTP (`--mcp-http`)** — built on JDK 21's embedded `com.sun.net.httpserver.HttpServer`,
  strictly bound to `127.0.0.1:<port>` (default `39271`, endpoint `/mcp`, health check `/health`, DNS-rebinding `Host`/
  `Origin` validation, `Mcp-Session-Id` lifecycle, optional `--mcp-token` Bearer auth). Launch the desktop editor
  yourself (even the Windows GUI `.exe`) and let any AI client attach/detach to your live open window at any time.

Both transports drive the live Swing GUI on the EDT without blocking modal dialogs (or run headless with `--headless`).

### Launching MCP (JAR, Maven, or Windows EXE)

#### 1. Localhost HTTP — Attach AI to Your Running Editor Window (`--mcp-http`)

Start the desktop editor yourself via JAR, Maven, or even the Windows GUI `.exe`:

```bash
# From shaded JAR
java -Xmx4g -jar iam-image-annotator-app/target/iam-image-annotator-app-1.0.0-SNAPSHOT.jar --mcp-http -f /path/to/images

# From Windows desktop GUI EXE (no console window)
iam-image-annotator-app-1.0.0-SNAPSHOT.exe --mcp-http -f C:/path/to/images

# Optional custom port & Bearer token
java -Xmx4g -jar iam-image-annotator-app/target/iam-image-annotator-app-1.0.0-SNAPSHOT.jar --mcp-http --mcp-port 39271 --mcp-token my-secret
```

Then connect any Streamable HTTP MCP client (such as Cursor `.cursor/mcp.json`) to your live editor:

```json
{
  "mcpServers": {
    "iam-image-annotator": {
      "url": "http://127.0.0.1:39271/mcp"
    }
  }
}
```

If `--mcp-token` is set, include `"headers": { "Authorization": "Bearer my-secret" }`.

#### 2. Stdio — Shaded JAR (`--mcp`, cross-platform)

Build once with `mvn package`, then configure your MCP client (e.g., Cursor `.cursor/mcp.json` or Claude Desktop):

```json
{
  "mcpServers": {
    "iam-image-annotator": {
      "command": "java",
      "args": [
        "-Xmx4g",
        "-jar",
        "/absolute/path/to/iam-image-annotator-app/target/iam-image-annotator-app-1.0.0-SNAPSHOT.jar",
        "--mcp",
        "-f",
        "/absolute/path/to/images"
      ]
    }
  }
}
```

#### 3. Stdio — Maven (development, directly from source)

Compile first so Maven does not write build logs to `stdout`, then launch with the `mcp` profile (`-q -Pmcp exec:java`,
not `exec:exec`):

```bash
mvn -pl iam-image-annotator-app compile
mvn -q -Pmcp -pl iam-image-annotator-app exec:java -Dmcp.args="--mcp -f /absolute/path/to/images"
```

```json
{
  "mcpServers": {
    "iam-image-annotator": {
      "command": "mvn",
      "cwd": "/absolute/path/to/iam-image-annotator",
      "env": { "MAVEN_OPTS": "-Xmx4g" },
      "args": [
        "-q", "-Pmcp", "-pl", "iam-image-annotator-app", "exec:java",
        "-Dmcp.args=--mcp -f /absolute/path/to/images"
      ]
    }
  }
}
```

#### 4. Stdio — Windows CLI EXE (`publish` profile)

Build both Windows Launch4j executables (`-Xmx4G` embedded) with `mvn -Ppublish clean install`. The same `publish`
profile also builds the bundled-JRE archives listed in [Requirements & Build](#requirements--build):

| Executable (`iam-image-annotator-app/target/`)   | Header                                 | Purpose                                                                              |
|--------------------------------------------------|----------------------------------------|--------------------------------------------------------------------------------------|
| `iam-image-annotator-app-1.0.0-SNAPSHOT.exe`     | `gui` (`javaw.exe`, single-instance)   | Desktop GUI double-click (no console window; **do not use for `--mcp`**)             |
| `iam-image-annotator-app-1.0.0-SNAPSHOT-cli.exe` | `console` (`java.exe`, multi-instance) | **MCP stdio (`--mcp`)**, `--headless`, `--help`, `--version`, and terminal CLI usage |

```json
{
  "mcpServers": {
    "iam-image-annotator": {
      "command": "C:/absolute/path/to/iam-image-annotator-app/target/iam-image-annotator-app-1.0.0-SNAPSHOT-cli.exe",
      "args": ["--mcp", "-f", "C:/absolute/path/to/images"]
    }
  }
}
```

### Image & Zone Data Model for AI

- **Pure Base64 PNG without zones (`get_image_png`)** — always returns the untouched base image (`iBSE` / raw raster,
  zero overlays) as a native MCP `image` content block (`image/png`) plus JSON metadata (`width`, `height`,
  `originalWidth`, `originalHeight`, `scaleFactor`, `crop`, `cropPixels`). Supports optional `maxDimension` downscaling
  for 4K+ images and normalized `crop` or `zoneKey`+`padding` zoom-in for small objects.
- **Visual QA preview (`get_annotated_preview_png`)** — optional non-destructive rendered overlay PNG with
  `#index className` badges (`showLabels`), numbered handle indices (`showVertexIndices`), and an adaptive full-image
  `[0.0, 1.0]` coordinate ruler grid (`showCoordinateGrid`) for visual alignment verification.
- **Separate JSON zones & states (`get_zones`, `get_annotations_json`)** — returns every zone's `key`, `index`,
  `className`, `type`, `fillColor`, `locked`, `visible`, `selected`, `handleCount`, `areaRatio`, normalized `bounds`,
  `pixelBounds`, and normalized `coords` (plus exact pretty-printed `iANN` JSON).

### Available MCP Tools & Resources

The server exposes **42 tools** covering all editor operations and menu actions:

| Category                                    | Tools                                                                                                                                                                                                                                                                                                                                           |
|---------------------------------------------|-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| **Workspace & file tree**                   | `get_workspace_state`, `open_folder`, `list_folder_images` (marked/unmarked status + per-image `classes[]` & `classCounts{}`), `refresh_tree`, `select_tree_paths`, `reveal_in_tree`, `select_non_annotated_images`, `select_images_by_class`, `search_all_classes`, `delete_paths` (requires `confirm: true`, restricted inside opened folder) |
| **Image lifecycle**                         | `open_image`, `focus_image`, `save_image`, `save_image_as`, `save_all_images`, `close_image`, `close_all_images`                                                                                                                                                                                                                                |
| **Image & zone inspection**                 | `get_image_png`, `get_annotated_preview_png`, `get_zones`, `get_annotations_json`                                                                                                                                                                                                                                                               |
| **Zone & group editing**                    | `add_zone`, `update_zone`, `delete_zone`, `replace_zones`, `rename_class`, `select_zone`, `translate_zone`, `rotate_zone`, `edit_zone_vertex` (`move`/`add`/`remove`), `reorder_zone` (`up`/`down`/`to_index`), `create_group`, `rename_group`, `delete_group`, `magic_wand_select`                                                             |
| **History, view, tools, export & settings** | `undo`, `redo`, `set_view_options`, `set_active_tool`, `export_dataset` (`yolo_bounding`, `yolo_obb`, `yolo_segment`, `json`), `get_settings`, `set_look_and_feel`                                                                                                                                                                              |

**MCP Resources (`resources/list`, `resources/read`):**

- `annotator://workspace/state` (`application/json`)
- `annotator://focused/image.png` (`image/png` Base64 pure PNG blob)
- `annotator://focused/annotations.json` (`application/json`)

### Agent Skills (`SKILL/`)

Ready-to-use Agent Skills for operating the MCP server live in [`SKILL/`](SKILL/README.md):

- [SKILL/README.md](SKILL/README.md) — MCP setup for JAR, Maven, and Windows EXE + skill installation.
- [SKILL/iam-annotator-mcp/SKILL.md](SKILL/iam-annotator-mcp/SKILL.md) + [reference.md](SKILL/iam-annotator-mcp/reference.md) —
  Core editor & zone control, pure PNG + QA preview workflow, and full tool/schema reference.
- [SKILL/iam-annotator-dataset-workflow/SKILL.md](SKILL/iam-annotator-dataset-workflow/SKILL.md) + [examples.md](SKILL/iam-annotator-dataset-workflow/examples.md) —
  Batch annotation, class auditing/renaming, Magic Wand, and YOLO/JSON export workflows.

---

## Requirements & Build

- **JDK 21** or newer
- **Maven 3.9+**

Build and run all tests (produces the shaded runnable JAR at
`iam-image-annotator-app/target/iam-image-annotator-app-1.0.0-SNAPSHOT.jar`):

```bash
mvn clean package
```

Run tests only:

```bash
mvn test
```

Distribution packages can bundle a compatible Java runtime, so a separate Java install is optional for those builds.

Build OS distribution packages (bundled JRE archives, Windows Launch4j `.exe` files, macOS DMG, Linux AppImage):

```bash
mvn clean install -Ppublish,appimage
```

That command writes the following artifacts under `iam-image-annotator-app/target/`:

| Package                         | File                                                            |
|---------------------------------|-----------------------------------------------------------------|
| Cross-platform JAR              | `iam-image-annotator-app-1.0.0-SNAPSHOT.jar`                    |
| Windows GUI EXE without JRE     | `iam-image-annotator-app-1.0.0-SNAPSHOT.exe`                    |
| Windows CLI/MCP EXE without JRE | `iam-image-annotator-app-1.0.0-SNAPSHOT-cli.exe`                |
| Windows archive with JRE        | `iam-image-annotator-app-1.0.0-SNAPSHOT-windows-jdk-amd64.zip`  |
| Linux archive with JRE          | `iam-image-annotator-app-1.0.0-SNAPSHOT-linux-jdk-amd64.tar.gz` |
| Linux AppImage                  | `iam-image-annotator-app-1.0.0-SNAPSHOT-x86_64.AppImage`        |
| macOS DMG without JRE           | `iam-image-annotator-app-1.0.0-SNAPSHOT.dmg`                    |
| macOS amd64 archive with JRE    | `iam-image-annotator-app-1.0.0-SNAPSHOT-macos-jdk-amd64.zip`    |
| macOS arm64 archive with JRE    | `iam-image-annotator-app-1.0.0-SNAPSHOT-macos-jdk-aarch64.zip`  |

The Windows archive with JRE contains `iamimageannotator.exe` for the desktop GUI and `iamimageannotator-cli.exe` for
CLI/MCP stdio. Linux and macOS bundled launchers pass through CLI arguments, including `--mcp`.

The `publish` profile needs network access to download BellSoft JDK images. The `appimage` profile needs `appimagetool`
on `PATH` and the Linux JRE produced by `publish`.

---

## Running the Desktop GUI

### From Maven (development)

Starts the GUI with a **4 GB** heap (`-Xmx4g`), using the same JDK as Maven:

```bash
mvn -pl iam-image-annotator-app compile exec:exec
```

### From the shaded JAR

```bash
java -Xmx4g -jar iam-image-annotator-app/target/iam-image-annotator-app-1.0.0-SNAPSHOT.jar
```

Optionally pass an initial folder or image file directly:

```bash
java -Xmx4g -jar iam-image-annotator-app/target/iam-image-annotator-app-1.0.0-SNAPSHOT.jar /path/to/images
```

Use a larger heap (`-Xmx8g`, etc.) when keeping many high-resolution images open simultaneously.

---

## Documentation

| Document                                                     | Description                                                            |
|--------------------------------------------------------------|------------------------------------------------------------------------|
| [docs/README.md](docs/README.md)                             | Documentation index                                                    |
| [docs/annotated-png-format.md](docs/annotated-png-format.md) | Embedded PNG chunk layout (`iBSE` + `iANN`) and annotation JSON schema |
| [SKILL/README.md](SKILL/README.md)                           | Agent Skills and MCP client configuration (JAR, Maven, Windows EXE)    |

---

## License

Apache License 2.0 — see [LICENSE](LICENSE).
