package com.igormaznitsa.annotator.api.service;

import static java.util.Objects.requireNonNull;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;

public final class ImageScaler {

  private static final int MIN_SIDE_PX = 1;
  private static final int MAX_SIDE_PX = 32_768;

  private ImageScaler() {
  }

  public static BufferedImage scale(
      final BufferedImage source,
      final int targetWidth,
      final int targetHeight) {
    requireNonNull(source, "source");
    if (targetWidth < MIN_SIDE_PX || targetHeight < MIN_SIDE_PX) {
      throw new IllegalArgumentException(
          "target width and height must be at least " + MIN_SIDE_PX + " px");
    }
    if (targetWidth > MAX_SIDE_PX || targetHeight > MAX_SIDE_PX) {
      throw new IllegalArgumentException(
          "target width and height must be at most " + MAX_SIDE_PX + " px");
    }
    if (source.getWidth() == targetWidth && source.getHeight() == targetHeight) {
      return copyImage(source);
    }
    final int imageType = source.getType() == 0
        ? BufferedImage.TYPE_INT_ARGB
        : source.getType();
    final BufferedImage scaled = new BufferedImage(targetWidth, targetHeight, imageType);
    final Graphics2D graphics = scaled.createGraphics();
    try {
      graphics.setRenderingHint(
          RenderingHints.KEY_INTERPOLATION,
          RenderingHints.VALUE_INTERPOLATION_BILINEAR);
      graphics.drawImage(source, 0, 0, targetWidth, targetHeight, null);
    } finally {
      graphics.dispose();
    }
    return scaled;
  }

  private static BufferedImage copyImage(final BufferedImage source) {
    final BufferedImage copy = new BufferedImage(
        source.getWidth(),
        source.getHeight(),
        source.getType() == 0 ? BufferedImage.TYPE_INT_ARGB : source.getType());
    final Graphics2D graphics = copy.createGraphics();
    try {
      graphics.drawImage(source, 0, 0, null);
    } finally {
      graphics.dispose();
    }
    return copy;
  }
}