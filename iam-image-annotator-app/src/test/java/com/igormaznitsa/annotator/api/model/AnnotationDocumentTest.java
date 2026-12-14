package com.igormaznitsa.annotator.api.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

final class AnnotationDocumentTest {

  @Test
  void renamePreservesFillColor() {
    final AnnotationDocument document = new AnnotationDocument();
    document.add(new AnnotationEntry(
        "wing",
        AnnotationType.RECTANGLE,
        "#ff00aa",
        AnnotationCoords.rectangle(0, 0, 0.1, 0.1)));

    document.rename(document.entries().getFirst().key(), "tail");

    final AnnotationEntry renamed = document.entries().getFirst();
    assertEquals("tail", renamed.id());
    assertEquals("#FF00AA", renamed.fillColorHex());
  }

  @Test
  void allowsDuplicateLabelsAndUpdatesByKey() {
    final AnnotationDocument document = new AnnotationDocument();
    final AnnotationEntry first = document.add(new AnnotationEntry(
        "car",
        AnnotationType.RECTANGLE,
        "#ff00aa",
        AnnotationCoords.rectangle(0, 0, 0.1, 0.1)));
    final AnnotationEntry second = document.add(new AnnotationEntry(
        "car",
        AnnotationType.RECTANGLE,
        "#00ffaa",
        AnnotationCoords.rectangle(0.2, 0.2, 0.1, 0.1)));

    document.updateFillColor(second.key(), "#0000ff");

    assertEquals("car", first.id());
    assertEquals("car", second.id());
    assertNotEquals(first.key(), second.key());
    assertEquals("#FF00AA", document.entries().getFirst().fillColorHex());
    assertEquals("#0000FF", document.entries().get(1).fillColorHex());
  }

  @Test
  void lockedEntryBlocksGeometryColorAndRenameButAllowsVisibilityAndUnlock() {
    final AnnotationDocument document = new AnnotationDocument();
    final AnnotationEntry entry = document.create(
        "box",
        AnnotationType.RECTANGLE,
        "#112233",
        AnnotationCoords.rectangle(0.1, 0.1, 0.2, 0.2));

    document.setLocked(entry.key(), true);
    assertTrue(document.findByKey(entry.key()).orElseThrow().locked());

    assertThrows(IllegalStateException.class,
        () -> document.updateCoords(entry.key(), AnnotationCoords.rectangle(0.2, 0.2, 0.2, 0.2)));
    assertThrows(IllegalStateException.class,
        () -> document.updateAnnotation(
            entry.key(),
            AnnotationType.POLYGON,
            AnnotationCoords.polygon(List.of(
                NormPoint.of(0.1, 0.1), NormPoint.of(0.5, 0.1), NormPoint.of(0.3, 0.5)))));
    assertThrows(IllegalStateException.class,
        () -> document.updateFillColor(entry.key(), "#AABBCC"));
    assertThrows(IllegalStateException.class,
        () -> document.rename(entry.key(), "renamed"));

    document.setVisible(entry.key(), false);
    assertFalse(document.findByKey(entry.key()).orElseThrow().visible());

    document.setLocked(entry.key(), false);
    document.rename(entry.key(), "renamed");
    assertEquals("renamed", document.findByKey(entry.key()).orElseThrow().id());
  }

  @Test
  void reordersEntriesWithMoveUpMoveDownAndMoveToIndex() {
    final AnnotationDocument document = new AnnotationDocument();
    final AnnotationEntry a = document.create(
        "a", AnnotationType.RECTANGLE, "#111111", AnnotationCoords.rectangle(0.0, 0.0, 0.1, 0.1));
    final AnnotationEntry b = document.create(
        "b", AnnotationType.RECTANGLE, "#222222", AnnotationCoords.rectangle(0.1, 0.1, 0.1, 0.1));
    final AnnotationEntry c = document.create(
        "c", AnnotationType.RECTANGLE, "#333333", AnnotationCoords.rectangle(0.2, 0.2, 0.1, 0.1));

    document.moveUp(a.key());
    document.moveDown(c.key());
    assertEquals(List.of("a", "b", "c"),
        document.entries().stream().map(AnnotationEntry::id).toList());

    document.moveUp(c.key());
    assertEquals(List.of("a", "c", "b"),
        document.entries().stream().map(AnnotationEntry::id).toList());

    document.moveDown(a.key());
    assertEquals(List.of("c", "a", "b"),
        document.entries().stream().map(AnnotationEntry::id).toList());

    document.moveToIndex(b.key(), 0);
    assertEquals(List.of("b", "c", "a"),
        document.entries().stream().map(AnnotationEntry::id).toList());

    assertThrows(IllegalArgumentException.class, () -> document.moveToIndex(a.key(), -1));
    assertThrows(IllegalArgumentException.class, () -> document.moveToIndex(a.key(), 3));
    assertThrows(IllegalArgumentException.class, () -> document.moveToIndex("unknown", 0));
  }

  @Test
  void removeAndReplaceAllMaintainEntriesAndColorCycle() {
    final AnnotationDocument document = new AnnotationDocument();
    final AnnotationEntry first = document.create(
        "item", AnnotationType.RECTANGLE, document.nextFillColor(),
        AnnotationCoords.rectangle(0.1, 0.1, 0.2, 0.2));
    final AnnotationEntry second = document.create(
        "item", AnnotationType.RECTANGLE, document.nextFillColor(),
        AnnotationCoords.rectangle(0.4, 0.4, 0.2, 0.2));

    document.remove(first.key());
    assertEquals(1, document.entries().size());
    assertEquals(second.key(), document.entries().getFirst().key());

    document.replaceAll(List.of(first, second));
    assertEquals(ShapeFillPalette.colorAt(2), document.nextFillColor());
    assertThrows(IllegalArgumentException.class, () -> document.setLocked("missing", true));
  }
}
