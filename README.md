# ModdingStudio 0.15 (Phase 15, not yet compiled or tested)

## Build from a phone
1. Create a GitHub repository with a README and open a Codespace on it.
2. Upload ModdingStudio-Phase15.zip into the Codespace, then run:
   unzip -o ModdingStudio-Phase15.zip && rm ModdingStudio-Phase15.zip && git add -A && git commit -m "Phase 15" && git push
3. In the repository's Actions tab, open the finished run and download ModdingStudio-Phase15-apk.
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

Phase 6: custom brushes, ibisPaint brush QR import (size, opacity, minimum size, name), line, rectangle,
ellipse, mirror drawing, grayscale and invert.

Phase 7: rectangle and lasso selection, move, scale, rotate, flip, copy, paste, delete.

Phase 8: brush panel with stroke preview and tabs (Type, Basic, Shape, Jitter, Dynamic, Settings):
start/end thickness, opacity and duration, roundness, angle, jitter, scatter, pressure response.
New brushes: felt-tip pen, crayon, chalk.

Phase 9 (from the ibisPaint tutorial index): alpha lock, clipping, merge down, duplicate and rename layers,
all 17 blend modes, gradient tool, text tool, import image, grid, flip canvas view, basic filters.

Phase 10: animated GIF and MP4 export (uses the Scale setting, white background in MP4), motion tween
(move, rotate, scale, fade, easing), onion skin opacity and range.

Phase 11: live sprite sheet preview with frame boxes, Sparrow and generic XML, light theme, blur filters,
audio playback with the timeline.

Phase 12: ibisPaint-style tool popup, layer panel and exit menu; brush settings work on all brushes;
QR import reads more fields and reports them; import sprite sheets with XML, images (sliced), GIF, MP4, ZIP.

Phase 13: magic wand, radial symmetry, reference image, copy/paste frame, RGB sliders and color history,
custom XML templates.

Phase 14: New project screen with canvas sizes (square, 256 to 1536), import chooser, Animation settings
(fps, play mode, onion skin colors and opacity), ibis-style frame menu, sprite sheet import fix.

Phase 15: width x height canvases (up to 2048 per side), imports keep native pixels (no scaling), main menu
Settings with default project FPS, see-through editor bars.

## Not built yet
Rulers, polygon and curve tools, layer masks and folders, vector layers, camera, symbols.
