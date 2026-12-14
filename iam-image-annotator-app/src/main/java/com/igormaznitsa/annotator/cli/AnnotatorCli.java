package com.igormaznitsa.annotator.cli;

import static java.util.Objects.requireNonNull;
import static java.util.Optional.ofNullable;

import com.igormaznitsa.annotator.api.service.AllowedImageFiles;
import com.igormaznitsa.annotator.mcp.McpHttpServer;
import com.igormaznitsa.annotator.ui.MainFrame;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Callable;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.IVersionProvider;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.ParameterException;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.Spec;

@Command(
    name = "iam-image-annotator",
    mixinStandardHelpOptions = true,
    versionProvider = AnnotatorCli.VersionProvider.class,
    description = "Desktop image annotation editor with embedded PNG metadata and stdio/HTTP MCP server."
)
public final class AnnotatorCli implements Callable<Integer> {

  private final LaunchHandler handler;

  @Spec
  private CommandSpec spec;

  @Option(
      names = {"-f", "--folder"},
      paramLabel = "DIR",
      description = "Open the specified directory in the file tree on startup."
  )
  private Path folder;

  @Option(
      names = {"-i", "--image"},
      paramLabel = "FILE",
      description = "Open the specified PNG/JPG/JPEG image in an editor tab on startup (repeatable)."
  )
  private List<Path> images = new ArrayList<>();

  @Option(
      names = {"--mcp"},
      description = "Start the stdio Model Context Protocol (MCP) JSON-RPC server."
  )
  private boolean mcp;

  @Option(
      names = {"--mcp-http"},
      description = "Start an embedded localhost HTTP MCP server on http://127.0.0.1:<port>/mcp."
  )
  private boolean mcpHttp;

  @Option(
      names = {"--mcp-port"},
      paramLabel = "PORT",
      description = "Port for --mcp-http (1..65535, default " + McpHttpServer.DEFAULT_PORT + ")."
  )
  private Integer mcpPort;

  @Option(
      names = {"--mcp-token"},
      paramLabel = "TOKEN",
      description = "Optional Bearer token required by --mcp-http requests."
  )
  private String mcpToken;

  @Option(
      names = {"--headless"},
      description = "Run MCP mode without opening the Swing desktop window (requires --mcp or --mcp-http)."
  )
  private boolean headless;

  @Parameters(
      index = "0",
      arity = "0..1",
      paramLabel = "PATH",
      description = "Optional initial folder or image file to open on startup."
  )
  private Path targetPath;

  public AnnotatorCli(final LaunchHandler handler) {
    this.handler = requireNonNull(handler, "handler");
  }

  public static CommandLine createCommandLine(final LaunchHandler handler) {
    return new CommandLine(new AnnotatorCli(handler))
        .setCaseInsensitiveEnumValuesAllowed(true);
  }

  @Override
  public Integer call() throws Exception {
    this.validateModeFlags();
    final int resolvedPort = this.resolveHttpPort();
    final Optional<String> resolvedToken = this.resolveHttpToken();
    final Path resolvedFolder = this.resolveInitialFolder();
    final List<Path> resolvedImages = this.resolveInitialImages(resolvedFolder);
    return this.handler.launch(new LaunchConfiguration(
        this.mcp,
        this.mcpHttp,
        resolvedPort,
        resolvedToken,
        this.headless,
        ofNullable(resolvedFolder),
        resolvedImages));
  }

  private void validateModeFlags() {
    if (this.mcp && this.mcpHttp) {
      throw this.parameterError("Specify either --mcp (stdio) or --mcp-http (HTTP), not both");
    }
    if (this.headless && !this.mcp && !this.mcpHttp) {
      throw this.parameterError("--headless requires --mcp or --mcp-http");
    }
    if (!this.mcpHttp && this.mcpPort != null) {
      throw this.parameterError("--mcp-port requires --mcp-http");
    }
    if (!this.mcpHttp && this.mcpToken != null) {
      throw this.parameterError("--mcp-token requires --mcp-http");
    }
  }

  private int resolveHttpPort() {
    if (this.mcpPort == null) {
      return McpHttpServer.DEFAULT_PORT;
    }
    if (this.mcpPort < 1 || this.mcpPort > 65535) {
      throw this.parameterError("--mcp-port must be between 1 and 65535: " + this.mcpPort);
    }
    return this.mcpPort;
  }

  private Optional<String> resolveHttpToken() {
    if (this.mcpToken == null) {
      return Optional.empty();
    }
    final String stripped = this.mcpToken.strip();
    if (stripped.isEmpty()) {
      throw this.parameterError("--mcp-token must not be blank");
    }
    return Optional.of(stripped);
  }

  private Path resolveInitialFolder() {
    Path resolved = null;
    if (this.folder != null) {
      resolved = this.normalize(this.folder);
      if (!Files.isDirectory(resolved)) {
        throw this.parameterError("Folder does not exist or is not a directory: " + resolved);
      }
    }

    if (this.targetPath != null) {
      final Path target = this.normalize(this.targetPath);
      if (!Files.exists(target)) {
        throw this.parameterError("Path does not exist: " + target);
      }
      if (Files.isDirectory(target)) {
        if (resolved != null) {
          throw this.parameterError(
              "Specify either --folder or a positional directory path, not both");
        }
        return target;
      }
      if (!AllowedImageFiles.isAllowed(target)) {
        throw this.parameterError("Unsupported image file: " + target);
      }
      if (resolved == null) {
        return target.getParent();
      }
    }
    return resolved;
  }

  private List<Path> resolveInitialImages(final Path resolvedFolder) {
    final Set<Path> resolved = new LinkedHashSet<>();
    if (this.targetPath != null) {
      final Path target = this.normalize(this.targetPath);
      if (Files.isRegularFile(target)) {
        resolved.add(target);
      }
    }
    for (final Path image : this.images) {
      final Path candidate = this.resolveImagePath(image, resolvedFolder);
      if (!Files.isRegularFile(candidate) || !AllowedImageFiles.isAllowed(candidate)) {
        throw this.parameterError("Unsupported or missing image file: " + candidate);
      }
      resolved.add(candidate);
    }
    return List.copyOf(resolved);
  }

  private Path resolveImagePath(final Path raw, final Path baseFolder) {
    if (raw.isAbsolute() || baseFolder == null) {
      return this.normalize(raw);
    }
    return this.normalize(baseFolder.resolve(raw));
  }

  private Path normalize(final Path path) {
    return path.toAbsolutePath().normalize();
  }

  private ParameterException parameterError(final String message) {
    return new ParameterException(this.spec.commandLine(), message);
  }

  @FunctionalInterface
  public interface LaunchHandler {

    int launch(LaunchConfiguration configuration) throws Exception;
  }

  public static final class VersionProvider implements IVersionProvider {

    @Override
    public String[] getVersion() {
      return new String[] {MainFrame.appTitle() + " " + MainFrame.appVersion()};
    }
  }
}
