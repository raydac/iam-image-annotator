package com.igormaznitsa.annotator.exporters.boundingyolo;

public record YoloObjectLabel(
    String className,
    int classId,
    String labelLine,
    ImageZone zone,
    BoundingBoxSize size,
    long cropHash,
    int variantId) {

  public static YoloObjectLabel of(
      final String className,
      final int classId,
      final String labelLine,
      final YoloBoundingBox.Bounds bounds,
      final long cropHash) {
    return new YoloObjectLabel(
        className,
        classId,
        labelLine,
        ImageZone.of(bounds.xCenter(), bounds.yCenter()),
        BoundingBoxSize.of(bounds.width() * bounds.height()),
        cropHash,
        0);
  }

  public YoloObjectLabel withVariantId(final int variantId) {
    return new YoloObjectLabel(
        this.className,
        this.classId,
        this.labelLine,
        this.zone,
        this.size,
        this.cropHash,
        variantId);
  }
}
