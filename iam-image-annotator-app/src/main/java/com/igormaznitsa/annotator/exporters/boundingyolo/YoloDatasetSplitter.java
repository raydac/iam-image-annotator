package com.igormaznitsa.annotator.exporters.boundingyolo;

import static java.util.Objects.requireNonNull;

import com.igormaznitsa.annotator.exporters.common.DisjointSet;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Builds an 80/20 train/validation split for YOLO export.
 *
 * <p>Near-duplicate images stay in the same split via similarity clustering. Clusters are then
 * assigned with iterative multi-label stratification (Sechidis et al.) over class×size strata, so
 * rare classes and object-area bins follow target proportions instead of drifting apart between
 * train and validation.
 */
public final class YoloDatasetSplitter {

  private static final double TRAIN_RATIO = 0.80d;
  private static final double VALIDATION_RATIO = 0.20d;
  private static final double SIMILARITY_THRESHOLD = 0.86d;
  private static final double VISUAL_WEIGHT = 0.60d;
  private static final double CLASS_WEIGHT = 0.20d;
  private static final double ZONE_WEIGHT = 0.10d;
  private static final double SIZE_WEIGHT = 0.10d;

  YoloDatasetSplit split(final List<YoloImageSample> samples) {
    if (samples.isEmpty()) {
      return new YoloDatasetSplit(List.of(), List.of());
    }

    final List<ClusterStats> clusters = this.buildClusters(samples);
    final SplitStats train = SplitStats.train(samples);
    final SplitStats validation = SplitStats.validation(samples);
    final Desire desire = Desire.of(clusters, train, validation);
    final List<ClusterStats> trainClusters = new ArrayList<>();
    final List<ClusterStats> validationClusters = new ArrayList<>();
    final Set<ClusterStats> remaining = new LinkedHashSet<>(clusters);

    while (!remaining.isEmpty()) {
      final ClassSizeKey rarest = this.rarestRemainingStratum(remaining);
      final List<ClusterStats> withStratum = remaining.stream()
          .filter(cluster -> cluster.contains(rarest))
          .sorted(this.clusterOrder())
          .toList();

      for (final ClusterStats cluster : withStratum) {
        if (!remaining.contains(cluster)) {
          continue;
        }

        final SplitStats target = this.chooseSplit(cluster, rarest, train, validation, desire);
        this.assign(cluster, target, target == train ? trainClusters : validationClusters, desire);
        remaining.remove(cluster);
      }
    }

    this.topUpValidation(train, validation, trainClusters, validationClusters);
    this.ensureTrainStrataCoverage(train, validation, trainClusters, validationClusters);
    return new YoloDatasetSplit(this.samplesOf(trainClusters), this.samplesOf(validationClusters));
  }

  private SplitStats chooseSplit(final ClusterStats cluster,
                                 final ClassSizeKey focus,
                                 final SplitStats train,
                                 final SplitStats validation,
                                 final Desire desire) {
    if (!validation.canAccept(cluster)) {
      return train;
    }

    final double trainNeed = desire.remaining(train, focus);
    final double validationNeed = desire.remaining(validation, focus);
    if (validationNeed > trainNeed) {
      return validation;
    }
    if (trainNeed > validationNeed) {
      return train;
    }

    final double trainCapacity = desire.remainingCapacity(train);
    final double validationCapacity = desire.remainingCapacity(validation);
    return validationCapacity > trainCapacity ? validation : train;
  }

  private void assign(final ClusterStats cluster,
                      final SplitStats target,
                      final List<ClusterStats> targetClusters,
                      final Desire desire) {
    target.add(cluster);
    targetClusters.add(cluster);
    desire.consume(target, cluster);
  }

  private ClassSizeKey rarestRemainingStratum(final Set<ClusterStats> remaining) {
    final Map<ClassSizeKey, Integer> remainingObjects = new HashMap<>();
    for (final ClusterStats cluster : remaining) {
      cluster.classSizeCounts.forEach(
          (key, count) -> remainingObjects.merge(key, count, Integer::sum));
    }

    return remainingObjects.entrySet().stream()
        .min(Comparator
            .comparingInt(Map.Entry<ClassSizeKey, Integer>::getValue)
            .thenComparing(Map.Entry::getKey))
        .map(Map.Entry::getKey)
        .orElseThrow();
  }

  private Comparator<ClusterStats> clusterOrder() {
    return Comparator.comparingInt(ClusterStats::imageCount)
        .thenComparingInt(ClusterStats::objectCount)
        .thenComparing(cluster -> cluster.samples.getFirst().imagePath().toString());
  }

