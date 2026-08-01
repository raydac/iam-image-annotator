package com.igormaznitsa.annotator.exporters.boundingyolo;

import com.igormaznitsa.annotator.exporters.common.ImagePerceptualHash;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

record YoloRawSample(Path imagePath, BufferedImage baseImage, long pHash,
                     List<YoloRawLabel> labels) {

  YoloRawSample {
    labels = List.copyOf(labels);
  }

  YoloImageSample toYoloSample(
      final Map<String, Integer> classIds,
      final ImagePerceptualHash perceptualHash) {
    return new YoloImageSample(
        this.imagePath,
        this.baseImage,
        this.pHash,
        this.labels.stream()
            .map(label -> label.toObjectLabel(
                classIds.get(label.className()),
                perceptualHash.hashCrop(
                    this.baseImage,
                    label.bounds().minX(),
                    label.bounds().minY(),
                    label.bounds().maxX(),
                    label.bounds().maxY())))
            .toList());
  }
}
