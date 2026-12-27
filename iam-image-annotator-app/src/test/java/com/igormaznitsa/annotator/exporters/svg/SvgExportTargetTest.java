package com.igormaznitsa.annotator.exporters.svg;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class SvgExportTargetTest {

  @Test
  void keepsNameWhenUserTypedAnExtension() {
    assertEquals(Path.of("drawing.svg"), SvgExportTarget.resolve(Path.of("drawing.svg")));
    assertEquals(Path.of("drawing.SVG"), SvgExportTarget.resolve(Path.of("drawing.SVG")));
    assertEquals(Path.of("drawing.backup"), SvgExportTarget.resolve(Path.of("drawing.backup")));
  }

  @Test
  void addsSvgWhenUserTypedNoExtension() {
    assertEquals(Path.of("drawing.svg"), SvgExportTarget.resolve(Path.of("drawing")));
    assertEquals(Path.of("drawing.svg"), SvgExportTarget.resolve(Path.of("drawing.")));
  }
}
