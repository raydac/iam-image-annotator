package com.igormaznitsa.annotator.api.model;

import static java.util.Objects.requireNonNull;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

public final class AnnotationDocument {

  private final List<AnnotationEntry> entries = new ArrayList<>();
  private final List<AnnotationGroup> groups = new ArrayList<>();
  private int nextFillColorIndex;

  public List<AnnotationEntry> entries() {
    return Collections.unmodifiableList(this.entries);
  }

  public List<AnnotationGroup> groups() {
    return Collections.unmodifiableList(this.groups);
  }

  public void replaceAll(final List<AnnotationEntry> source) {
    this.replaceAll(source, List.of());
  }

  public void replaceAll(
      final List<AnnotationEntry> source,
      final List<AnnotationGroup> sourceGroups) {
    requireNonNull(source, "source");
    requireNonNull(sourceGroups, "sourceGroups");
    this.entries.clear();
    this.entries.addAll(source);
    this.groups.clear();
    this.restoreValidatedGroups(sourceGroups);
    this.syncNextFillColorIndex();
  }

  public List<AnnotationEntry> snapshotEntries() {
    return List.copyOf(this.entries);
  }

  public List<AnnotationGroup> snapshotGroups() {
    return List.copyOf(this.groups);
  }

  public AnnotationDocumentSnapshot snapshot() {
    return new AnnotationDocumentSnapshot(this.entries, this.groups);
  }

  public void restoreEntries(final List<AnnotationEntry> source) {
    this.entries.clear();
    this.entries.addAll(source);
    this.pruneOrphanGroupMembers();
    this.syncNextFillColorIndex();
  }

  public void restore(final AnnotationDocumentSnapshot snapshot) {
    requireNonNull(snapshot, "snapshot");
    this.replaceAll(snapshot.entries(), snapshot.groups());
  }

  public String nextFillColor() {
    final String color = ShapeFillPalette.colorAt(this.nextFillColorIndex);
    this.nextFillColorIndex = (this.nextFillColorIndex + 1) % ShapeFillPalette.size();
    return color;
  }

  public AnnotationEntry add(final AnnotationEntry entry) {
    requireNonNull(entry, "entry");
    this.entries.add(entry);
    return entry;
  }

  public AnnotationEntry create(
      final String id,
      final AnnotationType type,
      final String fillColorHex,
      final AnnotationCoords coords) {
    final AnnotationEntry entry = new AnnotationEntry(
        id,
        type,
        ClassNames.normalizeColor(fillColorHex),
        coords,
        false,
        true);
    return this.add(entry);
  }

  public AnnotationGroup createGroup(
      final List<String> memberKeys,
      final Optional<String> className) {
    requireNonNull(memberKeys, "memberKeys");
    requireNonNull(className, "className");

    final List<String> orderedKeys = List.copyOf(new LinkedHashSet<>(memberKeys));
    if (orderedKeys.size() < AnnotationGroup.MIN_MEMBERS) {
      throw new IllegalArgumentException(
          "Group requires at least " + AnnotationGroup.MIN_MEMBERS + " distinct shapes");
    }
    for (final String key : orderedKeys) {
      this.requireIndex(key);
    }

    final AnnotationEntry firstMember = this.findByKey(orderedKeys.getFirst()).orElseThrow();
    final String resolvedClass = className
        .map(String::strip)
        .filter(value -> !value.isEmpty())
        .map(ClassNames::normalize)
        .orElseGet(firstMember::id);

    this.detachMembersFromExistingGroups(Set.copyOf(orderedKeys));
    final AnnotationGroup created = AnnotationGroup.create(resolvedClass, orderedKeys);
    this.groups.add(created);
    return created;
  }

  public void renameGroup(final String groupKey, final String newId) {
    final String normalized = ClassNames.normalize(newId);
    final int index = this.requireGroupIndex(groupKey);
    final AnnotationGroup current = this.groups.get(index);
    if (current.id().equals(normalized)) {
      return;
    }
    this.groups.set(index, current.withId(normalized));
  }

  public void removeGroup(final String groupKey) {
    this.groups.removeIf(group -> group.key().equals(groupKey));
  }

  public Optional<AnnotationGroup> findGroupByKey(final String groupKey) {
    return this.groups.stream().filter(group -> group.key().equals(groupKey)).findFirst();
  }

  public Optional<AnnotationGroup> findGroupContaining(final String entryKey) {
    return this.groups.stream()
        .filter(group -> group.memberKeys().contains(entryKey))
        .findFirst();
  }

  public String effectiveClassName(final AnnotationEntry entry) {
    requireNonNull(entry, "entry");
    return this.findGroupContaining(entry.key())
        .map(AnnotationGroup::id)
        .orElseGet(entry::id);
  }

  public List<String> effectiveClassNames() {
    final Set<String> groupedKeys = this.groups.stream()
        .flatMap(group -> group.memberKeys().stream())
        .collect(Collectors.toSet());
    final List<String> names = new ArrayList<>();
    for (final AnnotationEntry entry : this.entries) {
      if (!groupedKeys.contains(entry.key())) {
        names.add(entry.id());
      }
    }
    for (final AnnotationGroup group : this.groups) {
      names.add(group.id());
    }
    return List.copyOf(names);
  }

