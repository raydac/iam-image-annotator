package com.igormaznitsa.annotator.ui.tools;

import com.igormaznitsa.annotator.api.model.AnnotationEntry;
import com.igormaznitsa.annotator.api.model.AnnotationGroup;
import com.igormaznitsa.annotator.api.model.NormPoint;
import com.igormaznitsa.annotator.ui.api.EditorPanelContext;
import com.igormaznitsa.annotator.ui.editor.AnnotationSelectionEditor;
import com.igormaznitsa.annotator.ui.editor.EditorDraft;
import com.igormaznitsa.annotator.ui.editor.GroupEditFlow;
import com.igormaznitsa.annotator.ui.editor.ImageCanvas;
import com.igormaznitsa.annotator.ui.editor.MouseToolAdapter;
import java.awt.Cursor;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

public final class GroupLinkTool extends AbstractMouseEditTool {

  private final Set<String> selectedKeys = new LinkedHashSet<>();

  @Override
  public String id() {
    return "group-link";
  }

  @Override
  public String tooltip() {
    return "Group shapes: click shapes to link as one class (Enter to confirm, Esc to cancel)";
  }

  @Override
  public String iconFileName() {
    return "group_link.png";
  }

  @Override
  public String fallbackLabel() {
    return "G";
  }

  @Override
  protected Cursor defaultCursor() {
    return Cursor.getPredefinedCursor(Cursor.CROSSHAIR_CURSOR);
  }

  @Override
  public void activate(final EditorPanelContext context) {
    this.selectedKeys.clear();
    super.activate(context);
    context.updateStatus(
        "Group shapes: click 2+ shapes to link, Enter to confirm, Esc to cancel");
  }

  @Override
  public void deactivate(final EditorPanelContext context) {
    this.selectedKeys.clear();
    if (context instanceof ImageCanvas canvas) {
      canvas.clearHoveredGroupKey();
    }
    super.deactivate(context);
  }

  @Override
  protected boolean hasDrawingInProgress(final EditorPanelContext context) {
    return !this.selectedKeys.isEmpty() || super.hasDrawingInProgress(context);
  }

  @Override
  protected void clearDrawingState(final EditorPanelContext context) {
    this.selectedKeys.clear();
  }

  @Override
  public boolean cancelDrawing(final EditorPanelContext context) {
    if (this.selectedKeys.isEmpty()) {
      return false;
    }
    this.selectedKeys.clear();
    if (context instanceof ImageCanvas canvas) {
      canvas.clearDraft();
    }
    context.repaintCanvas();
    context.updateStatus("Group selection cancelled");
    return true;
  }

  @Override
  public boolean completeDrawing(final EditorPanelContext context) {
    if (this.selectedKeys.isEmpty()) {
      return false;
    }
    final List<String> validKeys = this.selectedKeys.stream()
        .filter(key -> context.session().document().findByKey(key).isPresent())
        .toList();
    if (validKeys.size() < AnnotationGroup.MIN_MEMBERS) {
      context.updateStatus("Select at least 2 shapes to create a group");
      return true;
    }

    context.session().recordUndoCheckpoint();
    final AnnotationGroup created =
        context.session().document().createGroup(validKeys, Optional.empty());
    context.session().rememberClassId(created.id());
    this.selectedKeys.clear();
    if (context instanceof ImageCanvas canvas) {
      canvas.clearDraft();
    }
    context.markDirty();
    context.repaintCanvas();
    context.updateStatus(
        "Linked " + created.memberKeys().size() + " shapes into group \""
            + created.id() + "\" (double-click group center circle to edit or ungroup)");
    return true;
  }

  @Override
  public boolean onKeyPress(final EditorPanelContext context, final int keyCode) {
    if (keyCode != KeyEvent.VK_BACK_SPACE || this.selectedKeys.isEmpty()) {
      return false;
    }
    final List<String> ordered = new ArrayList<>(this.selectedKeys);
    this.selectedKeys.remove(ordered.getLast());
    this.syncDraftAndStatus(context);
    return true;
  }

