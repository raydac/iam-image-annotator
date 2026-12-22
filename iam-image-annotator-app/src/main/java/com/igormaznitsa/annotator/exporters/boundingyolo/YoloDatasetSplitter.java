package com.igormaznitsa.annotator.exporters.boundingyolo;

import static java.lang.Math.abs;
import static java.lang.Math.max;
import static java.lang.Math.round;
import static java.util.Collections.shuffle;
import static java.util.Comparator.comparing;
import static java.util.Comparator.comparingDouble;
import static java.util.Comparator.comparingInt;
import static java.util.stream.Collectors.toCollection;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;

public final class YoloDatasetSplitter {

  private static final double VALIDATION_RATIO = 0.20d;
  private static final long TIE_BREAK_SEED = 42L;

  static int validationTarget(final int images) {
    return images < 2 ? 0 : max(1, (int) round(images * VALIDATION_RATIO));
  }

  YoloDatasetSplit split(final List<YoloImageSample> samples) {
    if (samples.size() < 2) {
      return new YoloDatasetSplit(samples, List.of(), 0);
    }

    final YoloImageGroups groups = new YoloImageGroups(samples);
    final Profile dataset = new Profile(groups.samples());
    final List<List<YoloImageSample>> frames = groups.byFrame();
    final List<List<YoloImageSample>> linked = groups.byFrameAndCrop();

    final Plan preferred = Plan.forGroups(dataset, linked);
    if (linked.size() == frames.size()) {
      return preferred.split(frames);
    }
    return preferred.preferBetter(Plan.forGroups(dataset, frames)).split(frames);
  }

  private record ClassSizeKey(int classId, BoundingBoxSize size) {
  }

  private record ClassZoneKey(int classId, ImageZone zone) {
  }

  private static final class Profile {

    private final List<YoloImageSample> samples = new ArrayList<>();
    private final Map<Integer, Integer> classImages = new LinkedHashMap<>();
    private final Map<Integer, Integer> objects = new LinkedHashMap<>();
    private final Map<ClassVariantKey, Integer> variants = new LinkedHashMap<>();
    private final Map<ClassSizeKey, Integer> sizes = new LinkedHashMap<>();
    private final Map<ClassZoneKey, Integer> zones = new LinkedHashMap<>();

    private Profile(final List<YoloImageSample> samples) {
      this.include(samples);
    }

    private int size() {
      return this.samples.size();
    }

    private void include(final List<YoloImageSample> samples) {
      this.samples.addAll(samples);
      for (final YoloImageSample sample : samples) {
        for (final int classId : sample.classesPresent()) {
          this.classImages.merge(classId, 1, Integer::sum);
        }
        for (final YoloObjectLabel label : sample.labels()) {
          this.objects.merge(label.classId(), 1, Integer::sum);
          this.variants.merge(ClassVariantKey.of(label), 1, Integer::sum);
          this.sizes.merge(new ClassSizeKey(label.classId(), label.size()), 1, Integer::sum);
          this.zones.merge(new ClassZoneKey(label.classId(), label.zone()), 1, Integer::sum);
        }
      }
    }
  }

  private static final class Plan {

    private static final Comparator<Plan> QUALITY = comparing(Plan::hasNoValidation)
        .thenComparingInt(Plan::distanceToTarget)
        .thenComparingInt(plan -> plan.validation.size())
        .thenComparing(comparingInt(Plan::classCoverage).reversed())
        .thenComparing(comparingDouble(Plan::classBalance).reversed());

    private final Profile dataset;
    private final int target;
    private final List<Profile> train;
    private final Profile validation = new Profile(List.of());

    private Plan(final Profile dataset, final List<List<YoloImageSample>> groups) {
      this.dataset = dataset;
      this.target = validationTarget(dataset.size());
      this.train = groups.stream().map(Profile::new).collect(toCollection(ArrayList::new));
      shuffle(this.train, new Random(TIE_BREAK_SEED));
    }

    private static Plan forGroups(final Profile dataset, final List<List<YoloImageSample>> groups) {
      final Plan plan = new Plan(dataset, groups);
      plan.select(plan.stratificationOrder());
      if (plan.distanceToTarget() == 0 || plan.hasNoValidation()) {
        return plan;
      }
      return plan.preferBetter(new Plan(dataset, groups).fitGroupsFirst());
    }

    private static boolean keepsMajority(
        final Map<Integer, Integer> total,
        final Map<Integer, Integer> heldOut,
        final Map<Integer, Integer> additions) {
      for (final var entry : additions.entrySet()) {
        final int count = heldOut.getOrDefault(entry.getKey(), 0) + entry.getValue();
        if (2L * count >= total.get(entry.getKey())) {
          return false;
        }
      }
      return true;
    }

