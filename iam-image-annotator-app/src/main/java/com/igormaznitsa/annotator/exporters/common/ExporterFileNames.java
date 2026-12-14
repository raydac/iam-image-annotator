package com.igormaznitsa.annotator.exporters.common;

import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;

public final class ExporterFileNames {

  private ExporterFileNames() {
  }

  public static String replaceExtension(final Path imagePath, final String extension) {
    final String fileName = imagePath.getFileName().toString();
    final int dot = fileName.lastIndexOf('.');
    return dot > 0 ? fileName.substring(0, dot) + extension : fileName + extension;
  }

  public static String uniqueFileName(
      final String fileName,
      final Map<String, Integer> fileNameCounts) {
    final String normalizedBase = fileName.toLowerCase(Locale.ROOT);
    if (!fileNameCounts.containsKey(normalizedBase)) {
      fileNameCounts.put(normalizedBase, 1);
      return fileName;
    }

    final int dot = fileName.lastIndexOf('.');
    final String stem = dot > 0 ? fileName.substring(0, dot) : fileName;
    final String ext = dot > 0 ? fileName.substring(dot) : "";
    int suffix = fileNameCounts.get(normalizedBase) + 1;
    while (true) {
      final String candidate = stem + '_' + suffix + ext;
      final String normalizedCandidate = candidate.toLowerCase(Locale.ROOT);
      if (!fileNameCounts.containsKey(normalizedCandidate)) {
        fileNameCounts.put(normalizedBase, suffix);
        fileNameCounts.put(normalizedCandidate, 1);
        return candidate;
      }
      suffix++;
    }
  }
}
