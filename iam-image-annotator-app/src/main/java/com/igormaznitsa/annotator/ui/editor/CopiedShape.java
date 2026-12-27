package com.igormaznitsa.annotator.ui.editor;

import static java.util.Objects.requireNonNull;

import com.igormaznitsa.annotator.api.model.AnnotationCoords;
import com.igormaznitsa.annotator.api.model.AnnotationEntry;
import com.igormaznitsa.annotator.api.model.AnnotationType;

public record CopiedShape(
    String className,
    AnnotationType type,
    String fillColorHex,
    AnnotationCoords coords) {

  public CopiedShape {
    requireNonNull(className, "className");
    requireNonNull(type, "type");
    requireNonNull(fillColorHex, "fillColorHex");
    requireNonNull(coords, "coords");
  }

  public static CopiedShape from(final AnnotationEntry entry) {
    requireNonNull(entry, "entry");
    return new CopiedShape(entry.id(), entry.type(), entry.fillColorHex(), entry.coords());
  }
}
