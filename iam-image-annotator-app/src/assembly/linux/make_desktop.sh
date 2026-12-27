#!/bin/bash

ANNOTATOR_HOME="$(realpath "$(dirname "${BASH_SOURCE[0]}")")"
TARGET="$ANNOTATOR_HOME/iamimageannotator.desktop"

echo "[Desktop Entry]" > "$TARGET"
echo "Encoding=UTF-8" >> "$TARGET"
echo "Name=IAM Image Annotator" >> "$TARGET"
echo "Comment=Annotate images and embed annotations into PNG" >> "$TARGET"
echo "GenericName=IAM Image Annotator" >> "$TARGET"
echo "Exec=$ANNOTATOR_HOME/run.sh" >> "$TARGET"
echo "Terminal=false" >> "$TARGET"
echo "Type=Application" >> "$TARGET"
echo "Icon=$ANNOTATOR_HOME/icon.svg" >> "$TARGET"
echo "Categories=Graphics;" >> "$TARGET"
echo "Keywords=annotate;image;yolo;png;" >> "$TARGET"
echo "StartupWMClass=IamImageAnnotator" >> "$TARGET"
echo "StartupNotify=true" >> "$TARGET"

echo "Desktop script has been generated: $TARGET"

if [ -d ~/.gnome/apps ]; then
    echo copy to ~/.gnome/apps
    cp -f "$TARGET" ~/.gnome/apps
fi

if [ -d ~/.local/share/applications ]; then
    echo copy to ~/.local/share/applications
    cp -f "$TARGET" ~/.local/share/applications
fi

if [ -d ~/Desktop ]; then
    echo copy to ~/Desktop
    cp -f "$TARGET" ~/Desktop
fi
