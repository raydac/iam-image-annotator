package com.igormaznitsa.annotator.ui;

import static java.util.Objects.requireNonNull;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.prefs.BackingStoreException;
import java.util.prefs.Preferences;

public final class RecentFoldersPreferences {

  static final int MAX_RECENT_FOLDERS = 5;

  private static final String RECENT_FOLDERS_KEY = "recentFolders";
  private static final Preferences PREFERENCES =
      Preferences.userNodeForPackage(RecentFoldersPreferences.class);

  private RecentFoldersPreferences() {
  }

  public static List<Path> recentFolders() {
    return loadStoredFolders().paths();
  }

  public static void rememberOpenedFolder(final Path folder) {
    requireNonNull(folder, "folder");
    if (!Files.isDirectory(folder)) {
      return;
    }
    final Path normalized = folder.toAbsolutePath().normalize();
    final List<Path> updated = new ArrayList<>();
    updated.add(normalized);
    loadStoredFolders().paths().stream()
        .filter(path -> !path.equals(normalized))
        .forEach(updated::add);
    persist(trimToMax(updated));
  }

  public static void forgetFolder(final Path folder) {
    requireNonNull(folder, "folder");
    final Path normalized = folder.toAbsolutePath().normalize();
    final List<Path> updated = loadStoredFolders().paths().stream()
        .filter(path -> !path.equals(normalized))
        .toList();
    persist(updated);
  }

  static void clearForTests() {
    PREFERENCES.remove(RECENT_FOLDERS_KEY);
    try {
      PREFERENCES.flush();
    } catch (final BackingStoreException ignored) {
      // Test cleanup best-effort only.
    }
  }

  private static StoredFolders loadStoredFolders() {
    final String raw = PREFERENCES.get(RECENT_FOLDERS_KEY, "");
    if (raw.isBlank()) {
      return StoredFolders.empty();
    }
    final List<Path> valid = new ArrayList<>();
    boolean pruned = false;
    for (final String entry : raw.split("\n")) {
      if (entry.isBlank()) {
        continue;
      }
      try {
        final Path path = Path.of(entry).toAbsolutePath().normalize();
        if (!Files.isDirectory(path)) {
          pruned = true;
          continue;
        }
        if (valid.stream().anyMatch(path::equals)) {
          continue;
        }
        valid.add(path);
      } catch (final RuntimeException ignored) {
        pruned = true;
      }
      if (valid.size() >= MAX_RECENT_FOLDERS) {
        break;
      }
    }
    if (pruned) {
      persist(valid);
    }
    return new StoredFolders(valid);
  }

  private static List<Path> trimToMax(final List<Path> folders) {
    return folders.stream().limit(MAX_RECENT_FOLDERS).toList();
  }

  private static void persist(final List<Path> folders) {
    final String encoded = String.join("\n", folders.stream()
        .map(path -> path.toAbsolutePath().normalize().toString())
        .toList());
    PREFERENCES.put(RECENT_FOLDERS_KEY, encoded);
    try {
      PREFERENCES.flush();
    } catch (final BackingStoreException exception) {
      throw new IllegalStateException("Unable to save recent folders", exception);
    }
  }

  private record StoredFolders(List<Path> paths) {

    private static StoredFolders empty() {
      return new StoredFolders(List.of());
    }
  }
}