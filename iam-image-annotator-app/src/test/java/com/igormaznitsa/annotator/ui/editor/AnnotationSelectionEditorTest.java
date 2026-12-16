package com.igormaznitsa.annotator.ui.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.igormaznitsa.annotator.api.model.AnnotationCoords;
import com.igormaznitsa.annotator.api.model.AnnotationEntry;
import com.igormaznitsa.annotator.api.model.AnnotationType;
import com.igormaznitsa.annotator.api.model.NormPoint;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class AnnotationSelectionEditorTest {

  @Test
  void insertsVertexOnPolygonEdge() {
    final AnnotationEntry entry = new AnnotationEntry(
        "cat",
        AnnotationType.POLYGON,
        "#ff0000",
        AnnotationCoords.polygon(List.of(
            NormPoint.of(0.2, 0.2),
            NormPoint.of(0.8, 0.2),
            NormPoint.of(0.8, 0.8),
            NormPoint.of(0.2, 0.8))));
    final Optional<AnnotationSelectionEditor.VertexInsertion> insertion =
        AnnotationSelectionEditor.findVertexInsertion(entry, 0.5, 0.2, 1000, 1000);
    assertTrue(insertion.isPresent());
    assertEquals(1, insertion.get().vertexIndex());
    final ShapeTransformResult updated =
        AnnotationSelectionEditor.insertVertex(entry, insertion.get()).orElseThrow();
    assertEquals(5, updated.coords().points().size());
  }

  @Test
  void removesPolygonVertexWhenMoreThanThreeRemain() {
    final AnnotationEntry entry = new AnnotationEntry(
        "cat",
        AnnotationType.POLYGON,
        "#ff0000",
        AnnotationCoords.polygon(List.of(
            NormPoint.of(0.2, 0.2),
            NormPoint.of(0.8, 0.2),
            NormPoint.of(0.8, 0.8),
            NormPoint.of(0.2, 0.8))));
    assertTrue(AnnotationSelectionEditor.canRemoveVertex(entry, 1));
    final ShapeTransformResult updated =
        AnnotationSelectionEditor.removeVertex(entry, 1).orElseThrow();
    assertEquals(3, updated.coords().points().size());
  }

  @Test
  void insertsVertexAfterSelectedPolygonPoint() {
    final AnnotationEntry entry = new AnnotationEntry(
        "cat",
        AnnotationType.POLYGON,
        "#ff0000",
        AnnotationCoords.polygon(List.of(
            NormPoint.of(0.2, 0.2),
            NormPoint.of(0.8, 0.2),
            NormPoint.of(0.8, 0.8),
            NormPoint.of(0.2, 0.8))));
    final AnnotationSelectionEditor.VertexInsertion insertion =
        AnnotationSelectionEditor.vertexInsertionAfter(entry, 1).orElseThrow();
    assertEquals(2, insertion.vertexIndex());
    assertEquals(0.8, insertion.point().x(), 1e-9);
    assertEquals(0.5, insertion.point().y(), 1e-9);
    final ShapeTransformResult updated =
        AnnotationSelectionEditor.insertVertex(entry, insertion).orElseThrow();
    assertEquals(5, updated.coords().points().size());
  }

  @Test
  void insertsVerticesOnBothSidesOfSelectedPolygonPoint() {
    final AnnotationEntry entry = new AnnotationEntry(
        "cat",
        AnnotationType.POLYGON,
        "#ff0000",
        AnnotationCoords.polygon(List.of(
            NormPoint.of(0.2, 0.2),
            NormPoint.of(0.8, 0.2),
            NormPoint.of(0.8, 0.8),
            NormPoint.of(0.2, 0.8))));
    final ShapeTransformResult updated =
        AnnotationSelectionEditor.insertVerticesOnBothSidesOf(entry, 1).orElseThrow();
    assertEquals(6, updated.coords().points().size());
    assertEquals(0.5, updated.coords().points().get(1).x(), 1e-9);
    assertEquals(0.2, updated.coords().points().get(1).y(), 1e-9);
    assertEquals(0.8, updated.coords().points().get(3).x(), 1e-9);
    assertEquals(0.5, updated.coords().points().get(3).y(), 1e-9);
  }

  @Test
  void cannotRemoveBelowTriangle() {
    final AnnotationEntry entry = new AnnotationEntry(
        "cat",
        AnnotationType.POLYGON,
        "#ff0000",
        AnnotationCoords.polygon(List.of(
            NormPoint.of(0.2, 0.2),
            NormPoint.of(0.8, 0.2),
            NormPoint.of(0.5, 0.8))));
    assertFalse(AnnotationSelectionEditor.canRemoveVertex(entry, 0));
    assertTrue(AnnotationSelectionEditor.removeVertex(entry, 0).isEmpty());
  }

  @Test
  void hiddenAnnotationCannotBeHit() {
    final AnnotationEntry entry = new AnnotationEntry(
        "cat",
        AnnotationType.RECTANGLE,
        "#ff0000",
        AnnotationCoords.rectangle(0.2, 0.2, 0.6, 0.6),
        false,
        false);
    assertTrue(AnnotationSelectionEditor.hitAnnotation(List.of(entry), 0.5, 0.5).isEmpty());
    assertTrue(AnnotationSelectionEditor.hitHandle(entry, 0.5, 0.5, 1000, 1000).isEmpty());
  }

  @Test
  void hitAnnotationReturnsAnnotationKeyForDuplicateLabels() {
    final AnnotationEntry first = new AnnotationEntry(
        "cat",
        AnnotationType.RECTANGLE,
        "#ff0000",
        AnnotationCoords.rectangle(0.1, 0.1, 0.2, 0.2));
    final AnnotationEntry second = new AnnotationEntry(
        "cat",
        AnnotationType.RECTANGLE,
        "#00ff00",
        AnnotationCoords.rectangle(0.4, 0.4, 0.2, 0.2));

    assertEquals(second.key(),
        AnnotationSelectionEditor.hitAnnotation(List.of(first, second), 0.5, 0.5).orElseThrow());
  }

  private static int findCornerNear(final List<NormPoint> corners, final double x, final double y) {
    for (int i = 0; i < corners.size(); i++) {
      if (Math.hypot(corners.get(i).x() - x, corners.get(i).y() - y) < 1e-6) {
        return i;
      }
    }
    throw new AssertionError("Corner not found");
  }

  @Test
  void resizingPoseBoundingBoxPreservesKeypoints() {
    final List<NormPoint> keypoints = List.of(
        NormPoint.of(0.35, 0.35),
        NormPoint.of(0.55, 0.65));
    final AnnotationCoords start = AnnotationCoords.pose(0.2, 0.2, 0.5, 0.5, keypoints);

    final AnnotationCoords resized = AnnotationSelectionEditor
        .tryMoveVertex(AnnotationType.POSE2D, start, 0, 0.1, 0.15)
        .orElseThrow();

    assertEquals(0.1, resized.x(), 1e-9);
    assertEquals(0.15, resized.y(), 1e-9);
    assertEquals(0.6, resized.width(), 1e-9);
    assertEquals(0.55, resized.height(), 1e-9);
    assertEquals(keypoints, resized.points());
  }

  @Test
  void movingRectangleCornerAcrossOppositeEdgeFlipsSmoothly() {
    final AnnotationCoords start = AnnotationCoords.rectangle(0.2, 0.2, 0.3, 0.3);

    final AnnotationCoords flipped = AnnotationSelectionEditor
        .tryMoveVertex(AnnotationType.RECTANGLE, start, 0, 0.8, 0.7)
        .orElseThrow();

    assertEquals(0.5, flipped.x(), 1e-9);
    assertEquals(0.5, flipped.y(), 1e-9);
    assertEquals(0.3, flipped.width(), 1e-9);
    assertEquals(0.2, flipped.height(), 1e-9);
  }

  @Test
  void movingObbCornerAcrossAngleBranchCutPreservesDraggedCornerIndex() {
    final AnnotationCoords start = AnnotationCoords.obb(List.of(
        NormPoint.of(0.2, 0.45),
        NormPoint.of(0.5, 0.2),
        NormPoint.of(0.8, 0.5),
        NormPoint.of(0.5, 0.8)));
    final int leftCornerIndex = findCornerNear(start.corners(), 0.2, 0.45);

    final AnnotationCoords moved = AnnotationSelectionEditor
        .tryMoveVertex(AnnotationType.OBB, start, leftCornerIndex, 0.2, 0.55)
        .orElseThrow();

    assertEquals(0.2, moved.corners().get(leftCornerIndex).x(), 1e-9);
    assertEquals(0.55, moved.corners().get(leftCornerIndex).y(), 1e-9);

    final AnnotationSelectionEditor.NormalizedObb normalized =
        AnnotationSelectionEditor.normalizeObbPreservingVertexIndex(moved, leftCornerIndex)
            .orElseThrow();
    final NormPoint tracked = normalized.coords().corners().get(normalized.mappedVertexIndex());
    assertEquals(0.2, tracked.x(), 1e-9);
    assertEquals(0.55, tracked.y(), 1e-9);
  }

  @Test
  void movingObbCornerIntoConcavePositionReturnsEmptyInsteadOfThrowing() {
    final AnnotationCoords start = AnnotationCoords.obb(List.of(
        NormPoint.of(0.2, 0.2),
        NormPoint.of(0.8, 0.2),
        NormPoint.of(0.8, 0.8),
        NormPoint.of(0.2, 0.8)));
    final int topLeftIndex = findCornerNear(start.corners(), 0.2, 0.2);

    assertTrue(AnnotationSelectionEditor
        .tryMoveVertex(AnnotationType.OBB, start, topLeftIndex, 0.65, 0.65)
        .isEmpty());
  }

  @Test
  void hitHandleSelectsNearestVertexAndRespectsZoomLevel() {
    final AnnotationEntry entry = new AnnotationEntry(
        "poly",
        AnnotationType.POLYGON,
        "#00ff00",
        AnnotationCoords.polygon(List.of(
            NormPoint.of(0.500, 0.500),
            NormPoint.of(0.510, 0.500),
            NormPoint.of(0.505, 0.520))));

    final AnnotationHandle nearest = AnnotationSelectionEditor
        .hitHandle(entry, 0.509, 0.500, 1000, 1000, 1.0)
        .orElseThrow();
    final AnnotationHandle.Vertex vertex = assertInstanceOf(AnnotationHandle.Vertex.class, nearest);
    assertEquals(1, vertex.index());

    assertTrue(AnnotationSelectionEditor
        .hitHandle(entry, 0.505, 0.500, 1000, 1000, 4.0)
        .map(handle -> !(handle instanceof AnnotationHandle.Vertex))
        .orElse(true));
  }

  @Test
  void findVertexInsertionScalesToleranceWithZoom() {
    final AnnotationEntry entry = new AnnotationEntry(
        "poly",
        AnnotationType.POLYGON,
        "#00ff00",
        AnnotationCoords.polygon(List.of(
            NormPoint.of(0.2, 0.2),
            NormPoint.of(0.8, 0.2),
            NormPoint.of(0.8, 0.8),
            NormPoint.of(0.2, 0.8))));

    assertTrue(AnnotationSelectionEditor
        .findVertexInsertion(entry, 0.5, 0.22, 1000, 1000, 0.25)
        .isPresent());
    assertTrue(AnnotationSelectionEditor
        .findVertexInsertion(entry, 0.5, 0.22, 1000, 1000, 2.0)
        .isEmpty());
  }

  @Test
  void lockedAnnotationSkipsRotationHandle() {
    final AnnotationEntry locked = new AnnotationEntry(
        "box",
        AnnotationType.RECTANGLE,
        "#ff0000",
        AnnotationCoords.rectangle(0.3, 0.3, 0.4, 0.4),
        true,
        true);
    final NormPoint rotPos = AnnotationSelectionEditor
        .rotationHandlePosition(locked, 1000, 1000, Optional.empty(), 1.0)
        .orElseThrow();

    final Optional<AnnotationHandle> hit = AnnotationSelectionEditor
        .hitHandle(locked, rotPos.x(), rotPos.y(), 1000, 1000, 1.0);
    assertTrue(hit.isEmpty() || !(hit.get() instanceof AnnotationHandle.Rotate));
  }

  @Test
  void rotatePoseClampsToUnitSquareWithoutCorruptingBounds() {
    final AnnotationCoords start = AnnotationCoords.pose(
        0.02, 0.02, 0.2, 0.2, List.of(NormPoint.of(0.12, 0.12)));

    final ShapeTransformResult rotated = AnnotationSelectionEditor
        .tryRotate(AnnotationType.POSE2D, start, Math.PI / 4.0, 1000, 1000)
        .orElseThrow();

    assertEquals(AnnotationType.POSE2D, rotated.type());
    assertTrue(rotated.coords().x() >= 0.0 && rotated.coords().x() <= 1.0);
    assertTrue(rotated.coords().y() >= 0.0 && rotated.coords().y() <= 1.0);
    assertTrue(rotated.coords().width() > 0.0 && rotated.coords().height() > 0.0);
    assertEquals(1, rotated.coords().points().size());
  }

  @Test
  void rotationHandleFlipsDownwardWhenShapeTouchesTopEdge() {
    final AnnotationEntry topEdgeBox = new AnnotationEntry(
        "top",
        AnnotationType.RECTANGLE,
        "#ff0000",
        AnnotationCoords.rectangle(0.4, 0.0, 0.2, 0.02));
    final NormPoint center = AnnotationSelectionEditor.centroid(topEdgeBox);
    final NormPoint handle = AnnotationSelectionEditor
        .rotationHandlePosition(topEdgeBox, 1000, 1000, Optional.empty(), 1.0)
        .orElseThrow();

    assertTrue(handle.y() > center.y());
  }

  @Test
  void hitAnnotationPrefersSmallerShapeUnderBiggerShape() {
    final AnnotationEntry small = new AnnotationEntry(
        "small",
        AnnotationType.RECTANGLE,
        "#00ff00",
        AnnotationCoords.rectangle(0.4, 0.4, 0.2, 0.2));
    final AnnotationEntry big = new AnnotationEntry(
        "big",
        AnnotationType.RECTANGLE,
        "#ff0000",
        AnnotationCoords.rectangle(0.1, 0.1, 0.8, 0.8));

    assertEquals(
        small.key(),
        AnnotationSelectionEditor.hitAnnotation(List.of(small, big), 0.5, 0.5, 1000, 1000, 1.0)
            .orElseThrow());
    assertEquals(
        big.key(),
        AnnotationSelectionEditor.hitAnnotation(List.of(small, big), 0.2, 0.2, 1000, 1000, 1.0)
            .orElseThrow());
  }

  @Test
  void hitAnnotationPrefersSmallerShapeEvenWhenSharingOuterEdge() {
    final AnnotationEntry cornerSmall = new AnnotationEntry(
        "corner",
        AnnotationType.RECTANGLE,
        "#00ff00",
        AnnotationCoords.rectangle(0.1, 0.1, 0.1, 0.1));
    final AnnotationEntry enclosingBig = new AnnotationEntry(
        "big",
        AnnotationType.RECTANGLE,
        "#ff0000",
        AnnotationCoords.rectangle(0.1, 0.1, 0.8, 0.8));

    assertEquals(
        cornerSmall.key(),
        AnnotationSelectionEditor.hitAnnotation(
                List.of(cornerSmall, enclosingBig), 0.104, 0.104, 1000, 1000, 1.0)
            .orElseThrow());
    assertEquals(
        cornerSmall.key(),
        AnnotationSelectionEditor.hitAnnotation(
                List.of(cornerSmall, enclosingBig), 0.15, 0.15, 1000, 1000, 1.0)
            .orElseThrow());
  }

  @Test
  void hitAnnotationPrefersNestedStackAcrossPolygonObbAndRectangle() {
    final AnnotationEntry innerPoly = new AnnotationEntry(
        "inner",
        AnnotationType.POLYGON,
        "#0000ff",
        AnnotationCoords.polygon(List.of(
            NormPoint.of(0.45, 0.45),
            NormPoint.of(0.55, 0.45),
            NormPoint.of(0.55, 0.55),
            NormPoint.of(0.45, 0.55))));
    final AnnotationEntry midObb = new AnnotationEntry(
        "mid",
        AnnotationType.OBB,
        "#00ff00",
        AnnotationCoords.obb(List.of(
            NormPoint.of(0.3, 0.3),
            NormPoint.of(0.7, 0.3),
            NormPoint.of(0.7, 0.7),
            NormPoint.of(0.3, 0.7))));
    final AnnotationEntry outerRect = new AnnotationEntry(
        "outer",
        AnnotationType.RECTANGLE,
        "#ff0000",
        AnnotationCoords.rectangle(0.1, 0.1, 0.8, 0.8));
    final List<AnnotationEntry> entries = List.of(innerPoly, midObb, outerRect);

    assertEquals(
        innerPoly.key(),
        AnnotationSelectionEditor.hitAnnotation(entries, 0.5, 0.5, 1000, 1000, 1.0).orElseThrow());
    assertEquals(
        midObb.key(),
        AnnotationSelectionEditor.hitAnnotation(entries, 0.35, 0.5, 1000, 1000, 1.0).orElseThrow());
    assertEquals(
        outerRect.key(),
        AnnotationSelectionEditor.hitAnnotation(entries, 0.15, 0.5, 1000, 1000, 1.0).orElseThrow());
  }

  @Test
  void hitAnnotationPrefersCloserOutlineWhenEqualSizeShapesOverlap() {
    final AnnotationEntry left = new AnnotationEntry(
        "left",
        AnnotationType.RECTANGLE,
        "#ff0000",
        AnnotationCoords.rectangle(0.1, 0.1, 0.5, 0.5));
    final AnnotationEntry right = new AnnotationEntry(
        "right",
        AnnotationType.RECTANGLE,
        "#00ff00",
        AnnotationCoords.rectangle(0.4, 0.1, 0.5, 0.5));
    final List<AnnotationEntry> entries = List.of(left, right);

    assertEquals(
        right.key(),
        AnnotationSelectionEditor.hitAnnotation(entries, 0.42, 0.35, 1000, 1000, 1.0)
            .orElseThrow());
    assertEquals(
        left.key(),
        AnnotationSelectionEditor.hitAnnotation(entries, 0.58, 0.35, 1000, 1000, 1.0)
            .orElseThrow());
  }

  @Test
  void hitAnnotationPrefersDirectlyClickedOutlineWhenShapesCross() {
    final AnnotationEntry small = new AnnotationEntry(
        "small",
        AnnotationType.RECTANGLE,
        "#00ff00",
        AnnotationCoords.rectangle(0.15, 0.4, 0.2, 0.2));
    final AnnotationEntry big = new AnnotationEntry(
        "big",
        AnnotationType.RECTANGLE,
        "#ff0000",
        AnnotationCoords.rectangle(0.2, 0.1, 0.7, 0.8));
    final List<AnnotationEntry> entries = List.of(small, big);

    assertEquals(
        big.key(),
        AnnotationSelectionEditor.hitAnnotation(entries, 0.203, 0.5, 1000, 1000, 1.0)
            .orElseThrow());
    assertEquals(
        small.key(),
        AnnotationSelectionEditor.hitAnnotation(entries, 0.25, 0.5, 1000, 1000, 1.0).orElseThrow());
  }

  @Test
  void hitAnnotationBreaksIdenticalTiesByTopmostAndExcludesGivenKey() {
    final AnnotationEntry bottom = new AnnotationEntry(
        "bottom",
        AnnotationType.RECTANGLE,
        "#ff0000",
        AnnotationCoords.rectangle(0.2, 0.2, 0.4, 0.4));
    final AnnotationEntry top = new AnnotationEntry(
        "top",
        AnnotationType.RECTANGLE,
        "#00ff00",
        AnnotationCoords.rectangle(0.2, 0.2, 0.4, 0.4));
    final List<AnnotationEntry> entries = List.of(bottom, top);

    assertEquals(
        top.key(),
        AnnotationSelectionEditor.hitAnnotation(entries, 0.4, 0.4, 1000, 1000, 1.0).orElseThrow());
    assertEquals(
        bottom.key(),
        AnnotationSelectionEditor.hitAnnotationExcluding(
                entries, top.key(), 0.4, 0.4, 1000, 1000, 1.0)
            .orElseThrow());
    assertTrue(AnnotationSelectionEditor.areEquallyClose(
        bottom, top, 0.4, 0.4, 1000, 1000, 1.0));
  }

  @Test
  void hitAnnotationRespectsImageAspectRatioForBoundaryDistance() {
    final AnnotationEntry horizontalBand = new AnnotationEntry(
        "h",
        AnnotationType.RECTANGLE,
        "#ff0000",
        AnnotationCoords.rectangle(0.0, 0.4, 1.0, 0.2));
    final AnnotationEntry verticalBand = new AnnotationEntry(
        "v",
        AnnotationType.RECTANGLE,
        "#00ff00",
        AnnotationCoords.rectangle(0.4, 0.0, 0.2, 1.0));
    final List<AnnotationEntry> entries = List.of(horizontalBand, verticalBand);

    assertEquals(
        horizontalBand.key(),
        AnnotationSelectionEditor.hitAnnotation(entries, 0.45, 0.45, 4000, 500, 1.0)
            .orElseThrow());
    assertEquals(
        verticalBand.key(),
        AnnotationSelectionEditor.hitAnnotation(entries, 0.45, 0.45, 500, 4000, 1.0)
            .orElseThrow());
  }
}
