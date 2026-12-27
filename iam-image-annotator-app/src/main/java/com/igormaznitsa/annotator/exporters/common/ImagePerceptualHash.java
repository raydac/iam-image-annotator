package com.igormaznitsa.annotator.exporters.common;

import static java.lang.Math.clamp;
import static java.lang.Math.cos;
import static java.lang.Math.floor;
import static java.lang.Math.max;
import static java.lang.Math.min;
import static java.lang.Math.sqrt;

import java.awt.image.BufferedImage;
import java.util.Arrays;

public final class ImagePerceptualHash {

  private static final int SAMPLE_SIZE = 32;
  private static final int HASH_SIZE = 8;
  private static final double INV_SQRT_2 = 1.0d / sqrt(2.0d);
  private static final double[][] COS_TABLE = buildCosTable();

  private static double[][] buildCosTable() {
    final double[][] table = new double[HASH_SIZE][SAMPLE_SIZE];
    for (int k = 0; k < HASH_SIZE; k++) {
      for (int n = 0; n < SAMPLE_SIZE; n++) {
        table[k][n] = cos(((2 * n + 1) * k * Math.PI) / (2.0d * SAMPLE_SIZE));
      }
    }
    return table;
  }

  private static double alpha(final int value) {
    return value == 0 ? INV_SQRT_2 : 1.0d;
  }

  public long hash(final BufferedImage image) {
    final double[][] pixels = this.toGrayscaleSamples(image);
    final double[][] coefficients = this.dct(pixels);
    final double median = this.medianLowFrequencies(coefficients);
    long hash = 0L;

    for (int y = 0; y < HASH_SIZE; y++) {
      for (int x = 0; x < HASH_SIZE; x++) {
        if (x != 0 || y != 0) {
          hash <<= 1;
          if (coefficients[y][x] > median) {
            hash |= 1L;
          }
        }
      }
    }
    return hash;
  }

  public long hashCrop(
      final BufferedImage image,
      final double minX,
      final double minY,
      final double maxX,
      final double maxY) {
    return this.hash(this.crop(image, minX, minY, maxX, maxY));
  }

  public BufferedImage crop(
      final BufferedImage image,
      final double minX,
      final double minY,
      final double maxX,
      final double maxY) {
    final int width = image.getWidth();
    final int height = image.getHeight();
    final int left = clamp((int) floor(minX * width), 0, max(0, width - 1));
    final int top = clamp((int) floor(minY * height), 0, max(0, height - 1));
    final int right = clamp((int) Math.ceil(maxX * width), left + 1, width);
    final int bottom = clamp((int) Math.ceil(maxY * height), top + 1, height);
    return image.getSubimage(left, top, right - left, bottom - top);
  }

  private double[][] toGrayscaleSamples(final BufferedImage image) {
    final int width = image.getWidth();
    final int height = image.getHeight();
    final double[][] samples = new double[SAMPLE_SIZE][SAMPLE_SIZE];
    final int[] rowBuffer = new int[width];

    for (int sy = 0; sy < SAMPLE_SIZE; sy++) {
      final int yStart = clamp(((long) sy * height) / SAMPLE_SIZE, 0, height - 1);
      final int yEnd = min(height, max(yStart + 1, ((sy + 1) * height) / SAMPLE_SIZE));
      final double[] binSum = new double[SAMPLE_SIZE];
      final int[] binCount = new int[SAMPLE_SIZE];

      for (int y = yStart; y < yEnd; y++) {
        image.getRGB(0, y, width, 1, rowBuffer, 0, width);
        for (int sx = 0; sx < SAMPLE_SIZE; sx++) {
          final int xStart = clamp(((long) sx * width) / SAMPLE_SIZE, 0, width - 1);
          final int xEnd = min(width, max(xStart + 1, ((sx + 1) * width) / SAMPLE_SIZE));
          for (int x = xStart; x < xEnd; x++) {
            final int argb = rowBuffer[x];
            final int r = (argb >> 16) & 0xFF;
            final int g = (argb >> 8) & 0xFF;
            final int b = argb & 0xFF;
            binSum[sx] += 0.299d * r + 0.587d * g + 0.114d * b;
            binCount[sx]++;
          }
        }
      }
      for (int sx = 0; sx < SAMPLE_SIZE; sx++) {
        samples[sy][sx] = binCount[sx] > 0 ? binSum[sx] / binCount[sx] : 0.0d;
      }
    }
    return samples;
  }

  private double[][] dct(final double[][] pixels) {
    final double[][] rowDct = new double[SAMPLE_SIZE][HASH_SIZE];
    for (int y = 0; y < SAMPLE_SIZE; y++) {
      final double[] row = pixels[y];
      for (int u = 0; u < HASH_SIZE; u++) {
        final double[] cosU = COS_TABLE[u];
        double sum = 0.0d;
        for (int x = 0; x < SAMPLE_SIZE; x++) {
          sum += row[x] * cosU[x];
        }
        rowDct[y][u] = sum;
      }
    }

    final double[][] result = new double[HASH_SIZE][HASH_SIZE];
    for (int v = 0; v < HASH_SIZE; v++) {
      final double[] cosV = COS_TABLE[v];
      final double alphaV = alpha(v);
      for (int u = 0; u < HASH_SIZE; u++) {
        double sum = 0.0d;
        for (int y = 0; y < SAMPLE_SIZE; y++) {
          sum += rowDct[y][u] * cosV[y];
        }
        result[v][u] = 0.25d * alpha(u) * alphaV * sum;
      }
    }
    return result;
  }

  private double medianLowFrequencies(final double[][] coefficients) {
    final double[] values = new double[HASH_SIZE * HASH_SIZE - 1];
    int index = 0;
    for (int y = 0; y < HASH_SIZE; y++) {
      for (int x = 0; x < HASH_SIZE; x++) {
        if (x != 0 || y != 0) {
          values[index++] = coefficients[y][x];
        }
      }
    }
    Arrays.sort(values);
    return values[values.length / 2];
  }
}
