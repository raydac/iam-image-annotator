#!/bin/bash

ANNOTATOR_HOME="$(dirname "${BASH_SOURCE[0]}")"
LOG_FILE="$ANNOTATOR_HOME/console.log"
JAVA_RUN="$ANNOTATOR_HOME/jre/bin/java"

echo "JAVA_RUN=$JAVA_RUN" >"$LOG_FILE"
echo "------JAVA_VERSION------" >>"$LOG_FILE"
"$JAVA_RUN" -version >>"$LOG_FILE" 2>&1
echo "------------------------" >>"$LOG_FILE"

"$JAVA_RUN" -Xmx4g -jar "$ANNOTATOR_HOME/iamimageannotator.jar" "$@" >>"$LOG_FILE" 2>&1
