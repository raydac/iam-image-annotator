package com.igormaznitsa.annotator.ui.tree;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.igormaznitsa.annotator.ui.icons.IconService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class FileTreePanelTest {

  @Test
  void opensFolderFiltersAllowedImagesAndSupportsSelectionAndRefresh(@TempDir final Path tempDir)
      throws IOException {
    final Path sub = Files.createDirectories(tempDir.resolve("sub"));
    final Path png = Files.write(tempDir.resolve("beta.png"), new byte[] {1});
    final Path jpg = Files.write(tempDir.resolve("Alpha.jpg"), new byte[] {1});
    final Path nestedJpeg = Files.write(sub.resolve("gamma.jpeg"), new byte[] {1});
    Files.writeString(tempDir.resolve("notes.txt"), "ignored");
    Files.write(tempDir.resolve("extra.dot.png"), new byte[] {1});

    final FileTreePanel panel = new FileTreePanel(new IconService());
    assertFalse(panel.hasOpenFolder());
    assertTrue(panel.rootFolder().isEmpty());
    assertTrue(panel.imagePaths().isEmpty());

    assertThrows(IOException.class, () -> panel.openFolder(png));

    panel.openFolder(tempDir);
    assertTrue(panel.hasOpenFolder());
    assertEquals(tempDir, panel.rootFolder().orElseThrow());
    assertEquals(List.of(jpg, png, nestedJpeg), panel.imagePaths());

    panel.selectPaths(List.of(png, nestedJpeg));
    assertEquals(List.of(png, nestedJpeg), panel.selectedPaths());

    panel.reveal(jpg);
    assertEquals(List.of(jpg), panel.selectedPaths());

    final Path added = Files.write(tempDir.resolve("delta.png"), new byte[] {1});
    Files.delete(png);
    panel.refresh();
    assertEquals(List.of(jpg, added, nestedJpeg), panel.imagePaths());
    assertEquals(List.of(jpg), panel.selectedPaths());

    panel.showNoFolderPlaceholder();
    assertFalse(panel.hasOpenFolder());
    assertTrue(panel.selectedPaths().isEmpty());
  }
}
