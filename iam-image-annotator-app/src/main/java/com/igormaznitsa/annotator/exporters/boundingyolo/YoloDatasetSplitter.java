package com.igormaznitsa.annotator.exporters.boundingyolo;

import static java.lang.Math.clamp;
import static java.lang.Math.max;
import static java.lang.Math.round;
import static java.lang.Math.sqrt;
import static java.util.Objects.requireNonNull;

import com.igormaznitsa.annotator.exporters.common.DisjointSet;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

public final class YoloDatasetSplitter {

  private static final double TRAIN_RATIO = 0.80d;
  private static final double VALIDATION_RATIO = 0.20d;
  private static final double SIMILARITY_THRESHOLD = 0.86d;
  private static final double VARIANT_THRESHOLD = 0.86d;
  private static final double CROP_LEAKAGE_THRESHOLD = 0.95d;
  private static final double VISUAL_WEIGHT = 0.40d;
  private static final double CROP_WEIGHT = 0.30d;
  private static final double CLASS_WEIGHT = 0.15d;
  private static final double ZONE_WEIGHT = 0.075d;
  private static final double SIZE_WEIGHT = 0.075d;

  YoloDatasetSplit split(final List<YoloImageSample> samples) {
    if (samples.isEmpty()) {
      return new YoloDatasetSplit(List.of(), List.of());
    }

    final List<YoloImageSample> variantSamples = this.assignClassVariants(samples);
    final List<ClusterStats> clusters = this.buildClusters(variantSamples);
    final DatasetProfile profile = DatasetProfile.of(clusters);
    final SplitStats train = SplitStats.train(variantSamples);
    final SplitStats validation = SplitStats.validation(variantSamples);
    final Desire desire = Desire.of(clusters, train, validation);
    final List<ClusterStats> trainClusters = new ArrayList<>();
    final List<ClusterStats> validationClusters = new ArrayList<>();
    final Set<ClusterStats> remaining = new LinkedHashSet<>(clusters);

    while (!remaining.isEmpty()) {
      final ClassVariantKey rarest = this.rarestRemainingStratum(remaining);
      final List<ClusterStats> withStratum = remaining.stream()
          .filter(cluster -> cluster.contains(rarest))
          .sorted(this.trainPriorityOrder(profile, train))
          .toList();

      for (final ClusterStats cluster : withStratum) {
        if (!remaining.contains(cluster)) {
          continue;
        }
        final SplitStats target =
            this.chooseSplit(cluster, rarest, train, validation, remaining, desire);
        this.assign(cluster, target, target == train ? trainClusters : validationClusters, desire);
        remaining.remove(cluster);
      }
    }

    this.ensureTrainStrataCoverage(train, validation, trainClusters, validationClusters, profile);
    this.ensureTrainMajority(train, validation, trainClusters, validationClusters, profile);
    this.ensureTrainNonEmpty(train, validation, trainClusters, validationClusters, profile);
    this.topUpValidation(train, validation, trainClusters, validationClusters);
    return new YoloDatasetSplit(this.samplesOf(trainClusters), this.samplesOf(validationClusters));
  }

  private List<YoloImageSample> assignClassVariants(final List<YoloImageSample> samples) {
    final List<ObjectRef> objects = new ArrayList<>();
    for (int sampleIndex = 0; sampleIndex < samples.size(); sampleIndex++) {
      final List<YoloObjectLabel> labels = samples.get(sampleIndex).labels();
      for (int labelIndex = 0; labelIndex < labels.size(); labelIndex++) {
        final YoloObjectLabel label = labels.get(labelIndex);
        objects.add(new ObjectRef(sampleIndex, labelIndex, label.classId(), label.cropHash()));
      }
    }

    final int[] variantIds = this.variantIdsByObject(objects);
    final List<List<YoloObjectLabel>> rebuiltLabels = samples.stream()
        .map(sample -> (List<YoloObjectLabel>) new ArrayList<>(sample.labels()))
        .toList();

    for (int index = 0; index < objects.size(); index++) {
      final ObjectRef object = objects.get(index);
      rebuiltLabels.get(object.sampleIndex()).set(
          object.labelIndex(),
          samples.get(object.sampleIndex()).labels().get(object.labelIndex())
              .withVariantId(variantIds[index]));
    }

    return IntStream.range(0, samples.size())
        .mapToObj(
            sampleIndex -> samples.get(sampleIndex).withLabels(rebuiltLabels.get(sampleIndex)))
        .toList();
  }

