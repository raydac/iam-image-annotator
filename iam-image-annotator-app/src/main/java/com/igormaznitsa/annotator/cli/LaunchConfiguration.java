package com.igormaznitsa.annotator.cli;

import static java.util.Objects.requireNonNull;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

public record LaunchConfiguration(
    boolean mcpEnabled,
    boolean mcpHttpEnabled,
    int mcpHttpPort,
    Optional<String> mcpHttpToken,
    boolean headless,
    Optional<Path> initialFolder,
    List<Path> initialImages) {

  public LaunchConfiguration {
    requireNonNull(mcpHttpToken, "mcpHttpToken");
    requireNonNull(initialFolder, "initialFolder");
    initialImages = List.copyOf(requireNonNull(initialImages, "initialImages"));
  }
}
