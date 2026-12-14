package com.igormaznitsa.annotator.ui.tools;

import com.igormaznitsa.annotator.api.model.AnnotationCoords;
import com.igormaznitsa.annotator.api.model.AnnotationType;
import com.igormaznitsa.annotator.api.model.NormPoint;
import com.igormaznitsa.annotator.ui.api.EditorPanelContext;
import com.igormaznitsa.annotator.ui.editor.AnnotationCreateFlow;
import com.igormaznitsa.annotator.ui.editor.EditorDraft;
import com.igormaznitsa.annotator.ui.editor.Geometry;
import com.igormaznitsa.annotator.ui.editor.ImageCanvas;
import com.igormaznitsa.annotator.ui.editor.MouseToolAdapter;
import java.awt.Cursor;
import java.awt.event.MouseEvent;
import javax.swing.SwingUtilities;

public final class RectangleTool extends AbstractMouseEditTool {

  private static final double MIN_RECT_IMAGE_PX = 2.0;

  private NormPoint start;

  @Override
  public String id() {
    return "rectangle";
  }

  @Override
  public String tooltip() {
    return "Draw rectangle (class auto-assigned; double-click shape to edit class)";
  }

  @Override
  public String iconFileName() {
    return "shape_square.png";
  }

  @Override
  protected Cursor defaultCursor() {
    return Cursor.getPredefinedCursor(Cursor.CROSSHAIR_CURSOR);
  }

  @Override
  public void deactivate(final EditorPanelContext context) {
    this.clearDrawingState(context);
    super.deactivate(context);
  }

  @Override
  protected boolean hasDrawingInProgress(final EditorPanelContext context) {
    return this.start != null;
  }

  @Override
  protected void clearDrawingState(final EditorPanelContext context) {
    this.start = null;
  }

  @Override
  protected MouseToolAdapter createMouseAdapter() {
    return new MouseToolAdapter() {
      @Override
      public void mousePressed(final EditorPanelContext context, final MouseEvent event) {
        if (event.getButton() != MouseEvent.BUTTON1) {
          return;
        }
        RectangleTool.this.start = context.normPointFromScreen(event.getPoint());
      }

      @Override
      public void mouseDragged(final EditorPanelContext context, final MouseEvent event) {
        if (RectangleTool.this.start == null
            || !SwingUtilities.isLeftMouseButton(event)
            || !(context instanceof ImageCanvas canvas)) {
          return;
        }
        final NormPoint end = context.normPointFromScreen(event.getPoint());
        canvas.setDraft(new EditorDraft.Rectangle(RectangleTool.this.start, end));
      }

      @Override
      public void mouseReleased(final EditorPanelContext context, final MouseEvent event) {
        if (event.getButton() != MouseEvent.BUTTON1 || RectangleTool.this.start == null) {
          return;
        }
        final NormPoint end = context.normPointFromScreen(event.getPoint());
        final NormPoint[] bounds = Geometry.rectangleFromDrag(RectangleTool.this.start, end);
        final double width = bounds[1].x() - bounds[0].x();
        final double height = bounds[1].y() - bounds[0].y();
        RectangleTool.this.start = null;
        final double widthPx = width * context.image().getWidth();
        final double heightPx = height * context.image().getHeight();
        if (widthPx < MIN_RECT_IMAGE_PX || heightPx < MIN_RECT_IMAGE_PX) {
          if (context instanceof ImageCanvas canvas) {
            canvas.clearDraft();
          }
          return;
        }
        final AnnotationCoords coords = AnnotationCoords.rectangle(
            bounds[0].x(),
            bounds[0].y(),
            width,
            height);
        AnnotationCreateFlow.createAndSelect(context, AnnotationType.RECTANGLE, coords);
      }
    };
  }
}
