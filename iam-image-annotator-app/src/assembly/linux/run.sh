#!/bin/bash

ANNOTATOR_HOME="$(dirname "${BASH_SOURCE[0]}")"
JAVA_RUN="$ANNOTATOR_HOME/jre/bin/java"

exec "$JAVA_RUN" -Xmx4g -jar "$ANNOTATOR_HOME/iamimageannotator.jar" "$@"