  private List<ClusterStats> buildClusters(final List<YoloImageSample> samples) {
    final DisjointSet disjointSet = new DisjointSet(samples.size());
    for (int left = 0; left < samples.size(); left++) {
      for (int right = left + 1; right < samples.size(); right++) {
        if (this.totalSimilarity(samples.get(left), samples.get(right)) >= SIMILARITY_THRESHOLD) {
          disjointSet.union(left, right);
        }
      }
    }

    final Map<Integer, List<YoloImageSample>> grouped = new HashMap<>();
    for (int i = 0; i < samples.size(); i++) {
      grouped.computeIfAbsent(disjointSet.find(i), ignored -> new ArrayList<>())
          .add(samples.get(i));
    }
    return grouped.values().stream().map(ClusterStats::new).toList();
  }

  private double totalSimilarity(final YoloImageSample left, final YoloImageSample right) {
    return VISUAL_WEIGHT * this.visualSimilarity(left, right)
        + CLASS_WEIGHT * this.jaccard(left.classesPresent(), right.classesPresent())
        + ZONE_WEIGHT * this.cosine(left.zoneDistribution(), right.zoneDistribution())
        + SIZE_WEIGHT * this.cosine(left.bboxSizeDistribution(), right.bboxSizeDistribution());
  }

  private double visualSimilarity(final YoloImageSample left, final YoloImageSample right) {
    return 1.0d - Long.bitCount(left.pHash() ^ right.pHash()) / 63.0d;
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
    final double dot = keys.stream().mapToDouble(key -> left.getOrDefault(key, 0)
        * right.getOrDefault(key, 0)).sum();
    final double leftNorm =
        Math.sqrt(left.values().stream().mapToDouble(value -> value * value).sum());
    final double rightNorm =
        Math.sqrt(right.values().stream().mapToDouble(value -> value * value).sum());
    return leftNorm == 0.0d || rightNorm == 0.0d ? 0.0d : dot / (leftNorm * rightNorm);
  }

  /**
   * Fills validation up to its image target using train clusters whose class×size strata remain in
   * train after the move. Singleton strata stay in train rather than being dumped into validation.
   */
  private void topUpValidation(final SplitStats train,
                               final SplitStats validation,
                               final List<ClusterStats> trainClusters,
                               final List<ClusterStats> validationClusters) {
    while (true) {
      final ClusterStats cluster = trainClusters.stream()
          .filter(validation::canAccept)
          .filter(candidate -> this.remainsRepresentedInTrain(candidate, train))
          .min(this.clusterOrder())
          .orElse(null);
      if (cluster == null) {
        break;
      }

      train.remove(cluster);
      validation.add(cluster);
      trainClusters.remove(cluster);
      validationClusters.add(cluster);
    }

    if (trainClusters.isEmpty() && validationClusters.size() > 1) {
      validationClusters.stream()
          .min(this.clusterOrder())
          .ifPresent(cluster -> {
            validation.remove(cluster);
            train.add(cluster);
            validationClusters.remove(cluster);
            trainClusters.add(cluster);
          });
    }
  }

  private boolean remainsRepresentedInTrain(final ClusterStats cluster, final SplitStats train) {
    return cluster.classSizeCounts.entrySet().stream()
        .allMatch(entry -> train.classSizeCounts.getOrDefault(entry.getKey(), 0) - entry.getValue()
            > 0);
  }

  private void ensureTrainStrataCoverage(final SplitStats train,
                                         final SplitStats validation,
                                         final List<ClusterStats> trainClusters,
                                         final List<ClusterStats> validationClusters) {
    final Set<ClassSizeKey> missingFromTrain = new HashSet<>(validation.classSizeCounts.keySet());
    missingFromTrain.removeAll(train.classSizeCounts.keySet());

    for (final ClassSizeKey key : missingFromTrain.stream().sorted().toList()) {
      validationClusters.stream()
          .filter(cluster -> cluster.contains(key))
          .min(this.clusterOrder())
          .ifPresent(cluster -> {
            validation.remove(cluster);
            train.add(cluster);
            validationClusters.remove(cluster);
            trainClusters.add(cluster);
          });
    }
  }

  private List<YoloImageSample> samplesOf(final List<ClusterStats> clusters) {
    return clusters.stream().flatMap(cluster -> cluster.samples.stream()).toList();
  }

  private static final class Desire {

    private final Map<SplitStats, Double> remainingCapacity;
    private final Map<SplitStats, Map<ClassSizeKey, Double>> remainingStratumDesire;

