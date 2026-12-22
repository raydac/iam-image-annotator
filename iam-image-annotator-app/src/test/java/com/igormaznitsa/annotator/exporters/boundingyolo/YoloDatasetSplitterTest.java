package com.igormaznitsa.annotator.exporters.boundingyolo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.ArrayList;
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
  void fillsValidationWhenOnlyThreeOfTwentyFiveCropsLookAlike() {
    final List<YoloImageSample> samples = IntStream.range(0, 25)
        .mapToObj(i -> this.sample("scene-" + i + ".png", this.distinctHash(i), 0,
            i < 3 ? this.relatedHash(0x1111_1111_1111_1111L, i) : this.distinctHash(2000 + i)))
        .toList();

    final YoloDatasetSplit split = new YoloDatasetSplitter().split(samples);

    assertEquals(5, split.validation().size());
    assertEquals(20, split.train().size());
    assertEquals(split, new YoloDatasetSplitter().split(samples.reversed()));
  }

  @Test
  void balancesClassesEvenWhenUnrelatedScenesShareOneIdenticalCrop() {
    final YoloObjectLabel shared = YoloObjectLabel.of(
        "shared", 0, "0 0.4 0.4 0.4 0.4", this.largeBounds(), 0x0123_4567_89AB_CDEFL);
    final List<YoloImageSample> samples = IntStream.range(0, 30)
        .mapToObj(i -> {
          final YoloImageSample scene = this.sample("scene-" + i + ".png", this.distinctHash(i),
              1 + i % 3, this.distinctHash(1000 + i));
          return scene.withLabels(List.of(shared, scene.labels().getFirst()));
        })
        .toList();

    final YoloDatasetSplit split = new YoloDatasetSplitter().split(samples);

    assertEquals(24, split.train().size());
    assertEquals(Map.of(0, 6L, 1, 2L, 2, 2L, 3, 2L), this.classHistogram(split.validation()));
    assertEquals(split, new YoloDatasetSplitter().split(samples.reversed()));
  }

  @Test
  void doesNotLimitValidationToSparseScenesWhenAllCropsAreDistinct() {
    final List<YoloImageSample> samples = IntStream.range(0, 20)
        .mapToObj(i -> this.sceneWithDistinctObjects(i, i < 10 ? 1 : 5))
        .toList();

    final YoloDatasetSplit split = new YoloDatasetSplitter().split(samples);

    assertEquals(4, split.validation().size());
    assertEquals(12, split.validation().stream().mapToInt(image -> image.labels().size()).sum());
  }

  @Test
  void representsBothClassesEvenIfCropGroupingCouldFillValidationWithJustOne() {
    final List<YoloImageSample> samples = IntStream.range(0, 20)
        .mapToObj(i -> this.sample("scene-" + i + ".png", this.distinctHash(i), i % 2,
            i % 2 == 0 ? 0L : this.distinctHash(1000 + i)))
        .toList();

    final YoloDatasetSplit split = new YoloDatasetSplitter().split(samples);

    assertEquals(Map.of(0, 2L, 1, 2L), this.classHistogram(split.validation()));
  }

  @Test
  void keepsNearDuplicateFramesTogetherEvenWhenTheirClassesDiffer() {
    final List<YoloImageSample> samples = new ArrayList<>();
    for (int i = 0; i < 10; i++) {
      samples.add(this.sample("common-" + i + ".png", this.distinctHash(i), 0,
          this.relatedHash(0x1111_1111_1111_1111L, i)));
      samples.add(this.sample("rare-" + i + ".png", this.distinctHash(i) ^ 3L, i + 1,
          this.distinctHash(1000 + i)));
    }

    final YoloDatasetSplit split = new YoloDatasetSplitter().split(samples);

    assertEquals(20, split.train().size());
    assertTrue(split.validation().isEmpty());
  }

  @Test
  void fitsAnIntactTwoFrameGroupInsteadOfGettingStuckAfterOneImage() {
    final YoloDatasetSplit split = new YoloDatasetSplitter().split(this.frameGroups(1, 2, 3, 4));

    assertEquals(8, split.train().size());
    assertEquals(2, split.validation().size());
    assertTrue(
        split.validation().stream().allMatch(image -> image.pHash() == this.distinctHash(1)));
  }

  @Test
  void triesFittingWholeCropGroupsBeforeSeparatingMatchingCrops() {
    final List<YoloImageSample> samples = IntStream.range(0, 4)
        .boxed()
        .flatMap(group -> IntStream.rangeClosed(0, group)
            .mapToObj(i -> this.sample("scene-" + group + "-" + i + ".png",
                this.distinctHash(10 * group + i), 0, this.distinctHash(100 + group))))
        .toList();

    final YoloDatasetSplit split = new YoloDatasetSplitter().split(samples);

    assertEquals(2, split.validation().size());
    assertEquals(2, split.summary().validationGroupCount());
    assertTrue(split.validation().stream()
        .allMatch(image -> image.labels().getFirst().cropHash() == this.distinctHash(101)));
  }

  @Test
  void prefersAnIndependentHoldoutOverAnEmptyValidationFolderForTwoUnequalGroups() {
    final YoloDatasetSplit split = new YoloDatasetSplitter().split(this.frameGroups(3, 4));

    assertEquals(4, split.train().size());
    assertEquals(3, split.validation().size());
    assertEquals(1, split.summary().validationGroupCount());
    assertTrue(split.summary().description().contains("one near-duplicate group"));
  }

  @Test
  void takesTheNearestIntactGroupWhenEveryGroupIsLargerThanTheTarget() {
    final YoloDatasetSplit split = new YoloDatasetSplitter().split(this.frameGroups(3, 3, 3, 3));

    assertEquals(9, split.train().size());
    assertEquals(3, split.validation().size());
    assertEquals(1L, split.validation().stream().map(YoloImageSample::pHash).distinct().count());
  }

  @Test
  void keepsRepeatedCropsTogetherWhenThatStillGivesARepresentativeHoldout() {
    final List<YoloImageSample> samples = IntStream.range(0, 20)
        .mapToObj(i -> this.sample("image-" + i + ".png", this.distinctHash(i), 0,
            this.distinctHash(1000 + i / 2) ^ (i % 2)))
        .toList();

    final YoloDatasetSplit split = new YoloDatasetSplitter().split(samples);

    assertEquals(4, split.validation().size());
    for (int i = 0; i < samples.size(); i += 2) {
      assertEquals(this.splitName(split, samples.get(i)),
          this.splitName(split, samples.get(i + 1)));
    }
  }

  @Test
  void doesNotCountRepeatedObjectsAsIndependentTrainingImages() {
    final List<YoloImageSample> samples = new ArrayList<>();
    samples.add(this.multiObjectSample("dense.png", this.distinctHash(0), 0, 20,
        this.distinctHash(100), this.largeBounds()));
    samples.add(this.sample("sparse.png", this.distinctHash(1), 0, this.distinctHash(101)));
    for (int i = 2; i < 10; i++) {
      samples.add(this.sample("rare-" + i + ".png", this.distinctHash(i), i,
          this.distinctHash(100 + i)));
    }

    assertTrue(new YoloDatasetSplitter().split(samples).validation().isEmpty());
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

  @Test
  void keepsRichMultiObjectImagesInTrainAndSendsSimplerImagesToValidation() {
    final List<YoloImageSample> samples = new ArrayList<>();
    for (int i = 0; i < 8; i++) {
      samples.add(this.multiObjectSample(
          "simple-" + i + ".png",
          this.distinctHash(i),
          0,
          2,
          this.relatedHash(0x1111_1111_1111_1111L, i),
          this.largeBounds()));
    }
    final YoloImageSample richA = this.multiObjectSample(
        "rich-a.png",
        this.distinctHash(100),
        0,
        5,
        this.relatedHash(0x1111_1111_1111_1111L, 8),
        this.largeBounds());
    final YoloImageSample richB = this.multiObjectSample(
        "rich-b.png",
        this.distinctHash(101),
        0,
        5,
        this.relatedHash(0x1111_1111_1111_1111L, 9),
        this.largeBounds());
    samples.add(richA);
    samples.add(richB);

    final YoloDatasetSplit split = new YoloDatasetSplitter().split(samples);

    assertEquals("train", this.splitName(split, richA));
    assertEquals("train", this.splitName(split, richB));
    assertEquals(8, split.train().size());
    assertEquals(2, split.validation().size());
  }

  @Test
  void keepsMultiClassCoOccurrenceImageInTrainOverSingleClassImages() {
    final List<YoloImageSample> samples = new ArrayList<>();
    final List<YoloObjectLabel> richLabels = new ArrayList<>();
    for (int i = 0; i < 10; i++) {
      richLabels.add(YoloObjectLabel.of(
          "common",
          0,
          "0 0.4 0.4 0.4 0.4",
          this.largeBounds(),
          this.relatedHash(0x1111_1111_1111_1111L, 7)));
    }
    richLabels.add(YoloObjectLabel.of(
        "rare",
        99,
        "99 0.4 0.4 0.4 0.4",
        this.largeBounds(),
        this.relatedHash(0x2222_2222_2222_2222L, 0)));
    final YoloImageSample richMultiClass = new YoloImageSample(
        Path.of("z-rich-multi.png"),
        new BufferedImage(4, 4, BufferedImage.TYPE_INT_RGB),
        this.distinctHash(500),
        richLabels);
    samples.add(richMultiClass);
    for (int i = 0; i < 2; i++) {
      samples.add(this.sample(
          "a-rare-" + i + ".png",
          this.distinctHash(600 + i),
          99,
          this.relatedHash(0x2222_2222_2222_2222L, i + 1)));
    }
    for (int i = 0; i < 7; i++) {
      samples.add(this.sample(
          "common-" + i + ".png",
          this.distinctHash(700 + i),
          0,
          this.relatedHash(0x1111_1111_1111_1111L, i)));
    }

    final YoloDatasetSplit split = new YoloDatasetSplitter().split(samples);

    assertEquals("train", this.splitName(split, richMultiClass));
    assertEquals(8, split.train().size());
    assertEquals(2, split.validation().size());
  }

  @Test
  void topUpValidationDoesNotStealRareTwoImageClassWhenAbundantClassExists() {
    final List<YoloImageSample> samples = new ArrayList<>();
    final YoloImageSample rare1 = this.sample(
        "a_rare_1.png",
        this.distinctHash(1),
        99,
        this.relatedHash(0x4444_4444_4444_4444L, 0));
    final YoloImageSample rare2 = this.sample(
        "a_rare_2.png",
        this.distinctHash(2),
        99,
        this.relatedHash(0x4444_4444_4444_4444L, 1));
    samples.add(rare1);
    samples.add(rare2);
    for (int i = 0; i < 8; i++) {
      samples.add(this.sample(
          "z_common_" + i + ".png",
          this.distinctHash(100 + i),
          0,
          this.relatedHash(0x1111_1111_1111_1111L, i)));
    }

    final YoloDatasetSplit split = new YoloDatasetSplitter().split(samples);

    assertEquals("train", this.splitName(split, rare1));
    assertEquals("train", this.splitName(split, rare2));
    assertEquals(8, split.train().size());
    assertEquals(2, split.validation().size());
  }

  @Test
  void keepsBothImagesOfRarePairInTrainRatherThanCuttingInHalfForValidation() {
    final List<YoloImageSample> samples = new ArrayList<>();
    final YoloImageSample pairA = this.sample(
        "pair-a.png",
        this.distinctHash(1),
        0,
        this.relatedHash(0x1111_1111_1111_1111L, 0));
    final YoloImageSample pairB = this.sample(
        "pair-b.png",
        this.distinctHash(2),
        0,
        this.relatedHash(0x1111_1111_1111_1111L, 1));
    samples.add(pairA);
    samples.add(pairB);
    for (int i = 0; i < 8; i++) {
      samples.add(this.sample(
          "singleton-" + i + ".png",
          this.distinctHash(50 + i),
          i + 1,
          this.distinctHash(500 + i)));
    }

    final YoloDatasetSplit split = new YoloDatasetSplitter().split(samples);

    assertEquals("train", this.splitName(split, pairA));
    assertEquals("train", this.splitName(split, pairB));
    assertEquals(10, split.train().size());
    assertEquals(0, split.validation().size());
  }

  @Test
  void keepsUniqueSmallObjectScaleAndUniqueZoneImagesInTrain() {
    final List<YoloImageSample> samples = new ArrayList<>();
    for (int i = 0; i < 8; i++) {
      samples.add(this.sampleWithBounds(
          "center-large-" + i + ".png",
          this.distinctHash(i),
          0,
          this.relatedHash(0x1111_1111_1111_1111L, i),
          this.largeBounds()));
    }
    final YoloImageSample uniqueSmall = this.sampleWithBounds(
        "z-unique-small.png",
        this.distinctHash(90),
        0,
        this.relatedHash(0x1111_1111_1111_1111L, 8),
        new YoloBoundingBox.Bounds(0.45d, 0.45d, 0.50d, 0.50d));
    final YoloImageSample uniqueTopLeft = this.sampleWithBounds(
        "z-unique-zone.png",
        this.distinctHash(91),
        0,
        this.relatedHash(0x1111_1111_1111_1111L, 9),
        new YoloBoundingBox.Bounds(0.01d, 0.01d, 0.30d, 0.30d));
    samples.add(uniqueSmall);
    samples.add(uniqueTopLeft);

    final YoloDatasetSplit split = new YoloDatasetSplitter().split(samples);

    assertEquals("train", this.splitName(split, uniqueSmall));
    assertEquals("train", this.splitName(split, uniqueTopLeft));
    assertEquals(8, split.train().size());
    assertEquals(2, split.validation().size());
  }

  private List<YoloImageSample> frameGroups(final int... sizes) {
    return IntStream.range(0, sizes.length)
        .boxed()
        .flatMap(group -> IntStream.range(0, sizes[group])
            .mapToObj(i -> this.sample("group-" + group + "-" + i + ".png",
                this.distinctHash(group), 0, this.distinctHash(1000 + 10 * group + i))))
        .toList();
  }

  private YoloImageSample sceneWithDistinctObjects(final int scene, final int count) {
    return new YoloImageSample(Path.of("scene-" + scene + ".png"),
        new BufferedImage(4, 4, BufferedImage.TYPE_INT_RGB), this.distinctHash(scene),
        IntStream.range(0, count)
            .mapToObj(i -> YoloObjectLabel.of("item", 0, "0 0.4 0.4 0.4 0.4",
                this.largeBounds(), this.distinctHash(1000 + 5 * scene + i)))
            .toList());
  }

  private YoloImageSample multiObjectSample(
      final String fileName,
      final long pHash,
      final int classId,
      final int count,
      final long cropHash,
      final YoloBoundingBox.Bounds bounds) {
    final List<YoloObjectLabel> labels = IntStream.range(0, count)
        .mapToObj(i -> YoloObjectLabel.of(
            "class-" + classId,
            classId,
            classId + " 0.400000 0.400000 0.400000 0.400000",
            bounds,
            cropHash))
        .toList();
    return new YoloImageSample(
        Path.of(fileName),
        new BufferedImage(4, 4, BufferedImage.TYPE_INT_RGB),
        pHash,
        labels);
  }

  private YoloImageSample sampleWithBounds(
      final String fileName,
      final long pHash,
      final int classId,
      final long cropHash,
      final YoloBoundingBox.Bounds bounds) {
    return this.multiObjectSample(fileName, pHash, classId, 1, cropHash, bounds);
  }

  private long classOccurrences(final List<YoloImageSample> samples, final int classId) {
    return samples.stream().filter(sample -> sample.classesPresent().contains(classId)).count();
  }

  private Map<Integer, Long> classHistogram(final List<YoloImageSample> samples) {
    return samples.stream()
        .flatMap(sample -> sample.classesPresent().stream())
        .collect(Collectors.toMap(id -> id, ignored -> 1L, Long::sum));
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
