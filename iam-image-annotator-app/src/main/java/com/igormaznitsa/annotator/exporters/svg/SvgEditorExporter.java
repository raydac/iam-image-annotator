package com.igormaznitsa.annotator.exporters.svg;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.util.Base64.getEncoder;
import static java.util.Locale.ROOT;
import static java.util.Objects.requireNonNull;

import com.igormaznitsa.annotator.api.model.AnnotationCoords;
import com.igormaznitsa.annotator.api.model.AnnotationDocument;
import com.igormaznitsa.annotator.api.model.AnnotationEntry;
import com.igormaznitsa.annotator.api.model.AnnotationGroup;
import com.igormaznitsa.annotator.api.model.AnnotationType;
import com.igormaznitsa.annotator.api.model.NormPoint;
import com.igormaznitsa.annotator.api.service.EditorSession;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

public final class SvgEditorExporter {

  private static final double FILL_OPACITY = 0.5d;
  private static final double STROKE_WIDTH = 2.0d;
  private static final double KEYPOINT_RADIUS = 4.5d;

  public void export(final EditorSession session, final Path target) throws IOException {
    requireNonNull(session, "session");
    requireNonNull(target, "target");
    this.writeSvg(target, this.toSvg(session.baseImage(), session.document()));
  }

  public String toSvg(final BufferedImage image, final AnnotationDocument document)
      throws IOException {
    requireNonNull(image, "image");
    requireNonNull(document, "document");
    final StringBuilder svg = new StringBuilder();
    this.appendHeader(svg, image);
    this.appendJpegImage(svg, image);
    this.appendShapes(svg, image.getWidth(), image.getHeight(), document);
    svg.append("</svg>\n");
    return svg.toString();
  }

  private void writeSvg(final Path target, final String svg) throws IOException {
    final Path parent = target.getParent();
    if (parent != null) {
      Files.createDirectories(parent);
    }
    Files.writeString(target, svg, UTF_8);
  }

  private void appendHeader(final StringBuilder svg, final BufferedImage image) {
    svg.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
    svg.append("<svg xmlns=\"http://www.w3.org/2000/svg\"");
    svg.append(" xmlns:xlink=\"http://www.w3.org/1999/xlink\"");
    svg.append(" xmlns:inkscape=\"http://www.inkscape.org/namespaces/inkscape\"");
    svg.append(" width=\"").append(image.getWidth()).append('"');
    svg.append(" height=\"").append(image.getHeight()).append('"');
    svg.append(" viewBox=\"0 0 ").append(image.getWidth()).append(' ')
        .append(image.getHeight()).append("\">\n");
  }

  private void appendJpegImage(final StringBuilder svg, final BufferedImage image)
      throws IOException {
    final String href =
        "data:image/jpeg;base64," + getEncoder().encodeToString(JpegEncoder.encode(image));
    svg.append("  <image width=\"").append(image.getWidth()).append('"');
    svg.append(" height=\"").append(image.getHeight()).append('"');
    svg.append(" href=\"").append(href).append('"');
    svg.append(" xlink:href=\"").append(href).append("\"/>\n");
  }

  private void appendShapes(
      final StringBuilder svg,
      final int imageWidth,
      final int imageHeight,
      final AnnotationDocument document) {
    final Set<String> emittedGroups = new HashSet<>();
    final Set<String> usedIds = new HashSet<>();
    for (final AnnotationEntry entry : document.entries()) {
      if (!entry.visible()) {
        continue;
      }
      final Optional<AnnotationGroup> group = document.findGroupContaining(entry.key());
      if (group.isPresent()) {
        this.appendGroupOnce(
            svg, imageWidth, imageHeight, document, group.get(), emittedGroups, usedIds);
        continue;
      }
      this.appendNamedShape(svg, imageWidth, imageHeight, entry, entry.id(), usedIds);
    }
  }

  private void appendGroupOnce(
      final StringBuilder svg,
      final int imageWidth,
      final int imageHeight,
      final AnnotationDocument document,
      final AnnotationGroup group,
      final Set<String> emittedGroups,
      final Set<String> usedIds) {
    if (!emittedGroups.add(group.key())) {
      return;
    }
    final List<AnnotationEntry> members = this.visibleGroupMembers(document, group);
    if (members.isEmpty()) {
      return;
    }
    svg.append("  <g");
    this.appendObjectName(svg, group.id(), usedIds);
    svg.append(">\n");
    for (final AnnotationEntry member : members) {
      this.appendShapeBody(svg, imageWidth, imageHeight, member, "    ");
    }
    svg.append("  </g>\n");
  }

  private List<AnnotationEntry> visibleGroupMembers(
      final AnnotationDocument document,
      final AnnotationGroup group) {
    final Set<String> memberKeys = Set.copyOf(group.memberKeys());
    return document.entries().stream()
        .filter(AnnotationEntry::visible)
        .filter(entry -> memberKeys.contains(entry.key()))
        .toList();
  }

  private void appendNamedShape(
      final StringBuilder svg,
      final int imageWidth,
      final int imageHeight,
      final AnnotationEntry entry,
      final String objectName,
      final Set<String> usedIds) {
    if (entry.type() == AnnotationType.POSE2D) {
      svg.append("  <g");
      this.appendObjectName(svg, objectName, usedIds);
      svg.append(">\n");
      this.appendShapeBody(svg, imageWidth, imageHeight, entry, "    ");
      svg.append("  </g>\n");
      return;
    }
    this.appendShapeElement(svg, imageWidth, imageHeight, entry, objectName, usedIds, "  ");
  }

  private void appendShapeBody(
      final StringBuilder svg,
      final int imageWidth,
      final int imageHeight,
      final AnnotationEntry entry,
      final String indent) {
    this.appendShapeElement(svg, imageWidth, imageHeight, entry, null, Set.of(), indent);
  }