  private int[] variantIdsByObject(final List<ObjectRef> objects) {
    final int[] variantIds = new int[objects.size()];
    final Map<Integer, List<Integer>> indexesByClass = new LinkedHashMap<>();
    for (int index = 0; index < objects.size(); index++) {
      indexesByClass.computeIfAbsent(objects.get(index).classId(), ignored -> new ArrayList<>())
          .add(index);
    }

    for (final List<Integer> classIndexes : indexesByClass.values()) {
      final DisjointSet disjointSet = new DisjointSet(classIndexes.size());
      for (int left = 0; left < classIndexes.size(); left++) {
        for (int right = left + 1; right < classIndexes.size(); right++) {
          if (this.hashSimilarity(
              objects.get(classIndexes.get(left)).cropHash(),
              objects.get(classIndexes.get(right)).cropHash()) >= VARIANT_THRESHOLD) {
            disjointSet.union(left, right);
          }
        }
      }

      final Map<Integer, Integer> rootToVariant = new HashMap<>();
      int nextVariant = 0;
      for (int local = 0; local < classIndexes.size(); local++) {
        final int root = disjointSet.find(local);
        if (rootToVariant.putIfAbsent(root, nextVariant) == null) {
          nextVariant++;
        }
        variantIds[classIndexes.get(local)] = rootToVariant.get(root);
      }
    }
    return variantIds;
  }

  private SplitStats chooseSplit(
      final ClusterStats cluster,
      final ClassVariantKey focus,
      final SplitStats train,
      final SplitStats validation,
      final Set<ClusterStats> remaining,
      final Desire desire) {
    if (!validation.canAccept(cluster)) {
      return train;
    }
    if (this.mustStayInTrain(cluster, train, validation, remaining)) {
      return train;
    }

    final double focusTrainNeed = desire.remaining(train, focus);
    final double focusValidationNeed = desire.remaining(validation, focus);
    if (focusTrainNeed > focusValidationNeed) {
      return train;
    }

    final boolean otherStratumNeedsTrainFirst = cluster.classVariantCounts.keySet().stream()
        .anyMatch(key -> train.stratumCount(key) == 0
            && desire.remaining(train, key) > desire.remaining(validation, key));
    if (otherStratumNeedsTrainFirst) {
      return train;
    }

    final double clusterTrainNeed = this.weightedRemainingNeed(cluster, train, desire);
    final double clusterValidationNeed = this.weightedRemainingNeed(cluster, validation, desire);

    if (focusValidationNeed > focusTrainNeed) {
      return clusterTrainNeed > clusterValidationNeed ? train : validation;
    }

    final double trainCapacity = desire.remainingCapacity(train);
    final double validationCapacity = desire.remainingCapacity(validation);
    return validationCapacity > trainCapacity && clusterValidationNeed >= clusterTrainNeed
        ? validation
        : train;
  }

  private boolean mustStayInTrain(
      final ClusterStats cluster,
      final SplitStats train,
      final SplitStats validation,
      final Set<ClusterStats> remaining) {
    for (final Map.Entry<ClassVariantKey, Integer> entry : cluster.classVariantCounts.entrySet()) {
      final ClassVariantKey key = entry.getKey();
      final int clusterObjects = entry.getValue();
      final int otherRemaining = this.remainingStratumObjectsExcluding(remaining, cluster, key);
      final int maxPossibleTrain = train.stratumCount(key) + otherRemaining;
      final int valAfterMove = validation.stratumCount(key) + clusterObjects;
      if (maxPossibleTrain <= valAfterMove) {
        return true;
      }
    }

    for (final Map.Entry<Integer, Integer> entry : cluster.classCounts.entrySet()) {
      final int classId = entry.getKey();
      final int clusterObjects = entry.getValue();
      final int otherRemaining = this.remainingClassObjectsExcluding(remaining, cluster, classId);
      final int maxPossibleTrain = train.classCount(classId) + otherRemaining;
      final int valAfterMove = validation.classCount(classId) + clusterObjects;
      if (maxPossibleTrain <= valAfterMove) {
        return true;
      }
    }

    for (final ClassSizeKey sizeKey : cluster.classSizeCounts.keySet()) {
      if (train.classSizeCount(sizeKey) == 0
          && this.remainingSizeClustersExcluding(remaining, cluster, sizeKey) == 0) {
        return true;
      }
    }
    return false;
  }

