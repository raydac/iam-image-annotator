package com.igormaznitsa.annotator.mcp;

import static java.lang.Math.ceil;
import static java.lang.Math.clamp;
import static java.lang.Math.floor;
import static java.lang.Math.max;
import static java.lang.Math.round;
import static java.util.Objects.requireNonNull;

import com.igormaznitsa.annotator.api.model.AnnotationDocument;
import com.igormaznitsa.annotator.api.model.AnnotationEntry;
import com.igormaznitsa.annotator.api.model.AnnotationGroup;
import com.igormaznitsa.annotator.api.model.NormPoint;
import com.igormaznitsa.annotator.api.render.AnnotationOverlayRenderer;
import com.igormaznitsa.annotator.ui.editor.AnnotationSelectionEditor;
import com.igormaznitsa.annotator.ui.editor.Geometry;
import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import javax.imageio.ImageIO;

public final class McpImageRenderer {

  public static final int MIN_MAX_DIMENSION = 64;
  public static final int MAX_MAX_DIMENSION = 16384;
  public static final double DEFAULT_ZONE_PADDING = 0.15;

  private static final double MIN_ZONE_CROP_MARGIN = 0.02;
  private static final double MAX_PADDING = 2.0;

  private static final Color GRID_LINE_COLOR = new Color(255, 255, 255, 110);
  private static final Color GRID_SHADOW_COLOR = new Color(0, 0, 0, 110);
  private static final Color LABEL_BG = new Color(0, 0, 0, 195);
  private static final Color LABEL_FG = Color.WHITE;
  private static final Color VERTEX_BG = new Color(255, 215, 0, 235);
  private static final Color VERTEX_FG = Color.BLACK;
  private static final Color VERTEX_BORDER = Color.BLACK;

  private final AnnotationOverlayRenderer overlayRenderer = new AnnotationOverlayRenderer();

  public static NormalizedCrop computeZoneCrop(
      final AnnotationEntry entry,
      final double paddingRatio) {
    requireNonNull(entry, "entry");
    if (!Double.isFinite(paddingRatio) || paddingRatio < 0.0 || paddingRatio > MAX_PADDING) {
      throw new IllegalArgumentException("padding must be in [0.0, 2.0]");
    }
    final McpZoneParser.NormalizedBounds bounds = McpZoneParser.normalizedBounds(entry);
    final double margin =
        max(MIN_ZONE_CROP_MARGIN, max(bounds.width(), bounds.height()) * paddingRatio);
    final double x1 = clamp(bounds.x() - margin, 0.0, 1.0);
    final double y1 = clamp(bounds.y() - margin, 0.0, 1.0);
    final double x2 = clamp(bounds.x() + bounds.width() + margin, 0.0, 1.0);
    final double y2 = clamp(bounds.y() + bounds.height() + margin, 0.0, 1.0);
    return new NormalizedCrop(x1, y1, max(1e-4, x2 - x1), max(1e-4, y2 - y1));
  }

  public RenderedPng renderPure(
      final BufferedImage baseImage,
      final RenderOptions options) throws IOException {
    requireNonNull(baseImage, "baseImage");
    requireNonNull(options, "options");

    final Layout layout = this.computeLayout(baseImage, options);
    final BufferedImage output =
        this.renderBaseRegion(baseImage, layout, BufferedImage.TYPE_INT_ARGB);
    return this.toRenderedPng(output, layout, OptionalDouble.empty());
  }

  public RenderedPng renderAnnotatedPreview(
      final BufferedImage baseImage,
      final AnnotationDocument document,
      final RenderOptions renderOptions,
      final PreviewOptions previewOptions) throws IOException {
    requireNonNull(baseImage, "baseImage");
    requireNonNull(document, "document");
    requireNonNull(renderOptions, "renderOptions");
    requireNonNull(previewOptions, "previewOptions");

    final Layout layout = this.computeLayout(baseImage, renderOptions);
    final BufferedImage output =
        this.renderBaseRegion(baseImage, layout, BufferedImage.TYPE_INT_ARGB);
    final OptionalDouble gridStep = previewOptions.showCoordinateGrid()
        ? OptionalDouble.of(this.chooseGridStep(layout.effectiveNormCrop()))
        : OptionalDouble.empty();

    this.paintPreviewOverlays(output, layout, document, previewOptions, gridStep);
    return this.toRenderedPng(output, layout, gridStep);
  }