  @Override
  protected MouseToolAdapter createMouseAdapter() {
    return new MouseToolAdapter() {
      @Override
      public void mousePressed(final EditorPanelContext context, final MouseEvent event) {
        if (event.getButton() != MouseEvent.BUTTON1) {
          return;
        }
        GroupLinkTool.this.handleLeftClick(context, event);
      }

      @Override
      public void mouseMoved(final EditorPanelContext context, final MouseEvent event) {
        GroupLinkTool.this.handleHover(context, event);
      }

      @Override
      public void mouseClicked(final EditorPanelContext context, final MouseEvent event) {
        if (event.getButton() != MouseEvent.BUTTON1 || event.getClickCount() != 2) {
          return;
        }
        GroupLinkTool.this.handleDoubleClick(context, event);
      }
    };
  }

  private void handleLeftClick(final EditorPanelContext context, final MouseEvent event) {
    final NormPoint hitNorm = context.unclampedNormPointFromScreen(event.getPoint());
    final int width = context.image().getWidth();
    final int height = context.image().getHeight();

    if (this.selectedKeys.isEmpty()) {
      final Optional<AnnotationGroup> hitGroup = AnnotationSelectionEditor.hitGroupCenter(
          context.session().document(), hitNorm.x(), hitNorm.y(), width, height, context.zoom());
      if (hitGroup.isPresent()) {
        final AnnotationGroup group = hitGroup.get();
        context.updateStatus(
            "Group \"" + group.id() + "\" (" + group.memberKeys().size()
                + " shapes) — double-click center circle to edit or ungroup");
        return;
      }
    }

    final Optional<String> hitShape = AnnotationSelectionEditor.hitAnnotation(
        context.session().document().entries(),
        hitNorm.x(),
        hitNorm.y(),
        width,
        height,
        context.zoom());
    if (hitShape.isEmpty()) {
      return;
    }

    final String key = hitShape.get();
    if (!this.selectedKeys.add(key)) {
      this.selectedKeys.remove(key);
    }
    this.syncDraftAndStatus(context);
  }

  private void handleDoubleClick(final EditorPanelContext context, final MouseEvent event) {
    if (!this.selectedKeys.isEmpty()) {
      return;
    }
    final NormPoint hitNorm = context.unclampedNormPointFromScreen(event.getPoint());
    final Optional<AnnotationGroup> hitGroup = AnnotationSelectionEditor.hitGroupCenter(
        context.session().document(),
        hitNorm.x(),
        hitNorm.y(),
        context.image().getWidth(),
        context.image().getHeight(),
        context.zoom());
    hitGroup.ifPresent(group -> GroupEditFlow.editGroup(context, group));
  }

  private void handleHover(final EditorPanelContext context, final MouseEvent event) {
    if (!(context instanceof ImageCanvas canvas)) {
      return;
    }
    if (!this.selectedKeys.isEmpty()) {
      canvas.clearHoveredGroupKey();
      canvas.setTransientCursor(null);
      return;
    }
    final NormPoint norm = context.unclampedNormPointFromScreen(event.getPoint());
    final Optional<AnnotationGroup> hitGroup = AnnotationSelectionEditor.hitGroupCenter(
        context.session().document(),
        norm.x(),
        norm.y(),
        context.image().getWidth(),
        context.image().getHeight(),
        context.zoom());
    if (hitGroup.isPresent()) {
      canvas.setHoveredGroupKey(hitGroup.get().key());
      canvas.setTransientCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    } else {
      canvas.clearHoveredGroupKey();
      canvas.setTransientCursor(null);
    }
  }

  private void syncDraftAndStatus(final EditorPanelContext context) {
    if (context instanceof ImageCanvas canvas) {
      if (this.selectedKeys.isEmpty()) {
        canvas.clearDraft();
      } else {
        canvas.setDraft(new EditorDraft.GroupSelection(List.copyOf(this.selectedKeys)));
      }
    }
    if (this.selectedKeys.isEmpty()) {
      context.updateStatus(
          "Group shapes: click 2+ shapes to link, Enter to confirm, Esc to cancel");
      return;
    }
    final String firstClass = this.selectedKeys.stream()
        .findFirst()
        .flatMap(context.session().document()::findByKey)
        .map(AnnotationEntry::id)
        .orElse("group");
    if (this.selectedKeys.size() == 1) {
      context.updateStatus(
          "Selected 1 shape (\"" + firstClass + "\") — click at least 1 more shape, Esc to cancel");
    } else {
      context.updateStatus(
          "Selected " + this.selectedKeys.size() + " shapes (default class \"" + firstClass
              + "\") — Enter to confirm, Esc to cancel");
    }
  }
}
