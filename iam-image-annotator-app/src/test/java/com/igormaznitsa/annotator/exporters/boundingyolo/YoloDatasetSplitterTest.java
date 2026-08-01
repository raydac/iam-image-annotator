package com.igormaznitsa.annotator.exporters.boundingyolo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.ArrayList;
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
        .mapToObj(i -> this.sample(
            "image-" + i + ".png",
            this.distinctHash(i),
            i % 2,
            this.relatedHash(i % 2 == 0 ? 0x1111_1111_1111_1111L : 0x2222_2222_2222_2222L, i)))
        .toList();

    final YoloDatasetSplit split = new YoloDatasetSplitter().split(samples);

    assertEquals(8, split.train().size());
    assertEquals(2, split.validation().size());
  }

  @Test
  void keepsAllSingletonClassImagesInTrainRatherThanStealingForValidation() {
    final List<YoloImageSample> samples = IntStream.range(0, 10)
        .mapToObj(i -> this.sample(
            "unique-" + i + ".png",
            this.distinctHash(i),
            i,
            this.distinctHash(2000 + i)))
        .toList();

    final YoloDatasetSplit split = new YoloDatasetSplitter().split(samples);

    assertEquals(10, split.train().size());
    assertEquals(0, split.validation().size());
  }

  @Test
  void keepsVisuallySimilarSamplesInSameSplit() {
    final YoloImageSample nearDuplicateA = this.sample(
        "near-a.png",
        0x00AA_AAAA_AAAA_AAAAL,
        0,
        this.distinctHash(10));
    final YoloImageSample nearDuplicateB = this.sample(
        "near-b.png",
        0x00AA_AAAA_AAAA_AAAAL,
        0,
        this.distinctHash(11));
    final YoloDatasetSplit split = new YoloDatasetSplitter().split(List.of(
        nearDuplicateA,
        nearDuplicateB,
        this.sample("other-a.png", 0x0055_5555_5555_5555L, 1, this.distinctHash(12)),
        this.sample("other-b.png", 0x0000_0000_0000_0000L, 1, this.distinctHash(13))));

    assertEquals(
        this.splitName(split, nearDuplicateA),
        this.splitName(split, nearDuplicateB));
  }

  @Test
  void keepsImagesWithNearExactClassCropsInSameSplitEvenWhenWholeImagesDiffer() {
    final long sharedCrop = 0x0123_4567_89AB_CDEFL;
    final YoloImageSample left = this.sample(
        "crop-a.png",
        this.distinctHash(1),
        0,
        sharedCrop);
    final YoloImageSample right = this.sample(
        "crop-b.png",
        this.distinctHash(99),
        0,
        sharedCrop);

    final YoloDatasetSplit split = new YoloDatasetSplitter().split(List.of(
        left,
        right,
        this.sample("other-1.png", this.distinctHash(2), 1, this.distinctHash(20)),
        this.sample("other-2.png", this.distinctHash(3), 1, this.distinctHash(21)),
        this.sample("other-3.png", this.distinctHash(4), 1, this.distinctHash(22)),
        this.sample("other-4.png", this.distinctHash(5), 1, this.distinctHash(23)),
        this.sample("other-5.png", this.distinctHash(6), 1, this.distinctHash(24)),
        this.sample("other-6.png", this.distinctHash(7), 1, this.distinctHash(25)),
        this.sample("other-7.png", this.distinctHash(8), 1, this.distinctHash(26)),
        this.sample("other-8.png", this.distinctHash(9), 1, this.distinctHash(27))));

    assertEquals(this.splitName(split, left), this.splitName(split, right));
  }

  @Test
  void keepsSingletonRareClassInTrain() {
    final List<YoloImageSample> samples = new ArrayList<>();
    for (int i = 0; i < 9; i++) {
      samples.add(this.sample(
          "common-" + i + ".png",
          this.distinctHash(i),
          0,
          this.relatedHash(0x5555_5555_5555_5555L, i)));
    }
    final YoloImageSample rare = this.sample(
        "rare.png",
        this.distinctHash(100),
        99,
        this.distinctHash(400));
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
      samples.add(this.sample(
          "common-" + i + ".png",
          this.distinctHash(i),
          0,
          this.relatedHash(0x6666_6666_6666_6666L, i)));
    }
    for (int i = 0; i < 3; i++) {
      samples.add(this.sample(
          "rare-" + i + ".png",
          this.distinctHash(50 + i),
          99,
          this.relatedHash(0x7777_7777_7777_7777L, i)));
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
        .mapToObj(i -> this.sample(
            "img-" + i + ".png",
            this.distinctHash(i),
            i % 2,
            this.relatedHash(i % 2 == 0 ? 0x1111_1111_1111_1111L : 0x2222_2222_2222_2222L, i)))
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
      samples.add(this.sample(
          "common-" + i + ".png",
          this.distinctHash(i),
          0,
          this.relatedHash(0x8888_8888_8888_8888L, i)));
    }
    samples.add(this.sample(
        "only-rare.png",
        this.distinctHash(200),
        77,
        this.distinctHash(900)));

    final YoloDatasetSplit split = new YoloDatasetSplitter().split(samples);
    final Set<Integer> trainClasses = split.train().stream()
        .flatMap(sample -> sample.classesPresent().stream())
        .collect(Collectors.toSet());

    assertTrue(trainClasses.contains(77));
  }

  @Test
  void balancesDistinctClassVariantsAcrossSplitsNearTargetRatio() {
    final List<YoloImageSample> samples = new ArrayList<>();
    for (int i = 0; i < 10; i++) {
      samples.add(this.sample(
          "variant-a-" + i + ".png",
          this.distinctHash(i),
          0,
          this.relatedHash(0x1111_1111_1111_1111L, i)));
    }
    for (int i = 0; i < 10; i++) {
      samples.add(this.sample(
          "variant-b-" + i + ".png",
          this.distinctHash(100 + i),
          0,
          this.relatedHash(0x2222_2222_2222_2222L, i)));
    }

    final YoloDatasetSplit split = new YoloDatasetSplitter().split(samples);
    final long variantATrain = this.variantFamilyOccurrences(split.train(), 0x1111_1111_1111_1111L);
    final long variantBTrain = this.variantFamilyOccurrences(split.train(), 0x2222_2222_2222_2222L);
    final long variantAVal =
        this.variantFamilyOccurrences(split.validation(), 0x1111_1111_1111_1111L);
    final long variantBVal =
        this.variantFamilyOccurrences(split.validation(), 0x2222_2222_2222_2222L);

    assertEquals(16, split.train().size());
    assertEquals(4, split.validation().size());
    assertEquals(8L, variantATrain);
    assertEquals(8L, variantBTrain);
    assertEquals(2L, variantAVal);
    assertEquals(2L, variantBVal);
  }

  @Test
  void doesNotPutUniqueClassVariantOnlyInValidation() {
    final List<YoloImageSample> samples = new ArrayList<>();
    for (int i = 0; i < 8; i++) {
      samples.add(this.sample(
          "common-" + i + ".png",
          this.distinctHash(i),
          0,
          this.relatedHash(0x3333_3333_3333_3333L, i)));
    }
    final YoloImageSample uniqueVariant = this.sample(
        "unique-variant.png",
        this.distinctHash(50),
        0,
        this.relatedHash(0x4444_4444_4444_4444L, 0));
    samples.add(uniqueVariant);
    samples.add(this.sample(
        "unique-variant-peer.png",
        this.distinctHash(51),
        0,
        this.relatedHash(0x4444_4444_4444_4444L, 1)));

    final YoloDatasetSplit split = new YoloDatasetSplitter().split(samples);

    assertEquals("train", this.splitName(split, uniqueVariant));
    assertTrue(this.variantFamilyOccurrences(split.train(), 0x4444_4444_4444_4444L) >= 1L);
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

  private long variantFamilyOccurrences(final List<YoloImageSample> samples, final long baseCrop) {
    return samples.stream()
        .flatMap(sample -> sample.labels().stream())
        .filter(label -> this.hashSimilarity(label.cropHash(), baseCrop) >= 0.86d)
        .count();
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

  private long relatedHash(final long base, final int salt) {
    long hash = base;
    for (int bit = 0; bit < 5; bit++) {
      hash ^= 1L << ((salt * 2 + bit) % 40 + 8);
    }
    return hash;
  }

  private double hashSimilarity(final long left, final long right) {
    return 1.0d - Long.bitCount(left ^ right) / 63.0d;
  }

  private YoloBoundingBox.Bounds largeBounds() {
    return new YoloBoundingBox.Bounds(0.20d, 0.20d, 0.60d, 0.60d);
  }

  private YoloImageSample sample(
      final String fileName,
      final long pHash,
      final int classId,
      final long cropHash) {
    return new YoloImageSample(
        Path.of(fileName),
        new BufferedImage(4, 4, BufferedImage.TYPE_INT_RGB),
        pHash,
        List.of(YoloObjectLabel.of(
            "class-" + classId,
            classId,
            classId + " 0.400000 0.400000 0.400000 0.400000",
            this.largeBounds(),
            cropHash)));
  }
}
