package com.igormaznitsa.annotator.ui.tools;

import com.igormaznitsa.annotator.api.model.AnnotationCoords;
import com.igormaznitsa.annotator.api.model.AnnotationEntry;
import com.igormaznitsa.annotator.api.model.AnnotationType;
import com.igormaznitsa.annotator.api.model.NormPoint;
import com.igormaznitsa.annotator.ui.api.EditorPanelContext;
import com.igormaznitsa.annotator.ui.editor.AnnotationHandle;
import com.igormaznitsa.annotator.ui.editor.AnnotationSelectionEditor;
import com.igormaznitsa.annotator.ui.editor.Geometry;
import com.igormaznitsa.annotator.ui.editor.ImageCanvas;
import com.igormaznitsa.annotator.ui.editor.MouseToolAdapter;
import com.igormaznitsa.annotator.ui.editor.ShapeEditFlow;
import com.igormaznitsa.annotator.ui.editor.ShapeTransformResult;
import java.awt.Cursor;
import java.awt.event.MouseEvent;
import java.util.List;
import java.util.Optional;
import javax.swing.SwingUtilities;

public final class SelectTool extends AbstractMouseEditTool {

  private AnnotationHandle activeHandle;
  private String dragStartLabel;
  private AnnotationType dragStartType;
  private AnnotationCoords dragStartCoords;
  private List<AnnotationEntry> dragStartSnapshot;
  private int dragImageWidth;
  private int dragImageHeight;
  private double dragStartNormX;
  private double dragStartNormY;
  private double dragStartAngle;
  private NormPoint dragCentroid;
  private NormPoint lastDragNorm;
  private boolean moved;

  @Override
  public String id() {
    return "select";
  }

  @Override
  public String tooltip() {
    return "Select: drag to move; double-click selected shape to edit label and fill color";
  }

  @Override
  public String iconFileName() {
    return "cursor.png";
  }

  @Override
  public void deactivate(final EditorPanelContext context) {
    if (this.moved && this.dragStartSnapshot != null) {
      context.session().recordUndoCheckpoint(this.dragStartSnapshot);
      context.markDirty();
    }
    this.resetDrag(context);
    if (context instanceof ImageCanvas canvas) {
      canvas.setAddVertexPending(false);
    }
    super.deactivate(context);
  }

  @Override
  protected boolean clearsSelectionOnActivate() {
    return false;
  }

  @Override
  protected boolean hasDrawingInProgress(final EditorPanelContext context) {
    return this.activeHandle != null;
  }

  @Override
  public boolean cancelDrawing(final EditorPanelContext context) {
    if (this.activeHandle == null) {
      return false;
    }
    if (this.moved && this.dragStartCoords != null && this.dragStartType != null) {
      context.session().document().updateAnnotation(
          this.activeHandle.annotationKey(),
          this.dragStartType,
          this.dragStartCoords);
    }
    this.resetDrag(context);
    context.refreshToolbarState();
    context.repaintCanvas();
    context.updateStatus("Edit cancelled");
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
        SelectTool.this.handlePress(context, event);
      }

      @Override
      public void mouseDragged(final EditorPanelContext context, final MouseEvent event) {
        if (!SwingUtilities.isLeftMouseButton(event)) {
          return;
        }
        SelectTool.this.handleDrag(context, event);
      }

      @Override
      public void mouseReleased(final EditorPanelContext context, final MouseEvent event) {
        if (event.getButton() != MouseEvent.BUTTON1) {
          return;
        }
        SelectTool.this.handleRelease(context, event);
      }

      @Override
      public void mouseMoved(final EditorPanelContext context, final MouseEvent event) {
        SelectTool.this.updateHover(context, event);
      }

