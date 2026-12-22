package com.igormaznitsa.annotator.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class RecentFoldersPreferencesTest {

  @TempDir
  private Path tempDir;

  @AfterEach
  void clearPreferences() {
    RecentFoldersPreferences.clearForTests();
  }

  @Test
  void remembersMostRecentlyOpenedFolderFirst() throws Exception {
    final Path first = Files.createDirectories(this.tempDir.resolve("alpha"));
    final Path second = Files.createDirectories(this.tempDir.resolve("beta"));

    RecentFoldersPreferences.rememberOpenedFolder(first);
    RecentFoldersPreferences.rememberOpenedFolder(second);

    assertEquals(List.of(second, first), RecentFoldersPreferences.recentFolders());
  }

  @Test
  void movesReopenedFolderToFrontWithoutDuplicates() throws Exception {
    final Path first = Files.createDirectories(this.tempDir.resolve("alpha"));
    final Path second = Files.createDirectories(this.tempDir.resolve("beta"));
    final Path third = Files.createDirectories(this.tempDir.resolve("gamma"));

    RecentFoldersPreferences.rememberOpenedFolder(first);
    RecentFoldersPreferences.rememberOpenedFolder(second);
    RecentFoldersPreferences.rememberOpenedFolder(third);
    RecentFoldersPreferences.rememberOpenedFolder(first);

    assertEquals(List.of(first, third, second), RecentFoldersPreferences.recentFolders());
  }

  @Test
  void keepsOnlyLatestFiveFolders() throws Exception {
    for (int index = 0; index < 6; index++) {
      RecentFoldersPreferences.rememberOpenedFolder(
          Files.createDirectories(this.tempDir.resolve("folder-" + index)));
    }

    final List<Path> recent = RecentFoldersPreferences.recentFolders();
    assertEquals(RecentFoldersPreferences.MAX_RECENT_FOLDERS, recent.size());
    assertEquals("folder-5", recent.getFirst().getFileName().toString());
    assertEquals("folder-1", recent.getLast().getFileName().toString());
    assertTrue(recent.stream().noneMatch(path -> path.getFileName().toString().equals("folder-0")));
  }

  @Test
  void forgetFolderRemovesEntry() throws Exception {
    final Path folder = Files.createDirectories(this.tempDir.resolve("alpha"));
    RecentFoldersPreferences.rememberOpenedFolder(folder);

    RecentFoldersPreferences.forgetFolder(folder);

    assertTrue(RecentFoldersPreferences.recentFolders().isEmpty());
  }
}