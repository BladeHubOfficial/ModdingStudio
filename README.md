# ModdingStudio 0.3 (Phase 3, not yet compiled or tested)

## Build from a phone
1. Create a GitHub repository with a README and open a Codespace on it.
2. Upload ModdingStudio-Phase3.zip into the Codespace, then run:
   unzip -o ModdingStudio-Phase3.zip && rm ModdingStudio-Phase3.zip && git add -A && git commit -m "Phase 3" && git push
3. In the repository's Actions tab, open the finished run and download ModdingStudio-Phase3-apk.
4. Unzip it and install app-debug.apk.

## Build on a computer
Open this folder in Android Studio and press Run.

## Done
Pen, eraser, size, opacity, stylus pressure, 8 colors, two-finger pan/zoom/rotate,
undo/redo (160 MB history), autosave on leaving the app, PNG export.

Phase 2: up to 10 layers (opacity, blend mode, visibility, lock, reorder), color wheel and HEX,
fill, eyedropper, 6 brushes. Android 10 or newer.
Delete layer has no undo.

Phase 3: timeline, keyframes, blank keys, holds, duplicate/move/delete, playback, loop, FPS, onion skin.
Canvas is 1024 x 1024, up to 80 drawings. Timeline edits have no undo.

## Next
Phase 4: sprite sheet, XML and PNG frame export.
