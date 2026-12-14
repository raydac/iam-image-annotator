package com.igormaznitsa.annotator.ui.tools;

import static java.lang.Math.hypot;

import com.igormaznitsa.annotator.api.model.AnnotationCoords;
import com.igormaznitsa.annotator.api.model.AnnotationType;
import com.igormaznitsa.annotator.api.model.NormPoint;
import com.igormaznitsa.annotator.ui.api.EditorPanelContext;
import com.igormaznitsa.annotator.ui.editor.AnnotationCreateFlow;
import com.igormaznitsa.annotator.ui.editor.EditorDraft;
import com.igormaznitsa.annotator.ui.editor.ImageCanvas;
import com.igormaznitsa.annotator.ui.editor.MouseToolAdapter;
import java.awt.Cursor;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

public final class PolygonTool extends AbstractMouseEditTool {

  private static final int MIN_VERTICES = 3;
  private static final double CLOSE_SNAP_SCREEN_PX = 10.0;
  private static final double DUPLICATE_VERTEX_SCREEN_PX = 2.0;

  private final List<NormPoint> points = new ArrayList<>();

  @Override
  public String id() {
    return "polygon";
  }

  @Override
  public String tooltip() {
    return "Draw polygon: click vertices; click first point, double-click, Enter, or right-click to finish; Backspace removes last point";
  }

  @Override
  public String iconFileName() {
    return "draw_polygon.png";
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
  public boolean completeDrawing(final EditorPanelContext context) {
    if (this.points.isEmpty()) {
      return false;
    }
    if (this.points.size() < MIN_VERTICES) {
      context.updateStatus(String.format(
          Locale.ROOT,
          "Polygon needs at least %d points (%d placed)",
          MIN_VERTICES,
          this.points.size()));
      return true;
    }
    this.finish(context);
    return true;
  }

  @Override
  public boolean onKeyPress(final EditorPanelContext context, final int keyCode) {
    if (keyCode != KeyEvent.VK_BACK_SPACE || this.points.isEmpty()) {
      return false;
    }
    this.points.removeLast();
    if (this.points.isEmpty()) {
      if (context instanceof ImageCanvas canvas) {
        canvas.clearDraft();
      }
      context.updateStatus("Polygon points cleared");
      return true;
    }
    this.publishDraft(context, Optional.empty(), false);
    this.updatePlacementStatus(context);
    return true;
  }

  @Override
  protected boolean hasDrawingInProgress(final EditorPanelContext context) {
    return !this.points.isEmpty();
  }

  @Override
  protected void clearDrawingState(final EditorPanelContext context) {
    this.points.clear();
  }

  @Override
  protected MouseToolAdapter createMouseAdapter() {
    return new MouseToolAdapter() {
      @Override
      public void mousePressed(final EditorPanelContext context, final MouseEvent event) {
        if (event.getButton() != MouseEvent.BUTTON1) {
          return;
        }
        PolygonTool.this.handleLeftPress(context, event);
      }

      @Override
      public void mouseMoved(final EditorPanelContext context, final MouseEvent event) {
        PolygonTool.this.updateCursorPreview(context, event);
      }

      @Override
      public void mouseDragged(final EditorPanelContext context, final MouseEvent event) {
        PolygonTool.this.updateCursorPreview(context, event);
      }
    };
  }

  private void handleLeftPress(final EditorPanelContext context, final MouseEvent event) {
    final NormPoint norm = context.normPointFromScreen(event.getPoint());
    if (this.points.size() >= MIN_VERTICES
        && (this.isClosingClick(context, norm) || this.isDoubleClickFinish(context, event, norm))) {
      this.finish(context);
      return;
    }
    if (!this.points.isEmpty()
        &&
        this.screenDistancePx(context, this.points.getLast(), norm) < DUPLICATE_VERTEX_SCREEN_PX) {
      return;
    }
    this.points.add(norm);
    this.publishDraft(context, Optional.of(norm), false);
    this.updatePlacementStatus(context);
  }

  private boolean isDoubleClickFinish(
      final EditorPanelContext context,
      final MouseEvent event,
      final NormPoint norm) {
    return event.getClickCount() >= 2
        && this.screenDistancePx(context, this.points.getLast(), norm) <= CLOSE_SNAP_SCREEN_PX;
  }

  private void updateCursorPreview(final EditorPanelContext context, final MouseEvent event) {
    if (this.points.isEmpty() || !(context instanceof ImageCanvas)) {
      return;
    }
    final NormPoint norm = context.normPointFromScreen(event.getPoint());
    final boolean closingSnap =
        this.points.size() >= MIN_VERTICES && this.isClosingClick(context, norm);
    this.publishDraft(context, Optional.of(norm), closingSnap);
  }

  private boolean isClosingClick(final EditorPanelContext context, final NormPoint norm) {
    return this.screenDistancePx(context, this.points.getFirst(), norm) <= CLOSE_SNAP_SCREEN_PX;
  }

  private double screenDistancePx(
      final EditorPanelContext context,
      final NormPoint a,
      final NormPoint b) {
    final double dx = (a.x() - b.x()) * context.image().getWidth() * context.zoom();
    final double dy = (a.y() - b.y()) * context.image().getHeight() * context.zoom();
    return hypot(dx, dy);
  }

  private void updatePlacementStatus(final EditorPanelContext context) {
    if (this.points.size() >= MIN_VERTICES) {
      context.updateStatus(String.format(
          Locale.ROOT,
          "Polygon points: %d — click first point, double-click, Enter, or right-click to finish (Backspace to undo point)",
          this.points.size()));
      return;
    }
    context.updateStatus(String.format(
        Locale.ROOT,
        "Polygon points: %d/%d (Backspace to undo point)",
        this.points.size(),
        MIN_VERTICES));
  }

  private void publishDraft(
      final EditorPanelContext context,
      final Optional<NormPoint> cursor,
      final boolean closingSnap) {
    if (context instanceof ImageCanvas canvas) {
      canvas.setDraft(new EditorDraft.Polyline(
          List.copyOf(this.points),
          false,
          cursor,
          closingSnap));
    }
  }

  private void finish(final EditorPanelContext context) {
    final AnnotationCoords coords = AnnotationCoords.polygon(List.copyOf(this.points));
    this.points.clear();
    AnnotationCreateFlow.createAndSelect(context, AnnotationType.POLYGON, coords);
  }
}
