package com.igormaznitsa.annotator.ui.editor;

import static java.lang.Math.clamp;
import static java.lang.Math.floor;
import static java.lang.Math.max;
import static java.lang.Math.min;
import static java.lang.Math.pow;
import static java.lang.Math.round;
import static java.util.Objects.requireNonNull;

import com.igormaznitsa.annotator.api.model.AnnotationEntry;
import com.igormaznitsa.annotator.api.model.AnnotationGroup;
import com.igormaznitsa.annotator.api.model.AnnotationType;
import com.igormaznitsa.annotator.api.model.ClassNames;
import com.igormaznitsa.annotator.api.model.NormPoint;
import com.igormaznitsa.annotator.api.render.AnnotationOverlayRenderer;
import com.igormaznitsa.annotator.api.service.EditorSession;
import com.igormaznitsa.annotator.ui.api.EditImageTool;
import com.igormaznitsa.annotator.ui.api.EditorPanelContext;
import com.igormaznitsa.annotator.ui.dialog.DialogParents;
import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import javax.swing.AbstractAction;
import javax.swing.JComponent;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JViewport;
import javax.swing.KeyStroke;
import javax.swing.RepaintManager;
import javax.swing.Scrollable;
import javax.swing.SwingUtilities;

public final class ImageCanvas extends JPanel implements EditorPanelContext, Scrollable {

  private static final int GRID_STEP = 32;
  private static final int CHECKER_SIZE = 16;
  private static final double MIN_ZOOM = 0.1;
  private static final double MAX_ZOOM = 8.0;
  private static final double WHEEL_ZOOM_STEP = 1.15;
  private static final double VERTEX_RADIUS_SCREEN_PX = 5.5;
  private static final double VERTEX_HOVER_RADIUS_SCREEN_PX = 7.0;
  private static final double ROTATION_KNOB_HALF_SCREEN_PX = 7.0;
  private static final double ROTATION_KNOB_HOVER_HALF_SCREEN_PX = 8.5;
  private static final double PIVOT_CROSS_HALF_SCREEN_PX = 5.0;
  private static final double ADD_PREVIEW_RADIUS_SCREEN_PX = 6.5;

  private static final Color CHECKER_LIGHT = new Color(88, 88, 88);
  private static final Color CHECKER_DARK = new Color(64, 64, 64);
  private static final Color IMAGE_BORDER = new Color(235, 235, 235, 180);
  private static final Color SELECTION_GREEN = new Color(80, 230, 90);
  private static final Color SELECTION_GREEN_DARK = new Color(0, 140, 40);
  private static final Color SELECTED_VERTEX_GOLD = new Color(255, 200, 60);
  private static final Color HOVER_RING_COLOR = new Color(255, 255, 255, 235);
  private static final Color ADD_PREVIEW_FILL = new Color(0, 220, 255, 220);
  private static final Color ADD_PREVIEW_OUTLINE = new Color(0, 70, 95);
  private static final Color LOCKED_HANDLE = new Color(160, 160, 160);
  private static final Color LOCKED_HANDLE_DARK = new Color(90, 90, 90);
  private static final Color CLASS_LABEL_BACKGROUND = new Color(0, 0, 0, 175);
  private static final Color CLASS_LABEL_FOREGROUND = Color.WHITE;
  private static final Color BADGE_BACKGROUND = new Color(0, 0, 0, 170);
  private static final Color GROUP_LINK_COLOR = new Color(0, 225, 255);
  private static final Color GROUP_HUB_FILL = new Color(0, 195, 235);
  private static final Color GROUP_HUB_HOVER_FILL = new Color(255, 200, 60);
  private static final Color GROUP_DRAFT_COLOR = new Color(255, 220, 0);
  private static final Color CROP_DIM_OVERLAY = new Color(0, 0, 0, 120);
  private static final Color CROP_BORDER = new Color(255, 255, 255);
  private static final Color CROP_BORDER_ACCENT = new Color(0, 200, 255);
  private static final double GROUP_HUB_RADIUS_SCREEN_PX = 8.0;
  private static final double GROUP_HUB_HOVER_RADIUS_SCREEN_PX = 10.0;
  private static final double GROUP_MEMBER_DOT_RADIUS_SCREEN_PX = 4.0;

  private static final int MENU_SHORTCUT_MASK =
      Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();

  private final EditorSession session;
  private final AnnotationOverlayRenderer overlayRenderer = new AnnotationOverlayRenderer();
  private final Consumer<String> statusConsumer;
  private final Runnable dirtyListener;
  private MouseToolAdapter activeMouseTool;
  private EditImageTool activeEditTool;
  private EditorDraft draft;
  private AnnotationHandle hoveredHandle;
  private String hoveredGroupKey;
  private NormPoint addVertexPreview;
  private Double rotationArmAngleRad;
  private double zoom = 1.0;
  private boolean gridVisible;
  private boolean classNamesVisible;
  private boolean addVertexPending;
  private Point lastImagePoint;
  private Cursor toolCursor = Cursor.getDefaultCursor();
  private boolean panning;
  private Point panStartViewportPoint;
  private Point panStartViewPosition;
  private Runnable selectionListener = () -> {
  };
  private Runnable selectToolActivator = () -> {
  };

  public ImageCanvas(
      final EditorSession session,
      final Consumer<String> statusConsumer,
      final Runnable dirtyListener) {
    this.session = requireNonNull(session, "session");
    this.statusConsumer = requireNonNull(statusConsumer, "statusConsumer");
    this.dirtyListener = requireNonNull(dirtyListener, "dirtyListener");
    this.setBackground(new Color(48, 48, 48));
    this.setOpaque(true);
    this.setFocusable(true);
    this.registerMouseHandlers();
    this.registerKeyboardActions();
    this.recomputePreferredSize();
  }

  public void setActiveMouseTool(final MouseToolAdapter adapter) {
    this.activeMouseTool = adapter;
  }

  public void setActiveEditTool(final EditImageTool tool) {
    this.activeEditTool = tool;
  }

  public void setToolCursor(final Cursor cursor) {
    this.toolCursor = cursor == null ? Cursor.getDefaultCursor() : cursor;
    this.applyEffectiveCursor(this.toolCursor);
  }

  public void setTransientCursor(final Cursor cursor) {
    this.applyEffectiveCursor(cursor == null ? this.toolCursor : cursor);
  }

  public void setHoveredHandle(final AnnotationHandle handle) {
    if (Objects.equals(this.hoveredHandle, handle)) {
      return;
    }
    this.hoveredHandle = handle;
    this.repaint();
  }

  public void clearHoveredHandle() {
    this.setHoveredHandle(null);
  }

  public void setHoveredGroupKey(final String groupKey) {
    if (Objects.equals(this.hoveredGroupKey, groupKey)) {
      return;
    }
    this.hoveredGroupKey = groupKey;
    this.repaint();
  }

  public void clearHoveredGroupKey() {
    this.setHoveredGroupKey(null);
  }

  public boolean hasDraft() {
    return this.draft != null;
  }

  public void cancelActiveDrawing() {
    if (this.addVertexPending) {
      this.setAddVertexPending(false);
      this.updateStatus("Add point cancelled");
      this.refreshToolbarState();
      return;
    }
    if (this.activeEditTool != null && this.activeEditTool.cancelDrawing(this)) {
      return;
    }
    if (this.draft != null) {
      this.clearDraft();
      this.updateStatus("Drawing cancelled");
    }
  }

