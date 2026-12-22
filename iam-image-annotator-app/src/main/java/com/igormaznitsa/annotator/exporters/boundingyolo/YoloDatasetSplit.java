package com.igormaznitsa.annotator.exporters.boundingyolo;

import com.igormaznitsa.annotator.exporters.api.AnnotatedImagesExporter.SplitSummary;
import java.text.MessageFormat;
import java.util.List;
import java.util.Locale;

record YoloDatasetSplit(List<YoloImageSample> train, List<YoloImageSample> validation,
                        int validationGroupCount) {

  YoloDatasetSplit {
    train = List.copyOf(train);
    validation = List.copyOf(validation);
  }

  SplitSummary summary() {
    return new Summary(this.train.size(), this.validation.size(), this.validationGroupCount);
  }

  private record Summary(int trainImageCount, int validationImageCount, int validationGroupCount)
      implements SplitSummary {

    @Override
    public int validationTarget() {
      return YoloDatasetSplitter.validationTarget(this.trainImageCount + this.validationImageCount);
    }

    @Override
    public String description() {
      final String counts = new MessageFormat(
          "Images: TRAIN {0}, VAL {1} (target {2}). Distinct VAL frame groups: {3}.", Locale.ROOT)
          .format(new Object[] {this.trainImageCount, this.validationImageCount,
              this.validationTarget(), this.validationGroupCount});
      final String constraints = this.validationImageCount == this.validationTarget() ? ""
          : "\nNear-duplicate frames stay together and most examples of each class stay in TRAIN.";

      return counts + constraints + this.validationWarning();
    }

    private String validationWarning() {
      return switch (this.validationImageCount) {
        case 0 -> "\nVAL is empty. Add independent annotated images before using validation.";
        case 1 -> "\nOne VAL image is insufficient for reliable metrics. Add independent examples.";
        default -> this.validationGroupCount == 1
            ? "\nAll VAL images are in one near-duplicate group. Add independent examples."
            : "";
      };
    }
  }
}
