package com.igormaznitsa.annotator.ui.api;

import static java.lang.Math.clamp;
import static java.lang.Math.max;

import com.igormaznitsa.annotator.api.model.NormPoint;
import com.igormaznitsa.annotator.api.service.EditorSession;
import java.awt.Point;
import java.awt.geom.Point2D;
import java.awt.image.BufferedImage;
import java.util.Optional;

public interface EditorPanelContext {

  EditorSession session();

  BufferedImage image();

  double zoom();

  boolean isGridVisible();

  default boolean isClassNamesVisible() {
    return false;
  }

  Optional<String> selectedAnnotation();

  void selectAnnotation(String key);

  void clearSelection();

  void markDirty();

  void repaintCanvas();

  default void refreshToolbarState() {
  }

  default void refreshDisplay() {
    this.repaintCanvas();
  }

  void updateStatus(String text);

  Point imagePointFromScreen(Point screenPoint);

  default Point2D.Double imagePointDoubleFromScreen(final Point screenPoint) {
    final Point imagePoint = this.imagePointFromScreen(screenPoint);
    return new Point2D.Double(imagePoint.x, imagePoint.y);
  }

  default NormPoint normPointFromScreen(final Point screenPoint) {
    final Point2D.Double imagePoint = this.imagePointDoubleFromScreen(screenPoint);
    final int width = max(1, this.image().getWidth());
    final int height = max(1, this.image().getHeight());
    return NormPoint.of(
        clamp(imagePoint.x / width, 0.0, 1.0),
        clamp(imagePoint.y / height, 0.0, 1.0));
  }

  default NormPoint unclampedNormPointFromScreen(final Point screenPoint) {
    final Point2D.Double imagePoint = this.imagePointDoubleFromScreen(screenPoint);
    final int width = max(1, this.image().getWidth());
    final int height = max(1, this.image().getHeight());
    return NormPoint.of(imagePoint.x / width, imagePoint.y / height);
  }

  Point screenPointFromImage(double normX, double normY);

  String askClassId(String title);

  String askClassId(String title, String defaultValue);
}