  private double weightedRemainingNeed(
      final ClusterStats cluster,
      final SplitStats split,
      final Desire desire) {
    return cluster.classVariantCounts.entrySet().stream()
        .mapToDouble(entry -> entry.getValue() * desire.remaining(split, entry.getKey()))
        .sum();
  }

  private int remainingStratumObjectsExcluding(
      final Set<ClusterStats> remaining,
      final ClusterStats excluded,
      final ClassVariantKey key) {
    return remaining.stream()
        .filter(candidate -> candidate != excluded)
        .mapToInt(candidate -> candidate.classVariantCounts.getOrDefault(key, 0))
        .sum();
  }

  private int remainingClassObjectsExcluding(
      final Set<ClusterStats> remaining,
      final ClusterStats excluded,
      final int classId) {
    return remaining.stream()
        .filter(candidate -> candidate != excluded)
        .mapToInt(candidate -> candidate.classCounts.getOrDefault(classId, 0))
        .sum();
  }

  private long remainingSizeClustersExcluding(
      final Set<ClusterStats> remaining,
      final ClusterStats excluded,
      final ClassSizeKey sizeKey) {
    return remaining.stream()
        .filter(candidate -> candidate != excluded)
        .filter(candidate -> candidate.classSizeCounts.containsKey(sizeKey))
        .count();
  }

  private void assign(
      final ClusterStats cluster,
      final SplitStats target,
      final List<ClusterStats> targetClusters,
      final Desire desire) {
    target.add(cluster);
    targetClusters.add(cluster);
    desire.consume(target, cluster);
  }

  private ClassVariantKey rarestRemainingStratum(final Set<ClusterStats> remaining) {
    final Map<ClassVariantKey, Integer> remainingObjects = new HashMap<>();
    for (final ClusterStats cluster : remaining) {
      cluster.classVariantCounts.forEach(
          (key, count) -> remainingObjects.merge(key, count, Integer::sum));
    }

    return remainingObjects.entrySet().stream()
        .min(Comparator
            .comparingInt(Map.Entry<ClassVariantKey, Integer>::getValue)
            .thenComparing(Map.Entry::getKey))
        .map(Map.Entry::getKey)
        .orElseThrow();
  }

  private Comparator<ClusterStats> trainPriorityOrder(
      final DatasetProfile profile,
      final SplitStats train) {
    return Comparator
        .comparingInt((ClusterStats cluster) -> this.minStratumClusterFrequency(cluster, profile))
        .thenComparing(Comparator.comparingInt(
            (ClusterStats cluster) -> this.uncoveredScaleCount(cluster, train)).reversed())
        .thenComparing(Comparator.comparingInt(
            (ClusterStats cluster) -> this.uncoveredZoneCount(cluster, train)).reversed())
        .thenComparing(Comparator.comparingInt(ClusterStats::distinctStratumCount).reversed())
        .thenComparing(Comparator.comparingInt(ClusterStats::distinctClassCount).reversed())
        .thenComparing(Comparator.comparingInt(ClusterStats::objectCount).reversed())
        .thenComparing(Comparator.comparingInt(ClusterStats::imageCount).reversed())
        .thenComparing(ClusterStats::firstPathKey);
  }

