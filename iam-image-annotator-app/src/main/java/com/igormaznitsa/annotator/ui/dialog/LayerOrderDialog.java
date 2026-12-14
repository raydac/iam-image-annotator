package com.igormaznitsa.annotator.ui.dialog;

import com.igormaznitsa.annotator.api.model.AnnotationEntry;
import com.igormaznitsa.annotator.api.model.ClassNames;
import com.igormaznitsa.annotator.api.service.EditorSession;
import com.igormaznitsa.annotator.ui.api.EditorPanelContext;
import com.igormaznitsa.annotator.ui.editor.ImageCanvas;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Frame;
import java.awt.Graphics;
import java.awt.Point;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.ListCellRenderer;
import javax.swing.ListSelectionModel;
import javax.swing.border.EmptyBorder;

public final class LayerOrderDialog extends JDialog {

  private static final int VISIBILITY_COLUMN_WIDTH = 30;

  private final EditorPanelContext context;
  private final EditorSession session;
  private final DefaultListModel<AnnotationEntry> model = new DefaultListModel<>();
  private final JList<AnnotationEntry> list = new JList<>(this.model);
  private final JButton upButton = new JButton("Up");
  private final JButton downButton = new JButton("Down");
  private final JButton renameButton = new JButton("Rename");

  public LayerOrderDialog(final Frame owner, final EditorPanelContext context) {
    super(owner, "Annotation layers", true);
    this.context = context;
    this.session = context.session();
    this.setLayout(new BorderLayout(8, 8));
    this.list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
    this.list.setCellRenderer(new LayerCellRenderer());
    this.list.addListSelectionListener(event -> {
      if (!event.getValueIsAdjusting()) {
        this.selectFocusedLayerOnCanvas();
        this.updateButtonStates();
      }
    });
    this.list.addMouseListener(new MouseAdapter() {
      @Override
      public void mouseClicked(final MouseEvent event) {
        LayerOrderDialog.this.toggleVisibilityAt(event);
      }
    });
    this.add(new JScrollPane(this.list), BorderLayout.CENTER);
    this.add(this.buildButtons(), BorderLayout.SOUTH);
    this.reload();
    this.updateButtonStates();
    this.setSize(420, 360);
    this.setLocationRelativeTo(owner);
  }

  public static void showFor(final Frame owner, final EditorPanelContext context) {
    new LayerOrderDialog(DialogParents.frameOf(owner), context).setVisible(true);
    if (context instanceof ImageCanvas canvas) {
      canvas.requestFocusInWindow();
    }
  }

  private JPanel buildButtons() {
    final JPanel panel = new JPanel(new FlowLayout(FlowLayout.LEFT));
    panel.add(this.upButton);
    panel.add(this.downButton);
    panel.add(this.renameButton);
    final JButton close = new JButton("Close");
    panel.add(close);
    this.upButton.addActionListener(event -> this.moveSelected(-1));
    this.downButton.addActionListener(event -> this.moveSelected(1));
    this.renameButton.addActionListener(event -> this.renameSelected());
    close.addActionListener(event -> this.dispose());
    return panel;
  }

  private void updateButtonStates() {
    final int selectedIndex = this.list.getSelectedIndex();
    final AnnotationEntry entry = this.list.getSelectedValue();
    this.upButton.setEnabled(selectedIndex > 0);
    this.downButton.setEnabled(selectedIndex >= 0 && selectedIndex < this.model.size() - 1);
    this.renameButton.setEnabled(entry != null && !entry.locked());
  }

  private void reload() {
    final String selectedKey = this.selectedKey();
    this.model.clear();
    for (final AnnotationEntry entry : this.session.document().entries()) {
      this.model.addElement(entry);
      if (entry.key().equals(selectedKey)) {
        this.list.setSelectedIndex(this.model.size() - 1);
      }
    }
    this.updateButtonStates();
  }

  private String selectedKey() {
    final AnnotationEntry entry = this.list.getSelectedValue();
    return entry == null ? this.context.selectedAnnotation().orElse(null) : entry.key();
  }

  private void selectFocusedLayerOnCanvas() {
    final AnnotationEntry entry = this.list.getSelectedValue();
    if (entry == null) {
      return;
    }
    if (entry.visible()) {
      this.context.selectAnnotation(entry.key());
    } else if (this.context.selectedAnnotation().filter(entry.key()::equals).isPresent()) {
      this.context.clearSelection();
    }
    this.context.repaintCanvas();
  }

