package com.igormaznitsa.annotator.exporters.boundingyolo;

import com.igormaznitsa.annotator.api.model.AnnotationDocument;
import com.igormaznitsa.annotator.api.model.AnnotationEntry;
import com.igormaznitsa.annotator.api.model.AnnotationGroup;
import com.igormaznitsa.annotator.api.model.AnnotationType;
import com.igormaznitsa.annotator.api.model.NormPoint;
import com.igormaznitsa.annotator.api.model.ObbCorners;
import com.igormaznitsa.annotator.api.service.EditorSession;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;

public final class ObbYoloImageExporter extends AbstractYoloDatasetExporter {

  private static final String TITLE = "YOLO OBB dataset";

  public ObbYoloImageExporter(final int firstClassId) {
    this(firstClassId, ignored -> true);
  }

  public ObbYoloImageExporter(
      final int firstClassId,
      final Predicate<Map<String, Integer>> classConfirmation) {
    this(firstClassId, classConfirmation, ignored -> Optional.empty());
  }

  public ObbYoloImageExporter(
      final int firstClassId,
      final Predicate<Map<String, Integer>> classConfirmation,
      final Function<Path, Optional<EditorSession>> openSessionResolver) {
    super(TITLE, firstClassId, classConfirmation, openSessionResolver);
  }

  @Override
  protected List<YoloRawLabel> rawLabelsOf(
      final AnnotationDocument document,
      final int imageWidth,
      final int imageHeight) {
    final Set<String> groupedKeys = document.groups().stream()
        .flatMap(group -> group.memberKeys().stream())
        .collect(Collectors.toSet());

    final List<YoloRawLabel> labels = new ArrayList<>();
    document.entries().stream()
        .filter(AnnotationEntry::visible)
        .filter(entry -> !groupedKeys.contains(entry.key()))
        .filter(entry -> entry.type() == AnnotationType.OBB)
        .map(entry -> this.toRawLabel(entry.id(), entry.coords().corners()))
        .flatMap(Optional::stream)
        .forEach(labels::add);

    for (final AnnotationGroup group : document.groups()) {
      this.toGroupRawLabel(document, group, imageWidth, imageHeight).ifPresent(labels::add);
    }
    return List.copyOf(labels);
  }

  private Optional<YoloRawLabel> toGroupRawLabel(
      final AnnotationDocument document,
      final AnnotationGroup group,
      final int imageWidth,
      final int imageHeight) {
    final List<AnnotationEntry> visibleObbs = group.memberKeys().stream()
        .map(document::findByKey)
        .flatMap(Optional::stream)
        .filter(AnnotationEntry::visible)
        .filter(entry -> entry.type() == AnnotationType.OBB)
        .toList();
    if (visibleObbs.isEmpty()) {
      return Optional.empty();
    }
    if (visibleObbs.size() == 1) {
      return this.toRawLabel(group.id(), visibleObbs.getFirst().coords().corners());
    }
    final List<NormPoint> allCorners = visibleObbs.stream()
        .flatMap(entry -> entry.coords().corners().stream())
        .toList();
    return YoloGroupObbMerger.minimumAreaObb(allCorners, imageWidth, imageHeight)
        .flatMap(corners -> this.toRawLabel(group.id(), corners));
  }

  private Optional<YoloRawLabel> toRawLabel(
      final String rawClassName,
      final List<NormPoint> rawCorners) {
    final List<NormPoint> normalized;
    try {
      normalized = ObbCorners.normalizeForYolo(rawCorners);
    } catch (final IllegalArgumentException ignored) {
      return Optional.empty();
    }
    return this.pointBounds(normalized)
        .map(bounds -> new YoloRawLabel(
            toYoloClassName(rawClassName),
            classId -> ObbCorners.toYoloLine(classId, normalized),
            bounds));
  }
}
