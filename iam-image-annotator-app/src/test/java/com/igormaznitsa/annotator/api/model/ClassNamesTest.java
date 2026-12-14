package com.igormaznitsa.annotator.api.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import org.junit.jupiter.api.Test;

final class ClassNamesTest {

  @Test
  void normalizesValidClassNamesAndRejectsInvalidOnes() {
    assertEquals("car_01-v2.5", ClassNames.normalize("  car_01-v2.5  "));
    assertEquals("ClassA", ClassNames.normalize("ClassA"));

    assertThrows(NullPointerException.class, () -> ClassNames.normalize(null));
    assertThrows(IllegalArgumentException.class, () -> ClassNames.normalize(""));
    assertThrows(IllegalArgumentException.class, () -> ClassNames.normalize("   "));
    assertThrows(IllegalArgumentException.class, () -> ClassNames.normalize("two words"));
    assertThrows(IllegalArgumentException.class, () -> ClassNames.normalize("bad/name"));
    assertThrows(IllegalArgumentException.class, () -> ClassNames.normalize("name!"));
  }

  @Test
  void matchesClassNamesCaseInsensitivelyAfterTrimming() {
    assertTrue(ClassNames.matchesIgnoreCase("  Coin_1 ", "coin_1"));
    assertFalse(ClassNames.matchesIgnoreCase("coin_1", "coin_2"));
    assertThrows(IllegalArgumentException.class,
        () -> ClassNames.matchesIgnoreCase("ok", "bad name"));
  }

  @Test
  void normalizesHexColorsAndRejectsMalformedValues() {
    assertEquals("#00FF88", ClassNames.normalizeColor(" #00ff88 "));
    assertEquals("#12ABEF", ClassNames.normalizeColor("#12abef"));

    assertThrows(NullPointerException.class, () -> ClassNames.normalizeColor(null));
    assertThrows(IllegalArgumentException.class, () -> ClassNames.normalizeColor("FF0000"));
    assertThrows(IllegalArgumentException.class, () -> ClassNames.normalizeColor("#FFF"));
    assertThrows(IllegalArgumentException.class, () -> ClassNames.normalizeColor("#GGGGGG"));
    assertThrows(IllegalArgumentException.class, () -> ClassNames.normalizeColor("#1234567"));
  }

  @Test
  void generatesDeterministicBrightEnoughAutoColor() {
    final String first = ClassNames.autoColor("Vehicle");
    final String second = ClassNames.autoColor("  vehicle  ");
    assertEquals(first, second);
    final Color decoded = Color.decode(first);
    assertTrue(decoded.getRed() >= 64);
    assertTrue(decoded.getGreen() >= 64);
    assertTrue(decoded.getBlue() >= 64);
  }
}
