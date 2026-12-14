package com.igormaznitsa.annotator.ui.editor;

import com.igormaznitsa.annotator.api.model.AnnotationGroup;
import com.igormaznitsa.annotator.ui.api.EditorPanelContext;
import com.igormaznitsa.annotator.ui.dialog.GroupEditDialog;
import java.awt.Component;
import java.util.Optional;

public final class GroupEditFlow {

  private GroupEditFlow() {
  }

  public static void editGroup(final EditorPanelContext context, final AnnotationGroup group) {
    final Component parent = context instanceof Component component ? component : null;
    final Optional<GroupEditDialog.Result> choice = GroupEditDialog.show(parent, group);
    if (choice.isEmpty()) {
      context.updateStatus("Group edit cancelled");
      return;
    }
    switch (choice.get()) {
      case GroupEditDialog.Result.Rename(String newClassName) -> {
        if (newClassName.equals(group.id())) {
          return;
        }
        context.session().recordUndoCheckpoint();
        context.session().document().renameGroup(group.key(), newClassName);
        context.session().rememberClassId(newClassName);
        context.markDirty();
        context.repaintCanvas();
        context.updateStatus("Group renamed: " + group.id() + " -> " + newClassName);
      }
      case GroupEditDialog.Result.Ungroup() -> {
        context.session().recordUndoCheckpoint();
        context.session().document().removeGroup(group.key());
        context.markDirty();
        context.repaintCanvas();
        context.updateStatus("Group dissolved: " + group.id());
      }
    }
  }
}