  private Layout computeLayout(final BufferedImage baseImage, final RenderOptions options) {
    final int origW = baseImage.getWidth();
    final int origH = baseImage.getHeight();

    final PixelCrop pixelCrop;
    final boolean cropped;
    if (options.crop().isPresent()) {
      final NormalizedCrop norm = options.crop().get();
      final int x1 = clamp((int) floor(norm.x() * origW), 0, max(0, origW - 1));
      final int y1 = clamp((int) floor(norm.y() * origH), 0, max(0, origH - 1));
      final int x2 = clamp((int) ceil((norm.x() + norm.width()) * origW), x1 + 1, origW);
      final int y2 = clamp((int) ceil((norm.y() + norm.height()) * origH), y1 + 1, origH);
      pixelCrop = new PixelCrop(x1, y1, x2 - x1, y2 - y1);
      cropped = x1 > 0 || y1 > 0 || x2 < origW || y2 < origH;
    } else {
      pixelCrop = new PixelCrop(0, 0, origW, origH);
      cropped = false;
    }

    double scale = 1.0;
    if (options.maxDimension().isPresent()) {
      final int limit = options.maxDimension().getAsInt();
      if (limit < MIN_MAX_DIMENSION || limit > MAX_MAX_DIMENSION) {
        throw new IllegalArgumentException(
            "maxDimension must be between " + MIN_MAX_DIMENSION + " and " + MAX_MAX_DIMENSION);
      }
      final int longest = max(pixelCrop.width(), pixelCrop.height());
      if (longest > limit) {
        scale = (double) limit / longest;
      }
    }

    final int outW = max(1, (int) round(pixelCrop.width() * scale));
    final int outH = max(1, (int) round(pixelCrop.height() * scale));
    final double effectiveScale = (double) outW / pixelCrop.width();
    final NormalizedCrop effectiveNormCrop = new NormalizedCrop(
        (double) pixelCrop.x() / origW,
        (double) pixelCrop.y() / origH,
        (double) pixelCrop.width() / origW,
        (double) pixelCrop.height() / origH);

    return new Layout(origW, origH, outW, outH, effectiveScale, cropped, pixelCrop,
        effectiveNormCrop);
  }

  private BufferedImage renderBaseRegion(
      final BufferedImage baseImage,
      final Layout layout,
      final int imageType) {
    final BufferedImage output =
        new BufferedImage(layout.outWidth(), layout.outHeight(), imageType);
    final Graphics2D g2 = output.createGraphics();
    try {
      g2.setRenderingHint(
          RenderingHints.KEY_INTERPOLATION,
          layout.scale() < 1.0
              ? RenderingHints.VALUE_INTERPOLATION_BICUBIC
              : RenderingHints.VALUE_INTERPOLATION_BILINEAR);
      g2.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
      final PixelCrop crop = layout.pixelCrop();
      g2.drawImage(
          baseImage,
          0,
          0,
          layout.outWidth(),
          layout.outHeight(),
          crop.x(),
          crop.y(),
          crop.x() + crop.width(),
          crop.y() + crop.height(),
          null);
    } finally {
      g2.dispose();
    }
    return output;
  }