  public boolean isAddVertexPending() {
    return this.addVertexPending;
  }

  public void setAddVertexPending(final boolean pending) {
    this.addVertexPending = pending;
    this.addVertexPreview = null;
    this.applyEffectiveCursor(
        pending ? Cursor.getPredefinedCursor(Cursor.CROSSHAIR_CURSOR) : this.toolCursor);
    this.repaint();
  }

  public void setDraft(final EditorDraft draft) {
    this.draft = draft;
    this.repaint();
  }

  public void clearDraft() {
    if (this.draft == null) {
      return;
    }
    this.draft = null;
    this.repaint();
  }

  public void setRotationArmAngleRad(final double angleRad) {
    this.rotationArmAngleRad = angleRad;
  }

  public void clearRotationArmAngleRad() {
    this.rotationArmAngleRad = null;
  }

  public void adjustZoom(final double factor) {
    final Point anchor = this.viewportCenterInCanvas();
    this.applyZoom(clamp(this.zoom * factor, MIN_ZOOM, MAX_ZOOM), anchor);
  }

  public void resetZoom() {
    final Point anchor = this.viewportCenterInCanvas();
    this.applyZoom(1.0, anchor);
  }

  public void setZoom(final double targetZoom) {
    final Point anchor = this.viewportCenterInCanvas();
    this.applyZoom(clamp(targetZoom, MIN_ZOOM, MAX_ZOOM), anchor);
  }

  public void adjustZoomAt(final double factor, final Point canvasAnchor) {
    this.applyZoom(clamp(this.zoom * factor, MIN_ZOOM, MAX_ZOOM), canvasAnchor);
  }

  public void setSelectionListener(final Runnable selectionListener) {
    this.selectionListener = requireNonNull(selectionListener, "selectionListener");
  }

  public void setSelectToolActivator(final Runnable selectToolActivator) {
    this.selectToolActivator = requireNonNull(selectToolActivator, "selectToolActivator");
  }

  public void activateSelectTool() {
    this.selectToolActivator.run();
  }

  private void notifySelectionChanged() {
    this.selectionListener.run();
  }

  @Override
  public EditorSession session() {
    return this.session;
  }

  @Override
  public BufferedImage image() {
    return this.session.baseImage();
  }

  @Override
  public double zoom() {
    return this.zoom;
  }

  @Override
  public boolean isGridVisible() {
    return this.gridVisible;
  }

  @Override
  public boolean isClassNamesVisible() {
    return this.classNamesVisible;
  }

  public void setGridVisible(final boolean gridVisible) {
    this.gridVisible = gridVisible;
    this.repaint();
  }

  public void setClassNamesVisible(final boolean classNamesVisible) {
    this.classNamesVisible = classNamesVisible;
    this.repaint();
  }

  @Override
  public Optional<String> selectedAnnotation() {
    return this.session.selectedAnnotation();
  }

  @Override
  public void selectAnnotation(final String key) {
    this.session.selectAnnotation(key);
    this.hoveredHandle = null;
    this.addVertexPreview = null;
    this.notifySelectionChanged();
  }

  @Override
  public void clearSelection() {
    this.session.clearSelection();
    this.hoveredHandle = null;
    this.addVertexPreview = null;
    this.notifySelectionChanged();
  }

  @Override
  public void markDirty() {
    this.session.markDirty();
    this.dirtyListener.run();
  }

  @Override
  public void repaintCanvas() {
    this.repaint();
  }

  @Override
  public void refreshToolbarState() {
    this.notifySelectionChanged();
  }

  @Override
  public void refreshDisplay() {
    RepaintManager.currentManager(this).markCompletelyDirty(this);
    this.repaint();
    SwingUtilities.invokeLater(() -> {
      this.repaint();
      if (this.getParent() != null) {
        this.getParent().repaint();
      }
    });
  }

  @Override
  public void updateStatus(final String text) {
    this.statusConsumer.accept(text);
  }

  @Override
  public Point imagePointFromScreen(final Point screenPoint) {
    final Point origin = this.imageOrigin();
    return new Point(
        (int) floor((screenPoint.x - origin.x) / this.zoom),
        (int) floor((screenPoint.y - origin.y) / this.zoom));
  }

  @Override
  public Point2D.Double imagePointDoubleFromScreen(final Point screenPoint) {
    final Point origin = this.imageOrigin();
    return new Point2D.Double(
        (screenPoint.x - origin.x) / this.zoom,
        (screenPoint.y - origin.y) / this.zoom);
  }

  @Override
  public NormPoint normPointFromScreen(final Point screenPoint) {
    final Point2D.Double imagePoint = this.imagePointDoubleFromScreen(screenPoint);
    final int width = max(1, this.image().getWidth());
    final int height = max(1, this.image().getHeight());
    return NormPoint.of(
        clamp(imagePoint.x / width, 0.0, 1.0),
        clamp(imagePoint.y / height, 0.0, 1.0));
  }

  @Override
  public NormPoint unclampedNormPointFromScreen(final Point screenPoint) {
    final Point2D.Double imagePoint = this.imagePointDoubleFromScreen(screenPoint);
    final int width = max(1, this.image().getWidth());
    final int height = max(1, this.image().getHeight());
    return NormPoint.of(imagePoint.x / width, imagePoint.y / height);
  }

  @Override
  public Point screenPointFromImage(final double normX, final double normY) {
    final Point origin = this.imageOrigin();
    return new Point(
        origin.x + (int) round(normX * this.image().getWidth() * this.zoom),
        origin.y + (int) round(normY * this.image().getHeight() * this.zoom));
  }

  @Override
  public String askClassId(final String title) {
    return this.askClassId(title, "");
  }

  @Override
  public String askClassId(final String title, final String defaultValue) {
    this.refreshDisplay();
    String current = defaultValue == null ? "" : defaultValue;
    while (true) {
      final Object response = JOptionPane.showInputDialog(
          DialogParents.frameOrSelf(this),
          "Class label (alphanumeric, _, ., -):",
          title,
          JOptionPane.QUESTION_MESSAGE,
          null,
          null,
          current);
      if (response == null) {
        return null;
      }
      final String input = response.toString();
      if (input.isBlank()) {
        return null;
      }
      try {
        return ClassNames.normalize(input.strip());
      } catch (final IllegalArgumentException exception) {
        JOptionPane.showMessageDialog(
            DialogParents.frameOrSelf(this),
            exception.getMessage(),
            "Invalid class",
            JOptionPane.ERROR_MESSAGE);
        current = input;
      }
    }
  }

