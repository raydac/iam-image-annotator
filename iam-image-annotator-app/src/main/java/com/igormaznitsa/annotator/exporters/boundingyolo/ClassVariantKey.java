package com.igormaznitsa.annotator.exporters.boundingyolo;

/**
 * Stratification key pairing a class with a perceptual crop-hash variant so train/val keep similar
 * visual instances of each class together and rare variants prefer training.
 */
record ClassVariantKey(int classId, int variantId) implements Comparable<ClassVariantKey> {

  static ClassVariantKey of(final YoloObjectLabel label) {
    return new ClassVariantKey(label.classId(), label.variantId());
  }

  @Override
  public int compareTo(final ClassVariantKey other) {
    final int byClass = Integer.compare(this.classId, other.classId);
    return byClass != 0 ? byClass : Integer.compare(this.variantId, other.variantId);
  }
}
