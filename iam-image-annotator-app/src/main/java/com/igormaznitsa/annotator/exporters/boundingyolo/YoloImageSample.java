package com.igormaznitsa.annotator.exporters.boundingyolo;

import static java.util.stream.Collectors.toCollection;

import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

record YoloImageSample(Path imagePath, BufferedImage baseImage, long pHash,
                       List<YoloObjectLabel> labels) {

  YoloImageSample {
    labels = List.copyOf(labels);
  }

  YoloImageSample withLabels(final List<YoloObjectLabel> labels) {
    return new YoloImageSample(this.imagePath, this.baseImage, this.pHash, labels);
  }

  Set<Integer> classesPresent() {
    return this.labels.stream()
        .map(YoloObjectLabel::classId)
        .collect(toCollection(LinkedHashSet::new));
  }
}