    private static <K> double balanceGain(
        final Map<K, Integer> total,
        final Map<K, Integer> heldOut,
        final Map<K, Integer> additions,
        final double ratio) {
      double gain = 0.0d;
      for (final var entry : additions.entrySet()) {
        final int count = total.get(entry.getKey());
        final double deficit = ratio * count - heldOut.getOrDefault(entry.getKey(), 0);
        final int added = entry.getValue();
        // Reduction in squared error per observation: (d² - (d - added)²) / count.
        gain += added * (2.0d * deficit - added) / count;
      }
      return gain;
    }

    private Plan fitGroupsFirst() {
      return this.select(comparingInt(Profile::size)
          .thenComparingInt(group -> -group.classImages.size())
          .thenComparing(this.stratificationOrder()));
    }

    private Comparator<Profile> stratificationOrder() {
      return comparingInt(this::newClasses)
          .thenComparingDouble(this::classGain)
          .thenComparingDouble(this::objectCountGain)
          .thenComparingDouble(this::appearanceGain);
    }

    private Plan select(final Comparator<Profile> priority) {
      while (this.validation.size() < this.target) {
        final Optional<Profile> next = this.nextGroup(priority);
        if (next.isEmpty()) {
          break;
        }
        this.train.remove(next.get());
        this.validation.include(next.get().samples);
      }
      return this;
    }

    private Optional<Profile> nextGroup(final Comparator<Profile> priority) {
      final int room = this.target - this.validation.size();
      final Comparator<Profile> byOverflow = comparingInt(group -> max(0, group.size() - room));
      return this.train.stream()
          .filter(group -> this.improvesValidationSize(group, room))
          .filter(this::keepsTrainMajority)
          .max(byOverflow.reversed().thenComparing(priority));
    }

    private boolean improvesValidationSize(final Profile group, final int room) {
      return this.hasNoValidation() || abs(room - group.size()) < room;
    }

    private boolean keepsTrainMajority(final Profile group) {
      return 2L * (this.validation.size() + group.size()) < this.dataset.size()
          && keepsMajority(this.dataset.classImages, this.validation.classImages, group.classImages)
          && keepsMajority(this.dataset.objects, this.validation.objects, group.objects);
    }

    private int newClasses(final Profile group) {
      if (this.classCoverage() == this.dataset.classImages.size()) {
        return 0;
      }
      return (int) group.classImages.keySet().stream()
          .filter(id -> !this.validation.classImages.containsKey(id))
          .count();
    }

    private double classGain(final Profile group) {
      return balanceGain(this.dataset.classImages, this.validation.classImages, group.classImages,
          (double) this.target / this.dataset.size()) / group.size();
    }

    private double validationRatioWith(final Profile group) {
      return (double) (this.validation.size() + group.size()) / this.dataset.size();
    }

    private double objectCountGain(final Profile group) {
      return balanceGain(this.dataset.objects, this.validation.objects, group.objects,
          this.validationRatioWith(group)) / group.size();
    }

    private double appearanceGain(final Profile group) {
      final double ratio = this.validationRatioWith(group);
      return (balanceGain(this.dataset.variants, this.validation.variants, group.variants, ratio)
          + balanceGain(this.dataset.sizes, this.validation.sizes, group.sizes, ratio)
          + balanceGain(this.dataset.zones, this.validation.zones, group.zones, ratio)) /
          group.size();
    }

    private boolean hasNoValidation() {
      return this.validation.samples.isEmpty();
    }

    private int distanceToTarget() {
      return abs(this.target - this.validation.size());
    }

    private int classCoverage() {
      return this.validation.classImages.size();
    }

    private double classBalance() {
      return balanceGain(this.dataset.classImages, Map.of(), this.validation.classImages,
          (double) this.validation.size() / this.dataset.size());
    }

    private Plan preferBetter(final Plan other) {
      return QUALITY.compare(this, other) <= 0 ? this : other;
    }

    private YoloDatasetSplit split(final List<List<YoloImageSample>> frames) {
      final Set<YoloImageSample> heldOut = Set.copyOf(this.validation.samples);
      final int validationGroups = (int) frames.stream()
          .map(List::getFirst)
          .filter(heldOut::contains)
          .count();

      return new YoloDatasetSplit(
          this.train.stream().flatMap(group -> group.samples.stream()).toList(),
          this.validation.samples, validationGroups);
    }
  }
}
