package com.igormaznitsa.annotator.ui.editor;

import static java.lang.Math.max;
import static java.util.Objects.requireNonNull;

import com.igormaznitsa.annotator.api.model.AnnotationCoords;
import com.igormaznitsa.annotator.api.model.AnnotationEntry;
import com.igormaznitsa.annotator.api.model.AnnotationType;
import com.igormaznitsa.annotator.ui.api.EditorPanelContext;
import java.util.Locale;
import java.util.Optional;

public final class ShapeClipboardOperations {

  static final double PASTE_OFFSET_PX = 16.0;

  private ShapeClipboardOperations() {
  }

  public static boolean canCopy(final EditorPanelContext context) {
    return selectedVisibleEntry(requireNonNull(context, "context")).isPresent();
  }

  public static boolean canPaste(final ShapeClipboard clipboard, final EditorPanelContext context) {
    requireNonNull(clipboard, "clipboard");
    requireNonNull(context, "context");
    return clipboard.hasContent();
  }

  public static boolean copySelected(
      final ShapeClipboard clipboard,
      final EditorPanelContext context) {
    requireNonNull(clipboard, "clipboard");
    requireNonNull(context, "context");
    final Optional<AnnotationEntry> selected = selectedVisibleEntry(context);
    if (selected.isEmpty()) {
      context.updateStatus("Select a shape to copy");
      return false;
    }
    clipboard.store(context.session(), CopiedShape.from(selected.get()));
    context.updateStatus("Copied shape \"" + selected.get().id() + "\"");
    return true;
  }

  public static Optional<AnnotationEntry> paste(
      final ShapeClipboard clipboard,
      final EditorPanelContext context) {
    requireNonNull(clipboard, "clipboard");
    requireNonNull(context, "context");
    final Optional<CopiedShape> copied = clipboard.copied();
    if (copied.isEmpty()) {
      context.updateStatus("Nothing to paste");
      return Optional.empty();
    }
    final CopiedShape shape = copied.get();
    final AnnotationCoords coords = offsetForPaste(
        shape.coords(),
        shape.type(),
        clipboard.nextOffsetSteps(context.session()),
        context.image().getWidth(),
        context.image().getHeight());

    context.session().recordUndoCheckpoint();
    final AnnotationEntry pasted = context.session().document().create(
        shape.className(),
        shape.type(),
        shape.fillColorHex(),
        coords);
    context.session().rememberClassId(pasted.id());
    context.selectAnnotation(pasted.key());
    context.markDirty();
    if (context instanceof ImageCanvas canvas) {
      canvas.activateSelectTool();
    }
    context.refreshToolbarState();
    context.repaintCanvas();
    context.updateStatus(String.format(
        Locale.ROOT,
        "Pasted shape \"%s\"",
        pasted.id()));
    return Optional.of(pasted);
  }

  private static Optional<AnnotationEntry> selectedVisibleEntry(final EditorPanelContext context) {
    return context.selectedAnnotation()
        .flatMap(context.session().document()::findByKey)
        .filter(AnnotationEntry::visible);
  }

  private static AnnotationCoords offsetForPaste(
      final AnnotationCoords coords,
      final AnnotationType type,
      final int offsetSteps,
      final int imageWidth,
      final int imageHeight) {
    if (offsetSteps <= 0) {
      return coords;
    }
    final double dx = PASTE_OFFSET_PX * offsetSteps / max(1, imageWidth);
    final double dy = PASTE_OFFSET_PX * offsetSteps / max(1, imageHeight);
    final AnnotationCoords shifted = AnnotationSelectionEditor.translate(coords, type, dx, dy);
    if (!shifted.equals(coords)) {
      return shifted;
    }
    return AnnotationSelectionEditor.translate(coords, type, -dx, -dy);
  }
}
