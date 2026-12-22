package com.igormaznitsa.annotator.exporters.boundingyolo;

record ClassVariantKey(int classId, int variantId) {

  static ClassVariantKey of(final YoloObjectLabel label) {
    return new ClassVariantKey(label.classId(), label.variantId());
  }
}
