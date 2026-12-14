import com.igormaznitsa.annotator.cli.AnnotatorCli;
import com.igormaznitsa.annotator.cli.LaunchConfiguration;
import com.igormaznitsa.annotator.mcp.EditorMcpFacade;
import com.igormaznitsa.annotator.mcp.EditorMcpHost;
import com.igormaznitsa.annotator.mcp.HeadlessEditorMcpHost;
import com.igormaznitsa.annotator.mcp.McpHttpServer;
import com.igormaznitsa.annotator.mcp.McpProtocolServer;
import com.igormaznitsa.annotator.mcp.McpStdioTransport;
import com.igormaznitsa.annotator.mcp.McpToolRegistry;
import com.igormaznitsa.annotator.mcp.SwingEditorMcpHost;
import com.igormaznitsa.annotator.ui.MainFrame;
import com.igormaznitsa.annotator.ui.dialog.SettingsDialog;
import java.awt.GraphicsEnvironment;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.InvocationTargetException;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import picocli.CommandLine;

public final class IamImageAnnotator {

  private IamImageAnnotator() {
  }

  public static void main(final String[] args) {
    final AtomicBoolean keepAliveForGui = new AtomicBoolean(false);
    final CommandLine commandLine = AnnotatorCli.createCommandLine(config -> {
      if (config.mcpEnabled()) {
        return runMcpStdioMode(config);
      }
      if (config.mcpHttpEnabled()) {
        return runMcpHttpMode(config, keepAliveForGui);
      }
      keepAliveForGui.set(true);
      launchGuiOnly(config);
      return CommandLine.ExitCode.OK;
    });

    final int exitCode = commandLine.execute(args);
    if (!keepAliveForGui.get() || exitCode != CommandLine.ExitCode.OK) {
      System.exit(exitCode);
    }
  }

  private static void launchGuiOnly(final LaunchConfiguration config) {
    SwingUtilities.invokeLater(() -> {
      SettingsDialog.installStartupLookAndFeel();
      final MainFrame frame = new MainFrame();
      frame.setLocationRelativeTo(null);
      openStartupTargetsOnFrame(frame, config);
      frame.setVisible(true);
    });
  }

  private static void openStartupTargetsOnFrame(
      final MainFrame frame,
      final LaunchConfiguration config) {
    config.initialFolder().ifPresent(folder -> {
      try {
        frame.openFolderProgrammatically(folder);
      } catch (final IOException exception) {
        frame.showError("Unable to open folder: " + exception.getMessage());
      }
    });
    for (final Path imagePath : config.initialImages()) {
      try {
        frame.attachLoadedSession(frame.loadSessionFromDisk(imagePath));
      } catch (final IOException exception) {
        frame.showError("Unable to open image " + imagePath.getFileName()
            + ": " + exception.getMessage());
      }
    }
  }

  private static int runMcpStdioMode(final LaunchConfiguration config) {
    final InputStream mcpInput = System.in;
    final OutputStream mcpOutput = System.out;
    System.setOut(System.err);

    final EditorMcpHost host;
    try {
      host = createAndInitializeMcpHost(config);
    } catch (final Exception exception) {
      System.err.println("Failed to start IAM Image Annotator MCP mode: " + exception.getMessage());
      return CommandLine.ExitCode.SOFTWARE;
    }

    final McpProtocolServer server = createProtocolServer(host);
    final McpStdioTransport transport = new McpStdioTransport(mcpInput, mcpOutput);

    try {
      server.serve(transport);
      return CommandLine.ExitCode.OK;
    } catch (final IOException exception) {
      System.err.println("MCP stdio transport error: " + exception.getMessage());
      return CommandLine.ExitCode.SOFTWARE;
    } finally {
      host.dispose();
    }
  }

  private static int runMcpHttpMode(
      final LaunchConfiguration config,
      final AtomicBoolean keepAliveForGui) {
    final EditorMcpHost host;
    try {
      host = createAndInitializeMcpHost(config);
    } catch (final Exception exception) {
      System.err.println(
          "Failed to start IAM Image Annotator MCP HTTP mode: " + exception.getMessage());
      return CommandLine.ExitCode.SOFTWARE;
    }

    final McpProtocolServer protocolServer = createProtocolServer(host);
    final McpHttpServer httpServer;
    try {
      httpServer = new McpHttpServer(protocolServer, config.mcpHttpPort(), config.mcpHttpToken());
      httpServer.start();
    } catch (final IOException exception) {
      host.dispose();
      System.err.println("Failed to bind MCP HTTP server: " + exception.getMessage());
      return CommandLine.ExitCode.SOFTWARE;
    }

    final CountDownLatch shutdownLatch = new CountDownLatch(1);
    Runtime.getRuntime().addShutdownHook(new Thread(() -> {
      httpServer.close();
      shutdownLatch.countDown();
    }, "iam-annotator-mcp-http-shutdown"));

    final String status = "MCP HTTP listening on " + httpServer.endpointUrl();
    host.setStatusText(status);
    System.out.println(status);

    if (!host.isHeadless()) {
      keepAliveForGui.set(true);
      return CommandLine.ExitCode.OK;
    }

    try {
      shutdownLatch.await();
    } catch (final InterruptedException exception) {
      Thread.currentThread().interrupt();
    } finally {
      httpServer.close();
      host.dispose();
    }
    return CommandLine.ExitCode.OK;
  }

  private static McpProtocolServer createProtocolServer(final EditorMcpHost host) {
    final EditorMcpFacade facade = new EditorMcpFacade(host);
    return new McpProtocolServer(facade, new McpToolRegistry(facade));
  }

  private static EditorMcpHost createAndInitializeMcpHost(final LaunchConfiguration config)
      throws Exception {
    final EditorMcpHost host = createMcpHost(config);
    try {
      if (config.initialFolder().isPresent()) {
        host.openFolder(config.initialFolder().get());
      }
      for (final Path imagePath : config.initialImages()) {
        host.openImage(imagePath);
      }
      return host;
    } catch (final Exception exception) {
      host.dispose();
      throw exception;
    }
  }

  private static EditorMcpHost createMcpHost(final LaunchConfiguration config)
      throws InterruptedException, InvocationTargetException {
    if (config.headless() || GraphicsEnvironment.isHeadless()) {
      return new HeadlessEditorMcpHost();
    }
    final AtomicReference<MainFrame> frameRef = new AtomicReference<>();
    SwingUtilities.invokeAndWait(() -> {
      SettingsDialog.installStartupLookAndFeel();
      final MainFrame frame = new MainFrame();
      frame.setLocationRelativeTo(null);
      frame.setVisible(true);
      frameRef.set(frame);
    });
    return new SwingEditorMcpHost(frameRef.get());
  }
}