      @Override
      public void mouseClicked(final EditorPanelContext context, final MouseEvent event) {
        if (event.getButton() != MouseEvent.BUTTON1 || event.getClickCount() != 2) {
          return;
        }
        SelectTool.this.handleDoubleClick(context, event);
      }
    };
  }

  private void handlePress(final EditorPanelContext context, final MouseEvent event) {
    final NormPoint hitNorm = context.unclampedNormPointFromScreen(event.getPoint());
    final NormPoint dragNorm = context.normPointFromScreen(event.getPoint());
    final int width = context.image().getWidth();
    final int height = context.image().getHeight();
    this.resetDrag(context);

    final Optional<AnnotationEntry> selected = context.selectedAnnotation()
        .flatMap(context.session().document()::findByKey)
        .filter(AnnotationEntry::visible);
    if (selected.isPresent()) {
      final AnnotationEntry current = selected.get();
      final Optional<AnnotationHandle> handle = AnnotationSelectionEditor.hitHandle(
          current, hitNorm.x(), hitNorm.y(), width, height, context.zoom());
      if (handle.isPresent()) {
        if (current.locked()) {
          final Optional<String> otherHit =
              this.hitDifferentAnnotation(context, current.key(), hitNorm);
          if (otherHit.isPresent()) {
            this.selectAndBeginBodyDrag(context, otherHit.get(), dragNorm, width, height);
            return;
          }
          context.updateStatus("Annotation is locked: " + current.id());
          context.repaintCanvas();
          return;
        }
        final NormPoint startPoint =
            handle.get() instanceof AnnotationHandle.Rotate ? hitNorm : dragNorm;
        this.beginDrag(
            context, handle.get(), current, startPoint.x(), startPoint.y(), width, height);
        context.repaintCanvas();
        return;
      }
    }

    final Optional<String> hit = AnnotationSelectionEditor.hitAnnotation(
        context.session().document().entries(),
        hitNorm.x(),
        hitNorm.y());
    if (hit.isPresent()) {
      this.selectAndBeginBodyDrag(context, hit.get(), dragNorm, width, height);
    } else {
      context.clearSelection();
      context.repaintCanvas();
    }
  }

  private Optional<String> hitDifferentAnnotation(
      final EditorPanelContext context,
      final String excludedKey,
      final NormPoint norm) {
    return AnnotationSelectionEditor.hitAnnotation(
            context.session().document().entries(),
            norm.x(),
            norm.y())
        .filter(key -> !key.equals(excludedKey));
  }

  private void selectAndBeginBodyDrag(
      final EditorPanelContext context,
      final String key,
      final NormPoint norm,
      final int width,
      final int height) {
    context.selectAnnotation(key);
    context.session().document().findByKey(key).ifPresent(entry -> {
      if (entry.locked()) {
        context.updateStatus("Selected locked annotation: " + entry.id());
        return;
      }
      this.beginDrag(
          context,
          new AnnotationHandle.Body(entry.key()),
          entry,
          norm.x(),
          norm.y(),
          width,
          height);
    });
    context.repaintCanvas();
  }

  private void handleDrag(final EditorPanelContext context, final MouseEvent event) {
    if (this.activeHandle == null || this.dragStartCoords == null) {
      return;
    }
    final NormPoint norm = this.activeHandle instanceof AnnotationHandle.Rotate
        ? context.unclampedNormPointFromScreen(event.getPoint())
        : context.normPointFromScreen(event.getPoint());
    final int width = context.image().getWidth();
    final int height = context.image().getHeight();
    context.session().document().findByKey(this.activeHandle.annotationKey())
        .ifPresent(entry -> {
          if (entry.locked()) {
            return;
          }
          final Optional<ShapeTransformResult> result =
              this.applyDrag(norm.x(), norm.y(), width, height);
          if (result.isEmpty()) {
            if (this.dragStartType == AnnotationType.OBB
                && this.activeHandle instanceof AnnotationHandle.Vertex) {
              context.updateStatus("OBB corners must form a convex box");
            }
            return;
          }
          try {
            context.session().document().updateAnnotation(
                entry.key(),
                result.get().type(),
                result.get().coords());
          } catch (final IllegalStateException exception) {
            context.updateStatus(exception.getMessage());
            return;
          }
          this.moved = true;
          this.lastDragNorm = norm;
          this.updateRotationArmPreview(context, norm.x(), norm.y(), width, height);
          context.repaintCanvas();
        });
  }

  private void handleRelease(final EditorPanelContext context, final MouseEvent event) {
    if (this.moved) {
      if (this.dragStartSnapshot != null) {
        context.session().recordUndoCheckpoint(this.dragStartSnapshot);
      }
      this.finalizeVertexDrag(context);
      context.markDirty();
      context.updateStatus("Annotation updated: " + this.dragStartLabel);
      context.refreshToolbarState();
    }
    this.resetDrag(context);
    this.updateHover(context, event);
    context.repaintCanvas();
  }

  private void finalizeVertexDrag(final EditorPanelContext context) {
    if (!(this.activeHandle instanceof AnnotationHandle.Vertex(String key, int vertexIndex))) {
      return;
    }
    context.session().document().findByKey(key).ifPresent(entry -> {
      if (entry.locked()) {
        return;
      }
      if (entry.type() == AnnotationType.OBB) {
        AnnotationSelectionEditor.normalizeObbPreservingVertexIndex(entry.coords(), vertexIndex)
            .ifPresent(normalized -> {
              context.session().document().updateCoords(entry.key(), normalized.coords());
              context.session().selectVertex(normalized.mappedVertexIndex());
            });
      } else if (entry.type() == AnnotationType.POSE2D
          && vertexIndex < 4
          && this.lastDragNorm != null) {
        final int mapped = AnnotationSelectionEditor.findClosestRectangleCornerIndex(
            entry.coords(), this.lastDragNorm.x(), this.lastDragNorm.y());
        context.session().selectVertex(mapped);
      }
    });
  }

  private void handleDoubleClick(final EditorPanelContext context, final MouseEvent event) {
    final NormPoint norm = context.unclampedNormPointFromScreen(event.getPoint());
    final int width = context.image().getWidth();
    final int height = context.image().getHeight();
    context.selectedAnnotation()
        .flatMap(context.session().document()::findByKey)
        .filter(AnnotationEntry::visible)
        .ifPresent(entry -> {
          final Optional<AnnotationHandle> handle = AnnotationSelectionEditor.hitHandle(
              entry, norm.x(), norm.y(), width, height, context.zoom());
          if (handle.isEmpty() || handle.get() instanceof AnnotationHandle.Rotate) {
            return;
          }
          if (handle.get() instanceof AnnotationHandle.Vertex
              && !AnnotationSelectionEditor.containsPoint(entry, norm.x(), norm.y())) {
            return;
          }
          ShapeEditFlow.editShape(context, entry);
        });
  }

  private void updateHover(final EditorPanelContext context, final MouseEvent event) {
    if (!(context instanceof ImageCanvas canvas)) {
      return;
    }
    final NormPoint norm = context.unclampedNormPointFromScreen(event.getPoint());
    final int width = context.image().getWidth();
    final int height = context.image().getHeight();

    final Optional<AnnotationEntry> selected = context.selectedAnnotation()
        .flatMap(context.session().document()::findByKey)
        .filter(AnnotationEntry::visible);
    if (selected.isPresent()) {
      final AnnotationEntry current = selected.get();
      final Optional<AnnotationHandle> handle = AnnotationSelectionEditor.hitHandle(
          current, norm.x(), norm.y(), width, height, context.zoom());
      if (handle.isPresent()) {
        if (current.locked()) {
          canvas.clearHoveredHandle();
          canvas.setTransientCursor(Cursor.getDefaultCursor());
          return;
        }
        canvas.setHoveredHandle(handle.get());
        canvas.setTransientCursor(this.cursorForHandle(handle.get()));
        return;
      }
    }

    canvas.clearHoveredHandle();
    final Optional<AnnotationEntry> bodyHit = AnnotationSelectionEditor.hitAnnotation(
            context.session().document().entries(),
            norm.x(),
            norm.y())
        .flatMap(context.session().document()::findByKey);
    if (bodyHit.isPresent() && !bodyHit.get().locked()) {
      canvas.setTransientCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
    } else {
      canvas.setTransientCursor(Cursor.getDefaultCursor());
    }
  }

  private Cursor cursorForHandle(final AnnotationHandle handle) {
    return switch (handle) {
      case AnnotationHandle.Vertex ignored -> Cursor.getPredefinedCursor(Cursor.HAND_CURSOR);
      case AnnotationHandle.Rotate ignored -> Cursor.getPredefinedCursor(Cursor.HAND_CURSOR);
      case AnnotationHandle.Body ignored -> Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR);
    };
  }

  private void beginDrag(
      final EditorPanelContext context,
      final AnnotationHandle handle,
      final AnnotationEntry entry,
      final double normX,
      final double normY,
      final int imageWidth,
      final int imageHeight) {
    this.activeHandle = handle;
    this.dragStartLabel = entry.id();
    this.dragStartType = entry.type();
    this.dragStartCoords = entry.coords();
    this.dragStartSnapshot = context.session().document().snapshotEntries();
    this.dragImageWidth = imageWidth;
    this.dragImageHeight = imageHeight;
    this.dragStartNormX = normX;
    this.dragStartNormY = normY;
    this.dragCentroid = AnnotationSelectionEditor.centroid(entry);
    this.dragStartAngle = Geometry.angleInImage(
        this.dragCentroid.x(),
        this.dragCentroid.y(),
        normX,
        normY,
        imageWidth,
        imageHeight);
    this.lastDragNorm = NormPoint.of(normX, normY);
    this.moved = false;
    if (handle instanceof AnnotationHandle.Vertex vertex) {
      context.session().selectVertex(vertex.index());
      context.refreshToolbarState();
    } else if (handle instanceof AnnotationHandle.Body) {
      context.session().clearVertexSelection();
      context.refreshToolbarState();
    } else if (handle instanceof AnnotationHandle.Rotate && context instanceof ImageCanvas canvas) {
      canvas.setRotationArmAngleRad(this.dragStartAngle);
    }
  }

  private Optional<ShapeTransformResult> applyDrag(
      final double normX,
      final double normY,
      final int imageWidth,
      final int imageHeight) {
    return switch (this.activeHandle) {
      case AnnotationHandle.Body ignored -> Optional.of(new ShapeTransformResult(
          AnnotationSelectionEditor.translate(
              this.dragStartCoords,
              this.dragStartType,
              normX - this.dragStartNormX,
              normY - this.dragStartNormY),
          this.dragStartType));
      case AnnotationHandle.Vertex vertex -> AnnotationSelectionEditor.tryMoveVertex(
              this.dragStartType,
              this.dragStartCoords,
              vertex.index(),
              normX,
              normY)
          .map(coords -> new ShapeTransformResult(coords, this.dragStartType));
      case AnnotationHandle.Rotate ignored -> {
        final double currentAngle = Geometry.angleInImage(
            this.dragCentroid.x(),
            this.dragCentroid.y(),
            normX,
            normY,
            imageWidth,
            imageHeight);
        final double delta = currentAngle - this.dragStartAngle;
        yield AnnotationSelectionEditor.tryRotate(
            this.dragStartType,
            this.dragStartCoords,
            delta,
            this.dragImageWidth,
            this.dragImageHeight);
      }
    };
  }

  private void updateRotationArmPreview(
      final EditorPanelContext context,
      final double normX,
      final double normY,
      final int imageWidth,
      final int imageHeight) {
    if (!(this.activeHandle instanceof AnnotationHandle.Rotate) || this.dragCentroid == null) {
      return;
    }
    if (context instanceof ImageCanvas canvas) {
      canvas.setRotationArmAngleRad(Geometry.angleInImage(
          this.dragCentroid.x(),
          this.dragCentroid.y(),
          normX,
          normY,
          imageWidth,
          imageHeight));
    }
  }

  private void resetDrag(final EditorPanelContext context) {
    if (context instanceof ImageCanvas canvas) {
      canvas.clearRotationArmAngleRad();
    }
    this.activeHandle = null;
    this.dragStartLabel = null;
    this.dragStartType = null;
    this.dragStartCoords = null;
    this.dragStartSnapshot = null;
    this.dragCentroid = null;
    this.lastDragNorm = null;
    this.moved = false;
  }
}