  @Override
  protected void paintComponent(final Graphics graphics) {
    super.paintComponent(graphics);
    final Point imageOrigin = this.imageOrigin();
    final int imageWidth = this.image().getWidth();
    final int imageHeight = this.image().getHeight();

    final Graphics2D screenG2 = (Graphics2D) graphics.create();
    try {
      this.paintCheckerboard(screenG2);
    } finally {
      screenG2.dispose();
    }

    final Graphics2D imageG2 = (Graphics2D) graphics.create();
    try {
      imageG2.setRenderingHint(
          RenderingHints.KEY_INTERPOLATION,
          this.zoom >= 2.0
              ? RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR
              : RenderingHints.VALUE_INTERPOLATION_BILINEAR);
      imageG2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
      imageG2.translate(imageOrigin.x, imageOrigin.y);
      imageG2.scale(this.zoom, this.zoom);
      imageG2.drawImage(this.image(), 0, 0, null);
      if (this.gridVisible) {
        this.paintGrid(imageG2);
      }
      final Optional<AnnotationEntry> selectedEntry = this.session.selectedAnnotation()
          .flatMap(this.session.document()::findByKey)
          .filter(AnnotationEntry::visible);
      for (final AnnotationEntry entry : this.session.document().entries()) {
        this.overlayRenderer.paintAnnotation(
            imageG2,
            imageWidth,
            imageHeight,
            entry,
            true,
            false,
            this.zoom);
      }
      selectedEntry.ifPresent(entry -> this.overlayRenderer.paintAnnotation(
          imageG2,
          imageWidth,
          imageHeight,
          entry,
          false,
          true,
          this.zoom));
      if (this.draft != null) {
        this.paintDraft(imageG2, imageWidth, imageHeight);
      }
    } finally {
      imageG2.dispose();
    }

    final Graphics2D overlayG2 = (Graphics2D) graphics.create();
    try {
      overlayG2.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
          RenderingHints.VALUE_ANTIALIAS_ON);
      overlayG2.setRenderingHint(
          RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
      this.paintImageBorder(overlayG2, imageOrigin);
      this.paintGroupsOverlay(overlayG2, imageOrigin, imageWidth, imageHeight);
      if (this.draft instanceof EditorDraft.GroupSelection selection) {
        this.paintGroupSelectionDraft(overlayG2, imageOrigin, imageWidth, imageHeight, selection);
      }
      if (this.classNamesVisible) {
        this.paintClassNames(overlayG2, imageOrigin, imageWidth, imageHeight);
      }
      this.session.selectedAnnotation()
          .flatMap(this.session.document()::findByKey)
          .filter(AnnotationEntry::visible)
          .ifPresent(entry ->
              this.paintSelectionHandles(overlayG2, imageOrigin, imageWidth, imageHeight, entry));
      if (this.addVertexPending && this.addVertexPreview != null) {
        this.paintAddVertexPreview(
            overlayG2, imageOrigin, imageWidth, imageHeight, this.addVertexPreview);
      }
    } finally {
      overlayG2.dispose();
    }
  }

  private void paintCheckerboard(final Graphics2D graphics) {
    final Rectangle clip = graphics.getClipBounds();
    final int startX = clip == null ? 0 : max(0, clip.x);
    final int startY = clip == null ? 0 : max(0, clip.y);
    final int endX = clip == null ? this.getWidth() : min(this.getWidth(), clip.x + clip.width);
    final int endY = clip == null ? this.getHeight() : min(this.getHeight(), clip.y + clip.height);
    if (startX >= endX || startY >= endY) {
      return;
    }
    graphics.setColor(CHECKER_DARK);
    graphics.fillRect(startX, startY, endX - startX, endY - startY);
    graphics.setColor(CHECKER_LIGHT);
    final int firstTileX = (startX / CHECKER_SIZE) * CHECKER_SIZE;
    final int firstTileY = (startY / CHECKER_SIZE) * CHECKER_SIZE;
    for (int y = firstTileY; y < endY; y += CHECKER_SIZE) {
      final int tileRow = y / CHECKER_SIZE;
      int x = firstTileX;
      if ((((x / CHECKER_SIZE) + tileRow) & 1) != 0) {
        x += CHECKER_SIZE;
      }
      for (; x < endX; x += CHECKER_SIZE * 2) {
        graphics.fillRect(x, y, CHECKER_SIZE, CHECKER_SIZE);
      }
    }
  }

  private void paintImageBorder(final Graphics2D graphics, final Point origin) {
    final Dimension size = this.imageDisplaySize();
    graphics.setComposite(AlphaComposite.SrcOver);
    graphics.setColor(IMAGE_BORDER);
    graphics.setStroke(new BasicStroke(1.0f));
    graphics.drawRect(origin.x, origin.y, max(0, size.width - 1), max(0, size.height - 1));
  }

  private void paintClassNames(
      final Graphics2D graphics,
      final Point origin,
      final int imageWidth,
      final int imageHeight) {
    graphics.setComposite(AlphaComposite.SrcOver);
    graphics.setFont(graphics.getFont().deriveFont(Font.PLAIN, 12.0f));
    for (final AnnotationEntry entry : this.session.document().entries()) {
      if (entry.visible()) {
        this.paintClassName(graphics, origin, imageWidth, imageHeight, entry);
      }
    }
  }

  private void paintClassName(
      final Graphics2D graphics,
      final Point origin,
      final int imageWidth,
      final int imageHeight,
      final AnnotationEntry entry) {
    final NormPoint center = Geometry.clampNormPoint(AnnotationSelectionEditor.centroid(entry));
    final FontMetrics metrics = graphics.getFontMetrics();
    final String text = entry.id();
    final int textWidth = metrics.stringWidth(text);
    final int textHeight = metrics.getAscent() + metrics.getDescent();
    final double paddingX = 6.0;
    final double paddingY = 3.0;
    final double gap = 6.0;
    final double width = textWidth + paddingX * 2.0;
    final double height = textHeight + paddingY * 2.0;
    final Dimension displaySize = this.imageDisplaySize();
    final double cx = this.screenX(origin, center.x(), imageWidth);
    final double cy = this.screenY(origin, center.y(), imageHeight);
    double x = cx - width / 2.0;
    if (width <= displaySize.width) {
      x = clamp(x, origin.x, origin.x + displaySize.width - width);
    }
    double y = cy + gap;
    if (y + height > origin.y + displaySize.height) {
      y = max(origin.y, cy - gap - height);
    }

    graphics.setColor(CLASS_LABEL_BACKGROUND);
    graphics.fill(new RoundRectangle2D.Double(x, y, width, height, 8.0, 8.0));
    graphics.setColor(CLASS_LABEL_FOREGROUND);
    graphics.drawString(text, (float) (x + paddingX), (float) (y + paddingY + metrics.getAscent()));
  }

