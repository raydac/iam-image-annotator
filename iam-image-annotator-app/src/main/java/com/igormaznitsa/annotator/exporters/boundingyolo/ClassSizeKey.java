package com.igormaznitsa.annotator.exporters.boundingyolo;

/**
 * Stratification key pairing a class with a COCO-style bbox area bin so train/val keep similar
 * object-size mixes per class.
 */
record ClassSizeKey(int classId, BoundingBoxSize size) implements Comparable<ClassSizeKey> {

  static ClassSizeKey of(final YoloObjectLabel label) {
    return new ClassSizeKey(label.classId(), label.size());
  }

  @Override
  public int compareTo(final ClassSizeKey other) {
    final int byClass = Integer.compare(this.classId, other.classId);
    return byClass != 0 ? byClass : this.size.compareTo(other.size);
  }
}
