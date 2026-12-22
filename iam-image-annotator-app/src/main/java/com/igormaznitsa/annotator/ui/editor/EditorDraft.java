package com.igormaznitsa.annotator.ui.editor;

import com.igormaznitsa.annotator.api.model.AnnotationCoords;
import com.igormaznitsa.annotator.api.model.AnnotationType;
import com.igormaznitsa.annotator.api.model.NormPoint;
import java.util.List;
import java.util.Optional;

public sealed interface EditorDraft {

  record Rectangle(NormPoint from, NormPoint to) implements EditorDraft {
  }

  record Polyline(
      List<NormPoint> points,
      boolean closed,
      Optional<NormPoint> cursor,
      boolean closingSnap) implements EditorDraft {

    public Polyline(final List<NormPoint> points, final boolean closed) {
      this(points, closed, Optional.empty(), false);
    }

    public Polyline(
        final List<NormPoint> points,
        final boolean closed,
        final Optional<NormPoint> cursor) {
      this(points, closed, cursor, false);
    }
  }

  record Obbox(
      List<NormPoint> corners,
      Optional<NormPoint> cursor,
      boolean freeQuad) implements EditorDraft {

    public Obbox(final List<NormPoint> corners, final Optional<NormPoint> cursor) {
      this(corners, cursor, false);
    }
  }

  record PendingShape(AnnotationType type, AnnotationCoords coords) implements EditorDraft {
  }

  record GroupSelection(List<String> memberKeys) implements EditorDraft {

    public GroupSelection {
      memberKeys = List.copyOf(memberKeys);
    }
  }

  record CropRegion(NormPoint from, NormPoint to) implements EditorDraft {
  }
}
