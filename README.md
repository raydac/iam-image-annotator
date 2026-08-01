# IAM Image Annotator

Desktop Swing application for labeling images and storing annotations **inside PNG files**.  
Open a folder of images, draw regions, save annotated PNGs, and export datasets for YOLO training (bounding boxes, OBB,
segmentation) or plain JSON.

Repository: [github.com/raydac/iam-image-annotator](https://github.com/raydac/iam-image-annotator)

---

## What it supports

### Images

| Format         | Role                                                              |
|----------------|-------------------------------------------------------------------|
| **PNG**        | Open, edit, and save with embedded annotations                    |
| **JPEG / JPG** | Open as source; **Save / Save As** always write annotated **PNG** |

Annotations live in private PNG chunks (`iANN` + `iBSE`). Standard viewers still show a composed preview; the editor
restores the original base image from the file. Details: [docs/annotated-png-format.md](docs/annotated-png-format.md).

### Annotation tools

- **Select** — pick, move, resize, rotate; add/remove vertices on polygons and OBB
- **Rectangle** — axis-aligned boxes
- **Polygon** — freeform masks (including from Magic Wand)
- **OBB** — oriented bounding boxes (four corners)
- **Magic Wand** — flood-fill → polygon contour
- **Mask color** — change fill color per region (with undo)

Also: per-region visibility and locking, layer stack dialog, class-name labels on the canvas, grid, zoom, undo/redo.

### Class labels

- Labels are **class names** (may repeat on one image for multiple instances)
- New shapes default to `class_N`; user-chosen names (e.g. `coin`) stay sticky for the next shapes
- Export normalizes names to `[a-z0-9_]+` for YOLO (source labels in the PNG are not rewritten)

### Export (`File → Export as…`)

Select images and/or folders in the file tree, then export:

| Export                  | Output                                                                                           |
|-------------------------|--------------------------------------------------------------------------------------------------|
| **YOLO bounding boxes** | Ultralytics detect layout: `images/{train,val}`, `labels/{train,val}`, `data.yaml`               |
| **YOLO OBB**            | Same layout; label lines are oriented box corners                                                |
| **YOLO segmentation**   | Same layout; polygon rows (`class x1 y1 x2 y2 …`); `data.yaml` includes `task: segment` and `nc` |
| **JSON**                | One JSON annotation file per annotated image                                                     |

Shared YOLO behavior:

- Skips plain / unannotated images and hidden regions
- Includes open unsaved editor tabs
- Train/val split ~80/20 with similarity-aware stratification over perceptual class-variant crops (near-exact duplicates
  stay together; rare variants prefer train)
- Base images written as JPEG (quality 95)
- Class map confirmation dialog before writing files

Segmentation mapping: rectangles and pose boxes → 4-corner polygons; polygons → vertices; OBB → corners.

### Other UI

- Folder file tree with refresh and multi-select helpers (`Edit → Select all non annotated`, `Select images by class`,
  `Search all classes`)
- Settings: choose installed Swing Look & Feel (remembered)
- Progress overlay for long open / save / export operations

---

## Requirements

- **JDK 21** or newer
- **Maven 3.9+** (any recent Maven that supports Java 21)

---

## How to build

From the repository root:

```bash
mvn clean package
```

That compiles the app module, runs tests, and produces a shaded runnable JAR:

```text
iam-image-annotator-app/target/iam-image-annotator-app-1.0.0-SNAPSHOT.jar
```

Run tests only:

```bash
mvn test
```

Optional Windows native launcher module is built only with the `publish` profile:

```bash
mvn -Ppublish clean package
```

---

## How to start

### From Maven (development)

Starts the GUI with a **4 GB** heap (`-Xmx4g`), using the same JDK as Maven:

```bash
mvn -pl iam-image-annotator-app compile exec:exec
```

### From the shaded JAR

After `mvn package`:

```bash
java -Xmx4g -jar iam-image-annotator-app/target/iam-image-annotator-app-1.0.0-SNAPSHOT.jar
```

Use a larger heap if you work with many large images.

### First steps in the UI

1. Open a folder of images in the file tree.
2. Double-click (or press Enter on) an image to edit.
3. Draw regions with Rectangle / Polygon / OBB / Magic Wand; set class names as needed.
4. **Save** embeds annotations into PNG (JPEG sources are saved as PNG).
5. Select files or folders → **File → Export as…** → choose YOLO or JSON → pick an output directory.

---

## Documentation

| Document                                                     | Description                                          |
|--------------------------------------------------------------|------------------------------------------------------|
| [docs/README.md](docs/README.md)                             | Documentation index                                  |
| [docs/annotated-png-format.md](docs/annotated-png-format.md) | Embedded PNG chunk layout and annotation JSON schema |

---

## License

Apache License 2.0 — see [LICENSE](LICENSE).
