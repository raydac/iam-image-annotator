package com.igormaznitsa.annotator.api.json;

import java.util.List;

final class AnnotationGroupJson {

  String id;
  List<AnnotationEntryJson> annotations;

  AnnotationGroupJson() {
  }

  AnnotationGroupJson(final String id, final List<AnnotationEntryJson> annotations) {
    this.id = id;
    this.annotations = annotations;
  }
}