  private Comparator<ClusterStats> validationCandidateOrder(final SplitStats train) {
    return Comparator
        .comparingInt((ClusterStats cluster) -> this.lostZonesInTrain(cluster, train))
        .thenComparing(Comparator.comparingInt(
                (ClusterStats cluster) -> this.minRemainingTrainStratumCount(cluster, train))
            .reversed())
        .thenComparing(Comparator.comparingInt(
            (ClusterStats cluster) -> this.minRemainingTrainClassCount(cluster, train)).reversed())
        .thenComparingInt(ClusterStats::distinctStratumCount)
        .thenComparingInt(ClusterStats::distinctClassCount)
        .thenComparingInt(ClusterStats::objectCount)
        .thenComparingInt(ClusterStats::imageCount)
        .thenComparing(ClusterStats::firstPathKey);
  }

  private int minStratumClusterFrequency(
      final ClusterStats cluster,
      final DatasetProfile profile) {
    return cluster.classVariantCounts.keySet().stream()
        .mapToInt(profile::clusterCount)
        .min()
        .orElse(Integer.MAX_VALUE);
  }

  private int uncoveredScaleCount(final ClusterStats cluster, final SplitStats train) {
    return (int) cluster.classSizeCounts.keySet().stream()
        .filter(sizeKey -> train.classSizeCount(sizeKey) == 0)
        .count();
  }

  private int uncoveredZoneCount(final ClusterStats cluster, final SplitStats train) {
    return (int) cluster.classZoneCounts.keySet().stream()
        .filter(zoneKey -> train.classZoneCount(zoneKey) == 0)
        .count();
  }

  private int lostZonesInTrain(final ClusterStats cluster, final SplitStats train) {
    return (int) cluster.classZoneCounts.entrySet().stream()
        .filter(entry -> train.classZoneCount(entry.getKey()) - entry.getValue() <= 0)
        .count();
  }

  private int minRemainingTrainStratumCount(final ClusterStats cluster, final SplitStats train) {
    return cluster.classVariantCounts.entrySet().stream()
        .mapToInt(entry -> train.stratumCount(entry.getKey()) - entry.getValue())
        .min()
        .orElse(0);
  }

  private int minRemainingTrainClassCount(final ClusterStats cluster, final SplitStats train) {
    return cluster.classCounts.entrySet().stream()
        .mapToInt(entry -> train.classCount(entry.getKey()) - entry.getValue())
        .min()
        .orElse(0);
  }

  private List<ClusterStats> buildClusters(final List<YoloImageSample> samples) {
    final DisjointSet disjointSet = new DisjointSet(samples.size());
    for (int left = 0; left < samples.size(); left++) {
      for (int right = left + 1; right < samples.size(); right++) {
        if (this.shouldShareSplit(samples.get(left), samples.get(right))) {
          disjointSet.union(left, right);
        }
      }
    }

    final Map<Integer, List<YoloImageSample>> grouped = new LinkedHashMap<>();
    for (int i = 0; i < samples.size(); i++) {
      grouped.computeIfAbsent(disjointSet.find(i), ignored -> new ArrayList<>())
          .add(samples.get(i));
    }
    return grouped.values().stream().map(ClusterStats::new).toList();
  }

  private boolean shouldShareSplit(final YoloImageSample left, final YoloImageSample right) {
    return this.totalSimilarity(left, right) >= SIMILARITY_THRESHOLD
        || this.bestCropSimilarity(left, right) >= CROP_LEAKAGE_THRESHOLD;
  }

  private double totalSimilarity(final YoloImageSample left, final YoloImageSample right) {
    return VISUAL_WEIGHT * this.visualSimilarity(left, right)
        + CROP_WEIGHT * this.bestCropSimilarity(left, right)
        + CLASS_WEIGHT * this.jaccard(left.classesPresent(), right.classesPresent())
        + ZONE_WEIGHT * this.cosine(left.zoneDistribution(), right.zoneDistribution())
        + SIZE_WEIGHT * this.cosine(left.bboxSizeDistribution(), right.bboxSizeDistribution());
  }

  private double visualSimilarity(final YoloImageSample left, final YoloImageSample right) {
    return this.hashSimilarity(left.pHash(), right.pHash());
  }

