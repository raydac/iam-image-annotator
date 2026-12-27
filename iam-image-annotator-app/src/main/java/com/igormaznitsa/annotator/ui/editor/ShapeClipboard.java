package com.igormaznitsa.annotator.ui.editor;

import static java.util.Objects.requireNonNull;
import static java.util.Optional.ofNullable;

import com.igormaznitsa.annotator.api.service.EditorSession;
import java.util.Optional;

public final class ShapeClipboard {

  private CopiedShape copied;
  private EditorSession sourceSession;
  private int completedPastes;

  public void store(final EditorSession sourceSession, final CopiedShape copied) {
    this.copied = requireNonNull(copied, "copied");
    this.sourceSession = requireNonNull(sourceSession, "sourceSession");
    this.completedPastes = 0;
  }

  public boolean hasContent() {
    return this.copied != null;
  }

  public Optional<CopiedShape> copied() {
    return ofNullable(this.copied);
  }

  public int nextOffsetSteps(final EditorSession targetSession) {
    requireNonNull(targetSession, "targetSession");
    this.completedPastes++;
    return targetSession == this.sourceSession ? this.completedPastes : this.completedPastes - 1;
  }
}
