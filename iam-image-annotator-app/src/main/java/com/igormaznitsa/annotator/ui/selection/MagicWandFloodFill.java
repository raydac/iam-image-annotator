package com.igormaznitsa.annotator.ui.selection;

import java.util.BitSet;
import java.util.Optional;

public final class MagicWandFloodFill {

  private static final double MAX_COLOR_DISTANCE_SQUARED = 3.0;

  private static final int[] NEIGHBOR_DX = {1, 1, 0, -1, -1, -1, 0, 1};
  private static final int[] NEIGHBOR_DY = {0, 1, 1, 1, 0, -1, -1, -1};

  private MagicWandFloodFill() {
  }

  public static Optional<MagicWandMask> buildMask(
      final MagicWandSampleGrid grid,
      final int seedX,
      final int seedY,
      final MagicWandSettings settings) {
    final int width = grid.width();
    final int height = grid.height();
    if (!MagicWandMask.isInside(width, height, seedX, seedY)) {
      return Optional.empty();
    }
    final int totalPixels = width * height;
    final BitSet pixels = new BitSet(totalPixels);
    final int seedIndex = MagicWandMask.index(width, seedX, seedY);
    pixels.set(seedIndex);
    final int[] queue = new int[totalPixels];
    int head = 0;
    int tail = 0;
    queue[tail++] = seedIndex;

    final float seedLuminance = grid.luminanceAt(seedX, seedY);
    final int seedRgb = grid.rgbAt(seedX, seedY);
    final double tolerance = settings.tolerance();
    final double maxColorDistSquared = tolerance * tolerance * MAX_COLOR_DISTANCE_SQUARED;
    final MagicWandMode mode = settings.mode();

    while (head < tail) {
      final int current = queue[head++];
      final int x = current % width;
      final int y = current / width;
      for (int direction = 0; direction < NEIGHBOR_DX.length; direction++) {
        final int nx = x + NEIGHBOR_DX[direction];
        final int ny = y + NEIGHBOR_DY[direction];
        if (!MagicWandMask.isInside(width, height, nx, ny)) {
          continue;
        }
        final int neighbor = MagicWandMask.index(width, nx, ny);
        if (pixels.get(neighbor)) {
          continue;
        }
        if (!matches(grid, nx, ny, seedLuminance, seedRgb, mode, tolerance, maxColorDistSquared)) {
          continue;
        }
        pixels.set(neighbor);
        queue[tail++] = neighbor;
      }
    }
    return Optional.of(new MagicWandMask(width, height, pixels));
  }

  private static boolean matches(
      final MagicWandSampleGrid grid,
      final int x,
      final int y,
      final float seedLuminance,
      final int seedRgb,
      final MagicWandMode mode,
      final double tolerance,
      final double maxColorDistSquared) {
    return switch (mode) {
      case LUMINANCE -> Math.abs(grid.luminanceAt(x, y) - seedLuminance) <= tolerance;
      case COLOR -> colorDistanceSquared(grid.rgbAt(x, y), seedRgb) <= maxColorDistSquared;
    };
  }

  private static double colorDistanceSquared(final int rgbA, final int rgbB) {
    final double deltaRed = (((rgbA >> 16) & 0xFF) - ((rgbB >> 16) & 0xFF)) / 255.0;
    final double deltaGreen = (((rgbA >> 8) & 0xFF) - ((rgbB >> 8) & 0xFF)) / 255.0;
    final double deltaBlue = ((rgbA & 0xFF) - (rgbB & 0xFF)) / 255.0;
    return deltaRed * deltaRed + deltaGreen * deltaGreen + deltaBlue * deltaBlue;
  }
}
