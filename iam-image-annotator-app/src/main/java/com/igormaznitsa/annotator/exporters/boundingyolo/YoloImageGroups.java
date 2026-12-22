package com.igormaznitsa.annotator.exporters.boundingyolo;

import static java.lang.Long.bitCount;
import static java.util.Comparator.comparing;
import static java.util.stream.Collectors.groupingBy;
import static java.util.stream.Collectors.mapping;
import static java.util.stream.Collectors.toMap;
import static java.util.stream.Collectors.toUnmodifiableList;
import static java.util.stream.IntStream.range;

import com.igormaznitsa.annotator.exporters.common.DisjointSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class YoloImageGroups {

  private static final int MAX_FRAME_DISTANCE = 6;
  private static final int MAX_VARIANT_DISTANCE = 8;
  private static final int MAX_DUPLICATE_CROP_DISTANCE = 3;

  private final DisjointSet frames;
  private final DisjointSet framesAndCrops;
  private final List<YoloImageSample> samples;

  YoloImageGroups(final List<YoloImageSample> samples) {
    final List<YoloImageSample> ordered = samples.stream()
        .sorted(comparing(YoloImageSample::imagePath))
        .toList();
    this.frames = new DisjointSet(ordered.size());
    this.framesAndCrops = new DisjointSet(ordered.size());

    this.linkNearDuplicateFrames(ordered);
    this.samples = this.assignClassVariants(ordered);
  }

  List<YoloImageSample> samples() {
    return this.samples;
  }

  List<List<YoloImageSample>> byFrame() {
    return this.groups(this.frames);
  }

  List<List<YoloImageSample>> byFrameAndCrop() {
    return this.groups(this.framesAndCrops);
  }

  private List<List<YoloImageSample>> groups(final DisjointSet links) {
    return List.copyOf(range(0, this.samples.size())
        .boxed()
        .collect(groupingBy(links::find, LinkedHashMap::new,
            mapping(this.samples::get, toUnmodifiableList())))
        .values());
  }

  private void linkNearDuplicateFrames(final List<YoloImageSample> ordered) {
    for (int left = 0; left < ordered.size(); left++) {
      final long hash = ordered.get(left).pHash();
      for (int right = left + 1; right < ordered.size(); right++) {
        if (bitCount(hash ^ ordered.get(right).pHash()) <= MAX_FRAME_DISTANCE) {
          this.frames.union(left, right);
          this.framesAndCrops.union(left, right);
        }
      }
    }
  }

  private List<YoloImageSample> assignClassVariants(final List<YoloImageSample> ordered) {
    final Map<Integer, Map<Long, Integer>> variants = new HashMap<>();
    this.indexClassCrops(ordered).forEach((classId, owners) ->
        variants.put(classId, this.linkSimilarCrops(owners)));

    return ordered.stream()
        .map(sample -> sample.withLabels(sample.labels().stream()
            .map(label -> label.withVariantId(variants.get(label.classId()).get(label.cropHash())))
            .toList()))
        .toList();
  }

  private Map<Integer, Map<Long, Integer>> indexClassCrops(final List<YoloImageSample> ordered) {
    final Map<Integer, Map<Long, Integer>> owners = new HashMap<>();
    for (int i = 0; i < ordered.size(); i++) {
      for (final YoloObjectLabel label : ordered.get(i).labels()) {
        final Integer firstImage = owners
            .computeIfAbsent(label.classId(), ignored -> new LinkedHashMap<>())
            .putIfAbsent(label.cropHash(), i);
        if (firstImage != null) {
          this.framesAndCrops.union(firstImage, i);
        }
      }
    }
    return owners;
  }

  private Map<Long, Integer> linkSimilarCrops(final Map<Long, Integer> owners) {
    final List<Long> hashes = List.copyOf(owners.keySet());
    final DisjointSet variants = new DisjointSet(hashes.size());
    for (int left = 0; left < hashes.size(); left++) {
      for (int right = left + 1; right < hashes.size(); right++) {
        final int distance = bitCount(hashes.get(left) ^ hashes.get(right));
        if (distance <= MAX_VARIANT_DISTANCE) {
          variants.union(left, right);
        }
        if (distance <= MAX_DUPLICATE_CROP_DISTANCE) {
          this.framesAndCrops.union(owners.get(hashes.get(left)), owners.get(hashes.get(right)));
        }
      }
    }

    return range(0, hashes.size()).boxed().collect(toMap(hashes::get, variants::find));
  }
}
