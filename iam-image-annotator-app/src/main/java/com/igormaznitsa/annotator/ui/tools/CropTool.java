package com.igormaznitsa.annotator.ui.tools;

import com.igormaznitsa.annotator.api.model.NormPoint;
import com.igormaznitsa.annotator.ui.api.EditorPanelContext;
import com.igormaznitsa.annotator.ui.editor.EditorDraft;
import com.igormaznitsa.annotator.ui.editor.Geometry;
import com.igormaznitsa.annotator.ui.editor.ImageCanvas;
import com.igormaznitsa.annotator.ui.editor.MouseToolAdapter;
import java.awt.Cursor;
import java.awt.event.MouseEvent;
import java.util.Objects;
import java.util.function.BiConsumer;
import javax.swing.SwingUtilities;

public final class CropTool extends AbstractMouseEditTool {

  private static final double MIN_CROP_IMAGE_PX = 2.0;

  private final BiConsumer<ImageCanvas, NormPoint[]> cropApplier;
  private NormPoint start;
  private NormPoint pendingFrom;
  private NormPoint pendingTo;

  public CropTool(final BiConsumer<ImageCanvas, NormPoint[]> cropApplier) {
    this.cropApplier = Objects.requireNonNull(cropApplier, "cropApplier");
  }

  @Override
  public String id() {
    return "crop";
  }

  @Override
  public String tooltip() {
    return "Crop image: drag a rectangle, Enter to apply, Esc to cancel";
  }

  @Override
  public String iconFileName() {
    return "";
  }

  @Override
  protected boolean clearsSelectionOnActivate() {
    return true;
  }

  @Override
  public void activate(final EditorPanelContext context) {
    super.activate(context);
    context.updateStatus("Drag to select crop area (Enter apply, Esc cancel)");
  }

  @Override
  public void deactivate(final EditorPanelContext context) {
    this.clearDrawingState(context);
    super.deactivate(context);
  }

  @Override
  protected boolean hasDrawingInProgress(final EditorPanelContext context) {
    return this.start != null
        || this.pendingFrom != null
        || (context instanceof ImageCanvas canvas && canvas.hasDraft());
  }

  @Override
  protected void clearDrawingState(final EditorPanelContext context) {
    this.start = null;
    this.pendingFrom = null;
    this.pendingTo = null;
  }

  @Override
  public boolean cancelDrawing(final EditorPanelContext context) {
    if (this.hasDrawingInProgress(context)) {
      this.clearDrawingState(context);
      if (context instanceof ImageCanvas canvas) {
        canvas.clearDraft();
      }
      context.repaintCanvas();
      context.updateStatus("Crop area cleared — Esc again to exit crop mode");
      return true;
    }
    this.exitCropMode(context);
    return true;
  }

  @Override
  public boolean completeDrawing(final EditorPanelContext context) {
    if (!(context instanceof ImageCanvas canvas)) {
      return false;
    }
    if (this.pendingFrom == null || this.pendingTo == null) {
      context.updateStatus("Drag a crop rectangle on the image, then press Enter");
      return true;
    }
    final NormPoint[] bounds = Geometry.rectangleFromDrag(this.pendingFrom, this.pendingTo);
    this.clearDrawingState(context);
    canvas.clearDraft();
    this.cropApplier.accept(canvas, bounds);
    this.exitCropMode(context);
    return true;
  }

  @Override
  protected Cursor defaultCursor() {
    return Cursor.getPredefinedCursor(Cursor.CROSSHAIR_CURSOR);
  }

  @Override
  protected MouseToolAdapter createMouseAdapter() {
    return new MouseToolAdapter() {
      @Override
      public void mousePressed(final EditorPanelContext context, final MouseEvent event) {
        if (event.getButton() != MouseEvent.BUTTON1) {
          return;
        }
        CropTool.this.start = context.normPointFromScreen(event.getPoint());
        if (context instanceof ImageCanvas canvas) {
          canvas.setDraft(new EditorDraft.CropRegion(CropTool.this.start, CropTool.this.start));
        }
      }

      @Override
      public void mouseDragged(final EditorPanelContext context, final MouseEvent event) {
        if (CropTool.this.start == null
            || !SwingUtilities.isLeftMouseButton(event)
            || !(context instanceof ImageCanvas canvas)) {
          return;
        }
        final NormPoint end = context.normPointFromScreen(event.getPoint());
        canvas.setDraft(new EditorDraft.CropRegion(CropTool.this.start, end));
      }

      @Override
      public void mouseReleased(final EditorPanelContext context, final MouseEvent event) {
        if (event.getButton() != MouseEvent.BUTTON1 || CropTool.this.start == null) {
          return;
        }
        final NormPoint end = context.normPointFromScreen(event.getPoint());
        final NormPoint[] bounds = Geometry.rectangleFromDrag(CropTool.this.start, end);
        final double widthPx = (bounds[1].x() - bounds[0].x()) * context.image().getWidth();
        final double heightPx = (bounds[1].y() - bounds[0].y()) * context.image().getHeight();
        CropTool.this.start = null;
        if (widthPx < MIN_CROP_IMAGE_PX || heightPx < MIN_CROP_IMAGE_PX) {
          if (context instanceof ImageCanvas canvas) {
            canvas.clearDraft();
          }
          context.updateStatus("Crop area too small — drag a larger rectangle");
          return;
        }
        CropTool.this.pendingFrom = bounds[0];
        CropTool.this.pendingTo = bounds[1];
        if (context instanceof ImageCanvas canvas) {
          canvas.setDraft(new EditorDraft.CropRegion(bounds[0], bounds[1]));
        }
        context.updateStatus("Press Enter to apply crop or Esc to cancel");
      }
    };
  }

  private void exitCropMode(final EditorPanelContext context) {
    if (context instanceof ImageCanvas canvas) {
      this.deactivate(canvas);
      canvas.activateSelectTool();
      canvas.refreshToolbarState();
    }
  }

}