  public void updateCoords(final String key, final AnnotationCoords coords) {
    final int index = this.requireIndex(key);
    this.requireUnlocked(this.entries.get(index));
    this.entries.set(index, this.entries.get(index).withCoords(coords));
  }

  public void updateAnnotation(
      final String key,
      final AnnotationType type,
      final AnnotationCoords coords) {
    final int index = this.requireIndex(key);
    this.requireUnlocked(this.entries.get(index));
    final AnnotationEntry current = this.entries.get(index);
    this.entries.set(index, current.withType(type).withCoords(coords));
  }

  public void updateFillColor(final String key, final String fillColorHex) {
    final int index = this.requireIndex(key);
    this.requireUnlocked(this.entries.get(index));
    this.entries.set(index, this.entries.get(index)
        .withFillColor(ClassNames.normalizeColor(fillColorHex)));
  }

  public void setLocked(final String key, final boolean locked) {
    final int index = this.requireIndex(key);
    final AnnotationEntry current = this.entries.get(index);
    if (current.locked() == locked) {
      return;
    }
    this.entries.set(index, current.withLocked(locked));
  }

  public void setVisible(final String key, final boolean visible) {
    final int index = this.requireIndex(key);
    final AnnotationEntry current = this.entries.get(index);
    if (current.visible() == visible) {
      return;
    }
    this.entries.set(index, current.withVisible(visible));
  }

  public void remove(final String key) {
    this.entries.removeIf(entry -> entry.key().equals(key));
    this.detachMembersFromExistingGroups(Set.of(key));
  }

  public Optional<AnnotationEntry> findByKey(final String key) {
    return this.entries.stream().filter(entry -> entry.key().equals(key)).findFirst();
  }

  public void moveUp(final String key) {
    final int index = this.indexOf(key);
    if (index > 0) {
      Collections.swap(this.entries, index, index - 1);
    }
  }

  public void moveDown(final String key) {
    final int index = this.indexOf(key);
    if (index >= 0 && index < this.entries.size() - 1) {
      Collections.swap(this.entries, index, index + 1);
    }
  }

  public void moveToIndex(final String key, final int targetIndex) {
    final int currentIndex = this.requireIndex(key);
    if (targetIndex < 0 || targetIndex >= this.entries.size()) {
      throw new IllegalArgumentException(
          "targetIndex out of bounds: " + targetIndex + " (size " + this.entries.size() + ")");
    }
    if (currentIndex == targetIndex) {
      return;
    }
    final AnnotationEntry entry = this.entries.remove(currentIndex);
    this.entries.add(targetIndex, entry);
  }

  public void rename(final String key, final String newId) {
    final String normalized = ClassNames.normalize(newId);
    final int index = this.requireIndex(key);
    if (this.entries.get(index).id().equals(normalized)) {
      return;
    }
    this.requireUnlocked(this.entries.get(index));
    final AnnotationEntry current = this.entries.get(index);
    this.entries.set(index, current.withId(normalized));
  }

  private void restoreValidatedGroups(final List<AnnotationGroup> sourceGroups) {
    final Set<String> validKeys = this.entries.stream()
        .map(AnnotationEntry::key)
        .collect(Collectors.toSet());
    final Set<String> assignedKeys = new HashSet<>();
    for (final AnnotationGroup group : sourceGroups) {
      final List<String> members = group.memberKeys().stream()
          .filter(validKeys::contains)
          .filter(assignedKeys::add)
          .toList();
      if (members.size() >= AnnotationGroup.MIN_MEMBERS) {
        this.groups.add(group.withMemberKeys(members));
      }
    }
  }

  private void pruneOrphanGroupMembers() {
    final List<AnnotationGroup> existing = List.copyOf(this.groups);
    this.groups.clear();
    this.restoreValidatedGroups(existing);
  }

  private void detachMembersFromExistingGroups(final Set<String> keysToDetach) {
    final List<AnnotationGroup> updated = new ArrayList<>(this.groups.size());
    for (final AnnotationGroup group : this.groups) {
      final List<String> remaining = group.memberKeys().stream()
          .filter(memberKey -> !keysToDetach.contains(memberKey))
          .toList();
      if (remaining.size() >= AnnotationGroup.MIN_MEMBERS) {
        updated.add(remaining.size() == group.memberKeys().size()
            ? group
            : group.withMemberKeys(remaining));
      }
    }
    this.groups.clear();
    this.groups.addAll(updated);
  }

  private int indexOf(final String key) {
    for (int i = 0; i < this.entries.size(); i++) {
      if (this.entries.get(i).key().equals(key)) {
        return i;
      }
    }
    return -1;
  }

  private int requireIndex(final String key) {
    final int index = this.indexOf(key);
    if (index < 0) {
      throw new IllegalArgumentException("Unknown annotation: " + key);
    }
    return index;
  }

  private int requireGroupIndex(final String groupKey) {
    for (int i = 0; i < this.groups.size(); i++) {
      if (this.groups.get(i).key().equals(groupKey)) {
        return i;
      }
    }
    throw new IllegalArgumentException("Unknown annotation group: " + groupKey);
  }

  private void requireUnlocked(final AnnotationEntry entry) {
    if (entry.locked()) {
      throw new IllegalStateException("Annotation is locked: " + entry.id());
    }
  }

  private void syncNextFillColorIndex() {
    this.nextFillColorIndex = this.entries.size() % ShapeFillPalette.size();
  }
}