  private void paintSelectionHandles(
      final Graphics2D graphics,
      final Point origin,
      final int imageWidth,
      final int imageHeight,
      final AnnotationEntry entry) {
    graphics.setComposite(AlphaComposite.SrcOver);
    if (!entry.locked()) {
      this.paintRotationHandle(graphics, origin, imageWidth, imageHeight, entry);
    }
    final List<NormPoint> handles = AnnotationSelectionEditor.handlePositions(entry);
    final int selectedVertex = this.session.selectedVertexIndex().orElse(-1);
    final boolean mutable = AnnotationSelectionEditor.supportsMutableVertices(entry.type());
    graphics.setStroke(new BasicStroke(1.5f));
    for (int i = 0; i < handles.size(); i++) {
      final NormPoint point = handles.get(i);
      final double sx = this.screenX(origin, point.x(), imageWidth);
      final double sy = this.screenY(origin, point.y(), imageHeight);
      final boolean selected = !entry.locked() && mutable && i == selectedVertex;
      final boolean hovered = !entry.locked()
          && this.hoveredHandle instanceof AnnotationHandle.Vertex(String key, int index)
          && key.equals(entry.key())
          && index == i;
      final double radius =
          (selected || hovered) ? VERTEX_HOVER_RADIUS_SCREEN_PX : VERTEX_RADIUS_SCREEN_PX;
      final double haloPad = (hovered || selected) ? 2.0 : 1.3;

      graphics.setColor(Color.BLACK);
      graphics.fill(new Ellipse2D.Double(
          sx - radius - haloPad - 0.8,
          sy - radius - haloPad - 0.8,
          (radius + haloPad + 0.8) * 2.0,
          (radius + haloPad + 0.8) * 2.0));
      graphics.setColor(HOVER_RING_COLOR);
      graphics.fill(new Ellipse2D.Double(
          sx - radius - haloPad,
          sy - radius - haloPad,
          (radius + haloPad) * 2.0,
          (radius + haloPad) * 2.0));
      graphics.setColor(selected
          ? SELECTED_VERTEX_GOLD
          : entry.locked() ? LOCKED_HANDLE : SELECTION_GREEN);
      graphics.fill(new Ellipse2D.Double(sx - radius, sy - radius, radius * 2.0, radius * 2.0));
      graphics.setColor(entry.locked() ? LOCKED_HANDLE_DARK : SELECTION_GREEN_DARK);
      graphics.draw(new Ellipse2D.Double(sx - radius, sy - radius, radius * 2.0, radius * 2.0));
    }
    if (entry.type() == AnnotationType.OBB && handles.size() == 4) {
      this.paintObbCornerNumbers(graphics, origin, imageWidth, imageHeight, handles);
    }
  }

  private void paintObbCornerNumbers(
      final Graphics2D graphics,
      final Point origin,
      final int imageWidth,
      final int imageHeight,
      final List<NormPoint> handles) {
    graphics.setFont(graphics.getFont().deriveFont(Font.BOLD, 11.0f));
    final FontMetrics metrics = graphics.getFontMetrics();
    final Dimension displaySize = this.imageDisplaySize();
    for (int i = 0; i < handles.size(); i++) {
      final NormPoint point = handles.get(i);
      final double sx = this.screenX(origin, point.x(), imageWidth);
      final double sy = this.screenY(origin, point.y(), imageHeight);
      final String label = Integer.toString(i + 1);
      final int textW = metrics.stringWidth(label);
      final int textH = metrics.getAscent();
      final double badgeW = textW + 6.0;
      final double badgeH = textH + 5.0;
      double bx = sx + VERTEX_HOVER_RADIUS_SCREEN_PX + 3.0;
      if (bx + badgeW - 3.0 > origin.x + displaySize.width) {
        bx = sx - VERTEX_HOVER_RADIUS_SCREEN_PX - badgeW + 1.0;
      }
      double by = sy - textH - 2.0;
      if (by - 2.0 < origin.y) {
        by = sy + VERTEX_HOVER_RADIUS_SCREEN_PX + 4.0;
      }
      graphics.setColor(BADGE_BACKGROUND);
      graphics.fill(new RoundRectangle2D.Double(bx - 3.0, by - 2.0, badgeW, badgeH, 5.0, 5.0));
      graphics.setColor(Color.WHITE);
      graphics.drawString(label, (float) bx, (float) (by + textH));
    }
  }

