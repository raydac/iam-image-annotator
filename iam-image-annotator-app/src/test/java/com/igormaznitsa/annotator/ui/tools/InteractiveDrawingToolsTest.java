package com.igormaznitsa.annotator.ui.tools;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.igormaznitsa.annotator.api.model.AnnotationCoords;
import com.igormaznitsa.annotator.api.model.AnnotationEntry;
import com.igormaznitsa.annotator.api.model.AnnotationType;
import com.igormaznitsa.annotator.api.model.NormPoint;
import com.igormaznitsa.annotator.api.service.EditorSession;
import com.igormaznitsa.annotator.ui.editor.EditorDraft;
import com.igormaznitsa.annotator.ui.editor.ImageCanvas;
import com.igormaznitsa.annotator.ui.editor.VertexEditOperations;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class InteractiveDrawingToolsTest {

  @Test
  void clickingShapeWithoutDraggingDoesNotPolluteUndoOrRedo() {
    final ImageCanvas canvas = this.canvas(1000, 1000);
    final AnnotationEntry rect = canvas.session().document().create(
        "box", AnnotationType.RECTANGLE, "#FF0000", AnnotationCoords.rectangle(0.2, 0.2, 0.4, 0.4));
    final SelectTool selectTool = new SelectTool();
    selectTool.activate(canvas);

    this.press(canvas, 400, 400, MouseEvent.BUTTON1);
    this.release(canvas, 400, 400, MouseEvent.BUTTON1);

    assertEquals(rect.key(), canvas.selectedAnnotation().orElseThrow());
    assertFalse(canvas.session().canUndo());
    assertFalse(canvas.session().isDirty());
  }

  @Test
  void draggingShapeWithoutShiftSelectsWithoutMoving() {
    final ImageCanvas canvas = this.canvas(1000, 1000);
    final AnnotationEntry rect = canvas.session().document().create(
        "box", AnnotationType.RECTANGLE, "#FF0000", AnnotationCoords.rectangle(0.2, 0.2, 0.3, 0.3));
    final SelectTool selectTool = new SelectTool();
    selectTool.activate(canvas);

    this.press(canvas, 350, 350, MouseEvent.BUTTON1);
    this.drag(canvas, 450, 450);
    this.release(canvas, 450, 450, MouseEvent.BUTTON1);

    assertEquals(rect.key(), canvas.selectedAnnotation().orElseThrow());
    final AnnotationEntry afterDrag =
        canvas.session().document().findByKey(rect.key()).orElseThrow();
    assertEquals(0.2, afterDrag.coords().x(), 1e-6);
    assertEquals(0.2, afterDrag.coords().y(), 1e-6);
    assertFalse(canvas.session().canUndo());
    assertFalse(canvas.session().isDirty());
  }

  @Test
  void draggingShapeCommitsOneUndoCheckpointAndEscapeCancelsCleanly() {
    final ImageCanvas canvas = this.canvas(1000, 1000);
    final AnnotationEntry rect = canvas.session().document().create(
        "box", AnnotationType.RECTANGLE, "#FF0000", AnnotationCoords.rectangle(0.2, 0.2, 0.3, 0.3));
    final SelectTool selectTool = new SelectTool();
    selectTool.activate(canvas);

    this.pressShift(canvas, 350, 350);
    this.dragShift(canvas, 450, 450);
    assertTrue(selectTool.cancelDrawing(canvas));
    final AnnotationEntry afterCancel =
        canvas.session().document().findByKey(rect.key()).orElseThrow();
    assertEquals(0.2, afterCancel.coords().x(), 1e-6);
    assertFalse(canvas.session().canUndo());
    assertFalse(canvas.session().isDirty());

    this.pressShift(canvas, 350, 350);
    this.dragShift(canvas, 450, 450);
    this.releaseShift(canvas, 450, 450);
    final AnnotationEntry afterMove =
        canvas.session().document().findByKey(rect.key()).orElseThrow();
    assertEquals(0.3, afterMove.coords().x(), 1e-6);
    assertTrue(canvas.session().canUndo());
    assertTrue(canvas.session().isDirty());

    assertTrue(canvas.session().undo());
    final AnnotationEntry afterUndo =
        canvas.session().document().findByKey(rect.key()).orElseThrow();
    assertEquals(0.2, afterUndo.coords().x(), 1e-6);
    assertFalse(canvas.session().canUndo());
  }

  @Test
  void clickingUnselectedShapeNearRotationHandleZoneStartsBodyDragNotRotation() {
    final ImageCanvas canvas = this.canvas(1000, 1000);
    final AnnotationEntry rect = canvas.session().document().create(
        "box", AnnotationType.RECTANGLE, "#FF0000", AnnotationCoords.rectangle(0.2, 0.2, 0.6, 0.6));
    final SelectTool selectTool = new SelectTool();
    selectTool.activate(canvas);

    this.pressShift(canvas, 500, 452);
    this.dragShift(canvas, 550, 452);
    this.releaseShift(canvas, 550, 452);

    final AnnotationEntry updated = canvas.session().document().findByKey(rect.key()).orElseThrow();
    assertEquals(AnnotationType.RECTANGLE, updated.type());
    assertEquals(0.25, updated.coords().x(), 1e-6);
  }

  @Test
  void clickingSmallShapeUnderBigShapeSelectsAndDragsSmallShapeEvenWhenBigIsSelected() {
    final ImageCanvas canvas = this.canvas(1000, 1000);
    final AnnotationEntry small = canvas.session().document().create(
        "small", AnnotationType.RECTANGLE, "#00FF00",
        AnnotationCoords.rectangle(0.4, 0.4, 0.2, 0.2));
    final AnnotationEntry big = canvas.session().document().create(
        "big", AnnotationType.RECTANGLE, "#FF0000", AnnotationCoords.rectangle(0.1, 0.1, 0.8, 0.8));
    final SelectTool selectTool = new SelectTool();
    selectTool.activate(canvas);

    this.press(canvas, 150, 150, MouseEvent.BUTTON1);
    this.release(canvas, 150, 150, MouseEvent.BUTTON1);
    assertEquals(big.key(), canvas.selectedAnnotation().orElseThrow());

    this.pressShift(canvas, 500, 500);
    this.dragShift(canvas, 550, 550);
    this.releaseShift(canvas, 550, 550);

    assertEquals(small.key(), canvas.selectedAnnotation().orElseThrow());
    final AnnotationEntry movedSmall =
        canvas.session().document().findByKey(small.key()).orElseThrow();
    final AnnotationEntry unchangedBig =
        canvas.session().document().findByKey(big.key()).orElseThrow();
    assertEquals(0.45, movedSmall.coords().x(), 1e-6);
    assertEquals(0.45, movedSmall.coords().y(), 1e-6);
    assertEquals(0.1, unchangedBig.coords().x(), 1e-6);
    assertEquals(0.1, unchangedBig.coords().y(), 1e-6);
  }

  @Test
  void draggingSelectedBigCornerHandleStillResizesBigWhenSmallTouchesCorner() {
    final ImageCanvas canvas = this.canvas(1000, 1000);
    final AnnotationEntry cornerSmall = canvas.session().document().create(
        "corner", AnnotationType.RECTANGLE, "#00FF00",
        AnnotationCoords.rectangle(0.1, 0.1, 0.1, 0.1));
    final AnnotationEntry big = canvas.session().document().create(
        "big", AnnotationType.RECTANGLE, "#FF0000", AnnotationCoords.rectangle(0.1, 0.1, 0.8, 0.8));
    canvas.selectAnnotation(big.key());
    final SelectTool selectTool = new SelectTool();
    selectTool.activate(canvas);

    this.press(canvas, 100, 100, MouseEvent.BUTTON1);
    this.drag(canvas, 150, 150);
    this.release(canvas, 150, 150, MouseEvent.BUTTON1);

    assertEquals(big.key(), canvas.selectedAnnotation().orElseThrow());
    final AnnotationEntry resizedBig =
        canvas.session().document().findByKey(big.key()).orElseThrow();
    final AnnotationEntry untouchedSmall =
        canvas.session().document().findByKey(cornerSmall.key()).orElseThrow();
    assertEquals(0.15, resizedBig.coords().x(), 1e-6);
    assertEquals(0.1, untouchedSmall.coords().x(), 1e-6);
  }

  @Test
  void draggingAlreadySelectedBottomShapeAmongIdenticalShapesKeepsItSelected() {
    final ImageCanvas canvas = this.canvas(1000, 1000);
    final AnnotationEntry bottom = canvas.session().document().create(
        "bottom", AnnotationType.RECTANGLE, "#00FF00",
        AnnotationCoords.rectangle(0.2, 0.2, 0.4, 0.4));
    final AnnotationEntry top = canvas.session().document().create(
        "top", AnnotationType.RECTANGLE, "#FF0000",
        AnnotationCoords.rectangle(0.2, 0.2, 0.4, 0.4));
    canvas.selectAnnotation(bottom.key());
    final SelectTool selectTool = new SelectTool();
    selectTool.activate(canvas);

    this.pressShift(canvas, 400, 400);
    this.dragShift(canvas, 450, 400);
    this.releaseShift(canvas, 450, 400);

    assertEquals(bottom.key(), canvas.selectedAnnotation().orElseThrow());
    assertEquals(
        0.25,
        canvas.session().document().findByKey(bottom.key()).orElseThrow().coords().x(),
        1e-6);
    assertEquals(
        0.2,
        canvas.session().document().findByKey(top.key()).orElseThrow().coords().x(),
        1e-6);
  }

  @Test
  void groupLinkToolSelectsSmallShapesUnderBigShape() {
    final ImageCanvas canvas = this.canvas(1000, 1000);
    final AnnotationEntry smallA = canvas.session().document().create(
        "wheel", AnnotationType.RECTANGLE, "#00FF00",
        AnnotationCoords.rectangle(0.2, 0.2, 0.1, 0.1));
    final AnnotationEntry smallB = canvas.session().document().create(
        "wheel", AnnotationType.RECTANGLE, "#0000FF",
        AnnotationCoords.rectangle(0.6, 0.6, 0.1, 0.1));
    canvas.session().document().create(
        "car", AnnotationType.RECTANGLE, "#FF0000",
        AnnotationCoords.rectangle(0.1, 0.1, 0.8, 0.8));
    final GroupLinkTool groupTool = new GroupLinkTool();
    groupTool.activate(canvas);

    this.press(canvas, 250, 250, MouseEvent.BUTTON1);
    this.press(canvas, 650, 650, MouseEvent.BUTTON1);
    assertTrue(groupTool.completeDrawing(canvas));

    assertEquals(1, canvas.session().document().groups().size());
    assertEquals(
        List.of(smallA.key(), smallB.key()),
        canvas.session().document().groups().getFirst().memberKeys());
  }

  @Test
  void clickingLockedBigShapeCornerOverlappingSmallShapeSelectsSmallShape() {
    final ImageCanvas canvas = this.canvas(1000, 1000);
    final AnnotationEntry cornerSmall = canvas.session().document().create(
        "small", AnnotationType.RECTANGLE, "#00FF00",
        AnnotationCoords.rectangle(0.1, 0.1, 0.1, 0.1));
    final AnnotationEntry big = canvas.session().document().create(
        "big", AnnotationType.RECTANGLE, "#FF0000", AnnotationCoords.rectangle(0.1, 0.1, 0.8, 0.8));
    canvas.session().document().setLocked(big.key(), true);
    canvas.selectAnnotation(big.key());
    final SelectTool selectTool = new SelectTool();
    selectTool.activate(canvas);

    this.press(canvas, 100, 100, MouseEvent.BUTTON1);
    this.release(canvas, 100, 100, MouseEvent.BUTTON1);

    assertEquals(cornerSmall.key(), canvas.selectedAnnotation().orElseThrow());
  }

  @Test
  void clickingOutsideImageInCheckerboardDeselectsEdgeTouchingShape() {
    final ImageCanvas canvas = this.canvas(200, 200);
    canvas.setSize(600, 600);
    final AnnotationEntry rect = canvas.session().document().create(
        "edge", AnnotationType.RECTANGLE, "#FF0000",
        AnnotationCoords.rectangle(0.0, 0.2, 0.5, 0.5));
    canvas.selectAnnotation(rect.key());
    final SelectTool selectTool = new SelectTool();
    selectTool.activate(canvas);

    this.press(canvas, 50, 300, MouseEvent.BUTTON1);
    this.release(canvas, 50, 300, MouseEvent.BUTTON1);

    assertTrue(canvas.selectedAnnotation().isEmpty());
  }

  @Test
  void polygonToolSupportsBackspaceUndoAndClosingByClickingFirstVertex() {
    final ImageCanvas canvas = this.canvas(1000, 1000);
    final AtomicBoolean selectActivated = new AtomicBoolean();
    canvas.setSelectToolActivator(() -> selectActivated.set(true));
    final PolygonTool polygonTool = new PolygonTool();
    polygonTool.activate(canvas);

    this.press(canvas, 200, 200, MouseEvent.BUTTON1);
    this.press(canvas, 600, 200, MouseEvent.BUTTON1);
    this.press(canvas, 700, 500, MouseEvent.BUTTON1);
    assertTrue(polygonTool.onKeyPress(canvas, KeyEvent.VK_BACK_SPACE));
    this.press(canvas, 600, 600, MouseEvent.BUTTON1);
    this.press(canvas, 203, 202, MouseEvent.BUTTON1);

    assertEquals(1, canvas.session().document().entries().size());
    final AnnotationEntry created = canvas.session().document().entries().getFirst();
    assertEquals(AnnotationType.POLYGON, created.type());
    assertEquals(3, created.coords().points().size());
    assertFalse(canvas.hasDraft());
    assertTrue(selectActivated.get());
  }

  @Test
  void obboxToolClearsDraftOnCompletionAndIgnoresRightClickPlacement() {
    final ImageCanvas canvas = this.canvas(1000, 1000);
    final ObboxTool obboxTool = new ObboxTool();
    obboxTool.activate(canvas);

    this.press(canvas, 200, 200, MouseEvent.BUTTON3);
    assertFalse(canvas.hasDraft());

    this.press(canvas, 200, 200, MouseEvent.BUTTON1);
    this.press(canvas, 600, 200, MouseEvent.BUTTON1);
    assertTrue(obboxTool.onKeyPress(canvas, KeyEvent.VK_BACK_SPACE));
    this.press(canvas, 600, 200, MouseEvent.BUTTON1);
    this.press(canvas, 600, 500, MouseEvent.BUTTON1);

    assertEquals(1, canvas.session().document().entries().size());
    assertEquals(AnnotationType.OBB, canvas.session().document().entries().getFirst().type());
    assertFalse(canvas.hasDraft());
  }

  @Test
  void rectangleToolAllowsSmallPixelBoxOnLargeImage() {
    final ImageCanvas canvas = this.canvas(4000, 3000);
    final RectangleTool rectTool = new RectangleTool();
    rectTool.activate(canvas);

    this.press(canvas, 500, 500, MouseEvent.BUTTON1);
    this.drag(canvas, 510, 508);
    this.release(canvas, 510, 508, MouseEvent.BUTTON1);

    assertEquals(1, canvas.session().document().entries().size());
    final AnnotationEntry entry = canvas.session().document().entries().getFirst();
    assertEquals(AnnotationType.RECTANGLE, entry.type());
    assertEquals(10.0 / 4000.0, entry.coords().width(), 1e-6);
    assertEquals(8.0 / 3000.0, entry.coords().height(), 1e-6);
  }

  @Test
  void deactivatingDrawingToolClearsStaleDraft() {
    final ImageCanvas canvas = this.canvas(1000, 1000);
    final PolygonTool polygonTool = new PolygonTool();
    polygonTool.activate(canvas);

    this.press(canvas, 200, 200, MouseEvent.BUTTON1);
    this.press(canvas, 400, 200, MouseEvent.BUTTON1);
    assertTrue(canvas.hasDraft());

    polygonTool.deactivate(canvas);
    assertFalse(canvas.hasDraft());
  }

  @Test
  void vertexEditOperationsProtectsLockedShapesAndKeepsSurvivingVertexSelected() {
    final ImageCanvas canvas = this.canvas(1000, 1000);
    final AnnotationEntry locked = canvas.session().document().create(
        "locked_box",
        AnnotationType.RECTANGLE,
        "#FF0000",
        AnnotationCoords.rectangle(0.1, 0.1, 0.2, 0.2));
    canvas.session().document().setLocked(locked.key(), true);
    canvas.selectAnnotation(locked.key());

    assertFalse(VertexEditOperations.canRemoveSelectedShape(canvas));
    VertexEditOperations.removeSelectedShape(canvas, false);
    assertEquals(1, canvas.session().document().entries().size());

    final AnnotationEntry poly = canvas.session().document().create(
        "poly",
        AnnotationType.POLYGON,
        "#00FF00",
        AnnotationCoords.polygon(List.of(
            NormPoint.of(0.2, 0.2),
            NormPoint.of(0.8, 0.2),
            NormPoint.of(0.8, 0.8),
            NormPoint.of(0.2, 0.8))));
    canvas.selectAnnotation(poly.key());
    canvas.session().selectVertex(1);

    VertexEditOperations.removeSelectedVertex(canvas, false);
    final AnnotationEntry updated = canvas.session().document().findByKey(poly.key()).orElseThrow();
    assertEquals(3, updated.coords().points().size());
    assertTrue(canvas.session().selectedVertexIndex().isPresent());
    assertFalse(VertexEditOperations.canRemoveSelectedShape(canvas));
  }

  @Test
  void canvasPaintsAllShapesDraftsAndOverlaysSmoothlyAcrossZoomLevels() {
    final ImageCanvas canvas = this.canvas(800, 600);
    canvas.setGridVisible(true);
    canvas.setClassNamesVisible(true);
    canvas.session().document().create(
        "rect", AnnotationType.RECTANGLE, "#FF0000",
        AnnotationCoords.rectangle(0.05, 0.01, 0.2, 0.1));
    final AnnotationEntry obb = canvas.session().document().create(
        "obb", AnnotationType.OBB, "#00FF00", AnnotationCoords.obb(List.of(
            NormPoint.of(0.4, 0.3), NormPoint.of(0.7, 0.35),
            NormPoint.of(0.65, 0.65), NormPoint.of(0.35, 0.6))));
    canvas.session().document().create(
        "pose", AnnotationType.POSE2D, "#0000FF", AnnotationCoords.pose(
            0.1, 0.5, 0.3, 0.4, List.of(NormPoint.of(0.2, 0.6), NormPoint.of(0.25, 0.7))));
    canvas.selectAnnotation(obb.key());
    canvas.session().selectVertex(1);
    canvas.setDraft(new EditorDraft.Polyline(
        List.of(NormPoint.of(0.1, 0.1), NormPoint.of(0.3, 0.1), NormPoint.of(0.2, 0.3)),
        false,
        Optional.of(NormPoint.of(0.1, 0.1)),
        true));

    final BufferedImage surface = new BufferedImage(800, 600, BufferedImage.TYPE_INT_ARGB);
    for (final double factor : new double[] {0.25, 4.0, 4.0}) {
      canvas.adjustZoom(factor);
      final var graphics = surface.createGraphics();
      try {
        graphics.setClip(0, 0, 800, 600);
        canvas.paint(graphics);
      } finally {
        graphics.dispose();
      }
    }
  }

  @Test
  void cropToolRespectsZoomWhenMappingScreenToNormalizedCrop() {
    final ImageCanvas canvas = this.canvas(100, 100);
    canvas.setSize(1000, 1000);
    canvas.setZoom(4.0);
    final AtomicReference<NormPoint[]> captured = new AtomicReference<>();
    final CropTool cropTool = new CropTool((target, bounds) -> captured.set(bounds));
    cropTool.activate(canvas);
    final int origin = 300;
    this.press(canvas, origin + 100, origin + 100, MouseEvent.BUTTON1);
    final NormPoint start =
        canvas.normPointFromScreen(new java.awt.Point(origin + 100, origin + 100));
    assertEquals(0.25, start.x(), 1e-6);
    assertEquals(0.25, start.y(), 1e-6);
    this.drag(canvas, origin + 300, origin + 300);
    this.release(canvas, origin + 300, origin + 300, MouseEvent.BUTTON1);
    assertTrue(cropTool.completeDrawing(canvas));
    assertEquals(0.25, captured.get()[0].x(), 1e-6);
    assertEquals(0.75, captured.get()[1].x(), 1e-6);
  }

  @Test
  void cropToolEnterAppliesAndEscapeExitsMode() {
    final ImageCanvas canvas = this.canvas(1000, 1000);
    final AtomicReference<NormPoint[]> appliedBounds = new AtomicReference<>();
    final AtomicBoolean selectActivated = new AtomicBoolean();
    canvas.setSelectToolActivator(() -> selectActivated.set(true));
    final CropTool cropTool = new CropTool((target, bounds) -> appliedBounds.set(bounds));
    final RectangleTool rectangleTool = new RectangleTool();
    rectangleTool.activate(canvas);
    cropTool.activate(canvas);

    this.press(canvas, 200, 200, MouseEvent.BUTTON1);
    this.drag(canvas, 600, 600);
    this.release(canvas, 600, 600, MouseEvent.BUTTON1);
    assertTrue(cropTool.completeDrawing(canvas));
    assertTrue(appliedBounds.get() != null);
    assertTrue(selectActivated.get());
  }

  @Test
  void cropToolEscapeClearsSelectionThenExitsMode() {
    final ImageCanvas canvas = this.canvas(1000, 1000);
    final AtomicBoolean selectActivated = new AtomicBoolean();
    canvas.setSelectToolActivator(() -> selectActivated.set(true));
    final CropTool cropTool = new CropTool((target, bounds) -> {
    });
    cropTool.activate(canvas);

    this.press(canvas, 200, 200, MouseEvent.BUTTON1);
    this.drag(canvas, 400, 400);
    this.release(canvas, 400, 400, MouseEvent.BUTTON1);
    assertTrue(cropTool.cancelDrawing(canvas));
    assertFalse(canvas.hasDraft());

    assertTrue(cropTool.cancelDrawing(canvas));
    assertFalse(canvas.hasDraft());
    assertTrue(selectActivated.get());
  }

  private ImageCanvas canvas(final int width, final int height) {
    final BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
    final ImageCanvas canvas = new ImageCanvas(
        EditorSession.fromImage(Path.of("image.png"), image),
        status -> {
        },
        () -> {
        });
    canvas.setSize(width, height);
    return canvas;
  }

  private void press(final ImageCanvas canvas, final int x, final int y, final int button) {
    this.press(canvas, x, y, button, 0);
  }

  private void pressShift(final ImageCanvas canvas, final int x, final int y) {
    this.press(canvas, x, y, MouseEvent.BUTTON1, InputEvent.SHIFT_DOWN_MASK);
  }

  private void press(
      final ImageCanvas canvas,
      final int x,
      final int y,
      final int button,
      final int extraModifiers) {
    final int modifiers =
        (button == MouseEvent.BUTTON1 ? InputEvent.BUTTON1_DOWN_MASK : 0) | extraModifiers;
    canvas.dispatchEvent(new MouseEvent(
        canvas, MouseEvent.MOUSE_PRESSED, System.currentTimeMillis(), modifiers, x, y, 1, false,
        button));
  }

  private void drag(final ImageCanvas canvas, final int x, final int y) {
    this.drag(canvas, x, y, 0);
  }

  private void dragShift(final ImageCanvas canvas, final int x, final int y) {
    this.drag(canvas, x, y, InputEvent.SHIFT_DOWN_MASK);
  }

  private void drag(final ImageCanvas canvas, final int x, final int y, final int extraModifiers) {
    canvas.dispatchEvent(new MouseEvent(
        canvas,
        MouseEvent.MOUSE_DRAGGED,
        System.currentTimeMillis(),
        InputEvent.BUTTON1_DOWN_MASK | extraModifiers,
        x,
        y,
        0,
        false,
        MouseEvent.NOBUTTON));
  }

  private void release(final ImageCanvas canvas, final int x, final int y, final int button) {
    this.release(canvas, x, y, button, 0);
  }

  private void releaseShift(final ImageCanvas canvas, final int x, final int y) {
    this.release(canvas, x, y, MouseEvent.BUTTON1, InputEvent.SHIFT_DOWN_MASK);
  }

  private void release(
      final ImageCanvas canvas,
      final int x,
      final int y,
      final int button,
      final int extraModifiers) {
    canvas.dispatchEvent(new MouseEvent(
        canvas,
        MouseEvent.MOUSE_RELEASED,
        System.currentTimeMillis(),
        extraModifiers,
        x,
        y,
        1,
        false,
        button));
  }
}
