package com.igormaznitsa.annotator.ui.dialog;

import com.igormaznitsa.annotator.api.model.AnnotationGroup;
import com.igormaznitsa.annotator.api.model.ClassNames;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.util.Optional;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JTextField;

public final class GroupEditDialog {

  private GroupEditDialog() {
  }

  public static Optional<Result> show(final Component parent, final AnnotationGroup group) {
    final Component owner = DialogParents.frameOrSelf(parent);
    final JTextField classField = new JTextField(group.id(), 24);
    classField.selectAll();

    final JPanel form = new JPanel(new GridBagLayout());
    final GridBagConstraints gbc = new GridBagConstraints();
    gbc.insets = new Insets(4, 4, 4, 4);
    gbc.anchor = GridBagConstraints.WEST;

    gbc.gridx = 0;
    gbc.gridy = 0;
    form.add(new JLabel("Group class name:"), gbc);

    gbc.gridx = 1;
    gbc.fill = GridBagConstraints.HORIZONTAL;
    gbc.weightx = 1.0;
    form.add(classField, gbc);

    gbc.gridx = 0;
    gbc.gridy = 1;
    gbc.gridwidth = 2;
    gbc.fill = GridBagConstraints.NONE;
    gbc.weightx = 0.0;
    form.add(new JLabel("Linked shapes: " + group.memberKeys().size()), gbc);

    final JPanel content = new JPanel(new BorderLayout(8, 8));
    content.add(form, BorderLayout.CENTER);

    final Object[] options = {"Apply", "Ungroup", "Cancel"};
    while (true) {
      final int choice = JOptionPane.showOptionDialog(
          owner,
          content,
          "Edit group",
          JOptionPane.DEFAULT_OPTION,
          JOptionPane.PLAIN_MESSAGE,
          null,
          options,
          options[0]);
      if (choice == JOptionPane.CLOSED_OPTION || choice == 2) {
        return Optional.empty();
      }
      if (choice == 1) {
        return Optional.of(new Result.Ungroup());
      }
      try {
        final String normalized = ClassNames.normalize(classField.getText().strip());
        return Optional.of(new Result.Rename(normalized));
      } catch (final IllegalArgumentException exception) {
        JOptionPane.showMessageDialog(
            owner,
            exception.getMessage(),
            "Invalid group class name",
            JOptionPane.ERROR_MESSAGE);
      }
    }
  }

  public sealed interface Result permits Result.Rename, Result.Ungroup {

    record Rename(String className) implements Result {
    }

    record Ungroup() implements Result {
    }
  }
}
