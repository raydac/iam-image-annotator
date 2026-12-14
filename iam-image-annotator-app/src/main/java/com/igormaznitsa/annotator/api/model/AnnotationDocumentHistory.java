package com.igormaznitsa.annotator.api.model;

import static java.util.Objects.requireNonNull;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Optional;

public final class AnnotationDocumentHistory {

  private static final int MAX_DEPTH = 100;

  private final Deque<AnnotationDocumentSnapshot> undoStack = new ArrayDeque<>();
  private final Deque<AnnotationDocumentSnapshot> redoStack = new ArrayDeque<>();

  public void clear() {
    this.undoStack.clear();
    this.redoStack.clear();
  }

  public void recordCheckpoint(final List<AnnotationEntry> currentEntries) {
    this.recordDocumentCheckpoint(new AnnotationDocumentSnapshot(currentEntries, List.of()));
  }

  public void recordDocumentCheckpoint(final AnnotationDocumentSnapshot snapshot) {
    this.undoStack.push(requireNonNull(snapshot, "snapshot"));
    this.redoStack.clear();
    while (this.undoStack.size() > MAX_DEPTH) {
      this.undoStack.removeLast();
    }
  }

  public Optional<List<AnnotationEntry>> undo(final List<AnnotationEntry> currentEntries) {
    return this.undoDocument(new AnnotationDocumentSnapshot(currentEntries, List.of()))
        .map(AnnotationDocumentSnapshot::entries);
  }

  public Optional<AnnotationDocumentSnapshot> undoDocument(
      final AnnotationDocumentSnapshot currentSnapshot) {
    if (this.undoStack.isEmpty()) {
      return Optional.empty();
    }
    this.redoStack.push(requireNonNull(currentSnapshot, "currentSnapshot"));
    return Optional.of(this.undoStack.pop());
  }

  public Optional<List<AnnotationEntry>> redo(final List<AnnotationEntry> currentEntries) {
    return this.redoDocument(new AnnotationDocumentSnapshot(currentEntries, List.of()))
        .map(AnnotationDocumentSnapshot::entries);
  }

  public Optional<AnnotationDocumentSnapshot> redoDocument(
      final AnnotationDocumentSnapshot currentSnapshot) {
    if (this.redoStack.isEmpty()) {
      return Optional.empty();
    }
    this.undoStack.push(requireNonNull(currentSnapshot, "currentSnapshot"));
    return Optional.of(this.redoStack.pop());
  }

  public boolean canUndo() {
    return !this.undoStack.isEmpty();
  }

  public boolean canRedo() {
    return !this.redoStack.isEmpty();
  }
}
