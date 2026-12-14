package com.igormaznitsa.annotator.api.model;

import static java.util.Objects.requireNonNull;

import java.util.List;

public record AnnotationDocumentSnapshot(
    List<AnnotationEntry> entries,
    List<AnnotationGroup> groups) {

  public AnnotationDocumentSnapshot {
    entries = List.copyOf(requireNonNull(entries, "entries"));
    groups = List.copyOf(requireNonNull(groups, "groups"));
  }
}
