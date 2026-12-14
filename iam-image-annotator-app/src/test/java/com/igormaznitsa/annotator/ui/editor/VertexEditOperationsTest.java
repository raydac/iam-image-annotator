package com.igormaznitsa.annotator.ui.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.igormaznitsa.annotator.api.model.AnnotationCoords;
import com.igormaznitsa.annotator.api.model.AnnotationEntry;
import com.igormaznitsa.annotator.api.model.AnnotationType;
import com.igormaznitsa.annotator.api.model.NormPoint;
import com.igormaznitsa.annotator.api.service.EditorSession;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

final class VertexEditOperationsTest {

  @Test
  void evaluatesEnablementPredicatesAcrossTypesAndLockState() {
    final ImageCanvas canvas = this.canvas();
    final AnnotationEntry rect = canvas.session().document().create(
        "box", AnnotationType.RECTANGLE, "#FF0000", AnnotationCoords.rectangle(0.1, 0.1, 0.3, 0.3));
    final AnnotationEntry triangle = canvas.session().document().create(
        "tri", AnnotationType.POLYGON, "#00FF00", AnnotationCoords.polygon(List.of(
            NormPoint.of(0.1, 0.1), NormPoint.of(0.5, 0.1), NormPoint.of(0.3, 0.5))));
    final AnnotationEntry pose = canvas.session().document().create(
        "person", AnnotationType.POSE2D, "#0000FF", AnnotationCoords.pose(
            0.1, 0.1, 0.4, 0.6, List.of(NormPoint.of(0.3, 0.3))));

    canvas.selectAnnotation(rect.key());
    assertFalse(VertexEditOperations.canAddVertex(canvas));
    assertFalse(VertexEditOperations.canRemoveVertex(canvas));
    assertTrue(VertexEditOperations.canRemoveSelectedShape(canvas));

    canvas.selectAnnotation(triangle.key());
    assertTrue(VertexEditOperations.canAddVertex(canvas));
    assertTrue(VertexEditOperations.canRemoveSelectedShape(canvas));
    canvas.session().selectVertex(1);
    assertFalse(VertexEditOperations.canRemoveVertex(canvas));
    assertFalse(VertexEditOperations.canRemoveSelectedShape(canvas));
    assertTrue(VertexEditOperations.canInsertVertexAfterSelection(canvas));

    canvas.session().document().setLocked(triangle.key(), true);
    assertFalse(VertexEditOperations.canAddVertex(canvas));
    assertFalse(VertexEditOperations.canRemoveVertex(canvas));
    assertFalse(VertexEditOperations.canRemoveSelectedShape(canvas));

    canvas.selectAnnotation(pose.key());
    canvas.session().selectVertex(0);
    assertFalse(VertexEditOperations.canRemoveVertex(canvas));
    canvas.session().selectVertex(4);
    assertTrue(VertexEditOperations.canRemoveVertex(canvas));
  }

  @Test
  void addsAndRemovesVerticesOnObbAndPolygonWithUndoSupport() {
    final ImageCanvas canvas = this.canvas();
    final AnnotationEntry obb = canvas.session().document().create(
        "sign", AnnotationType.OBB, "#FF8800", AnnotationCoords.obb(List.of(
            NormPoint.of(0.2, 0.2),
            NormPoint.of(0.6, 0.2),
            NormPoint.of(0.6, 0.6),
            NormPoint.of(0.2, 0.6))));

    canvas.selectAnnotation(obb.key());
    canvas.session().selectVertex(0);
    assertTrue(VertexEditOperations.insertVertexAfterSelection(canvas));

    final AnnotationEntry expanded =
        canvas.session().document().findByKey(obb.key()).orElseThrow();
    assertEquals(AnnotationType.POLYGON, expanded.type());
    assertEquals(5, expanded.coords().points().size());
    assertEquals(1, canvas.session().selectedVertexIndex().orElseThrow());
    assertTrue(canvas.session().isDirty());

    VertexEditOperations.removeSelectedVertex(canvas, false);
    final AnnotationEntry reduced =
        canvas.session().document().findByKey(obb.key()).orElseThrow();
    assertEquals(4, reduced.coords().points().size());

    assertTrue(canvas.session().undo());
    assertEquals(5, canvas.session().document().findByKey(obb.key()).orElseThrow()
        .coords().points().size());
  }

  @Test
  void removesUnlockedShapeAndRefusesLockedShape() {
    final ImageCanvas canvas = this.canvas();
    final AnnotationEntry rect = canvas.session().document().create(
        "box", AnnotationType.RECTANGLE, "#FF0000", AnnotationCoords.rectangle(0.2, 0.2, 0.4, 0.4));

    canvas.session().document().setLocked(rect.key(), true);
    canvas.selectAnnotation(rect.key());
    VertexEditOperations.removeSelectedShape(canvas, false);
    assertEquals(1, canvas.session().document().entries().size());

    canvas.session().document().setLocked(rect.key(), false);
    VertexEditOperations.removeSelectedShape(canvas, false);
    assertTrue(canvas.session().document().entries().isEmpty());
    assertTrue(canvas.selectedAnnotation().isEmpty());
    assertTrue(canvas.session().canUndo());
  }

  private ImageCanvas canvas() {
    final EditorSession session = EditorSession.fromImage(
        Path.of("test.png"), new BufferedImage(500, 500, BufferedImage.TYPE_INT_RGB));
    return new ImageCanvas(session, ignored -> {
    }, () -> {
    });
  }
}