  private double bestCropSimilarity(final YoloImageSample left, final YoloImageSample right) {
    double best = 0.0d;
    for (final YoloObjectLabel leftLabel : left.labels()) {
      for (final YoloObjectLabel rightLabel : right.labels()) {
        if (leftLabel.classId() == rightLabel.classId()) {
          best = max(best, this.hashSimilarity(leftLabel.cropHash(), rightLabel.cropHash()));
        }
      }
    }
    return best;
  }

  private double hashSimilarity(final long left, final long right) {
    return max(0.0d, 1.0d - Long.bitCount(left ^ right) / 63.0d);
  }

  private double jaccard(final Set<Integer> left, final Set<Integer> right) {
    if (left.isEmpty() && right.isEmpty()) {
      return 1.0d;
    }
    final Set<Integer> union = new HashSet<>(left);
    union.addAll(right);
    final Set<Integer> intersection = new HashSet<>(left);
    intersection.retainAll(right);
    return (double) intersection.size() / union.size();
  }

  private double cosine(final Map<? extends Enum<?>, Integer> left,
                        final Map<? extends Enum<?>, Integer> right) {
    if (left.isEmpty() && right.isEmpty()) {
      return 1.0d;
    }
    final Set<Enum<?>> keys = new HashSet<>(left.keySet());
    keys.addAll(right.keySet());
    final double dot = keys.stream()
        .mapToDouble(key -> left.getOrDefault(key, 0) * right.getOrDefault(key, 0))
        .sum();
    final double leftNorm = sqrt(left.values().stream().mapToDouble(v -> v * v).sum());
    final double rightNorm = sqrt(right.values().stream().mapToDouble(v -> v * v).sum());
    return leftNorm == 0.0d || rightNorm == 0.0d ? 0.0d : dot / (leftNorm * rightNorm);
  }

  private void topUpValidation(
      final SplitStats train,
      final SplitStats validation,
      final List<ClusterStats> trainClusters,
      final List<ClusterStats> validationClusters) {
    while (true) {
      final ClusterStats cluster = trainClusters.stream()
          .filter(validation::canAccept)
          .filter(candidate -> this.keepsStrictTrainMajority(candidate, train, validation))
          .filter(candidate -> this.preservesTrainScaleCoverage(candidate, train))
          .min(this.validationCandidateOrder(train))
          .orElse(null);
      if (cluster == null) {
        break;
      }
      this.moveCluster(cluster, train, validation, trainClusters, validationClusters);
    }
  }

  private boolean keepsStrictTrainMajority(
      final ClusterStats cluster,
      final SplitStats train,
      final SplitStats validation) {
    final boolean strataOk = cluster.classVariantCounts.entrySet().stream()
        .allMatch(entry -> {
          final int remainingTrain = train.stratumCount(entry.getKey()) - entry.getValue();
          final int valAfterMove = validation.stratumCount(entry.getKey()) + entry.getValue();
          return remainingTrain > valAfterMove;
        });
    if (!strataOk) {
      return false;
    }
    return cluster.classCounts.entrySet().stream()
        .allMatch(entry -> {
          final int remainingTrain = train.classCount(entry.getKey()) - entry.getValue();
          final int valAfterMove = validation.classCount(entry.getKey()) + entry.getValue();
          return remainingTrain > valAfterMove;
        });
  }

  private boolean preservesTrainScaleCoverage(
      final ClusterStats cluster,
      final SplitStats train) {
    return cluster.classSizeCounts.entrySet().stream()
        .allMatch(entry -> train.classSizeCount(entry.getKey()) - entry.getValue() > 0);
  }

