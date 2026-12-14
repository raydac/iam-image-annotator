package com.igormaznitsa.annotator.api.model;

import static java.util.Objects.requireNonNull;
import static java.util.UUID.randomUUID;

import java.util.LinkedHashSet;
import java.util.List;

public record AnnotationGroup(String key, String id, List<String> memberKeys) {

  public static final int MIN_MEMBERS = 2;

  public AnnotationGroup {
    requireNonNull(key, "key");
    id = ClassNames.normalize(id);
    requireNonNull(memberKeys, "memberKeys");
    final List<String> unique = List.copyOf(new LinkedHashSet<>(memberKeys));
    if (unique.size() < MIN_MEMBERS) {
      throw new IllegalArgumentException(
          "Annotation group requires at least " + MIN_MEMBERS + " distinct shapes");
    }
    memberKeys = unique;
  }

  public static AnnotationGroup create(final String id, final List<String> memberKeys) {
    return new AnnotationGroup(randomUUID().toString(), id, memberKeys);
  }

  public AnnotationGroup withId(final String newId) {
    return new AnnotationGroup(this.key, newId, this.memberKeys);
  }

  public AnnotationGroup withMemberKeys(final List<String> newMemberKeys) {
    return new AnnotationGroup(this.key, this.id, newMemberKeys);
  }
}
