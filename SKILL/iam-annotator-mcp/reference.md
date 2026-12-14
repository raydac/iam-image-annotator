# IAM Image Annotator MCP — Tool & Schema Reference

## MCP Resources

| URI                                    | MIME Type          | Content                                                                        |
|----------------------------------------|--------------------|--------------------------------------------------------------------------------|
| `annotator://workspace/state`          | `application/json` | Opened folder, image list, selected tree paths, open tabs, focused image       |
| `annotator://focused/image.png`        | `image/png`        | Pure Base64 PNG blob of the focused image without annotation zones             |
| `annotator://focused/annotations.json` | `application/json` | Current zones, class names, states, and normalized coords of the focused image |

## Shape Coordinate Formats (Normalized `[0.0, 1.0]`)

### `rectangle`

```json
{ "x": 0.10, "y": 0.20, "width": 0.35, "height": 0.50 }
```

- `x, y`: top-left corner in `[0.0, 1.0]`; `width, height > 0`; `x + width <= 1.0`, `y + height <= 1.0`.

### `polygon`

```json
{
  "points": [
    { "x": 0.20, "y": 0.15 },
    { "x": 0.75, "y": 0.10 },
    { "x": 0.80, "y": 0.60 },
    { "x": 0.25, "y": 0.55 }
  ]
}
```

- Requires at least 3 vertices in order.

### `obb` (Oriented Bounding Box)

```json
{
  "corners": [
    { "x": 0.30, "y": 0.40 },
    { "x": 0.70, "y": 0.35 },
    { "x": 0.65, "y": 0.75 },
    { "x": 0.25, "y": 0.70 }
  ]
}
```

- Requires exactly 4 non-degenerate corners; automatically normalized clockwise.

### `pose2d`

```json
{
  "x": 0.15,
  "y": 0.10,
  "width": 0.40,
  "height": 0.85,
  "points": [
    { "x": 0.32, "y": 0.18 },
    { "x": 0.28, "y": 0.45, "v": 0 },
    { "x": 0.35, "y": 0.70, "v": 2 }
  ]
}
```

- Bounding box (`x`, `y`, `width`, `height`) plus optional keypoints `points` (`v`: `0` = unlabeled, `2` = visible
  default).
- Vertex handles `0..3` are bbox corners; `4+` are keypoints.

## Complete Tool Catalog

### Workspace & File Tree

| Tool                          | Required Args      | Optional Args                                           | Purpose                                                                                                                                           |
|-------------------------------|--------------------|---------------------------------------------------------|---------------------------------------------------------------------------------------------------------------------------------------------------|
| `get_workspace_state`         | —                  | `includeAnnotationSummary`                              | Folder, image list (with optional `annotated`, `classes`, `classCounts`), tree selection, open tabs, focused image                                |
| `open_folder`                 | `path`             | `includeAnnotationSummary`                              | Open root folder (`File > Open Folder`), optionally with marked/unmarked + per-image class summary                                                |
| `list_folder_images`          | —                  | `filter` (`all`\|`annotated`\|`non_annotated`), `paths` | List file tree images with `fileName`, `relativePath`, `annotated`, `annotationCount`, per-image `classes[]`, `classCounts{}`, and summary counts |
| `refresh_tree`                | —                  | —                                                       | Reload file tree from disk                                                                                                                        |
| `select_tree_paths`           | `paths`            | —                                                       | Programmatically select tree paths                                                                                                                |
| `reveal_in_tree`              | —                  | `path`                                                  | Reveal focused or specified image in tree                                                                                                         |
| `select_non_annotated_images` | —                  | —                                                       | Scan folder & select images with 0 zones (`Edit > Select all non annotated`)                                                                      |
| `select_images_by_class`      | `className`        | —                                                       | Scan folder case-insensitively & select matches (`Edit > Select images by class`)                                                                 |
| `search_all_classes`          | —                  | `paths`                                                 | Collect unique class names (`Edit > Search all classes`)                                                                                          |
| `delete_paths`                | `paths`, `confirm` | —                                                       | Delete files/subfolders strictly inside opened folder (`confirm: true` required)                                                                  |

### Image Session Lifecycle

| Tool               | Required Args | Optional Args            | Purpose                                                        |
|--------------------|---------------|--------------------------|----------------------------------------------------------------|
| `open_image`       | `path`        | —                        | Open PNG/JPG/JPEG and focus its tab                            |
| `focus_image`      | `path`        | —                        | Focus an already-open tab                                      |
| `save_image`       | —             | `path`                   | Save annotated PNG (`File > Save`)                             |
| `save_image_as`    | `targetPath`  | `path`                   | Save annotated PNG to new path (`File > Save as...`)           |
| `save_all_images`  | —             | —                        | Save all dirty open sessions (`File > Save All`)               |
| `close_image`      | —             | `path`, `discardUnsaved` | Close open tab (blocks if dirty unless `discardUnsaved: true`) |
| `close_all_images` | —             | `discardUnsaved`         | Close all tabs                                                 |

### Pure Image, Visual QA Preview & Zones Inspection

