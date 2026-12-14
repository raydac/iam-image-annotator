package com.igormaznitsa.annotator.api.json;

import java.util.List;

final class AnnotationRootJson {

  List<AnnotationEntryJson> annotations;
  List<AnnotationGroupJson> groups;

  AnnotationRootJson() {
  }

  AnnotationRootJson(
      final List<AnnotationEntryJson> annotations,
      final List<AnnotationGroupJson> groups) {
    this.annotations = annotations;
    this.groups = groups;
  }
}
