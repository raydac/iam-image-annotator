package com.igormaznitsa.annotator.exporters.api;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import javax.swing.filechooser.FileFilter;

public interface AnnotatedImagesExporter {

  String title();

  FileFilter fileFilter();

  void exportImages(
      List<Path> imageFiles,
      Path destinationFolder,
      Consumer<ExportProgress> progressConsumer) throws IOException;

  default Optional<SplitSummary> exportWithSummary(
      final List<Path> imageFiles,
      final Path destinationFolder,
      final Consumer<ExportProgress> progressConsumer) throws IOException {
    this.exportImages(imageFiles, destinationFolder, progressConsumer);
    return Optional.empty();
  }

  interface SplitSummary {
    int trainImageCount();

    int validationImageCount();

    int validationGroupCount();

    int validationTarget();

    String description();
  }
}
