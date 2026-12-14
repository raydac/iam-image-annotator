---
name: iam-annotator-dataset-workflow
description: Runs multi-image annotation, class auditing/normalization, Magic Wand batch labeling, and YOLO/JSON dataset export workflows using IAM Image Annotator MCP tools. Use when annotating a folder of images, finding unlabeled images, cleaning class names across a dataset, or exporting Ultralytics YOLO (detect, OBB, segment) or JSON datasets.
---

# IAM Image Annotator — Dataset & Batch Workflows

Use these structured workflows when processing an entire image folder or preparing a YOLO/JSON training dataset through
the IAM Image Annotator MCP server.

## Workflow 1 — Batch Annotate Unlabeled Images

```
Task Progress:
- [ ] Step 1: Open target folder (open_folder) or confirm current folder (get_workspace_state)
- [ ] Step 2: Inspect marked vs non-marked images and per-image class lists (list_folder_images)
- [ ] Step 3: Check existing class vocabulary (allClasses from list_folder_images or search_all_classes) to stay consistent
- [ ] Step 4: For each unlabeled image: open -> get_image_png -> add_zone/replace_zones -> verify -> save_image -> close_image
- [ ] Step 5: Re-run list_folder_images to confirm coverage and class distribution
```

Guidelines:

- Always close finished images (`close_image`) during large batches to keep JVM memory low on 4K datasets.
- Before creating new classes, call `search_all_classes` across the folder so spelling and casing stay consistent with
  existing annotations.
- For flat/high-contrast subjects, try `magic_wand_select` with `createZone: false` first to inspect contour point
  count, tune `tolerance` / `smoothness` / `mode`, then call with `createZone: true`.

## Workflow 2 — Audit and Normalize Class Names Across a Folder

1. Call `search_all_classes` on the folder (pass `paths: [openedFolder]` or rely on folder default) to list all unique
   classes.
2. For each typo or legacy class name to rename:
    - Call `select_images_by_class` with `className: "<old>"` to get every matching image path.
    - Open the matching images with `open_image` (in manageable batches if there are many).
    - Call `rename_class` with `oldClassName`, `newClassName`, `scope: "open"`, and `includeLocked` as requested.
    - Call `save_all_images`, then `close_all_images`.
3. Re-run `search_all_classes` to verify the old class name no longer appears.

## Workflow 3 — Export YOLO or JSON Datasets

Supported `export_dataset` formats:

- `yolo_bounding` — Ultralytics detect dataset (`images/{train,val}`, `labels/{train,val}`, `data.yaml`)
- `yolo_obb` — Oriented bounding boxes (exports visible `obb` zones)
- `yolo_segment` — Segmentation polygons (exports visible `rectangle`, `polygon`, `obb`, and `pose2d` boxes; `data.yaml`
  includes `task: segment` and `nc`)
- `json` — One JSON file per annotated image

Steps:

1. Run `search_all_classes` to verify the exact class list before export. (YOLO exporters normalize names to
   `[a-z0-9_]+` on export without mutating source PNGs.)
2. Decide image selection:
    - Pass explicit `paths` (files and/or folders) to `export_dataset`, OR
    - Select paths in the tree first (`select_tree_paths` / `select_images_by_class`).
3. Note: `export_dataset` includes **open unsaved editor sessions**, skips plain/unannotated images, and ignores hidden
   zones (`visible: false`).
4. Call `export_dataset` with `format`, `destinationFolder`, and optional `firstClassId` (default `0`).
5. Inspect `detectedClassIds` in the tool response to confirm the exported class ID mapping.

## Additional Resources

- For concrete tool call sequences and JSON payloads, see [examples.md](examples.md).
