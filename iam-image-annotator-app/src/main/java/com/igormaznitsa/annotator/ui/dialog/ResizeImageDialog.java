package com.igormaznitsa.annotator.ui.dialog;

import static java.lang.Math.max;
import static java.lang.Math.round;

import java.awt.Component;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.util.Optional;
import javax.swing.JCheckBox;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

public final class ResizeImageDialog {

  private ResizeImageDialog() {
  }

  public static Optional<SizePx> show(
      final Component parent,
      final int imageWidth,
      final int imageHeight) {
    final JTextField widthField = new JTextField(Integer.toString(imageWidth), 8);
    final JTextField heightField = new JTextField(Integer.toString(imageHeight), 8);
    final JCheckBox keepAspect = new JCheckBox("Keep aspect ratio", true);
    final double aspectRatio = (double) imageWidth / imageHeight;
    final boolean[] syncing = {false};
    final ActiveField[] activeField = {ActiveField.WIDTH};

    final DocumentListener widthListener = new DocumentListener() {
      @Override
      public void insertUpdate(final DocumentEvent event) {
        this.onWidthChanged();
      }

      @Override
      public void removeUpdate(final DocumentEvent event) {
        this.onWidthChanged();
      }

      @Override
      public void changedUpdate(final DocumentEvent event) {
        this.onWidthChanged();
      }

      private void onWidthChanged() {
        if (syncing[0] || !keepAspect.isSelected()) {
          return;
        }
        activeField[0] = ActiveField.WIDTH;
        parsePositiveInt(widthField).ifPresent(width -> {
          syncing[0] = true;
          heightField.setText(Integer.toString(scaledHeight(width, aspectRatio)));
          syncing[0] = false;
        });
      }
    };
    final DocumentListener heightListener = new DocumentListener() {
      @Override
      public void insertUpdate(final DocumentEvent event) {
        this.onHeightChanged();
      }

      @Override
      public void removeUpdate(final DocumentEvent event) {
        this.onHeightChanged();
      }

      @Override
      public void changedUpdate(final DocumentEvent event) {
        this.onHeightChanged();
      }

      private void onHeightChanged() {
        if (syncing[0] || !keepAspect.isSelected()) {
          return;
        }
        activeField[0] = ActiveField.HEIGHT;
        parsePositiveInt(heightField).ifPresent(height -> {
          syncing[0] = true;
          widthField.setText(Integer.toString(scaledWidth(height, aspectRatio)));
          syncing[0] = false;
        });
      }
    };
    widthField.getDocument().addDocumentListener(widthListener);
    heightField.getDocument().addDocumentListener(heightListener);
    keepAspect.addActionListener(event -> {
      if (!keepAspect.isSelected()) {
        return;
      }
      syncing[0] = true;
      if (activeField[0] == ActiveField.HEIGHT) {
        parsePositiveInt(heightField).ifPresent(height ->
            widthField.setText(Integer.toString(scaledWidth(height, aspectRatio))));
      } else {
        parsePositiveInt(widthField).ifPresent(width ->
            heightField.setText(Integer.toString(scaledHeight(width, aspectRatio))));
      }
      syncing[0] = false;
    });

    final JPanel panel = new JPanel(new GridBagLayout());
    final GridBagConstraints label = new GridBagConstraints();
    label.gridx = 0;
    label.anchor = GridBagConstraints.WEST;
    label.insets = new Insets(4, 0, 4, 8);
    final GridBagConstraints field = new GridBagConstraints();
    field.gridx = 1;
    field.fill = GridBagConstraints.HORIZONTAL;
    field.weightx = 1.0;
    field.insets = new Insets(4, 0, 4, 0);
    final GridBagConstraints unit = new GridBagConstraints();
    unit.gridx = 2;
    unit.anchor = GridBagConstraints.WEST;
    unit.insets = new Insets(4, 8, 4, 0);

    label.gridy = 0;
    panel.add(new JLabel("Width"), label);
    panel.add(widthField, field);
    unit.gridy = 0;
    panel.add(new JLabel("px"), unit);

    label.gridy = 1;
    panel.add(new JLabel("Height"), label);
    field.gridy = 1;
    panel.add(heightField, field);
    unit.gridy = 1;
    panel.add(new JLabel("px"), unit);

    final GridBagConstraints aspect = new GridBagConstraints();
    aspect.gridx = 0;
    aspect.gridy = 2;
    aspect.gridwidth = 3;
    aspect.anchor = GridBagConstraints.WEST;
    aspect.insets = new Insets(8, 0, 0, 0);
    panel.add(keepAspect, aspect);

    final int choice = JOptionPane.showConfirmDialog(
        DialogParents.frameOrSelf(parent),
        panel,
        "Resize image",
        JOptionPane.OK_CANCEL_OPTION,
        JOptionPane.PLAIN_MESSAGE);
    if (choice != JOptionPane.OK_OPTION) {
      return Optional.empty();
    }
    return parseSize(widthField, heightField);
  }

  private static Optional<SizePx> parseSize(
      final JTextField widthField,
      final JTextField heightField) {
    final Optional<Integer> width = parsePositiveInt(widthField);
    final Optional<Integer> height = parsePositiveInt(heightField);
    if (width.isEmpty() || height.isEmpty()) {
      JOptionPane.showMessageDialog(
          widthField,
          "Enter valid positive pixel width and height.",
          "Invalid size",
          JOptionPane.ERROR_MESSAGE);
      return Optional.empty();
    }
    return Optional.of(new SizePx(width.get(), height.get()));
  }

  private static Optional<Integer> parsePositiveInt(final JTextField field) {
    try {
      final int value = Integer.parseInt(field.getText().strip());
      if (value < 1) {
        return Optional.empty();
      }
      return Optional.of(value);
    } catch (final NumberFormatException exception) {
      return Optional.empty();
    }
  }

  private static int scaledHeight(final int width, final double aspectRatio) {
    return max(1, (int) round(width / aspectRatio));
  }

  private static int scaledWidth(final int height, final double aspectRatio) {
    return max(1, (int) round(height * aspectRatio));
  }

  private enum ActiveField {
    WIDTH,
    HEIGHT
  }

  public record SizePx(int width, int height) {
  }
}