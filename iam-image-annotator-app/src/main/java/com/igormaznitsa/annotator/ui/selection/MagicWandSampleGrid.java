package com.igormaznitsa.annotator.ui.selection;

import static java.util.Objects.requireNonNull;

import java.awt.image.BufferedImage;

public final class MagicWandSampleGrid {

  private final int width;
  private final int height;
  private final float[] luminance;
  private final int[] rgb;

  private MagicWandSampleGrid(
      final int width,
      final int height,
      final float[] luminance,
      final int[] rgb) {
    this.width = width;
    this.height = height;
    this.luminance = luminance;
    this.rgb = rgb;
  }

  public static MagicWandSampleGrid from(final BufferedImage image) {
    requireNonNull(image, "image");
    final int width = image.getWidth();
    final int height = image.getHeight();
    final int totalPixels = width * height;
    final int[] rgb = new int[totalPixels];
    image.getRGB(0, 0, width, height, rgb, 0, width);
    final float[] luminance = new float[totalPixels];
    for (int i = 0; i < totalPixels; i++) {
      final int pixel = rgb[i] & 0xFFFFFF;
      rgb[i] = pixel;
      final int red = (pixel >> 16) & 0xFF;
      final int green = (pixel >> 8) & 0xFF;
      final int blue = pixel & 0xFF;
      luminance[i] = (0.299f * red + 0.587f * green + 0.114f * blue) / 255.0f;
    }
    return new MagicWandSampleGrid(width, height, luminance, rgb);
  }

  private static int index(final int width, final int x, final int y) {
    return y * width + x;
  }

  public int width() {
    return this.width;
  }

  public int height() {
    return this.height;
  }

  public float luminanceAt(final int x, final int y) {
    return this.luminance[index(this.width, x, y)];
  }

  public int rgbAt(final int x, final int y) {
    return this.rgb[index(this.width, x, y)];
  }
}
