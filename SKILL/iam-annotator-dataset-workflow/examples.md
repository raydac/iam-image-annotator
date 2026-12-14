# IAM Image Annotator MCP — Workflow Examples

## Example 1 — Open Folder, Inspect Marked vs Unmarked Images & Classes, and Replace Zones

1. Open folder (or inspect already-opened folder):

```json
{ "name": "open_folder", "arguments": { "path": "/path/to/images" } }
```

2. Get all marked and non-marked images in the file tree with each image's class list:

```json
{ "name": "list_folder_images", "arguments": { "filter": "all" } }
```

3. Fetch pure Base64 PNG (no annotation overlays; pass `maxDimension` for large 4K images):

```json
{ "name": "get_image_png", "arguments": { "maxDimension": 1280 } }
```

4. Fetch current zones and states as separate JSON:

```json
{ "name": "get_zones", "arguments": {} }
```

5. Visually verify existing or edited alignment with `#index` labels and `[0..1]` coordinate ruler:

```json
{
  "name": "get_annotated_preview_png",
  "arguments": {
    "maxDimension": 1280,
    "showLabels": true,
    "showCoordinateGrid": true
  }
}
```

6. Replace all unlocked zones atomically (preserving locked ones):

```json
{
  "name": "replace_zones",
  "arguments": {
    "preserveLocked": true,
    "zones": [
      {
        "className": "coin",
        "type": "rectangle",
        "fillColor": "#E53935",
        "coords": { "x": 0.12, "y": 0.18, "width": 0.24, "height": 0.28 }
      },
      {
        "className": "card",
        "type": "obb",
        "fillColor": "#1E88E5",
        "coords": {
          "corners": [
            { "x": 0.50, "y": 0.20 },
            { "x": 0.85, "y": 0.25 },
            { "x": 0.80, "y": 0.72 },
            { "x": 0.45, "y": 0.67 }
          ]
        }
      }
    ]
  }
}
```

7. Save annotated PNG and close tab:

```json
{ "name": "save_image", "arguments": {} }
```

```json
{ "name": "close_image", "arguments": {} }
```

## Example 2 — Magic Wand Auto-Polygon and Vertex Refinement

1. Preview Magic Wand contour at normalized `(0.45, 0.52)`:

```json
{
  "name": "magic_wand_select",
  "arguments": {
    "x": 0.45,
    "y": 0.52,
    "mode": "color",
    "tolerance": 0.25,
    "smoothness": 0.35,
    "createZone": false
  }
}
```

2. Create the polygon zone once parameters fit:

```json
{
  "name": "magic_wand_select",
  "arguments": {
    "x": 0.45,
    "y": 0.52,
    "mode": "color",
    "tolerance": 0.25,
    "smoothness": 0.35,
    "createZone": true,
    "className": "leaf"
  }
}
```

3. Move vertex `2` and toggle grid + class names:

```json
{
  "name": "edit_zone_vertex",
  "arguments": {
    "zoneKey": "<key-from-magic_wand_select>",
    "action": "move",
    "vertexIndex": 2,
    "x": 0.61,
    "y": 0.48
  }
}
```

```json
{
  "name": "set_view_options",
  "arguments": { "gridVisible": true, "classNamesVisible": true, "zoom": 1.5 }
}
```

## Example 3 — Export Selected Folder to YOLO Segmentation Dataset

1. Check discovered classes:

```json
{ "name": "search_all_classes", "arguments": {} }
```

2. Export dataset:

```json
{
  "name": "export_dataset",
  "arguments": {
    "format": "yolo_segment",
    "destinationFolder": "/tmp/dataset-yolo-seg",
    "firstClassId": 0
  }
}
```