  private void paintRotationHandle(
      final Graphics2D graphics,
      final Point origin,
      final int imageWidth,
      final int imageHeight,
      final AnnotationEntry entry) {
    if (!AnnotationSelectionEditor.supportsRotation(entry.type())) {
      return;
    }
    final Optional<Double> armAngle = Optional.ofNullable(this.rotationArmAngleRad);
    final Optional<NormPoint> handle = AnnotationSelectionEditor.rotationHandlePosition(
        entry,
        imageWidth,
        imageHeight,
        armAngle,
        this.zoom);
    if (handle.isEmpty()) {
      return;
    }
    final NormPoint displayCentroid =
        Geometry.clampNormPoint(AnnotationSelectionEditor.centroid(entry));
    final double cx = this.screenX(origin, displayCentroid.x(), imageWidth);
    final double cy = this.screenY(origin, displayCentroid.y(), imageHeight);
    final double hx = this.screenX(origin, handle.get().x(), imageWidth);
    final double hy = this.screenY(origin, handle.get().y(), imageHeight);
    final boolean hovered = this.hoveredHandle instanceof AnnotationHandle.Rotate(String key)
        && key.equals(entry.key());

    graphics.setStroke(new BasicStroke(3.0f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
    graphics.setColor(Color.WHITE);
    graphics.draw(new Line2D.Double(cx, cy, hx, hy));
    graphics.setStroke(new BasicStroke(1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
    graphics.setColor(SELECTION_GREEN_DARK);
    graphics.draw(new Line2D.Double(cx, cy, hx, hy));

    this.paintCentroidCross(graphics, cx, cy);
    this.paintRotationKnob(graphics, hx, hy, hovered);
  }

  private void paintCentroidCross(final Graphics2D graphics, final double cx, final double cy) {
    final double arm = PIVOT_CROSS_HALF_SCREEN_PX;
    graphics.setStroke(new BasicStroke(3.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
    graphics.setColor(Color.WHITE);
    graphics.draw(new Line2D.Double(cx - arm, cy, cx + arm, cy));
    graphics.draw(new Line2D.Double(cx, cy - arm, cx, cy + arm));

    graphics.setStroke(new BasicStroke(1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
    graphics.setColor(SELECTION_GREEN_DARK);
    graphics.draw(new Line2D.Double(cx - arm, cy, cx + arm, cy));
    graphics.draw(new Line2D.Double(cx, cy - arm, cx, cy + arm));
  }

  private void paintRotationKnob(
      final Graphics2D graphics,
      final double hx,
      final double hy,
      final boolean hovered) {
    final double half =
        hovered ? ROTATION_KNOB_HOVER_HALF_SCREEN_PX : ROTATION_KNOB_HALF_SCREEN_PX;
    final Rectangle2D.Double square =
        new Rectangle2D.Double(hx - half, hy - half, half * 2.0, half * 2.0);
    graphics.setColor(hovered ? SELECTED_VERTEX_GOLD : SELECTION_GREEN);
    graphics.fill(square);
    graphics.setStroke(new BasicStroke(3.0f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
    graphics.setColor(Color.WHITE);
    graphics.draw(square);
    graphics.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
    graphics.setColor(SELECTION_GREEN_DARK);
    graphics.draw(square);
  }

  private void paintAddVertexPreview(
      final Graphics2D graphics,
      final Point origin,
      final int imageWidth,
      final int imageHeight,
      final NormPoint point) {
    final double sx = this.screenX(origin, point.x(), imageWidth);
    final double sy = this.screenY(origin, point.y(), imageHeight);
    final double radius = ADD_PREVIEW_RADIUS_SCREEN_PX;
    graphics.setComposite(AlphaComposite.SrcOver);
    graphics.setColor(Color.WHITE);
    graphics.fill(new Ellipse2D.Double(
        sx - radius - 2.0, sy - radius - 2.0, (radius + 2.0) * 2.0, (radius + 2.0) * 2.0));
    graphics.setColor(ADD_PREVIEW_FILL);
    graphics.fill(new Ellipse2D.Double(sx - radius, sy - radius, radius * 2.0, radius * 2.0));
    graphics.setStroke(new BasicStroke(1.5f));
    graphics.setColor(ADD_PREVIEW_OUTLINE);
    graphics.draw(new Ellipse2D.Double(sx - radius, sy - radius, radius * 2.0, radius * 2.0));
  }

  private void paintDraft(final Graphics2D graphics, final int imageWidth, final int imageHeight) {
    switch (this.draft) {
      case EditorDraft.Rectangle rectangle -> this.overlayRenderer.paintDraftRectangle(
          graphics,
          imageWidth,
          imageHeight,
          rectangle.from(),
          rectangle.to(),
          this.zoom);
      case EditorDraft.Polyline polyline -> this.overlayRenderer.paintDraftPolyline(
          graphics,
          imageWidth,
          imageHeight,
          polyline.points(),
          polyline.closed(),
          polyline.cursor(),
          polyline.closingSnap(),
          this.zoom);
      case EditorDraft.Obbox obbox -> this.overlayRenderer.paintDraftObbox(
          graphics,
          imageWidth,
          imageHeight,
          obbox.corners(),
          obbox.cursor().orElse(null),
          obbox.freeQuad(),
          this.zoom);
      case EditorDraft.PendingShape pending -> this.paintPendingShape(
          graphics,
          imageWidth,
          imageHeight,
          pending);
      case EditorDraft.GroupSelection selection -> this.paintGroupSelectionHighlight(
          graphics,
          imageWidth,
          imageHeight,
          selection);
      case EditorDraft.CropRegion crop -> this.paintCropRegionPreview(
          graphics,
          imageWidth,
          imageHeight,
          crop);
    }
  }

  private void paintCropRegionPreview(
      final Graphics2D graphics,
      final int imageWidth,
      final int imageHeight,
      final EditorDraft.CropRegion crop) {
    final NormPoint[] bounds = Geometry.rectangleFromDrag(crop.from(), crop.to());
    final double cropLeft = min(bounds[0].x(), bounds[1].x()) * imageWidth;
    final double cropTop = min(bounds[0].y(), bounds[1].y()) * imageHeight;
    final double cropRight = max(bounds[0].x(), bounds[1].x()) * imageWidth;
    final double cropBottom = max(bounds[0].y(), bounds[1].y()) * imageHeight;
    final double cropW = cropRight - cropLeft;
    final double cropH = cropBottom - cropTop;
    graphics.setComposite(AlphaComposite.SrcOver);
    graphics.setColor(CROP_DIM_OVERLAY);
    graphics.fill(new Rectangle2D.Double(0, 0, cropLeft, imageHeight));
    graphics.fill(new Rectangle2D.Double(cropRight, 0, imageWidth - cropRight, imageHeight));
    graphics.fill(new Rectangle2D.Double(cropLeft, 0, cropW, cropTop));
    graphics.fill(new Rectangle2D.Double(cropLeft, cropBottom, cropW, imageHeight - cropBottom));
    final float outerStroke = (float) max(1.0, 2.0 / this.zoom);
    final float innerStroke = (float) max(0.5, 1.0 / this.zoom);
    graphics.setStroke(new BasicStroke(outerStroke));
    graphics.setColor(CROP_BORDER);
    graphics.draw(new Rectangle2D.Double(cropLeft, cropTop, cropW, cropH));
    graphics.setStroke(new BasicStroke(innerStroke));
    graphics.setColor(CROP_BORDER_ACCENT);
    graphics.draw(new Rectangle2D.Double(
        cropLeft + innerStroke,
        cropTop + innerStroke,
        max(0.0, cropW - innerStroke * 2.0),
        max(0.0, cropH - innerStroke * 2.0)));
  }

  private void paintGroupSelectionHighlight(
      final Graphics2D graphics,
      final int imageWidth,
      final int imageHeight,
      final EditorDraft.GroupSelection selection) {
    for (final String key : selection.memberKeys()) {
      this.session.document().findByKey(key)
          .filter(AnnotationEntry::visible)
          .ifPresent(entry -> this.overlayRenderer.paintAnnotation(
              graphics, imageWidth, imageHeight, entry, false, true, this.zoom));
    }
  }

  private void paintGroupsOverlay(
      final Graphics2D graphics,
      final Point origin,
      final int imageWidth,
      final int imageHeight) {
    for (final AnnotationGroup group : this.session.document().groups()) {
      final List<AnnotationEntry> visibleMembers =
          AnnotationSelectionEditor.visibleGroupMembers(this.session.document(),
              group.memberKeys());
      final Optional<NormPoint> center =
          AnnotationSelectionEditor.groupGeometricCenter(this.session.document(),
              group.memberKeys());
      if (center.isEmpty()) {
        continue;
      }
      final boolean hovered = group.key().equals(this.hoveredGroupKey);
      this.paintGroupLinksAndHub(
          graphics,
          origin,
          imageWidth,
          imageHeight,
          visibleMembers,
          center.get(),
          GROUP_LINK_COLOR,
          hovered ? GROUP_HUB_HOVER_FILL : GROUP_HUB_FILL,
          hovered ? GROUP_HUB_HOVER_RADIUS_SCREEN_PX : GROUP_HUB_RADIUS_SCREEN_PX,
          group.id());
    }
  }

  private void paintGroupSelectionDraft(
      final Graphics2D graphics,
      final Point origin,
      final int imageWidth,
      final int imageHeight,
      final EditorDraft.GroupSelection selection) {
    final List<AnnotationEntry> visibleMembers =
        AnnotationSelectionEditor.visibleGroupMembers(this.session.document(),
            selection.memberKeys());
    if (visibleMembers.isEmpty()) {
      return;
    }
    if (visibleMembers.size() == 1) {
      final NormPoint pt = AnnotationSelectionEditor.centroid(visibleMembers.getFirst());
      this.paintMemberCenterDot(
          graphics,
          this.screenX(origin, pt.x(), imageWidth),
          this.screenY(origin, pt.y(), imageHeight),
          GROUP_DRAFT_COLOR);
      return;
    }
    AnnotationSelectionEditor.groupGeometricCenter(this.session.document(), selection.memberKeys())
        .ifPresent(center -> {
          final String label = visibleMembers.getFirst().id()
              + " (" + visibleMembers.size() + " — Enter)";
          this.paintGroupLinksAndHub(
              graphics,
              origin,
              imageWidth,
              imageHeight,
              visibleMembers,
              center,
              GROUP_DRAFT_COLOR,
              GROUP_DRAFT_COLOR,
              GROUP_HUB_RADIUS_SCREEN_PX,
              label);
        });
  }

  private void paintGroupLinksAndHub(
      final Graphics2D graphics,
      final Point origin,
      final int imageWidth,
      final int imageHeight,
      final List<AnnotationEntry> members,
      final NormPoint groupCenter,
      final Color lineColor,
      final Color hubFill,
      final double hubRadius,
      final String label) {
    final double gx = this.screenX(origin, groupCenter.x(), imageWidth);
    final double gy = this.screenY(origin, groupCenter.y(), imageHeight);

    graphics.setComposite(AlphaComposite.SrcOver);
    for (final AnnotationEntry member : members) {
      final NormPoint mc = AnnotationSelectionEditor.centroid(member);
      final double mx = this.screenX(origin, mc.x(), imageWidth);
      final double my = this.screenY(origin, mc.y(), imageHeight);

      graphics.setStroke(new BasicStroke(4.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
      graphics.setColor(Color.BLACK);
      graphics.draw(new Line2D.Double(mx, my, gx, gy));

      graphics.setStroke(new BasicStroke(2.0f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
      graphics.setColor(lineColor);
      graphics.draw(new Line2D.Double(mx, my, gx, gy));

      this.paintMemberCenterDot(graphics, mx, my, lineColor);
    }

    graphics.setColor(Color.BLACK);
    graphics.fill(new Ellipse2D.Double(
        gx - hubRadius - 2.2, gy - hubRadius - 2.2,
        (hubRadius + 2.2) * 2.0, (hubRadius + 2.2) * 2.0));
    graphics.setColor(Color.WHITE);
    graphics.fill(new Ellipse2D.Double(
        gx - hubRadius - 0.9, gy - hubRadius - 0.9,
        (hubRadius + 0.9) * 2.0, (hubRadius + 0.9) * 2.0));
    graphics.setColor(hubFill);
    graphics.fill(new Ellipse2D.Double(
        gx - hubRadius + 0.5, gy - hubRadius + 0.5,
        (hubRadius - 0.5) * 2.0, (hubRadius - 0.5) * 2.0));

    this.paintGroupLabelPill(graphics, origin, gx, gy + hubRadius + 5.0, label);
  }

  private void paintMemberCenterDot(
      final Graphics2D graphics,
      final double mx,
      final double my,
      final Color fill) {
    final double r = GROUP_MEMBER_DOT_RADIUS_SCREEN_PX;
    graphics.setColor(Color.BLACK);
    graphics.fill(
        new Ellipse2D.Double(mx - r - 1.2, my - r - 1.2, (r + 1.2) * 2.0, (r + 1.2) * 2.0));
    graphics.setColor(fill);
    graphics.fill(new Ellipse2D.Double(mx - r, my - r, r * 2.0, r * 2.0));
  }

  private void paintGroupLabelPill(
      final Graphics2D graphics,
      final Point origin,
      final double centerX,
      final double topY,
      final String text) {
    graphics.setFont(graphics.getFont().deriveFont(Font.BOLD, 11.5f));
    final FontMetrics metrics = graphics.getFontMetrics();
    final double padX = 6.0;
    final double padY = 2.5;
    final double width = metrics.stringWidth(text) + padX * 2.0;
    final double height = metrics.getAscent() + metrics.getDescent() + padY * 2.0;
    final Dimension displaySize = this.imageDisplaySize();
    double x = centerX - width / 2.0;
    if (width <= displaySize.width) {
      x = clamp(x, origin.x, origin.x + displaySize.width - width);
    }
    double y = topY;
    if (y + height > origin.y + displaySize.height) {
      y = max(origin.y, topY - height - GROUP_HUB_RADIUS_SCREEN_PX * 2.0 - 10.0);
    }
    graphics.setColor(CLASS_LABEL_BACKGROUND);
    graphics.fill(new RoundRectangle2D.Double(x, y, width, height, 8.0, 8.0));
    graphics.setColor(CLASS_LABEL_FOREGROUND);
    graphics.drawString(text, (float) (x + padX), (float) (y + padY + metrics.getAscent()));
  }

  private void paintPendingShape(
      final Graphics2D graphics,
      final int imageWidth,
      final int imageHeight,
      final EditorDraft.PendingShape pending) {
    final AnnotationEntry preview = new AnnotationEntry(
        "__pending__",
        pending.type(),
        "#FFD000",
        pending.coords());
    this.overlayRenderer.paintAnnotation(
        graphics, imageWidth, imageHeight, preview, true, true, this.zoom);
  }

  private void paintGrid(final Graphics2D graphics) {
    graphics.setColor(new Color(255, 255, 255, 48));
    graphics.setStroke(new BasicStroke((float) (1.0 / max(MIN_ZOOM, this.zoom))));
    final int width = this.image().getWidth();
    final int height = this.image().getHeight();
    final Rectangle clip = graphics.getClipBounds();
    final int minX = clip == null ? 0 : max(0, (clip.x / GRID_STEP) * GRID_STEP);
    final int maxX = clip == null ? width : min(width, clip.x + clip.width + GRID_STEP);
    final int minY = clip == null ? 0 : max(0, (clip.y / GRID_STEP) * GRID_STEP);
    final int maxY = clip == null ? height : min(height, clip.y + clip.height + GRID_STEP);
    for (int x = minX; x < maxX; x += GRID_STEP) {
      graphics.drawLine(x, minY, x, maxY);
    }
    for (int y = minY; y < maxY; y += GRID_STEP) {
      graphics.drawLine(minX, y, maxX, y);
    }
  }

  private void registerKeyboardActions() {
    final int whenFocused = JComponent.WHEN_FOCUSED;
    final int whenAncestor = JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT;

    this.bindKey(whenFocused, KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "cancelDrawing",
        this::cancelActiveDrawing);
    this.bindKey(whenAncestor, KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "cancelDrawing",
        this::cancelActiveDrawing);
    this.bindKey(whenAncestor, KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "completeDrawing",
        () -> this.handleEditorKey(KeyEvent.VK_ENTER));
    this.bindKey(whenFocused, KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0), "removeSelection",
        this::tryRemoveSelection);
    this.bindKey(whenFocused, KeyStroke.getKeyStroke(KeyEvent.VK_BACK_SPACE, 0),
        "backspaceAction", this::handleBackspaceKey);
    this.bindKey(
        whenFocused,
        KeyStroke.getKeyStroke(KeyEvent.VK_INSERT, KeyEvent.SHIFT_DOWN_MASK),
        "insertVerticesBothSides",
        this::tryInsertVerticesOnBothSidesOfSelection);
    this.bindKey(whenFocused, KeyStroke.getKeyStroke(KeyEvent.VK_INSERT, 0), "insertVertexAfter",
        this::tryInsertVertexAfterSelection);
    this.bindKey(whenFocused, KeyStroke.getKeyStroke(KeyEvent.VK_EQUALS, 0), "zoomIn",
        () -> this.adjustZoom(1.25));
    this.bindKey(whenFocused, KeyStroke.getKeyStroke(KeyEvent.VK_PLUS, 0), "zoomIn",
        () -> this.adjustZoom(1.25));
    this.bindKey(whenFocused, KeyStroke.getKeyStroke(KeyEvent.VK_ADD, 0), "zoomIn",
        () -> this.adjustZoom(1.25));
    this.bindKey(whenFocused, KeyStroke.getKeyStroke(KeyEvent.VK_MINUS, 0), "zoomOut",
        () -> this.adjustZoom(0.8));
    this.bindKey(whenFocused, KeyStroke.getKeyStroke(KeyEvent.VK_SUBTRACT, 0), "zoomOut",
        () -> this.adjustZoom(0.8));
    this.bindKey(whenFocused, KeyStroke.getKeyStroke(KeyEvent.VK_0, 0), "zoomReset",
        this::resetZoom);
    this.bindKey(whenFocused, KeyStroke.getKeyStroke(KeyEvent.VK_NUMPAD0, 0), "zoomReset",
        this::resetZoom);
  }

  private void bindKey(
      final int condition,
      final KeyStroke keyStroke,
      final String actionKey,
      final Runnable action) {
    this.getInputMap(condition).put(keyStroke, actionKey);
    this.getActionMap().put(actionKey, new AbstractAction() {
      @Override
      public void actionPerformed(final ActionEvent event) {
        action.run();
      }
    });
  }

  private void handleBackspaceKey() {
    if (this.activeEditTool != null
        && this.activeEditTool.onKeyPress(this, KeyEvent.VK_BACK_SPACE)) {
      return;
    }
    this.tryRemoveSelection();
  }

  private void tryRemoveSelection() {
    if (VertexEditOperations.canRemoveVertex(this)) {
      VertexEditOperations.removeSelectedVertex(this, false);
      return;
    }
    if (VertexEditOperations.canRemoveSelectedShape(this)) {
      VertexEditOperations.removeSelectedShape(this, false);
    }
  }

  private void tryInsertVertexAfterSelection() {
    if (!VertexEditOperations.canInsertVertexAfterSelection(this)) {
      return;
    }
    VertexEditOperations.insertVertexAfterSelection(this);
  }

  private void tryInsertVerticesOnBothSidesOfSelection() {
    if (!VertexEditOperations.canInsertVerticesOnBothSidesOfSelection(this)) {
      return;
    }
    VertexEditOperations.insertVerticesOnBothSidesOfSelection(this);
  }

  private void handleEditorKey(final int keyCode) {
    if (this.activeEditTool == null) {
      return;
    }
    if (keyCode == KeyEvent.VK_ENTER && this.activeEditTool.completeDrawing(this)) {
      return;
    }
    this.activeEditTool.onKeyPress(this, keyCode);
  }

  private boolean tryHandleAddVertexClick(final MouseEvent event) {
    if (!this.addVertexPending) {
      return false;
    }
    if (event.getButton() == MouseEvent.BUTTON3) {
      this.setAddVertexPending(false);
      this.updateStatus("Add point cancelled");
      this.refreshToolbarState();
      return true;
    }
    if (event.getButton() != MouseEvent.BUTTON1) {
      return true;
    }
    final NormPoint norm = this.unclampedNormPointFromScreen(event.getPoint());
    final int width = this.image().getWidth();
    final int height = this.image().getHeight();
    if (VertexEditOperations.addVertexAt(this, norm.x(), norm.y(), width, height)) {
      this.setAddVertexPending(false);
    }
    this.refreshToolbarState();
    return true;
  }

  private void updateAddVertexPreview(final MouseEvent event) {
    final NormPoint nextPreview = this.selectedAnnotation()
        .flatMap(this.session.document()::findByKey)
        .filter(entry -> !entry.locked() && entry.visible())
        .flatMap(entry -> {
          final NormPoint norm = this.unclampedNormPointFromScreen(event.getPoint());
          return AnnotationSelectionEditor.findVertexInsertion(
              entry,
              norm.x(),
              norm.y(),
              this.image().getWidth(),
              this.image().getHeight(),
              this.zoom);
        })
        .map(AnnotationSelectionEditor.VertexInsertion::point)
        .orElse(null);
    if (!Objects.equals(this.addVertexPreview, nextPreview)) {
      this.addVertexPreview = nextPreview;
      this.repaint();
    }
  }

  private void registerMouseHandlers() {
    final MouseAdapter adapter = new MouseAdapter() {
      @Override
      public void mousePressed(final MouseEvent event) {
        ImageCanvas.this.requestFocusInWindow();
        if (event.getButton() == MouseEvent.BUTTON2) {
          ImageCanvas.this.startPanning(event);
          return;
        }
        if (ImageCanvas.this.tryHandleAddVertexClick(event)) {
          return;
        }
        if (event.getButton() == MouseEvent.BUTTON3
            && ImageCanvas.this.activeEditTool != null
            && ImageCanvas.this.activeEditTool.completeDrawing(ImageCanvas.this)) {
          return;
        }
        if (ImageCanvas.this.activeMouseTool != null) {
          ImageCanvas.this.activeMouseTool.mousePressed(ImageCanvas.this, event);
        }
      }

      @Override
      public void mouseReleased(final MouseEvent event) {
        if (ImageCanvas.this.panning && event.getButton() == MouseEvent.BUTTON2) {
          ImageCanvas.this.stopPanning();
          return;
        }
        if (ImageCanvas.this.activeMouseTool != null) {
          ImageCanvas.this.activeMouseTool.mouseReleased(ImageCanvas.this, event);
        }
      }

      @Override
      public void mouseDragged(final MouseEvent event) {
        ImageCanvas.this.trackCursor(event);
        if (ImageCanvas.this.panning) {
          ImageCanvas.this.updatePanning(event);
          return;
        }
        if (ImageCanvas.this.activeMouseTool != null) {
          ImageCanvas.this.activeMouseTool.mouseDragged(ImageCanvas.this, event);
        }
      }

      @Override
      public void mouseMoved(final MouseEvent event) {
        ImageCanvas.this.trackCursor(event);
        if (ImageCanvas.this.addVertexPending) {
          ImageCanvas.this.updateAddVertexPreview(event);
          return;
        }
        if (ImageCanvas.this.activeMouseTool != null) {
          ImageCanvas.this.activeMouseTool.mouseMoved(ImageCanvas.this, event);
        }
      }

      @Override
      public void mouseClicked(final MouseEvent event) {
        if (event.getButton() == MouseEvent.BUTTON2) {
          return;
        }
        if (ImageCanvas.this.activeMouseTool != null) {
          ImageCanvas.this.activeMouseTool.mouseClicked(ImageCanvas.this, event);
        }
      }

      @Override
      public void mouseExited(final MouseEvent event) {
        ImageCanvas.this.clearHoveredHandle();
        ImageCanvas.this.clearHoveredGroupKey();
        if (ImageCanvas.this.addVertexPreview != null) {
          ImageCanvas.this.addVertexPreview = null;
          ImageCanvas.this.repaint();
        }
      }
    };
    this.addMouseListener(adapter);
    this.addMouseMotionListener(adapter);
    this.addMouseWheelListener(event -> {
      if (this.isZoomWheelEvent(event)) {
        this.handleZoomWheel(event);
        return;
      }
      if (this.activeMouseTool != null) {
        this.activeMouseTool.mouseWheelMoved(this, event);
      }
      if (!event.isConsumed()) {
        this.forwardWheelToScrollPane(event);
      }
    });
  }

  private boolean isZoomWheelEvent(final MouseWheelEvent event) {
    return event.isControlDown() || (event.getModifiersEx() & MENU_SHORTCUT_MASK) != 0;
  }

  private void handleZoomWheel(final MouseWheelEvent event) {
    final double rotation = event.getPreciseWheelRotation() != 0.0
        ? event.getPreciseWheelRotation()
        : event.getWheelRotation();
    if (rotation == 0.0) {
      return;
    }
    event.consume();
    this.adjustZoomAt(pow(WHEEL_ZOOM_STEP, -rotation), event.getPoint());
  }

  private void startPanning(final MouseEvent event) {
    if (!(this.getParent() instanceof JViewport viewport)) {
      return;
    }
    this.panning = true;
    this.panStartViewportPoint = SwingUtilities.convertPoint(this, event.getPoint(), viewport);
    this.panStartViewPosition = viewport.getViewPosition();
    this.setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
  }

  private void updatePanning(final MouseEvent event) {
    if (!this.panning || !(this.getParent() instanceof JViewport viewport)) {
      return;
    }
    final Point current = SwingUtilities.convertPoint(this, event.getPoint(), viewport);
    final int dx = current.x - this.panStartViewportPoint.x;
    final int dy = current.y - this.panStartViewportPoint.y;
    final Dimension extent = viewport.getExtentSize();
    final int maxX = max(0, this.getWidth() - extent.width);
    final int maxY = max(0, this.getHeight() - extent.height);
    final int nextX = clamp(this.panStartViewPosition.x - dx, 0, maxX);
    final int nextY = clamp(this.panStartViewPosition.y - dy, 0, maxY);
    viewport.setViewPosition(new Point(nextX, nextY));
  }

  private void stopPanning() {
    this.panning = false;
    this.panStartViewportPoint = null;
    this.panStartViewPosition = null;
    this.applyEffectiveCursor(
        this.addVertexPending ? Cursor.getPredefinedCursor(Cursor.CROSSHAIR_CURSOR) :
            this.toolCursor);
  }

  private void applyEffectiveCursor(final Cursor cursor) {
    if (this.panning) {
      return;
    }
    this.setCursor(cursor);
  }

  private void forwardWheelToScrollPane(final MouseWheelEvent event) {
    if (!(SwingUtilities.getAncestorOfClass(JScrollPane.class,
        this) instanceof JScrollPane scroll)) {
      return;
    }
    final Point point = SwingUtilities.convertPoint(this, event.getPoint(), scroll);
    final MouseWheelEvent forwarded = new MouseWheelEvent(
        scroll,
        event.getID(),
        event.getWhen(),
        event.getModifiersEx(),
        point.x,
        point.y,
        event.getXOnScreen(),
        event.getYOnScreen(),
        event.getClickCount(),
        event.isPopupTrigger(),
        event.getScrollType(),
        event.getScrollAmount(),
        event.getWheelRotation(),
        event.getPreciseWheelRotation());
    scroll.dispatchEvent(forwarded);
    if (forwarded.isConsumed()) {
      event.consume();
    }
  }

  private void applyZoom(final double targetZoom, final Point canvasAnchor) {
    final double oldZoom = this.zoom;
    if (Math.abs(targetZoom - oldZoom) < 1e-9) {
      return;
    }
    if (this.getParent() instanceof JViewport viewport && canvasAnchor != null) {
      final Point oldOrigin = this.imageOrigin();
      final Rectangle viewRect = viewport.getViewRect();
      final double anchorInViewportX = canvasAnchor.x - viewRect.x;
      final double anchorInViewportY = canvasAnchor.y - viewRect.y;
      final double imageX = (canvasAnchor.x - oldOrigin.x) / oldZoom;
      final double imageY = (canvasAnchor.y - oldOrigin.y) / oldZoom;

      this.zoom = targetZoom;
      final Dimension newImageSize = this.imageDisplaySize();
      this.setPreferredSize(newImageSize);
      if (SwingUtilities.getAncestorOfClass(JScrollPane.class,
          this) instanceof JScrollPane scroll) {
        scroll.validate();
      } else {
        this.revalidate();
      }
      final Dimension extent = viewport.getExtentSize();
      final int newCanvasWidth = max(extent.width, newImageSize.width);
      final int newCanvasHeight = max(extent.height, newImageSize.height);
      this.setSize(newCanvasWidth, newCanvasHeight);

      final Point newOrigin = new Point(
          max(0, (newCanvasWidth - newImageSize.width) / 2),
          max(0, (newCanvasHeight - newImageSize.height) / 2));
      final int nextViewX = clamp(
          round(newOrigin.x + imageX * targetZoom - anchorInViewportX),
          0,
          max(0, newCanvasWidth - extent.width));
      final int nextViewY = clamp(
          round(newOrigin.y + imageY * targetZoom - anchorInViewportY),
          0,
          max(0, newCanvasHeight - extent.height));
      viewport.setViewPosition(new Point(nextViewX, nextViewY));
    } else {
      this.zoom = targetZoom;
      this.recomputePreferredSize();
    }
    this.repaint();
    this.publishCursorStatus();
  }

  private Point viewportCenterInCanvas() {
    if (this.getParent() instanceof JViewport viewport) {
      final Rectangle viewRect = viewport.getViewRect();
      return new Point(viewRect.x + viewRect.width / 2, viewRect.y + viewRect.height / 2);
    }
    return new Point(this.getWidth() / 2, this.getHeight() / 2);
  }

  private double screenX(final Point origin, final double normX, final int imageWidth) {
    return origin.x + normX * imageWidth * this.zoom;
  }

  private double screenY(final Point origin, final double normY, final int imageHeight) {
    return origin.y + normY * imageHeight * this.zoom;
  }

  private void trackCursor(final MouseEvent event) {
    this.lastImagePoint = this.imagePointFromScreen(event.getPoint());
    this.publishCursorStatus();
  }

  private void publishCursorStatus() {
    if (this.lastImagePoint == null) {
      return;
    }
    final int width = max(1, this.image().getWidth());
    final int height = max(1, this.image().getHeight());
    final double nx = this.lastImagePoint.x / (double) width;
    final double ny = this.lastImagePoint.y / (double) height;
    final String text = String.format(
        Locale.ROOT,
        "x=%d y=%d  norm=(%.3f, %.3f)  zoom=%.0f%%  annotations=%d",
        this.lastImagePoint.x,
        this.lastImagePoint.y,
        nx,
        ny,
        this.zoom * 100.0,
        this.session.document().entries().size());
    this.statusConsumer.accept(text);
  }

  private void recomputePreferredSize() {
    this.setPreferredSize(this.imageDisplaySize());
    this.revalidate();
  }

  private Dimension imageDisplaySize() {
    return new Dimension(
        max(1, (int) round(this.image().getWidth() * this.zoom)),
        max(1, (int) round(this.image().getHeight() * this.zoom)));
  }

  private Point imageOrigin() {
    final Dimension size = this.imageDisplaySize();
    return new Point(
        max(0, (this.getWidth() - size.width) / 2),
        max(0, (this.getHeight() - size.height) / 2));
  }

  @Override
  public Dimension getPreferredScrollableViewportSize() {
    return this.getPreferredSize();
  }

  @Override
  public int getScrollableUnitIncrement(
      final Rectangle visibleRect,
      final int orientation,
      final int direction) {
    return CHECKER_SIZE;
  }

  @Override
  public int getScrollableBlockIncrement(
      final Rectangle visibleRect,
      final int orientation,
      final int direction) {
    return max(CHECKER_SIZE, (orientation == SwingUtilities.VERTICAL
        ? visibleRect.height
        : visibleRect.width) - CHECKER_SIZE);
  }

  @Override
  public boolean getScrollableTracksViewportWidth() {
    return this.isViewportWiderThanImage();
  }

  @Override
  public boolean getScrollableTracksViewportHeight() {
    return this.isViewportTallerThanImage();
  }

  private boolean isViewportWiderThanImage() {
    return this.getParent() instanceof JViewport viewport
        && viewport.getExtentSize().width > this.imageDisplaySize().width;
  }

  private boolean isViewportTallerThanImage() {
    return this.getParent() instanceof JViewport viewport
        && viewport.getExtentSize().height > this.imageDisplaySize().height;
  }
}
