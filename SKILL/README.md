# IAM Image Annotator MCP Skills

This directory contains Agent Skills for operating **IAM Image Annotator** over its built-in stdio MCP interface
(`--mcp`).

## Available Skills

| Skill                            | Directory                                                                          | Focus                                                                                                                                                                                                                                                      |
|----------------------------------|------------------------------------------------------------------------------------|------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `iam-annotator-mcp`              | [iam-annotator-mcp/SKILL.md](iam-annotator-mcp/SKILL.md)                           | Core editor control: workspace/folder/image discovery, fetching pure Base64 PNG images without zones, visual QA previews, reading/editing/replacing JSON zones & class names, geometry/vertex/layer/Magic Wand tools, view toggles, undo/redo, save/close. |
| `iam-annotator-dataset-workflow` | [iam-annotator-dataset-workflow/SKILL.md](iam-annotator-dataset-workflow/SKILL.md) | Dataset-scale workflows: inspecting marked vs non-marked images and class lists, auditing/renaming classes across images, batch annotation loops, and exporting YOLO (bounding/OBB/segment) or JSON datasets.                                              |

## Launching the MCP Server (HTTP, JAR, Maven, or Windows EXE)

The editor ships with a Picocli CLI (`--help`, `--version`) supporting both **localhost Streamable HTTP (`--mcp-http`)**
and **stdio (`--mcp`)**:

### 0. Localhost Streamable HTTP (`--mcp-http` — attach AI to an already-open desktop editor)

Start the desktop editor yourself (works with the shaded JAR, Maven, **and** the Windows GUI `.exe` with no console
window):

```bash
java -Xmx4g -jar iam-image-annotator-app/target/iam-image-annotator-app-1.0.0-SNAPSHOT.jar --mcp-http -f /path/to/images
# Or with optional custom port and Bearer token:
java -Xmx4g -jar iam-image-annotator-app/target/iam-image-annotator-app-1.0.0-SNAPSHOT.jar --mcp-http --mcp-port 39271 --mcp-token my-secret
```

Then connect your MCP client to `http://127.0.0.1:39271/mcp`:

```json
{
  "mcpServers": {
    "iam-image-annotator": {
      "url": "http://127.0.0.1:39271/mcp"
    }
  }
}
```

### 1. Stdio — Shaded JAR (recommended for client-spawned MCP, cross-platform)

Build once:

```bash
mvn package
```

MCP client configuration (e.g., Cursor `.cursor/mcp.json` or Claude Desktop):

```json
{
  "mcpServers": {
    "iam-image-annotator": {
      "command": "java",
      "args": [
        "-Xmx4g",
        "-jar",
        "/absolute/path/to/iam-image-annotator-app/target/iam-image-annotator-app-1.0.0-SNAPSHOT.jar",
        "--mcp"
      ]
    }
  }
}
```

### 2. Maven (development, directly from source checkout)

Compile first so Maven does not emit compilation output on `stdout` during MCP startup:

```bash
mvn -pl iam-image-annotator-app compile
```

Then run via the `mcp` Maven profile (uses `exec:java` with `-q` so `stdin`/`stdout` stay clean JSON-RPC 2.0):

```bash
mvn -q -Pmcp -pl iam-image-annotator-app exec:java
```

Pass extra CLI flags through `-Dmcp.args` (and set `MAVEN_OPTS=-Xmx4g` for large images):

```json
{
  "mcpServers": {
    "iam-image-annotator": {
      "command": "mvn",
      "cwd": "/absolute/path/to/iam-image-annotator",
      "env": {
        "MAVEN_OPTS": "-Xmx4g"
      },
      "args": [
        "-q",
        "-Pmcp",
        "-pl",
        "iam-image-annotator-app",
        "exec:java",
        "-Dmcp.args=--mcp -f /absolute/path/to/images"
      ]
    }
  }
}
```

> **Note:** Always use `-q -Pmcp` with `exec:java` (not `exec:exec`) for MCP stdio — `exec:exec` does not forward
> `stdin` EOF cleanly, and non-quiet Maven prints `[INFO]` lines to `stdout` which breaks JSON-RPC framing.

### 3. Windows EXE (`publish` profile)

Build both Windows Launch4j executables (`-Xmx4G` is already embedded). The same `publish` profile also produces
bundled-JRE archives; add `-Pappimage` for the Linux AppImage:

```bash
mvn -Ppublish,appimage install
```

This produces two executables in `iam-image-annotator-app/target/`:

| Executable                                       | Header                                 | Use For                                                                              |
|--------------------------------------------------|----------------------------------------|--------------------------------------------------------------------------------------|
| `iam-image-annotator-app-1.0.0-SNAPSHOT.exe`     | `gui` (`javaw.exe`, single-instance)   | Desktop GUI double-click (no console window; **do not use for `--mcp`**)             |
| `iam-image-annotator-app-1.0.0-SNAPSHOT-cli.exe` | `console` (`java.exe`, multi-instance) | **MCP stdio (`--mcp`)**, `--headless`, `--help`, `--version`, and terminal CLI usage |

MCP client configuration using the Windows CLI/MCP executable:

```json
{
  "mcpServers": {
    "iam-image-annotator": {
      "command": "C:/absolute/path/to/iam-image-annotator-app/target/iam-image-annotator-app-1.0.0-SNAPSHOT-cli.exe",
      "args": [
        "--mcp",
        "-f",
        "C:/absolute/path/to/images"
      ]
    }
  }
}
```

## Common CLI Flags (All Modes)

- `-f, --folder <DIR>` (or positional `<PATH>`) — open an initial image folder automatically at startup.
- `-i, --image <FILE>` — open one or more PNG/JPG/JPEG images in editor tabs on startup (repeatable; relative paths
  resolve against `--folder`).
- `--mcp` — start the stdio MCP JSON-RPC 2.0 server.
- `--mcp-http` — start the embedded localhost Streamable HTTP MCP server (`http://127.0.0.1:<port>/mcp`, default port
  `39271`).
- `--mcp-port <PORT>` — custom port for `--mcp-http` (`1..65535`).
- `--mcp-token <TOKEN>` — require `Authorization: Bearer <TOKEN>` on `--mcp-http` requests.
- `--headless` — run MCP mode without opening the Swing desktop window (requires `--mcp` or `--mcp-http`).
- `-h, --help` / `-V, --version` — print usage help or version and exit.

## Installing the Skills

Copy or symlink `SKILL/iam-annotator-mcp` and `SKILL/iam-annotator-dataset-workflow` into your agent's skills directory
(such as `.cursor/skills/` or `~/.cursor/skills/`).
