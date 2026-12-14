package com.igormaznitsa.annotator.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import picocli.CommandLine;

final class AnnotatorCliTest {

  private static ExecutionResult execute(final String... args) {
    final AtomicReference<LaunchConfiguration> captured = new AtomicReference<>();
    final StringWriter out = new StringWriter();
    final StringWriter err = new StringWriter();
    final CommandLine cmd = AnnotatorCli.createCommandLine(config -> {
      captured.set(config);
      return CommandLine.ExitCode.OK;
    });
    cmd.setOut(new PrintWriter(out));
    cmd.setErr(new PrintWriter(err));
    final int code = cmd.execute(args);
    return new ExecutionResult(code, captured.get(), out.toString(), err.toString());
  }

  private static void writeImage(final Path path, final String format) throws IOException {
    final BufferedImage image = new BufferedImage(16, 16, BufferedImage.TYPE_INT_RGB);
    final Graphics2D g2 = image.createGraphics();
    try {
      g2.setColor(Color.CYAN);
      g2.fillRect(0, 0, 16, 16);
    } finally {
      g2.dispose();
    }
    ImageIO.write(image, format, path.toFile());
  }

  @Test
  void runsWithNoArgumentsInGuiMode() {
    final ExecutionResult result = execute();
    assertEquals(0, result.exitCode());
    assertNotNull(result.config());
    assertFalse(result.config().mcpEnabled());
    assertFalse(result.config().headless());
    assertTrue(result.config().initialFolder().isEmpty());
    assertTrue(result.config().initialImages().isEmpty());
  }

  @Test
  void printsStandardHelpAndVersionWithoutLaunching() {
    final ExecutionResult help = execute("--help");
    assertEquals(0, help.exitCode());
    assertNull(help.config());
    assertTrue(help.stdout().contains("--mcp"));
    assertTrue(help.stdout().contains("--folder"));
    assertTrue(help.stdout().contains("--image"));

    final ExecutionResult version = execute("--version");
    assertEquals(0, version.exitCode());
    assertNull(version.config());
    assertTrue(version.stdout().contains("IAM Image Annotator"));
  }

  @Test
  void parsesFolderImagesMcpAndHeadlessFlags(@TempDir final Path tempDir) throws IOException {
    final Path img1 = tempDir.resolve("first.png");
    final Path img2 = tempDir.resolve("second.jpg");
    writeImage(img1, "png");
    writeImage(img2, "jpg");

    final ExecutionResult result = execute(
        "--mcp",
        "--headless",
        "-f", tempDir.toString(),
        "-i", "first.png",
        "--image", img2.toString());

    assertEquals(0, result.exitCode());
    assertNotNull(result.config());
    assertTrue(result.config().mcpEnabled());
    assertTrue(result.config().headless());
    assertEquals(tempDir.toAbsolutePath().normalize(),
        result.config().initialFolder().orElseThrow());
    assertEquals(
        List.of(img1.toAbsolutePath().normalize(), img2.toAbsolutePath().normalize()),
        result.config().initialImages());
  }

  @Test
  void parsesPositionalDirectoryAndPositionalImageFile(@TempDir final Path tempDir)
      throws IOException {
    final Path imagePath = tempDir.resolve("sample.png");
    writeImage(imagePath, "png");

    final ExecutionResult folderArg = execute(tempDir.toString());
    assertEquals(0, folderArg.exitCode());
    assertEquals(tempDir.toAbsolutePath().normalize(),
        folderArg.config().initialFolder().orElseThrow());
    assertTrue(folderArg.config().initialImages().isEmpty());

    final ExecutionResult fileArg = execute(imagePath.toString());
    assertEquals(0, fileArg.exitCode());
    assertEquals(tempDir.toAbsolutePath().normalize(),
        fileArg.config().initialFolder().orElseThrow());
    assertEquals(List.of(imagePath.toAbsolutePath().normalize()),
        fileArg.config().initialImages());
  }

  @Test
  void rejectsInvalidOptionsAndConflictingPaths(@TempDir final Path tempDir) throws IOException {
    final Path txt = Files.writeString(tempDir.resolve("notes.txt"), "hello");

    final ExecutionResult headlessAlone = execute("--headless");
    assertEquals(CommandLine.ExitCode.USAGE, headlessAlone.exitCode());
    assertTrue(headlessAlone.stderr().contains("--headless requires --mcp"));

    final ExecutionResult unknownFlag = execute("--mpc");
    assertEquals(CommandLine.ExitCode.USAGE, unknownFlag.exitCode());
    assertTrue(unknownFlag.stderr().contains("--mcp"));

    final ExecutionResult duplicateFolder = execute("-f", tempDir.toString(), tempDir.toString());
    assertEquals(CommandLine.ExitCode.USAGE, duplicateFolder.exitCode());

    final ExecutionResult badFile = execute(txt.toString());
    assertEquals(CommandLine.ExitCode.USAGE, badFile.exitCode());

    final ExecutionResult missingFolder =
        execute("--folder", tempDir.resolve("missing").toString());
    assertEquals(CommandLine.ExitCode.USAGE, missingFolder.exitCode());

    final ExecutionResult bothMcpModes = execute("--mcp", "--mcp-http");
    assertEquals(CommandLine.ExitCode.USAGE, bothMcpModes.exitCode());

    final ExecutionResult portWithoutHttp = execute("--mcp-port", "9000");
    assertEquals(CommandLine.ExitCode.USAGE, portWithoutHttp.exitCode());

    final ExecutionResult tokenWithoutHttp = execute("--mcp-token", "abc");
    assertEquals(CommandLine.ExitCode.USAGE, tokenWithoutHttp.exitCode());

    final ExecutionResult badPort = execute("--mcp-http", "--mcp-port", "70000");
    assertEquals(CommandLine.ExitCode.USAGE, badPort.exitCode());
  }

  @Test
  void parsesMcpHttpPortTokenAndHeadlessOptions() {
    final ExecutionResult defaults = execute("--mcp-http");
    assertEquals(0, defaults.exitCode());
    assertFalse(defaults.config().mcpEnabled());
    assertTrue(defaults.config().mcpHttpEnabled());
    assertEquals(39271, defaults.config().mcpHttpPort());
    assertTrue(defaults.config().mcpHttpToken().isEmpty());
    assertFalse(defaults.config().headless());

    final ExecutionResult custom = execute(
        "--mcp-http", "--mcp-port", "8765", "--mcp-token", "my-secret", "--headless");
    assertEquals(0, custom.exitCode());
    assertTrue(custom.config().mcpHttpEnabled());
    assertEquals(8765, custom.config().mcpHttpPort());
    assertEquals("my-secret", custom.config().mcpHttpToken().orElseThrow());
    assertTrue(custom.config().headless());
  }

  private record ExecutionResult(
      int exitCode,
      LaunchConfiguration config,
      String stdout,
      String stderr) {
  }
}
