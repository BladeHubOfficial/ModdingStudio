# ModdingStudio 0.5 (Phase 5, not yet compiled or tested)

## Build from a phone
1. Create a GitHub repository with a README and open a Codespace on it.
2. Upload ModdingStudio-Phase5.zip into the Codespace, then run:
   unzip -o ModdingStudio-Phase5.zip && rm ModdingStudio-Phase5.zip && git add -A && git commit -m "Phase 5" && git push
3. In the repository's Actions tab, open the finished run and download ModdingStudio-Phase5-apk.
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

Phase 4: sprite sheet + Sparrow/Adobe Animate XML (zip), named animations, columns, padding, scale, trim,
PNG frames. AntiCrash Undo: last 5 strokes, erases, fills and clears, kept on disk.

Phase 5: home screen, project gallery, per-brush settings (start/end size and length, stabilizer,
pressure minimum, spacing, hardness).

## Not built yet
Selection/transform, more brushes, masks, filters, rulers, vector tools, tweens, camera, symbols, audio, GIF/MP4.