  private void paintPreviewOverlays(
      final BufferedImage output,
      final Layout layout,
      final AnnotationDocument document,
      final PreviewOptions options,
      final OptionalDouble gridStep) {
    final Graphics2D shapeG2 = output.createGraphics();
    try {
      shapeG2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
      shapeG2.scale(layout.scale(), layout.scale());
      shapeG2.translate(-layout.pixelCrop().x(), -layout.pixelCrop().y());
      for (final AnnotationEntry entry : document.entries()) {
        final boolean selected = options.highlightZoneKey()
            .map(entry.key()::equals)
            .orElse(false);
        if (entry.visible()) {
          this.overlayRenderer.paintAnnotation(
              shapeG2,
              layout.origWidth(),
              layout.origHeight(),
              entry,
              true,
              selected,
              layout.scale());
        } else if (options.showHidden()) {
          this.overlayRenderer.paintHiddenPreviewAnnotation(
              shapeG2,
              layout.origWidth(),
              layout.origHeight(),
              entry);
        }
      }
      this.overlayRenderer.paintGroups(
          shapeG2,
          layout.origWidth(),
          layout.origHeight(),
          document,
          layout.scale());
    } finally {
      shapeG2.dispose();
    }

    final Graphics2D hudG2 = output.createGraphics();
    try {
      hudG2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
      hudG2.setRenderingHint(
          RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
      if (gridStep.isPresent()) {
        this.paintCoordinateGrid(hudG2, layout, gridStep.getAsDouble());
      }
      if (options.showVertexIndices()) {
        this.paintVertexIndices(hudG2, layout, document, options);
      }
      if (options.showLabels()) {
        this.paintZoneLabels(hudG2, layout, document, options);
      }
    } finally {
      hudG2.dispose();
    }
  }

  private void paintCoordinateGrid(
      final Graphics2D g2,
      final Layout layout,
      final double step) {
    final NormalizedCrop view = layout.effectiveNormCrop();
    final Font font = new Font(Font.SANS_SERIF, Font.BOLD, 10);
    g2.setFont(font);
    final FontMetrics fm = g2.getFontMetrics();

    final int firstX = (int) ceil(view.x() / step - 1e-9);
    final int lastX = (int) floor((view.x() + view.width()) / step + 1e-9);
    for (int i = firstX; i <= lastX; i++) {
      final double nx = i * step;
      if (nx <= view.x() + 1e-6 || nx >= view.x() + view.width() - 1e-6) {
        continue;
      }
      final double sx = this.toOutputX(layout, nx);
      this.drawCrispGridLine(g2, sx, 0, sx, layout.outHeight());
      this.drawRulerPill(g2, fm, this.formatGridTick(nx, step), sx + 3.0, 4.0, layout);
    }

    final int firstY = (int) ceil(view.y() / step - 1e-9);
    final int lastY = (int) floor((view.y() + view.height()) / step + 1e-9);
    for (int i = firstY; i <= lastY; i++) {
      final double ny = i * step;
      if (ny <= view.y() + 1e-6 || ny >= view.y() + view.height() - 1e-6) {
        continue;
      }
      final double sy = this.toOutputY(layout, ny);
      this.drawCrispGridLine(g2, 0, sy, layout.outWidth(), sy);
      this.drawRulerPill(g2, fm, this.formatGridTick(ny, step), 4.0, sy + 3.0, layout);
    }
  }

  private void drawCrispGridLine(
      final Graphics2D g2,
      final double x1,
      final double y1,
      final double x2,
      final double y2) {
    g2.setComposite(AlphaComposite.SrcOver);
    g2.setStroke(new BasicStroke(2.0f));
    g2.setColor(GRID_SHADOW_COLOR);
    g2.draw(new Line2D.Double(x1, y1, x2, y2));
    g2.setStroke(new BasicStroke(1.0f));
    g2.setColor(GRID_LINE_COLOR);
    g2.draw(new Line2D.Double(x1, y1, x2, y2));
  }

  private void drawRulerPill(
      final Graphics2D g2,
      final FontMetrics fm,
      final String text,
      final double rawX,
      final double rawY,
      final Layout layout) {
    final double w = fm.stringWidth(text) + 6.0;
    final double h = fm.getAscent() + fm.getDescent() + 2.0;
    final double x = clamp(rawX, 1.0, max(1.0, layout.outWidth() - w - 1.0));
    final double y = clamp(rawY, 1.0, max(1.0, layout.outHeight() - h - 1.0));
    g2.setColor(LABEL_BG);
    g2.fill(new RoundRectangle2D.Double(x, y, w, h, 4.0, 4.0));
    g2.setColor(LABEL_FG);
    g2.drawString(text, (float) (x + 3.0), (float) (y + 1.0 + fm.getAscent()));
  }

  private void paintZoneLabels(
      final Graphics2D g2,
      final Layout layout,
      final AnnotationDocument document,
      final PreviewOptions options) {
    g2.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 12));
    final FontMetrics fm = g2.getFontMetrics();
    final List<AnnotationEntry> entries = document.entries();
    for (int i = 0; i < entries.size(); i++) {
      final AnnotationEntry entry = entries.get(i);
      if (!entry.visible() && !options.showHidden()) {
        continue;
      }
      final NormPoint center = Geometry.clampNormPoint(AnnotationSelectionEditor.centroid(entry));
      final double sx = this.toOutputX(layout, center.x());
      final double sy = this.toOutputY(layout, center.y());
      if (sx < -20 || sy < -20 || sx > layout.outWidth() + 20 || sy > layout.outHeight() + 20) {
        continue;
      }
      final String suffix = (!entry.visible() ? " [hidden]" : "")
          + (entry.locked() ? " [locked]" : "");
      final String text = "#" + i + " " + entry.id() + suffix;
      final double padX = 5.0;
      final double padY = 2.0;
      final double w = fm.stringWidth(text) + padX * 2.0;
      final double h = fm.getAscent() + fm.getDescent() + padY * 2.0;
      final double x = clamp(sx - w / 2.0, 2.0, max(2.0, layout.outWidth() - w - 2.0));
      final double y = clamp(sy - h / 2.0, 2.0, max(2.0, layout.outHeight() - h - 2.0));

      g2.setComposite(AlphaComposite.SrcOver);
      g2.setColor(LABEL_BG);
      g2.fill(new RoundRectangle2D.Double(x, y, w, h, 6.0, 6.0));
      g2.setColor(LABEL_FG);
      g2.drawString(text, (float) (x + padX), (float) (y + padY + fm.getAscent()));
    }
    for (final AnnotationGroup group : document.groups()) {
      final Optional<NormPoint> center =
          AnnotationSelectionEditor.groupGeometricCenter(document, group.memberKeys());
      if (center.isEmpty()) {
        continue;
      }
      final double sx = this.toOutputX(layout, center.get().x());
      final double sy = this.toOutputY(layout, center.get().y()) + 12.0;
      if (sx < -20 || sy < -20 || sx > layout.outWidth() + 20 || sy > layout.outHeight() + 20) {
        continue;
      }
      final String text = "[group] " + group.id();
      final double padX = 5.0;
      final double padY = 2.0;
      final double w = fm.stringWidth(text) + padX * 2.0;
      final double h = fm.getAscent() + fm.getDescent() + padY * 2.0;
      final double x = clamp(sx - w / 2.0, 2.0, max(2.0, layout.outWidth() - w - 2.0));
      final double y = clamp(sy, 2.0, max(2.0, layout.outHeight() - h - 2.0));
      g2.setComposite(AlphaComposite.SrcOver);
      g2.setColor(LABEL_BG);
      g2.fill(new RoundRectangle2D.Double(x, y, w, h, 6.0, 6.0));
      g2.setColor(new Color(0, 235, 255));
      g2.drawString(text, (float) (x + padX), (float) (y + padY + fm.getAscent()));
    }
  }

  private void paintVertexIndices(
      final Graphics2D g2,
      final Layout layout,
      final AnnotationDocument document,
      final PreviewOptions options) {
    g2.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 10));
    final FontMetrics fm = g2.getFontMetrics();
    for (final AnnotationEntry entry : document.entries()) {
      if (!entry.visible()) {
        continue;
      }
      if (options.highlightZoneKey().isPresent()
          && !options.highlightZoneKey().get().equals(entry.key())) {
        continue;
      }
      final List<NormPoint> handles = AnnotationSelectionEditor.handlePositions(entry);
      for (int i = 0; i < handles.size(); i++) {
        final NormPoint pt = handles.get(i);
        final double sx = this.toOutputX(layout, pt.x());
        final double sy = this.toOutputY(layout, pt.y());
        if (sx < -10 || sy < -10 || sx > layout.outWidth() + 10 || sy > layout.outHeight() + 10) {
          continue;
        }
        final String label = Integer.toString(i);
        final double radius = max(7.0, fm.stringWidth(label) / 2.0 + 3.0);
        g2.setComposite(AlphaComposite.SrcOver);
        g2.setColor(VERTEX_BG);
        g2.fill(new Ellipse2D.Double(sx - radius, sy - radius, radius * 2.0, radius * 2.0));
        g2.setStroke(new BasicStroke(1.3f));
        g2.setColor(VERTEX_BORDER);
        g2.draw(new Ellipse2D.Double(sx - radius, sy - radius, radius * 2.0, radius * 2.0));
        g2.setColor(VERTEX_FG);
        g2.drawString(
            label,
            (float) (sx - fm.stringWidth(label) / 2.0),
            (float) (sy + (fm.getAscent() - fm.getDescent()) / 2.0));
      }
    }
  }

  private double toOutputX(final Layout layout, final double normX) {
    return (normX * layout.origWidth() - layout.pixelCrop().x()) * layout.scale();
  }

  private double toOutputY(final Layout layout, final double normY) {
    return (normY * layout.origHeight() - layout.pixelCrop().y()) * layout.scale();
  }

  private double chooseGridStep(final NormalizedCrop view) {
    final double maxSpan = max(view.width(), view.height());
    if (maxSpan >= 0.5) {
      return 0.1;
    }
    if (maxSpan >= 0.2) {
      return 0.05;
    }
    if (maxSpan >= 0.08) {
      return 0.02;
    }
    return 0.01;
  }

  private String formatGridTick(final double value, final double step) {
    return step >= 0.1
        ? String.format(Locale.ROOT, "%.1f", value)
        : String.format(Locale.ROOT, "%.2f", value);
  }

  private RenderedPng toRenderedPng(
      final BufferedImage image,
      final Layout layout,
      final OptionalDouble gridStep) throws IOException {
    final ByteArrayOutputStream output = new ByteArrayOutputStream(65536);
    if (!ImageIO.write(image, "png", output)) {
      throw new IOException("PNG encoder unavailable");
    }
    return new RenderedPng(
        output.toByteArray(),
        layout.outWidth(),
        layout.outHeight(),
        layout.origWidth(),
        layout.origHeight(),
        layout.scale(),
        layout.cropped(),
        layout.effectiveNormCrop(),
        layout.pixelCrop(),
        gridStep);
  }

  public record NormalizedCrop(double x, double y, double width, double height) {
  }

  public record PixelCrop(int x, int y, int width, int height) {
  }

  public record RenderOptions(OptionalInt maxDimension, Optional<NormalizedCrop> crop) {

    public static RenderOptions fullResolution() {
      return new RenderOptions(OptionalInt.empty(), Optional.empty());
    }
  }

  public record PreviewOptions(
      boolean showLabels,
      boolean showVertexIndices,
      boolean showCoordinateGrid,
      boolean showHidden,
      Optional<String> highlightZoneKey) {
  }

  public record RenderedPng(
      byte[] pngBytes,
      int width,
      int height,
      int originalWidth,
      int originalHeight,
      double scaleFactor,
      boolean cropped,
      NormalizedCrop crop,
      PixelCrop cropPixels,
      OptionalDouble coordinateGridStep) {
  }

  private record Layout(
      int origWidth,
      int origHeight,
      int outWidth,
      int outHeight,
      double scale,
      boolean cropped,
      PixelCrop pixelCrop,
      NormalizedCrop effectiveNormCrop) {
  }
}