  private void ensureTrainStrataCoverage(
      final SplitStats train,
      final SplitStats validation,
      final List<ClusterStats> trainClusters,
      final List<ClusterStats> validationClusters,
      final DatasetProfile profile) {
    final List<ClassVariantKey> keys = validation.classVariantCounts.keySet().stream()
        .sorted()
        .toList();
    for (final ClassVariantKey key : keys) {
      if (train.stratumCount(key) > 0) {
        continue;
      }
      validationClusters.stream()
          .filter(cluster -> cluster.contains(key))
          .min(this.trainPriorityOrder(profile, train))
          .ifPresent(cluster ->
              this.moveCluster(cluster, validation, train, validationClusters, trainClusters));
    }

    final List<Integer> classIds = validation.classCounts.keySet().stream()
        .sorted()
        .toList();
    for (final Integer classId : classIds) {
      if (train.classCount(classId) > 0) {
        continue;
      }
      validationClusters.stream()
          .filter(cluster -> cluster.classCounts.containsKey(classId))
          .min(this.trainPriorityOrder(profile, train))
          .ifPresent(cluster ->
              this.moveCluster(cluster, validation, train, validationClusters, trainClusters));
    }
  }

  private void ensureTrainMajority(
      final SplitStats train,
      final SplitStats validation,
      final List<ClusterStats> trainClusters,
      final List<ClusterStats> validationClusters,
      final DatasetProfile profile) {
    final List<ClassVariantKey> keys = validation.classVariantCounts.keySet().stream()
        .sorted()
        .toList();
    for (final ClassVariantKey key : keys) {
      while (validation.stratumCount(key) > 0
          && train.stratumCount(key) <= validation.stratumCount(key)) {
        final ClusterStats rescue = validationClusters.stream()
            .filter(cluster -> cluster.contains(key))
            .min(this.trainPriorityOrder(profile, train))
            .orElse(null);
        if (rescue == null) {
          break;
        }
        this.moveCluster(rescue, validation, train, validationClusters, trainClusters);
      }
    }

    final List<Integer> classIds = validation.classCounts.keySet().stream()
        .sorted()
        .toList();
    for (final Integer classId : classIds) {
      while (validation.classCount(classId) > 0
          && train.classCount(classId) <= validation.classCount(classId)) {
        final ClusterStats rescue = validationClusters.stream()
            .filter(cluster -> cluster.classCounts.containsKey(classId))
            .min(this.trainPriorityOrder(profile, train))
            .orElse(null);
        if (rescue == null) {
          break;
        }
        this.moveCluster(rescue, validation, train, validationClusters, trainClusters);
      }
    }
  }

  private void ensureTrainNonEmpty(
      final SplitStats train,
      final SplitStats validation,
      final List<ClusterStats> trainClusters,
      final List<ClusterStats> validationClusters,
      final DatasetProfile profile) {
    if (trainClusters.isEmpty() && !validationClusters.isEmpty()) {
      validationClusters.stream()
          .min(this.trainPriorityOrder(profile, train))
          .ifPresent(cluster ->
              this.moveCluster(cluster, validation, train, validationClusters, trainClusters));
    }
  }

  private void moveCluster(
      final ClusterStats cluster,
      final SplitStats from,
      final SplitStats to,
      final List<ClusterStats> fromClusters,
      final List<ClusterStats> toClusters) {
    from.remove(cluster);
    to.add(cluster);
    fromClusters.remove(cluster);
    toClusters.add(cluster);
  }

  private List<YoloImageSample> samplesOf(final List<ClusterStats> clusters) {
    return clusters.stream().flatMap(cluster -> cluster.samples.stream()).toList();
  }

  private record ObjectRef(int sampleIndex, int labelIndex, int classId, long cropHash) {
  }

  private record ClassSizeKey(int classId, BoundingBoxSize size) {
  }

  private record ClassZoneKey(int classId, ImageZone zone) {
  }

  private static final class DatasetProfile {

    private final Map<ClassVariantKey, Integer> clustersPerStratum;

    private DatasetProfile(final Map<ClassVariantKey, Integer> clustersPerStratum) {
      this.clustersPerStratum = clustersPerStratum;
    }

    static DatasetProfile of(final List<ClusterStats> clusters) {
      final Map<ClassVariantKey, Integer> perStratum = new HashMap<>();
      for (final ClusterStats cluster : clusters) {
        for (final ClassVariantKey key : cluster.classVariantCounts.keySet()) {
          perStratum.merge(key, 1, Integer::sum);
        }
      }
      return new DatasetProfile(perStratum);
    }

