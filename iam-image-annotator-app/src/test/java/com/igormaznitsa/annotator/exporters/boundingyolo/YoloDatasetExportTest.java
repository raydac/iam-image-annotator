package com.igormaznitsa.annotator.exporters.boundingyolo;

import static java.awt.image.BufferedImage.TYPE_INT_ARGB;
import static java.awt.image.BufferedImage.TYPE_INT_RGB;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.util.Collections.disjoint;
import static java.util.stream.Collectors.toSet;
import static java.util.stream.IntStream.range;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.igormaznitsa.annotator.api.model.AnnotationCoords;
import com.igormaznitsa.annotator.api.model.AnnotationDocument;
import com.igormaznitsa.annotator.api.model.AnnotationEntry;
import com.igormaznitsa.annotator.api.model.AnnotationType;
import com.igormaznitsa.annotator.api.model.NormPoint;
import com.igormaznitsa.annotator.api.png.AnnotatedPng;
import com.igormaznitsa.annotator.exporters.api.AnnotatedImagesExporter;
import com.igormaznitsa.annotator.exporters.api.AnnotatedImagesExporter.SplitSummary;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.stream.Stream;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

class YoloDatasetExportTest {

  @TempDir
  private Path tempDir;

  private static Stream<AnnotatedImagesExporter> exporters() {
    return Stream.of(new BoundingYoloImageExporter(0), new ObbYoloImageExporter(0),
        new SegmentYoloImageExporter(0));
  }

  private static Set<String> pairedStems(final Path dataset, final String split)
      throws IOException {
    try (Stream<Path> images = Files.list(dataset.resolve("images").resolve(split));
         Stream<Path> labels = Files.list(dataset.resolve("labels").resolve(split))) {
      final Set<String> names = images.map(YoloDatasetExportTest::stem).collect(toSet());
      assertEquals(names, labels.map(YoloDatasetExportTest::stem).collect(toSet()));
      return names;
    }
  }

  private static String stem(final Path file) {
    final String name = file.getFileName().toString();
    return name.substring(0, name.lastIndexOf('.'));
  }

  @ParameterizedTest
  @MethodSource("exporters")
  void writesDisjointPairedFilesForTheEligibleImages(final AnnotatedImagesExporter exporter)
      throws IOException {
    final Path dataset = this.tempDir.resolve("dataset");
    final List<Path> images = this.writeScenes(25, TYPE_INT_RGB);
    final Path plain = this.tempDir.resolve("plain.png");
    ImageIO.write(new BufferedImage(32, 32, TYPE_INT_RGB), "png", plain.toFile());

    final SplitSummary summary = exporter.exportWithSummary(
        Stream.concat(images.stream(), Stream.of(plain, images.getFirst())).toList(),
        dataset, ignored -> {
        }).orElseThrow();

    final Set<String> train = pairedStems(dataset, "train");
    final Set<String> validation = pairedStems(dataset, "val");
    assertEquals(20, summary.trainImageCount());
    assertEquals(5, summary.validationTarget());
    assertEquals(5, summary.validationImageCount());
    assertEquals(summary.trainImageCount(), train.size());
    assertEquals(summary.validationImageCount(), validation.size());
    assertTrue(disjoint(train, validation));
    assertEquals(images.stream().map(YoloDatasetExportTest::stem).collect(toSet()),
        Stream.concat(train.stream(), validation.stream()).collect(toSet()));

    int minorityImages = 0;
    for (final String name : validation) {
      if (Files.readString(dataset.resolve("labels/val/" + name + ".txt"), UTF_8)
          .startsWith("0 ")) {
        minorityImages++;
      }
    }
    assertEquals(1, minorityImages);
  }

  @Test
  void ignoresInvisibleRgbDifferencesWhenGroupingTheJpegTrainingImages() throws IOException {
    final Path dataset = this.tempDir.resolve("dataset");
    final SplitSummary summary = new BoundingYoloImageExporter(0)
        .exportWithSummary(this.writeScenes(10, TYPE_INT_ARGB), dataset, ignored -> {
        }).orElseThrow();

    assertEquals(2, summary.validationTarget());
    assertEquals(0, summary.validationImageCount());
    assertEquals(10, pairedStems(dataset, "train").size());
    assertTrue(pairedStems(dataset, "val").isEmpty());
    assertTrue(summary.description().contains("VAL is empty"));
  }

  @Test
  void warnsWhenOneValidationImageIsTheRoundedTarget() throws IOException {
    final SplitSummary summary = new BoundingYoloImageExporter(0).exportWithSummary(
        this.writeScenes(5, TYPE_INT_RGB), this.tempDir.resolve("dataset"), ignored -> {
        }).orElseThrow();

    assertEquals(1, summary.validationTarget());
    assertEquals(1, summary.validationImageCount());
    assertTrue(summary.description().contains("reliable metrics"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"images/train", "images/val", "labels/train", "labels/val"})
  void refusesToMixOldAndNewSplitsBeforeWritingAnything(final String folder) throws IOException {
    final Path dataset = this.tempDir.resolve("dataset");
    final Path old = Files.createDirectories(dataset.resolve(folder)).resolve("old.txt");
    Files.writeString(old, "previous dataset", UTF_8);
    final List<Path> images = this.writeScenes(1, TYPE_INT_RGB);

    final IOException error = assertThrows(IOException.class, () -> new BoundingYoloImageExporter(0)
        .exportImages(images, dataset, ignored -> {
        }));

    assertTrue(error.getMessage().contains(folder));
    assertEquals("previous dataset", Files.readString(old, UTF_8));
    assertFalse(Files.exists(dataset.resolve("images/train/scene-0.jpg")));
    assertFalse(Files.exists(dataset.resolve("data.yaml")));
  }

  private List<Path> writeScenes(final int count, final int imageType) throws IOException {
    final List<Path> images = range(0, count)
        .mapToObj(i -> this.tempDir.resolve("scene-" + i + ".png"))
        .toList();
    for (int i = 0; i < count; i++) {
      final BufferedImage image = new BufferedImage(32, 32, imageType);
      image.setRGB(0, 0, 32, 32, new Random(i).ints(32 * 32, 0, 1 << 24).toArray(), 0, 32);
      final AnnotationDocument annotations = new AnnotationDocument();
      annotations.add(new AnnotationEntry(i % 5 == 0 ? "alpha" : "beta", AnnotationType.OBB,
          "#ff0000", AnnotationCoords.obb(List.of(
          NormPoint.of(0.25, 0.25), NormPoint.of(0.75, 0.25),
          NormPoint.of(0.75, 0.75), NormPoint.of(0.25, 0.75)))));
      try (OutputStream output = Files.newOutputStream(images.get(i))) {
        new AnnotatedPng(image, annotations).write(output);
      }
    }
    return images;
  }
}
