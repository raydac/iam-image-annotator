package com.igormaznitsa.annotator.exporters.svg;

import static java.util.Objects.requireNonNull;

import java.nio.file.Path;

public final class SvgExportTarget {

  private static final String SVG_EXTENSION = ".svg";

  private SvgExportTarget() {
  }

  public static Path resolve(final Path selected) {
    requireNonNull(selected, "selected");
    final String fileName = selected.getFileName().toString();
    if (hasExtension(fileName)) {
      return selected;
    }
    return selected.resolveSibling(withoutTrailingDots(fileName) + SVG_EXTENSION);
  }

  static boolean hasExtension(final String fileName) {
    requireNonNull(fileName, "fileName");
    final int dot = fileName.lastIndexOf('.');
    return dot > 0 && dot < fileName.length() - 1;
  }

  private static String withoutTrailingDots(final String fileName) {
    int end = fileName.length();
    while (end > 0 && fileName.charAt(end - 1) == '.') {
      end--;
    }
    return end == 0 ? "export" : fileName.substring(0, end);
  }
}