    int clusterCount(final ClassVariantKey key) {
      return this.clustersPerStratum.getOrDefault(key, 0);
    }
  }

  private static final class Desire {

    private final Map<SplitStats, Double> remainingCapacity;
    private final Map<SplitStats, Map<ClassVariantKey, Double>> remainingStratumDesire;

    private Desire(final Map<SplitStats, Double> remainingCapacity,
                   final Map<SplitStats, Map<ClassVariantKey, Double>> remainingStratumDesire) {
      this.remainingCapacity = remainingCapacity;
      this.remainingStratumDesire = remainingStratumDesire;
    }

    static Desire of(final List<ClusterStats> clusters,
                     final SplitStats train,
                     final SplitStats validation) {
      final int totalImages = clusters.stream().mapToInt(ClusterStats::imageCount).sum();
      final Map<ClassVariantKey, Integer> stratumObjects = stratumObjects(clusters);

      final Map<SplitStats, Double> capacity = new HashMap<>();
      capacity.put(train, totalImages * TRAIN_RATIO);
      capacity.put(validation, totalImages * VALIDATION_RATIO);

      final Map<SplitStats, Map<ClassVariantKey, Double>> stratumDesire = new HashMap<>();
      stratumDesire.put(train, scaled(stratumObjects, TRAIN_RATIO));
      stratumDesire.put(validation, scaled(stratumObjects, VALIDATION_RATIO));

      return new Desire(capacity, stratumDesire);
    }

    private static Map<ClassVariantKey, Integer> stratumObjects(final List<ClusterStats> clusters) {
      final Map<ClassVariantKey, Integer> objects = new HashMap<>();
      for (final ClusterStats cluster : clusters) {
        cluster.classVariantCounts.forEach((key, count) -> objects.merge(key, count, Integer::sum));
      }
      return objects;
    }

    private static Map<ClassVariantKey, Double> scaled(final Map<ClassVariantKey, Integer> counts,
                                                       final double ratio) {
      return counts.entrySet().stream()
          .collect(Collectors.toMap(Map.Entry::getKey, entry -> entry.getValue() * ratio));
    }

    double remaining(final SplitStats split, final ClassVariantKey key) {
      return this.remainingStratumDesire.get(split).getOrDefault(key, 0.0d);
    }

    double remainingCapacity(final SplitStats split) {
      return this.remainingCapacity.getOrDefault(split, 0.0d);
    }

    void consume(final SplitStats split, final ClusterStats cluster) {
      this.remainingCapacity.merge(split, (double) -cluster.imageCount, Double::sum);
      final Map<ClassVariantKey, Double> stratumDesire = this.remainingStratumDesire.get(split);
      cluster.classVariantCounts.forEach(
          (key, count) -> stratumDesire.merge(key, (double) -count, Double::sum));
    }
  }

  private static final class SplitStats {

    private final int targetImages;
    private final boolean validation;
    private final Map<ClassVariantKey, Integer> classVariantCounts = new HashMap<>();
    private final Map<Integer, Integer> classCounts = new HashMap<>();
    private final Map<ClassSizeKey, Integer> classSizeCounts = new HashMap<>();
    private final Map<ClassZoneKey, Integer> classZoneCounts = new HashMap<>();
    private int imageCount;

    private SplitStats(final List<YoloImageSample> samples,
                       final double ratio,
                       final boolean validation) {
      this.targetImages = targetImageCount(samples.size(), ratio);
      this.validation = validation;
    }

    static SplitStats train(final List<YoloImageSample> samples) {
      return new SplitStats(samples, TRAIN_RATIO, false);
    }

    static SplitStats validation(final List<YoloImageSample> samples) {
      return new SplitStats(samples, VALIDATION_RATIO, true);
    }

    private static int targetImageCount(final int totalImages, final double ratio) {
      final int rounded = (int) round(totalImages * ratio);
      if (ratio < 0.5d) {
        return totalImages <= 1 ? 0 : clamp(rounded, 1, totalImages - 1);
      }
      return clamp(rounded, 1, totalImages);
    }

