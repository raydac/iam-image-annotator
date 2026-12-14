package com.igormaznitsa.annotator.ui.tools;

import static java.lang.Math.hypot;

import com.igormaznitsa.annotator.api.model.AnnotationCoords;
import com.igormaznitsa.annotator.api.model.AnnotationType;
import com.igormaznitsa.annotator.api.model.NormPoint;
import com.igormaznitsa.annotator.api.model.ObbCorners;
import com.igormaznitsa.annotator.ui.api.EditorPanelContext;
import com.igormaznitsa.annotator.ui.dialog.DialogParents;
import com.igormaznitsa.annotator.ui.editor.AnnotationCreateFlow;
import com.igormaznitsa.annotator.ui.editor.EditorDraft;
import com.igormaznitsa.annotator.ui.editor.Geometry;
import com.igormaznitsa.annotator.ui.editor.ImageCanvas;
import com.igormaznitsa.annotator.ui.editor.MouseToolAdapter;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import javax.swing.JOptionPane;

public final class ObboxTool extends AbstractMouseEditTool {

  private static final double DUPLICATE_CORNER_SCREEN_PX = 2.0;

  private final List<NormPoint> corners = new ArrayList<>();
  private boolean freeQuadMode;

  @Override
  public String id() {
    return "obb";
  }

  @Override
  public String tooltip() {
    return "OBB: 3 clicks or Shift+4 corners (Backspace removes last corner; class auto-assigned)";
  }

  @Override
  public String iconFileName() {
    return "box_resize.png";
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
    return !this.corners.isEmpty() || this.freeQuadMode;
  }

  @Override
  protected void clearDrawingState(final EditorPanelContext context) {
    this.corners.clear();
    this.freeQuadMode = false;
  }

  @Override
  public boolean onKeyPress(final EditorPanelContext context, final int keyCode) {
    if (keyCode != KeyEvent.VK_BACK_SPACE || this.corners.isEmpty()) {
      return false;
    }
    this.corners.removeLast();
    if (this.corners.isEmpty()) {
      this.freeQuadMode = false;
      if (context instanceof ImageCanvas canvas) {
        canvas.clearDraft();
      }
      context.updateStatus("OBB corners cleared");
      return true;
    }
    this.publishDraft(context, Optional.empty());
    this.updateCornerStatus(context);
    return true;
  }

  @Override
  public boolean completeDrawing(final EditorPanelContext context) {
    if (this.corners.isEmpty()) {
      return false;
    }
    if (this.freeQuadMode) {
      if (this.corners.size() < 4) {
        context.updateStatus(String.format(
            Locale.ROOT,
            "OBB free quad needs 4 corners (%d/4)",
            this.corners.size()));
        return true;
      }
      try {
        this.finish(context, ObbCorners.normalize(Geometry.clampNormPoints(this.corners)));
      } catch (final IllegalArgumentException exception) {
        this.showError(context, exception.getMessage());
        this.reset(context);
      }
      return true;
    }
    if (this.corners.size() < 3) {
      context.updateStatus(String.format(
          Locale.ROOT,
          "OBB rotated mode needs 3 corners (%d/3)",
          this.corners.size()));
      return true;
    }
    try {
      final List<NormPoint> rawQuad = ObbCorners.fromThreePoints(
          this.corners.get(0),
          this.corners.get(1),
          this.corners.get(2));
      this.finish(context, ObbCorners.normalize(Geometry.clampNormPoints(rawQuad)));
    } catch (final IllegalArgumentException exception) {
      this.showError(context, exception.getMessage());
      this.reset(context);
    }
    return true;
  }

  @Override
  protected MouseToolAdapter createMouseAdapter() {
    return new MouseToolAdapter() {
      @Override
      public void mousePressed(final EditorPanelContext context, final MouseEvent event) {
        if (event.getButton() != MouseEvent.BUTTON1) {
          return;
        }
        ObboxTool.this.handleLeftPress(context, event);
      }

      @Override
      public void mouseMoved(final EditorPanelContext context, final MouseEvent event) {
        ObboxTool.this.updatePreview(context, event);
      }

      @Override
      public void mouseDragged(final EditorPanelContext context, final MouseEvent event) {
        ObboxTool.this.updatePreview(context, event);
      }
    };
  }