    private Desire(final Map<SplitStats, Double> remainingCapacity,
                   final Map<SplitStats, Map<ClassSizeKey, Double>> remainingStratumDesire) {
      this.remainingCapacity = remainingCapacity;
      this.remainingStratumDesire = remainingStratumDesire;
    }

    static Desire of(final List<ClusterStats> clusters,
                     final SplitStats train,
                     final SplitStats validation) {
      final int totalImages = clusters.stream().mapToInt(ClusterStats::imageCount).sum();
      final Map<ClassSizeKey, Integer> stratumObjects = stratumObjects(clusters);

      final Map<SplitStats, Double> capacity = new HashMap<>();
      capacity.put(train, totalImages * TRAIN_RATIO);
      capacity.put(validation, totalImages * VALIDATION_RATIO);

      final Map<SplitStats, Map<ClassSizeKey, Double>> stratumDesire = new HashMap<>();
      stratumDesire.put(train, scaled(stratumObjects, TRAIN_RATIO));
      stratumDesire.put(validation, scaled(stratumObjects, VALIDATION_RATIO));

      return new Desire(capacity, stratumDesire);
    }

    private static Map<ClassSizeKey, Integer> stratumObjects(final List<ClusterStats> clusters) {
      final Map<ClassSizeKey, Integer> objects = new HashMap<>();
      for (final ClusterStats cluster : clusters) {
        cluster.classSizeCounts.forEach((key, count) -> objects.merge(key, count, Integer::sum));
      }
      return objects;
    }

    private static Map<ClassSizeKey, Double> scaled(final Map<ClassSizeKey, Integer> counts,
                                                    final double ratio) {
      return counts.entrySet().stream()
          .collect(Collectors.toMap(Map.Entry::getKey, entry -> entry.getValue() * ratio));
    }

    double remaining(final SplitStats split, final ClassSizeKey key) {
      return this.remainingStratumDesire.get(split).getOrDefault(key, 0.0d);
    }

    double remainingCapacity(final SplitStats split) {
      return this.remainingCapacity.getOrDefault(split, 0.0d);
    }

    void consume(final SplitStats split, final ClusterStats cluster) {
      this.remainingCapacity.merge(split, (double) -cluster.imageCount, Double::sum);
      final Map<ClassSizeKey, Double> stratumDesire = this.remainingStratumDesire.get(split);
      cluster.classSizeCounts.forEach(
          (key, count) -> stratumDesire.merge(key, (double) -count, Double::sum));
    }
  }

  private static final class SplitStats {

    private final int targetImages;
    private final boolean validation;
    private final Map<ClassSizeKey, Integer> classSizeCounts = new HashMap<>();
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
      final int rounded = (int) Math.round(totalImages * ratio);
      if (ratio < 0.5d) {
        return totalImages <= 1 ? 0 : Math.clamp(rounded, 1, totalImages - 1);
      }
      return Math.clamp(rounded, 1, totalImages);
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

    void add(final ClusterStats cluster) {
      this.imageCount += cluster.imageCount;
      addAll(this.classSizeCounts, cluster.classSizeCounts);
    }

    void remove(final ClusterStats cluster) {
      this.imageCount -= cluster.imageCount;
      subtractAll(this.classSizeCounts, cluster.classSizeCounts);
    }

    boolean canAccept(final ClusterStats cluster) {
      return !this.validation || this.imageCount + cluster.imageCount <= this.targetImages;
    }
  }

  private static final class ClusterStats {

    private final List<YoloImageSample> samples;
    private final int imageCount;
    private final int objectCount;
    private final Map<ClassSizeKey, Integer> classSizeCounts;

    private ClusterStats(final List<YoloImageSample> samples) {
      this.samples = List.copyOf(requireNonNull(samples, "samples"));
      this.imageCount = samples.size();
      this.objectCount = samples.stream().mapToInt(YoloImageSample::objectCount).sum();
      this.classSizeCounts = aggregate(samples, YoloImageSample::classSizeCounts);
    }

    private static <K> Map<K, Integer> aggregate(
        final List<YoloImageSample> samples,
        final java.util.function.Function<YoloImageSample, Map<K, Integer>> extractor) {
      final Map<K, Integer> result = new HashMap<>();
      samples.stream().map(extractor).forEach(map -> SplitStats.addAll(result, map));
      return result;
    }

    boolean contains(final ClassSizeKey key) {
      return this.classSizeCounts.containsKey(key);
    }

    int imageCount() {
      return this.imageCount;
    }

    int objectCount() {
      return this.objectCount;
    }
  }
}