    private static <K> void addAll(final Map<K, Integer> target, final Map<K, Integer> source) {
      source.forEach((key, value) -> target.merge(key, value, Integer::sum));
    }

    private static <K> void subtractAll(final Map<K, Integer> target,
                                        final Map<K, Integer> source) {
      source.forEach((key, value) -> target.computeIfPresent(
          key,
          (ignored, current) -> current > value ? current - value : null));
    }

    int stratumCount(final ClassVariantKey key) {
      return this.classVariantCounts.getOrDefault(key, 0);
    }

    int classCount(final int classId) {
      return this.classCounts.getOrDefault(classId, 0);
    }

    int classSizeCount(final ClassSizeKey key) {
      return this.classSizeCounts.getOrDefault(key, 0);
    }

    int classZoneCount(final ClassZoneKey key) {
      return this.classZoneCounts.getOrDefault(key, 0);
    }

    void add(final ClusterStats cluster) {
      this.imageCount += cluster.imageCount;
      addAll(this.classVariantCounts, cluster.classVariantCounts);
      addAll(this.classCounts, cluster.classCounts);
      addAll(this.classSizeCounts, cluster.classSizeCounts);
      addAll(this.classZoneCounts, cluster.classZoneCounts);
    }

    void remove(final ClusterStats cluster) {
      this.imageCount -= cluster.imageCount;
      subtractAll(this.classVariantCounts, cluster.classVariantCounts);
      subtractAll(this.classCounts, cluster.classCounts);
      subtractAll(this.classSizeCounts, cluster.classSizeCounts);
      subtractAll(this.classZoneCounts, cluster.classZoneCounts);
    }

    boolean canAccept(final ClusterStats cluster) {
      return !this.validation || this.imageCount + cluster.imageCount <= this.targetImages;
    }
  }

  private static final class ClusterStats {

    private final List<YoloImageSample> samples;
    private final int imageCount;
    private final int objectCount;
    private final Map<ClassVariantKey, Integer> classVariantCounts;
    private final Map<Integer, Integer> classCounts;
    private final Map<ClassSizeKey, Integer> classSizeCounts;
    private final Map<ClassZoneKey, Integer> classZoneCounts;
    private final String firstPathKey;

    private ClusterStats(final List<YoloImageSample> samples) {
      this.samples = List.copyOf(requireNonNull(samples, "samples"));
      this.imageCount = samples.size();
      this.objectCount = samples.stream().mapToInt(YoloImageSample::objectCount).sum();
      this.classVariantCounts = aggregate(samples, YoloImageSample::classVariantCounts);
      this.classCounts = aggregate(samples, YoloImageSample::classCounts);
      this.classSizeCounts = aggregateLabels(samples,
          label -> new ClassSizeKey(label.classId(), label.size()));
      this.classZoneCounts = aggregateLabels(samples,
          label -> new ClassZoneKey(label.classId(), label.zone()));
      this.firstPathKey = samples.getFirst().imagePath().toString();
    }

    private static <K> Map<K, Integer> aggregate(
        final List<YoloImageSample> samples,
        final Function<YoloImageSample, Map<K, Integer>> extractor) {
      final Map<K, Integer> result = new HashMap<>();
      samples.stream().map(extractor).forEach(map -> SplitStats.addAll(result, map));
      return result;
    }

    private static <K> Map<K, Integer> aggregateLabels(
        final List<YoloImageSample> samples,
        final Function<YoloObjectLabel, K> keyExtractor) {
      final Map<K, Integer> result = new HashMap<>();
      samples.stream()
          .flatMap(sample -> sample.labels().stream())
          .map(keyExtractor)
          .forEach(key -> result.merge(key, 1, Integer::sum));
      return result;
    }

    boolean contains(final ClassVariantKey key) {
      return this.classVariantCounts.containsKey(key);
    }

    int distinctStratumCount() {
      return this.classVariantCounts.size();
    }

    int distinctClassCount() {
      return this.classCounts.size();
    }

    int imageCount() {
      return this.imageCount;
    }

    int objectCount() {
      return this.objectCount;
    }

    String firstPathKey() {
      return this.firstPathKey;
    }
  }
}
