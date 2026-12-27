![IAM Image Annotator showing a car with outlined bodywork, wheels and headlights, and green edit handles on the rear wing](docs/iam_image_annotator_window.jpg)   
[![License Apache 2.0](https://img.shields.io/badge/license-Apache%20License%202.0-green.svg)](http://www.apache.org/licenses/LICENSE-2.0)
[![Java 21+](https://img.shields.io/badge/java-21%2b-green.svg)](https://bell-sw.com/pages/downloads/#jdk-21-lts)   
[![Arthur's Acres Animal Sanctuary — donate](arthur_sanctuary_banner.png)](https://www.arthursacresanimalsanctuary.org/donate)

# IAM Image Annotator

**Label images for object detection and segmentation on Windows, Linux or macOS.**

IAM saves the clean image, editable labels and a preview in **one PNG**. Send that file to a teammate
and they can see the marked regions in any photo viewer. Reopen it in IAM to refine the shapes or
export a YOLO dataset without drawing the labels onto the training images.

**[Get started](#get-started)** · [Editing tools](#editing-tools) · [Export a dataset](#export-a-dataset) ·
[Export the current image](#export-the-current-image) ·
[AI assistants](#connect-an-ai-assistant) · [Build from source](#build-from-source)

## Get started

Check [GitHub Releases](https://github.com/raydac/iam-image-annotator/releases) for a package with Java included,
or [build the runnable JAR](#build-from-source).

- **Windows (x64)** — Extract the Windows ZIP and double-click `iamimageannotator.exe`.
- **macOS** — Choose the `aarch64` ZIP for Apple silicon or `amd64` for Intel. Unzip it and open
  `IamImageAnnotator.app`.
- **Linux (x64)** — Make the AppImage executable and run it, or extract the `.tar.gz` and run `./run.sh` inside the
  folder.

The standalone JAR, Windows EXEs and macOS DMG require **Java 21 or newer**.

### Label your first image

1. Choose **File → Open Folder** and double-click a PNG or JPEG in the file tree.
2. Choose **Rectangle** and drag a box around an object, such as a wheel.
3. Switch to **Select**, double-click the box and give it a class name, such as `wheel`.
4. Choose **File → Save as…** and save a new PNG. This keeps your source file unchanged.
5. Open the new PNG in a photo viewer to see the box. Reopen it in IAM to move the box or change its label.

**Save** (`Ctrl+S` or `Cmd+S`) updates a PNG in place. For a JPEG such as `car.jpg`, IAM writes `car.png`
and leaves the JPEG untouched. Keep the PNG when sharing editable work: other image editors may strip the
embedded annotations when they resave it.

## Editing tools

- **Trace an irregular object.** Click around its edge with **Polygon** and press `Enter` to close it.
  For a region with a consistent color, click with **Magic Wand** and use the wheel to adjust tolerance.
- **Fit a rotated object.** Draw an oriented bounding box (OBB) around a tilted object instead of including
  the background in a larger upright box.
- **Label an object in pieces.** If a post hides the middle of a car, outline the two visible parts separately.
  Use **Group link** and press `Enter` to export them as one object.
- **Review a folder.** Find images you missed with **Edit → Select all non annotated** or check every
  `wheel` label with **Edit → Select images by class…**.

<details>
<summary><strong>Drawing shortcuts, layers, crop and resize</strong></summary>

### Drawing and navigation

- **Select tool** — pick shapes, Shift+drag a body to move it, drag individual vertices/corners, rotate via centroid
  handle, double-click to edit class name & fill color; high-contrast dual-layer black/white casing keeps edges and
  handles visible on saturated backgrounds. Dragging a body without Shift only selects it, so accidental moves are
  avoided.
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
- **Copy and paste** — **Edit → Copy Shape** (`Ctrl+C` / `Cmd+C`) copies the selected shape; **Edit → Paste Shape**
  (`Ctrl+V` / `Cmd+V`) pastes it into the active editor. Pasting into another open image keeps the same relative
  position, class name and fill color. Repeated pastes in the same image are offset so each copy stays visible.
- **Undo / Redo** — full per-image checkpoint stack (`Ctrl+Z` / `Ctrl+Y` or `Cmd+Z` / `Cmd+Y`), including lazy drag
  checkpoints and `Esc` mid-drag cancel.

### Labels, layers and files

- The file tree shows images with a single extension. Rename `image.extra.png` to `image_extra.png` if it doesn't
  appear.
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

</details>

<details>
<summary><strong>How the PNG stores the preview, clean image and labels</strong></summary>

Standard viewers display a preview with the annotations drawn on top. Hidden regions appear as dashed
outlines in this preview. IAM reads two additional PNG chunks to recover the editable version:

- `iBSE` holds the lossless base image without overlays.
- `iANN` holds the JSON annotations, including shapes, groups, class names, colors, visibility and locks.

Coordinates are relative to the image width and height, from `0` to `1`. See the
[PNG format and JSON schema](docs/annotated-png-format.md) for rectangles, polygons, oriented boxes
and 2D pose keypoints.

</details>

## Export a dataset

Select images or folders in the file tree, choose **File → Export as…**, then pick a format and an empty
destination folder. IAM includes subfolders and uses the latest edits in open tabs, even before you save.

| Your goal                             | Choose              | What you get                                                      |
|---------------------------------------|---------------------|-------------------------------------------------------------------|
| Locate each object                    | YOLO bounding boxes | An upright box around each object                                 |
| Preserve the angle of a tilted object | YOLO OBB            | Four corners per oriented box; other shape types are skipped      |
| Trace each object's outline           | YOLO segmentation   | A polygon per object, including linked parts                      |
| Use the labels in your own tools      | JSON                | One file per annotated image, including groups and pose keypoints |

YOLO exports include **clean JPEGs, text labels and `data.yaml`**. IAM skips hidden regions and targets
an 80/20 training and validation split, keeping near-duplicate images together. Check the reported counts:
a small set or a rare class may have no validation examples.

## Export the current image

Open an image, choose **File → Export image as…**, and save an SVG. You can type a file name with or
without an extension: IAM adds `.svg` when the name has none, and asks before replacing an existing
file. The file contains the current picture as JPEG plus the visible shapes in their fill colors at
half transparency. Class names are stored as SVG object names and are not drawn on the image. Linked
parts of one object are saved as a single SVG group. The menu item stays disabled until an editor tab
is open.

This is separate from **File → Export as…**, which builds a dataset from the selected tree files.

<details>
<summary><strong>Export formats, class IDs and train/validation rules</strong></summary>

### YOLO files and label syntax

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

### Training and validation split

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

### JSON export

The `json` exporter writes one UTF-8 `.json` file per annotated image using the
[embedded annotation schema](docs/annotated-png-format.md). It skips images without annotations.
Use JSON to keep pose keypoints: YOLO detection and segmentation export only the pose box.

</details>

## Connect an AI assistant

You can use the editor on its own or connect an assistant through the **Model Context Protocol (MCP)**.
For example, ask it to review a folder before you export:

> List images that have no labels. Then show me the class names and flag possible duplicates
> like `wheel` and `wheels`. Don’t change any files.

Use `--mcp-http` to let a client connect to an open editor at `http://127.0.0.1:39271/mcp`, or `--mcp` to let the
client start its own session over standard input and output. Add `--headless` to run without a window.
Only connect clients you trust: they can edit images and save files.

[Client setup](SKILL/README.md) · [Tool reference](SKILL/iam-annotator-mcp/reference.md) ·
[Example workflows](SKILL/iam-annotator-dataset-workflow/examples.md)

<details>
<summary><strong>Command-line options</strong></summary>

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

</details>

<details>
<summary><strong>MCP configuration examples for HTTP, JAR, Maven and Windows</strong></summary>

### Connect to a running editor over HTTP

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

### Start the JAR over stdio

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

### Start from source over stdio

Compile first so Maven does not write build logs to `stdout`, then launch with the `mcp` profile (`-q -Pmcp exec:java`,
not `exec:exec`):

```bash
mvn -pl iam-image-annotator-app -am compile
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

### Start the Windows console launcher over stdio

Build both Windows Launch4j executables with `mvn -Ppublish clean install`.
Use the standalone console executable for stdio:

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

</details>

<details>
<summary><strong>MCP tools, resources and agent skills</strong></summary>

### Images and annotations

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

The server exposes tools for these tasks:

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

</details>

## Build from source

Use **JDK 21+** and **Apache Maven 3.9+**. From the repository root, build and start the editor:

```bash
mvn clean package
java -Xmx4g -jar iam-image-annotator-app/target/iam-image-annotator-app-1.0.0-SNAPSHOT.jar
```

Append a folder or image path to the Java command to open it on startup. The build runs the tests;
use `mvn test` to run them separately.

<details>
<summary><strong>Build packages for Windows, Linux and macOS</strong></summary>

Use `mvn clean install -Ppublish` for the archives, Windows executables and macOS DMG.
On Linux, install `appimagetool` on your `PATH` and add the `appimage` profile to build the AppImage too:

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

The `publish` profile downloads BellSoft JDKs and the Go toolchain for the Windows launchers on first use.
The Windows ZIP includes `iamimageannotator.exe` for the desktop and `iamimageannotator-cli.exe` for the terminal.

</details>

---

[PNG format and JSON schema](docs/annotated-png-format.md) · [Apache License 2.0](LICENSE) · [Back to top](#iam-image-annotator)