  private void handleLeftPress(final EditorPanelContext context, final MouseEvent event) {
    final NormPoint norm = context.normPointFromScreen(event.getPoint());
    if (this.corners.isEmpty()) {
      this.freeQuadMode = event.isShiftDown();
    } else if (this.screenDistancePx(context, this.corners.getLast(), norm)
        < DUPLICATE_CORNER_SCREEN_PX) {
      return;
    }
    if (this.freeQuadMode) {
      this.addFreeCorner(context, norm);
    } else {
      this.addRotatedCorner(context, norm);
    }
  }

  private void addRotatedCorner(final EditorPanelContext context, final NormPoint norm) {
    this.corners.add(norm);
    if (this.corners.size() == 3) {
      try {
        final List<NormPoint> rawQuad = ObbCorners.fromThreePoints(
            this.corners.get(0),
            this.corners.get(1),
            this.corners.get(2));
        this.finish(context, ObbCorners.normalize(Geometry.clampNormPoints(rawQuad)));
        return;
      } catch (final IllegalArgumentException exception) {
        this.corners.removeLast();
        this.showError(context, exception.getMessage());
      }
    }
    this.updateCornerStatus(context);
    this.publishDraft(context, Optional.of(norm));
  }

  private void addFreeCorner(final EditorPanelContext context, final NormPoint norm) {
    this.corners.add(norm);
    if (this.corners.size() == 4) {
      try {
        this.finish(context, ObbCorners.normalize(Geometry.clampNormPoints(this.corners)));
        return;
      } catch (final IllegalArgumentException exception) {
        this.corners.removeLast();
        this.showError(context, exception.getMessage());
      }
    }
    this.updateCornerStatus(context);
    this.publishDraft(context, Optional.of(norm));
  }

  private void updateCornerStatus(final EditorPanelContext context) {
    if (this.freeQuadMode) {
      context.updateStatus(String.format(
          Locale.ROOT,
          "OBB free quad: corner %d/4 (Shift; Backspace to undo corner)",
          this.corners.size()));
      return;
    }
    if (this.corners.size() == 1) {
      context.updateStatus("OBB: click second corner of base edge (1/3)");
    } else if (this.corners.size() == 2) {
      context.updateStatus("OBB: click third point to set width (2/3)");
    }
  }

  private void updatePreview(final EditorPanelContext context, final MouseEvent event) {
    if (!(context instanceof ImageCanvas) || this.corners.isEmpty()) {
      return;
    }
    final NormPoint cursor = context.normPointFromScreen(event.getPoint());
    this.publishDraft(context, Optional.of(cursor));
  }

  private void publishDraft(final EditorPanelContext context, final Optional<NormPoint> cursor) {
    if (context instanceof ImageCanvas canvas) {
      canvas.setDraft(new EditorDraft.Obbox(List.copyOf(this.corners), cursor, this.freeQuadMode));
    }
  }

  private void finish(final EditorPanelContext context, final List<NormPoint> quad) {
    final AnnotationCoords coords = AnnotationCoords.obb(quad);
    this.reset(context);
    AnnotationCreateFlow.createAndSelect(context, AnnotationType.OBB, coords);
    context.updateStatus("OBB created (4 corners, YOLO order)");
  }

  private void reset(final EditorPanelContext context) {
    this.clearDrawingState(context);
    if (context instanceof ImageCanvas canvas) {
      canvas.clearDraft();
    }
  }

  private double screenDistancePx(
      final EditorPanelContext context,
      final NormPoint a,
      final NormPoint b) {
    final double dx = (a.x() - b.x()) * context.image().getWidth() * context.zoom();
    final double dy = (a.y() - b.y()) * context.image().getHeight() * context.zoom();
    return hypot(dx, dy);
  }

  private void showError(final EditorPanelContext context, final String message) {
    final Component parent = context instanceof Component component ? component : null;
    JOptionPane.showMessageDialog(
        DialogParents.frameOrSelf(parent),
        message,
        "OBB",
        JOptionPane.ERROR_MESSAGE);
  }
}