| Tool                        | Required Args | Optional Args                                                                                                                                                          | Purpose                                                                                                                                                        |
|-----------------------------|---------------|------------------------------------------------------------------------------------------------------------------------------------------------------------------------|----------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `get_image_png`             | —             | `path`, `maxDimension`, `crop`, `zoneKey`, `padding`, `includeBase64InJson`                                                                                            | Pure Base64 PNG without zones (supports downscaling & region/zone zoom-in; returns `originalWidth`/`originalHeight`/`crop`/`cropPixels`)                       |
| `get_annotated_preview_png` | —             | `path`, `maxDimension`, `crop`, `zoneKey`, `padding`, `showLabels`, `showVertexIndices`, `showCoordinateGrid`, `showHidden`, `highlightZoneKey`, `includeBase64InJson` | Rendered visual QA PNG with zone overlays, `#index className` badges, numbered vertex indices, and adaptive full-image `[0..1]` coordinate ruler grid          |
| `get_zones`                 | —             | `path`                                                                                                                                                                 | Zones array (`key`, `index`, `className`, `type`, `fillColor`, `locked`, `visible`, `selected`, `handleCount`, `areaRatio`, `bounds`, `pixelBounds`, `coords`) |
| `get_annotations_json`      | —             | `path`                                                                                                                                                                 | Pretty-printed `iANN` JSON (`Edit > Show JSON`)                                                                                                                |

### Zone Creation, Editing, Transforms & Magic Wand

| Tool                | Required Args                                  | Optional Args                                                                                                                                       | Purpose                                                                                                                                |
|---------------------|------------------------------------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------|----------------------------------------------------------------------------------------------------------------------------------------|
| `add_zone`          | `type`, `coords`                               | `className`, `fillColor`, `locked`, `visible`, `select`, `path`                                                                                     | Create one zone with undo checkpoint                                                                                                   |
| `update_zone`       | `zoneKey`                                      | `className`, `type`, `coords`, `fillColor`, `locked`, `visible`, `path`                                                                             | Edit existing zone properties/geometry                                                                                                 |
| `delete_zone`       | `zoneKey`                                      | `force`, `path`                                                                                                                                     | Remove zone (`force: true` overrides lock)                                                                                             |
| `replace_zones`     | `zones`                                        | `preserveLocked`, `path`                                                                                                                            | Replace all zones atomically (single undo checkpoint)                                                                                  |
| `rename_class`      | `oldClassName`, `newClassName`                 | `scope` (`image`\|`open`), `includeLocked`, `path`                                                                                                  | Case-insensitive class rename preserving fill colors                                                                                   |
| `select_zone`       | —                                              | `zoneKey`, `vertexIndex`, `path`                                                                                                                    | Select zone/handle or clear selection when `zoneKey` omitted                                                                           |
| `translate_zone`    | `zoneKey`, `dx`, `dy`                          | `path`                                                                                                                                              | Translate zone within `[0..1]` bounds                                                                                                  |
| `rotate_zone`       | `zoneKey`, `angleDegrees`                      | `path`                                                                                                                                              | Rotate around centroid (`rectangle` becomes `obb`)                                                                                     |
| `edit_zone_vertex`  | `zoneKey`, `action` (`move`\|`add`\|`remove`)  | `vertexIndex`, `x`, `y`, `path`                                                                                                                     | Move, insert at exact `(x, y)` (on nearest edge when `vertexIndex` omitted, or at explicit `vertexIndex`), or remove a vertex/keypoint |
| `reorder_zone`      | `zoneKey`, `action` (`up`\|`down`\|`to_index`) | `targetIndex`, `path`                                                                                                                               | Change draw/layer order                                                                                                                |
| `create_group`      | `memberKeys`                                   | `className`, `path`                                                                                                                                 | Link 2+ shapes into one class group (defaults class to first member)                                                                   |
| `rename_group`      | `groupKey`, `className`                        | `path`                                                                                                                                              | Rename an existing shape group                                                                                                         |
| `delete_group`      | `groupKey`                                     | `path`                                                                                                                                              | Dissolve a group while keeping member shapes intact                                                                                    |
| `magic_wand_select` | `x`, `y`                                       | `coordinateSpace` (`normalized`\|`pixel`), `mode` (`color`\|`luminance`), `tolerance`, `smoothness`, `createZone`, `className`, `fillColor`, `path` | Flood-fill contour detection to preview or create polygon zone                                                                         |

### History, View, Tools, Export & Settings

| Tool                | Required Args                 | Optional Args                                                                           | Purpose                                                                                                                 |
|---------------------|-------------------------------|-----------------------------------------------------------------------------------------|-------------------------------------------------------------------------------------------------------------------------|
| `undo`              | —                             | `path`                                                                                  | Undo last edit (`Edit > Undo`)                                                                                          |
| `redo`              | —                             | `path`                                                                                  | Redo undone edit (`Edit > Redo`)                                                                                        |
| `set_view_options`  | —                             | `zoom`, `zoomAction` (`in`\|`out`\|`reset`), `gridVisible`, `classNamesVisible`, `path` | Adjust zoom, grid, and class label visibility                                                                           |
| `set_active_tool`   | —                             | `toolId`, `cancelDrawing`, `path`                                                       | Switch toolbar tool (`select`, `rectangle`, `polygon`, `obbox`, `mask-color`, `magic-wand`) and optionally cancel draft |
| `export_dataset`    | `format`, `destinationFolder` | `paths`, `firstClassId`                                                                 | Export `yolo_bounding`, `yolo_obb`, `yolo_segment`, or `json` (`File > Export as...`)                                   |
| `get_settings`      | —                             | —                                                                                       | App version/info and installed/current Swing Look & Feel                                                                |
| `set_look_and_feel` | `lookAndFeel`                 | —                                                                                       | Apply and persist Swing Look & Feel by name or class name                                                               |
