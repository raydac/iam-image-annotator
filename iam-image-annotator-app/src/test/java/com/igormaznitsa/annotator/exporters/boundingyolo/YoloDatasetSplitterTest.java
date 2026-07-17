package com.igormaznitsa.annotator.exporters.boundingyolo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class YoloDatasetSplitterTest {

  @Test
  void keepsValidationSetAtTwentyPercentWhenClustersFit() {
    final List<YoloImageSample> samples = IntStream.range(0, 10)
        .mapToObj(i -> this.sample("image-" + i + ".png", this.distinctHash(i), i % 2))
        .toList();

    final YoloDatasetSplit split = new YoloDatasetSplitter().split(samples);

    assertEquals(8, split.train().size());
    assertEquals(2, split.validation().size());
  }

  @Test
  void keepsAllSingletonClassImagesInTrainRatherThanStealingForValidation() {
    final List<YoloImageSample> samples = IntStream.range(0, 10)
        .mapToObj(i -> this.sample("unique-" + i + ".png", this.distinctHash(i), i))
        .toList();

    final YoloDatasetSplit split = new YoloDatasetSplitter().split(samples);

    assertEquals(10, split.train().size());
    assertEquals(0, split.validation().size());
  }

  @Test
  void keepsVisuallySimilarSamplesInSameSplit() {
    final YoloImageSample nearDuplicateA = this.sample("near-a.png", 0x00AA_AAAA_AAAA_AAAAL, 0);
    final YoloImageSample nearDuplicateB = this.sample("near-b.png", 0x00AA_AAAA_AAAA_AAAAL, 0);
    final YoloDatasetSplit split = new YoloDatasetSplitter().split(List.of(
        nearDuplicateA,
        nearDuplicateB,
        this.sample("other-a.png", 0x0055_5555_5555_5555L, 1),
        this.sample("other-b.png", 0x0000_0000_0000_0000L, 1)));

    assertEquals(
        this.splitName(split, nearDuplicateA),
        this.splitName(split, nearDuplicateB));
  }

  @Test
  void keepsSingletonRareClassInTrain() {
    final List<YoloImageSample> samples = new ArrayList<>();
    for (int i = 0; i < 9; i++) {
      samples.add(this.sample("common-" + i + ".png", this.distinctHash(i), 0));
    }
    final YoloImageSample rare = this.sample("rare.png", this.distinctHash(100), 99);
    samples.add(rare);

    final YoloDatasetSplit split = new YoloDatasetSplitter().split(samples);

    assertEquals("train", this.splitName(split, rare));
    assertEquals(8, split.train().size());
    assertEquals(2, split.validation().size());
  }

  @Test
  void doesNotDumpMajorityOfRareClassIntoValidation() {
    final List<YoloImageSample> samples = new ArrayList<>();
    for (int i = 0; i < 7; i++) {
      samples.add(this.sample("common-" + i + ".png", this.distinctHash(i), 0));
    }
    for (int i = 0; i < 3; i++) {
      samples.add(this.sample("rare-" + i + ".png", this.distinctHash(50 + i), 99));
    }

    final YoloDatasetSplit split = new YoloDatasetSplitter().split(samples);
    final long rareInTrain = this.classOccurrences(split.train(), 99);
    final long rareInValidation = this.classOccurrences(split.validation(), 99);

    assertEquals(2, rareInTrain);
    assertEquals(1, rareInValidation);
    assertTrue(split.validation().size() <= 2);
  }

  @Test
  void balancesFrequentClassAcrossSplitsNearTargetRatio() {
    final List<YoloImageSample> samples = IntStream.range(0, 20)
        .mapToObj(i -> this.sample("img-" + i + ".png", this.distinctHash(i), i % 2))
        .toList();

    final YoloDatasetSplit split = new YoloDatasetSplitter().split(samples);
    final Map<Integer, Long> trainCounts = this.classHistogram(split.train());
    final Map<Integer, Long> validationCounts = this.classHistogram(split.validation());

    assertEquals(16, split.train().size());
    assertEquals(4, split.validation().size());
    assertEquals(8L, trainCounts.get(0));
    assertEquals(8L, trainCounts.get(1));
    assertEquals(2L, validationCounts.get(0));
    assertEquals(2L, validationCounts.get(1));
  }

  @Test
  void neverLeavesAClassOnlyInValidationWhenTrainCanHoldIt() {
    final List<YoloImageSample> samples = new ArrayList<>();
    for (int i = 0; i < 8; i++) {
      samples.add(this.sample("common-" + i + ".png", this.distinctHash(i), 0));
    }
    samples.add(this.sample("only-rare.png", this.distinctHash(200), 77));

    final YoloDatasetSplit split = new YoloDatasetSplitter().split(samples);
    final Set<Integer> trainClasses = split.train().stream()
        .flatMap(sample -> sample.classesPresent().stream())
        .collect(Collectors.toSet());

    assertTrue(trainClasses.contains(77));
  }

  @Test
  void balancesSmallAndLargeObjectsOfSameClassAcrossSplits() {
    final List<YoloImageSample> samples = new ArrayList<>();
    for (int i = 0; i < 10; i++) {
      samples.add(this.sample(
          "small-" + i + ".png",
          this.distinctHash(i),
          0,
          this.smallBounds()));
    }
    for (int i = 0; i < 10; i++) {
      samples.add(this.sample(
          "large-" + i + ".png",
          this.distinctHash(100 + i),
          0,
          this.largeBounds()));
    }

    final YoloDatasetSplit split = new YoloDatasetSplitter().split(samples);
    final Map<BoundingBoxSize, Long> trainSizes = this.sizeHistogram(split.train(), 0);
    final Map<BoundingBoxSize, Long> validationSizes = this.sizeHistogram(split.validation(), 0);

    assertEquals(16, split.train().size());
    assertEquals(4, split.validation().size());
    assertEquals(8L, trainSizes.get(BoundingBoxSize.SMALL));
    assertEquals(8L, trainSizes.get(BoundingBoxSize.LARGE));
    assertEquals(2L, validationSizes.get(BoundingBoxSize.SMALL));
    assertEquals(2L, validationSizes.get(BoundingBoxSize.LARGE));
  }

  @Test
  void doesNotPutAllLargeObjectsInValidationWhenTrainHasOnlySmall() {
    final List<YoloImageSample> samples = new ArrayList<>();
    for (int i = 0; i < 8; i++) {
      samples.add(this.sample(
          "small-" + i + ".png",
          this.distinctHash(i),
          0,
          this.smallBounds()));
    }
    for (int i = 0; i < 2; i++) {
      samples.add(this.sample(
          "large-" + i + ".png",
          this.distinctHash(50 + i),
          0,
          this.largeBounds()));
    }

    final YoloDatasetSplit split = new YoloDatasetSplitter().split(samples);
    final Map<BoundingBoxSize, Long> trainSizes = this.sizeHistogram(split.train(), 0);
    final Map<BoundingBoxSize, Long> validationSizes = this.sizeHistogram(split.validation(), 0);

    assertTrue(trainSizes.getOrDefault(BoundingBoxSize.LARGE, 0L) >= 1L);
    assertTrue(validationSizes.getOrDefault(BoundingBoxSize.LARGE, 0L) <= 1L);
    assertTrue(trainSizes.getOrDefault(BoundingBoxSize.SMALL, 0L) >= 1L);
  }

  private long classOccurrences(final List<YoloImageSample> samples, final int classId) {
    return samples.stream().filter(sample -> sample.classesPresent().contains(classId)).count();
  }

  private Map<Integer, Long> classHistogram(final List<YoloImageSample> samples) {
    final Map<Integer, Long> counts = new HashMap<>();
    for (final YoloImageSample sample : samples) {
      for (final Integer classId : sample.classesPresent()) {
        counts.merge(classId, 1L, Long::sum);
      }
    }
    return counts;
  }

  private Map<BoundingBoxSize, Long> sizeHistogram(final List<YoloImageSample> samples,
                                                   final int classId) {
    final Map<BoundingBoxSize, Long> counts = new EnumMap<>(BoundingBoxSize.class);
    for (final YoloImageSample sample : samples) {
      sample.labels().stream()
          .filter(label -> label.classId() == classId)
          .forEach(label -> counts.merge(label.size(), 1L, Long::sum));
    }
    return counts;
  }

  private String splitName(final YoloDatasetSplit split, final YoloImageSample sample) {
    final Set<Path> trainPaths = split.train().stream()
        .map(YoloImageSample::imagePath)
        .collect(Collectors.toSet());
    return trainPaths.contains(sample.imagePath()) ? "train" : "validation";
  }

  private long distinctHash(final int seed) {
    return Long.rotateLeft(0x9E37_79B9_7F4A_7C15L * (seed + 1L), seed % 63);
  }

  private YoloBoundingBox.Bounds smallBounds() {
    return new YoloBoundingBox.Bounds(0.10d, 0.10d, 0.15d, 0.15d);
  }

  private YoloBoundingBox.Bounds largeBounds() {
    return new YoloBoundingBox.Bounds(0.20d, 0.20d, 0.60d, 0.60d);
  }

  private YoloImageSample sample(final String fileName, final long pHash, final int classId) {
    return this.sample(fileName, pHash, classId, this.largeBounds());
  }

  private YoloImageSample sample(final String fileName,
                                 final long pHash,
                                 final int classId,
                                 final YoloBoundingBox.Bounds bounds) {
    return new YoloImageSample(
        Path.of(fileName),
        new BufferedImage(4, 4, BufferedImage.TYPE_INT_RGB),
        pHash,
        List.of(YoloObjectLabel.of(
            "class-" + classId,
            classId,
            classId + " 0.400000 0.400000 0.400000 0.400000",
            bounds)));
  }
}