  private void toggleVisibilityAt(final MouseEvent event) {
    final int row = this.list.locationToIndex(event.getPoint());
    if (row < 0 || !this.isInsideVisibilityColumn(row, event.getPoint())) {
      return;
    }
    final AnnotationEntry entry = this.model.getElementAt(row);
    final boolean visible = !entry.visible();
    this.session.recordUndoCheckpoint();
    this.session.document().setVisible(entry.key(), visible);
    if (!visible && this.context.selectedAnnotation().filter(entry.key()::equals).isPresent()) {
      this.context.clearSelection();
    }
    this.context.markDirty();
    this.context.repaintCanvas();
    this.reload();
    this.list.setSelectedIndex(row);
  }

  private boolean isInsideVisibilityColumn(final int row, final Point point) {
    final java.awt.Rectangle bounds = this.list.getCellBounds(row, row);
    return bounds != null
        && bounds.contains(point)
        && point.x - bounds.x <= VISIBILITY_COLUMN_WIDTH;
  }

  private void moveSelected(final int direction) {
    final int index = this.list.getSelectedIndex();
    final String key = this.selectedKey();
    if (key == null || index < 0) {
      return;
    }
    if (direction < 0 && index == 0) {
      return;
    }
    if (direction > 0 && index >= this.model.size() - 1) {
      return;
    }
    this.session.recordUndoCheckpoint();
    if (direction < 0) {
      this.session.document().moveUp(key);
    } else {
      this.session.document().moveDown(key);
    }
    this.context.markDirty();
    this.context.repaintCanvas();
    this.reload();
  }

  private void renameSelected() {
    final AnnotationEntry entry = this.list.getSelectedValue();
    if (entry == null) {
      return;
    }
    if (entry.locked()) {
      JOptionPane.showMessageDialog(
          DialogParents.frameOrSelf(this),
          "Annotation is locked: " + entry.id(),
          "Rename",
          JOptionPane.WARNING_MESSAGE);
      return;
    }
    final String newName = JOptionPane.showInputDialog(
        DialogParents.frameOrSelf(this),
        "New class label:",
        entry.id());
    if (newName == null || newName.isBlank()) {
      return;
    }
    try {
      final String normalized = ClassNames.normalize(newName.strip());
      if (normalized.equals(entry.id())) {
        return;
      }
      this.session.recordUndoCheckpoint();
      this.session.document().rename(entry.key(), normalized);
      this.session.rememberClassId(normalized);
      this.context.markDirty();
      this.context.repaintCanvas();
      this.reload();
    } catch (final IllegalArgumentException | IllegalStateException exception) {
      JOptionPane.showMessageDialog(
          DialogParents.frameOrSelf(this),
          exception.getMessage(),
          "Rename",
          JOptionPane.ERROR_MESSAGE);
    }
  }

  private static final class LayerCellRenderer extends JPanel
      implements ListCellRenderer<AnnotationEntry> {

    private final JCheckBox visible = new JCheckBox();
    private final ColorSwatch swatch = new ColorSwatch();
    private final JLabel label = new JLabel();

    LayerCellRenderer() {
      super(new FlowLayout(FlowLayout.LEFT, 8, 2));
      this.setBorder(new EmptyBorder(2, 2, 2, 2));
      this.visible.setPreferredSize(new Dimension(20, 20));
      this.visible.setOpaque(false);
      this.swatch.setPreferredSize(new Dimension(26, 14));
      this.add(this.visible);
      this.add(this.swatch);
      this.add(this.label);
    }

    @Override
    public Component getListCellRendererComponent(
        final JList<? extends AnnotationEntry> list,
        final AnnotationEntry entry,
        final int index,
        final boolean selected,
        final boolean focused) {
      final String lockSuffix = entry.locked() ? "  [locked]" : "";
      this.visible.setSelected(entry.visible());
      this.swatch.setColor(entry.fillColor());
      this.label.setText(entry.id() + lockSuffix + "  [" + entry.type().jsonName() + "]");
      this.label.setForeground(selected ? list.getSelectionForeground() : list.getForeground());
      this.setBackground(selected ? list.getSelectionBackground() : list.getBackground());
      this.setOpaque(selected);
      return this;
    }
  }

  private static final class ColorSwatch extends JComponent {

    private Color color = Color.GRAY;

    void setColor(final Color color) {
      this.color = color;
    }

    @Override
    protected void paintComponent(final Graphics graphics) {
      super.paintComponent(graphics);
      graphics.setColor(this.color);
      graphics.fillRect(1, 1, this.getWidth() - 2, this.getHeight() - 2);
      graphics.setColor(Color.DARK_GRAY);
      graphics.drawRect(0, 0, this.getWidth() - 1, this.getHeight() - 1);
    }
  }
}