  private void appendShapeElement(
      final StringBuilder svg,
      final int imageWidth,
      final int imageHeight,
      final AnnotationEntry entry,
      final String objectName,
      final Set<String> usedIds,
      final String indent) {
    switch (entry.type()) {
      case RECTANGLE -> this.appendRectangle(
          svg, imageWidth, imageHeight, entry, objectName, usedIds, indent, true);
      case POLYGON -> this.appendPolygon(
          svg, imageWidth, imageHeight, entry.coords().points(), entry, objectName, usedIds,
          indent);
      case OBB -> this.appendPolygon(
          svg, imageWidth, imageHeight, entry.coords().corners(), entry, objectName, usedIds,
          indent);
      case POSE2D -> this.appendPose(svg, imageWidth, imageHeight, entry, indent);
    }
  }

  private void appendPose(
      final StringBuilder svg,
      final int imageWidth,
      final int imageHeight,
      final AnnotationEntry entry,
      final String indent) {
    this.appendRectangle(svg, imageWidth, imageHeight, entry, null, Set.of(), indent, false);
    this.appendKeypoints(svg, imageWidth, imageHeight, entry, indent);
  }

  private void appendRectangle(
      final StringBuilder svg,
      final int imageWidth,
      final int imageHeight,
      final AnnotationEntry entry,
      final String objectName,
      final Set<String> usedIds,
      final String indent,
      final boolean filled) {
    final AnnotationCoords coords = entry.coords();
    svg.append(indent).append("<rect");
    this.appendOptionalObjectName(svg, objectName, usedIds);
    svg.append(" x=\"").append(this.pixel(coords.x(), imageWidth)).append('"');
    svg.append(" y=\"").append(this.pixel(coords.y(), imageHeight)).append('"');
    svg.append(" width=\"").append(this.pixel(coords.width(), imageWidth)).append('"');
    svg.append(" height=\"").append(this.pixel(coords.height(), imageHeight)).append('"');
    this.appendPaint(svg, entry.fillColorHex(), filled);
    svg.append("/>\n");
  }

  private void appendPolygon(
      final StringBuilder svg,
      final int imageWidth,
      final int imageHeight,
      final List<NormPoint> points,
      final AnnotationEntry entry,
      final String objectName,
      final Set<String> usedIds,
      final String indent) {
    if (points.size() < 3) {
      return;
    }
    svg.append(indent).append("<polygon");
    this.appendOptionalObjectName(svg, objectName, usedIds);
    svg.append(" points=\"").append(this.polygonPoints(points, imageWidth, imageHeight))
        .append('"');
    this.appendPaint(svg, entry.fillColorHex(), true);
    svg.append("/>\n");
  }

  private void appendKeypoints(
      final StringBuilder svg,
      final int imageWidth,
      final int imageHeight,
      final AnnotationEntry entry,
      final String indent) {
    for (final NormPoint point : entry.coords().points()) {
      if (point.visibility() == 0) {
        continue;
      }
      svg.append(indent).append("<circle");
      svg.append(" cx=\"").append(this.pixel(point.x(), imageWidth)).append('"');
      svg.append(" cy=\"").append(this.pixel(point.y(), imageHeight)).append('"');
      svg.append(" r=\"").append(this.formatNumber(KEYPOINT_RADIUS)).append('"');
      this.appendPaint(svg, entry.fillColorHex(), true);
      svg.append("/>\n");
    }
  }

  private void appendPaint(final StringBuilder svg, final String fillColorHex,
                           final boolean filled) {
    if (filled) {
      svg.append(" fill=\"").append(fillColorHex).append('"');
      svg.append(" fill-opacity=\"").append(this.formatNumber(FILL_OPACITY)).append('"');
    } else {
      svg.append(" fill=\"none\"");
    }
    svg.append(" stroke=\"").append(fillColorHex).append('"');
    svg.append(" stroke-width=\"").append(this.formatNumber(STROKE_WIDTH)).append('"');
  }

  private void appendOptionalObjectName(
      final StringBuilder svg,
      final String objectName,
      final Set<String> usedIds) {
    if (objectName != null) {
      this.appendObjectName(svg, objectName, usedIds);
    }
  }

  private void appendObjectName(
      final StringBuilder svg,
      final String objectName,
      final Set<String> usedIds) {
    svg.append(" id=\"").append(this.escapeXml(this.uniqueObjectId(objectName, usedIds)))
        .append('"');
    svg.append(" inkscape:label=\"").append(this.escapeXml(objectName)).append('"');
  }

  private String uniqueObjectId(final String objectName, final Set<String> usedIds) {
    final String base = this.svgId(objectName);
    String candidate = base;
    int suffix = 2;
    while (!usedIds.add(candidate)) {
      candidate = base + '_' + suffix;
      suffix++;
    }
    return candidate;
  }

  private String svgId(final String objectName) {
    if (objectName.isEmpty()) {
      return "shape";
    }
    final char first = objectName.charAt(0);
    return Character.isLetter(first) || first == '_' ? objectName : "shape_" + objectName;
  }

  private String polygonPoints(
      final List<NormPoint> points,
      final int imageWidth,
      final int imageHeight) {
    return points.stream()
        .map(point -> this.pixel(point.x(), imageWidth) + ',' + this.pixel(point.y(), imageHeight))
        .reduce((left, right) -> left + ' ' + right)
        .orElse("");
  }

  private String pixel(final double normalized, final int size) {
    return this.formatNumber(normalized * size);
  }

  private String formatNumber(final double value) {
    return String.format(ROOT, "%.3f", value);
  }

  private String escapeXml(final String value) {
    return value
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;");
  }
}
