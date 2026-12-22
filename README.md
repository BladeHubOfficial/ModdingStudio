# ModdingStudio 0.23 (Phase 23, not yet compiled or tested)

## Build from a phone
1. Create a GitHub repository with a README and open a Codespace on it.
2. Upload ModdingStudio-Phase23.zip into the Codespace, then run:
   rm -rf app/src/main/java && unzip -o ModdingStudio-Phase23.zip && rm ModdingStudio-Phase23.zip && git add -A && git commit -m "Phase 23" && git push
   (The rm -rf first removes old source files. Without it, a file that an earlier phase had and this one
   dropped stays in the repository and can break the build with "conflicting overloads".)
3. In the repository's Actions tab, open the newest finished run and download the APK artifact (its name
   comes from your workflow file, so it may still say Phase21).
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

Phase 16: GIF and video imports sampled at the project FPS, reference and inserted images up to 2048, centered thumbnails,
Adobe Animate and ibisPaint entries in the import list (with export instructions).

Phase 17: no limit on frames (drawings) per project or per import. Very large projects can run out of memory; a project
that fails to load is left untouched instead of being overwritten.

Phase 18: straight-line ruler with 15 degree snapping, polygon tool (outline or fill), curve tool (start, end, bend).

Phase 19: drawings load from disk only when needed (big projects open without running out of memory; unused drawings go back to disk),
gallery rebuilt in the ibisPaint style: grid with Select, tap an artwork for a zoomed preview you can swipe through with Edit and
Preview buttons, Artwork Information (rename, size, dates), File Type export menu, a menu with Move to Recently Deleted / Delete
Permanently / Duplicate, and a Recently Deleted Artworks bin with Restore.

Phase 20: brush cursor (a hollow ring the size of the brush that inverts the colors under it, stays where you last touched),
smoother drawing (curves through the touch points, every batched touch point used, only the changed part of the screen redrawn,
the stabilizer line catches up with your finger on release).

## Not built yet
Layer masks and folders, vector layers, camera, symbols.

Phase 20.1: the brush ring cursor now disappears when you lift your finger.

Phase 21: fixed bugs, exporting, and save locations.

Bugs fixed:
- A brand-new, never-imported project no longer shows "Couldn't load this project
  (not enough memory?)" on first open, and its drawings now save correctly. The message
  was a false alarm: the loader treated "no project file yet" the same as a real failure,
  which also silently blocked every save afterward.
- The gallery screen (grid, dialogs, buttons) now follows the app's light/dark theme
  instead of always using its own fixed colors.

Exporting and save locations: every export now saves straight to a fixed folder with no
save-location prompt, and the app tells you where it saved:
- PNG frame: Pictures/ModdingStudio/Exports/Images/
- Animated GIF: Pictures/ModdingStudio/Exports/Images/
- MP4 video: Pictures/ModdingStudio/Exports/Video/
- Sprite sheet + XML: Pictures/ModdingStudio/Exports/Spritesheets/<name you typed>/

Phase 21.1: fixed a build error left in Phase 21 (DrawView.kt line ~347, a stray
`source` reference from the earlier bug fix), and finished the rest of "Exporting":
- JPG alongside PNG for a single exported frame (flattened onto white, since JPG has no
  transparency)
- A frame picker for naming animations: tap a start and end frame and give a name, instead
  of typing "name:1-4" by hand; it still fills the same text field, which you can also edit
  directly
- A checklist of layers to leave out of just this export, without changing their real
  visibility in the project
- MOV videos import the same way MP4s already did (this mostly already worked; the file-name
  fallback now also recognizes .mov)

Phase 22: Animation Features and Settings.

Animation:
- Custom easing: besides Linear / Ease in / Ease out / Ease in-out there is now a Custom curve
  with two draggable-by-slider handles (like CSS cubic-bezier), used by motion and shape tweens.
- Motion path: in Motion tween, choose "Draw a path", tap the drawing's start point and then each
  point it should pass through; the drawing follows that path at the eased speed.
- Shape tween (approximate): pick another frame and the frames in between cross-dissolve from one
  drawing to the other. It blends the two drawings; it does not morph their outlines, so the
  checklist still lists Shape Tweening as Not Added.
- Audio: trim start/end, volume, a waveform preview, and scrubbing the timeline while paused seeks
  the audio. The waveform is a best-effort decode and may be blank for some files or devices.
  Still one audio track only (no Multiple Audio Tracks or Audio Timeline lane yet).

Settings:
- Theme picker with 7 themes: ModdingStudio Dark, ModdingStudio Light, Adobe Animate Theme, Adobe
  Flash Theme, ibisPaint Theme, Clip Art Theme, Krita Theme. These are color styles, not clones.
- Interpolation on zoom in: Pixelated (default) or Smooth.
- Quick color picker: when on, holding the brush or eraser still for about half a second samples
  the color under your finger instead of drawing. These two toggles apply the next time you open a
  project.

Phase 23: Brushes, Layers and Color.

Brushes (open Brush settings; the new tabs are Texture and Blend, and tilt is under Dynamic):
- Brush textures: None, Paper, Canvas, Grain, Hatch, Halftone, each with strength and size. The
  texture is multiplied into the stroke and stays fixed to the canvas like paper grain. It does not
  appear in the small preview in the settings dialog, only in real strokes. The eraser ignores it.
- Brush blending: each brush can draw with Multiply, Screen, Overlay, Darken, Lighten, Color dodge,
  Color burn, Soft light, Hard light, Difference or Add. This is a blend mode for the stroke, not a
  smudge or color-mixing tool (that is not added).
- Tilt sensitivity: with a stylus that reports pen angle, leaning the pen can widen and/or lighten the
  line (two sliders). Fingers and mice are not affected. Untested on real hardware.
- Brush library and search: Tools menu, "Brush library", or the first item of the brush menu. 18
  ready-made brushes in Basic / Textured / Blend / Tilt, plus your own saved brushes (rename and
  delete any of them). Search matches names, brush type, texture and blend names. All new settings
  are saved in custom brushes.

Layers:
- Layer masks: in the layer panel, "Add mask" gives Show all, Hide all, or "Alpha mask from this
  layer" (opaque where this frame of the layer has drawing). One mask covers every frame of the
  layer. "Edit mask" sends the brush, eraser, fill, gradient and shapes to the mask: brush shows the
  layer, eraser hides it. While editing, hidden parts of the layer show faintly and strokes preview
  in red. Masks can be turned on/off, inverted and deleted, are saved with the project, support
  undo/redo, and are copied by Duplicate layer. Merge down applies the upper layer's mask but asks
  you to delete a mask on the lower layer first. There is no "apply mask to pixels" yet.
- Guide layers: turn on "Guide layer" for a layer. It shows while you draw but is left out of
  every export (PNG/JPG, GIF, MP4, sprite sheets) and out of the gallery thumbnail.

Color:
- Color wheel styles, switchable at the top of the color dialog: Legacy (the old wheel), ibisPaint
  (hue ring with a saturation/value square) and Adobe (square plus hue bar). The choice is remembered.
- Custom palettes: create, rename and delete palettes, add the current color, tap a swatch to use
  it and long-press to remove it. They are saved on the device and shared by all projects.

## ADOBE ANIMATE + IBIS PAINT X FEATURE CHECKLIST

Audited from the source code of Phase 23 (135 of 300 rows Done, 165 Not Added). I have not compiled or run this build, so "Done" means the code for it exists and is wired into the app.
Before adding any feature from this list, ask the owner first. If they say "we don't need that", delete its row here and do not add it.

| Feature | Done | Not Added |
|---|---|---|
| Freehand Brush | ☑ | ☐ |
| Pencil Tool | ☑ | ☐ |
| Pen Tool | ☑ | ☐ |
| Eraser | ☑ | ☐ |
| Paint Bucket | ☑ | ☐ |
| Eyedropper | ☑ | ☐ |
| Line Tool | ☑ | ☐ |
| Rectangle Tool | ☑ | ☐ |
| Ellipse Tool | ☑ | ☐ |
| Polygon Tool | ☑ | ☐ |
| Star Tool | ☐ | ☑ |
| Bezier Curves | ☑ | ☐ |
| Vector Drawing | ☐ | ☑ |
| Raster Drawing | ☑ | ☐ |
| Custom Brushes | ☑ | ☐ |
| Brush Size Adjustment | ☑ | ☐ |
| Brush Opacity | ☑ | ☐ |
| Brush Spacing | ☑ | ☐ |
| Brush Stabilization | ☑ | ☐ |
| Stroke Prediction | ☐ | ☑ |
| Pressure Sensitivity | ☑ | ☐ |
| Tilt Sensitivity | ☑ | ☐ |
| Brush Textures | ☑ | ☐ |
| Brush Blending | ☑ | ☐ |
| Custom Brush Creation | ☑ | ☐ |
| Brush Import / Export | ☐ | ☑ |
| Brush Presets | ☑ | ☐ |
| Brush Search | ☑ | ☐ |
| Brush Rotation | ☑ | ☐ |
| Symmetry Drawing | ☑ | ☐ |
| Shape Recognition | ☐ | ☑ |
| Drawing Rulers | ☐ | ☑ |
| Selection Tool | ☑ | ☐ |
| Direct Selection | ☐ | ☑ |
| Lasso Selection | ☑ | ☐ |
| Magic Wand | ☑ | ☐ |
| Rectangle Selection | ☑ | ☐ |
| Ellipse Selection | ☐ | ☑ |
| Polygon Selection | ☐ | ☑ |
| Freehand Selection | ☑ | ☐ |
| Transform Tool | ☑ | ☐ |
| Move Tool | ☑ | ☐ |
| Scale / Resize | ☑ | ☐ |
| Rotate | ☑ | ☐ |
| Skew | ☐ | ☑ |
| Distort | ☐ | ☑ |
| Perspective Transform | ☐ | ☑ |
| Mesh Transform | ☐ | ☑ |
| Flip Horizontal | ☑ | ☐ |
| Flip Vertical | ☑ | ☐ |
| Copy and Paste | ☑ | ☐ |
| Duplicate Layers | ☑ | ☐ |
| Group Objects | ☐ | ☑ |
| Align Objects | ☐ | ☑ |
| Distribute Objects | ☐ | ☑ |
| Snap to Grid | ☐ | ☑ |
| Snap to Objects | ☐ | ☑ |
| Multiple Layers | ☑ | ☐ |
| Layer Folders | ☐ | ☑ |
| Layer Grouping | ☐ | ☑ |
| Layer Visibility | ☑ | ☐ |
| Layer Locking | ☑ | ☐ |
| Layer Opacity | ☑ | ☐ |
| Blending Modes | ☑ | ☐ |
| Layer Clipping | ☑ | ☐ |
| Alpha Lock | ☑ | ☐ |
| Alpha Mask | ☑ | ☐ |
| Layer Masks | ☑ | ☐ |
| Layer Duplication | ☑ | ☐ |
| Layer Merging | ☑ | ☐ |
| Layer Reordering | ☑ | ☐ |
| Layer Naming | ☑ | ☐ |
| Layer Effects | ☐ | ☑ |
| Layer Filters | ☑ | ☐ |
| Adjustment Layers | ☐ | ☑ |
| Reference Layers | ☐ | ☑ |
| Vector Layers | ☐ | ☑ |
| Raster Layers | ☑ | ☐ |
| Layer Thumbnails | ☑ | ☐ |
| Background Layer | ☐ | ☑ |
| Import Image as Layer | ☑ | ☐ |
| Animation Timeline | ☑ | ☐ |
| Frame-by-Frame Animation | ☑ | ☐ |
| Onion Skin | ☑ | ☐ |
| Previous / Next Frame Preview | ☑ | ☐ |
| Keyframes | ☑ | ☐ |
| Blank Keyframes | ☑ | ☐ |
| Frame Duplication | ☑ | ☐ |
| Frame Deletion | ☑ | ☐ |
| Frame Insertion | ☑ | ☐ |
| Frame Reordering | ☑ | ☐ |
| Frame Selection | ☑ | ☐ |
| Frame Copying / Pasting | ☑ | ☐ |
| FPS Control | ☑ | ☐ |
| Playback Preview | ☑ | ☐ |
| Loop Playback | ☑ | ☐ |
| Playback Range | ☐ | ☑ |
| Timeline Zoom | ☐ | ☑ |
| Timeline Scrolling | ☑ | ☐ |
| Multiple Animation Layers | ☑ | ☐ |
| Motion Tweening | ☑ | ☐ |
| Classic Tweening | ☐ | ☑ |
| Shape Tweening | ☐ | ☑ |
| Motion Paths | ☑ | ☐ |
| Custom Easing | ☑ | ☐ |
| Easing Presets | ☑ | ☐ |
| Frame Labels | ☐ | ☑ |
| Animation Symbols | ☐ | ☑ |
| Nested Animations | ☐ | ☑ |
| Movie Clips | ☐ | ☑ |
| Graphic Symbols | ☐ | ☑ |
| Button Symbols | ☐ | ☑ |
| Bone Animation | ☐ | ☑ |
| Inverse Kinematics | ☐ | ☑ |
| Character Rigging | ☐ | ☑ |
| Camera Movement | ☐ | ☑ |
| Camera Zoom | ☐ | ☑ |
| Camera Rotation | ☐ | ☑ |
| Camera Panning | ☐ | ☑ |
| Layer Parenting | ☐ | ☑ |
| Layer Depth | ☐ | ☑ |
| Audio Timeline | ☐ | ☑ |
| Audio Waveform | ☑ | ☐ |
| Audio Trimming | ☑ | ☐ |
| Audio Volume Adjustment | ☑ | ☐ |
| Multiple Audio Tracks | ☐ | ☑ |
| Audio Scrubbing | ☑ | ☐ |
| Animation Sound Synchronization | ☑ | ☐ |
| Animated GIF Export | ☑ | ☐ |
| Animation Video Export | ☑ | ☐ |
| Individual Frame Export | ☑ | ☐ |
| Spritesheet Export | ☑ | ☐ |
| Color Picker | ☑ | ☐ |
| Custom Color Palettes | ☑ | ☐ |
| HEX / RGB / HSV Input | ☑ | ☐ |
| Gradient Fill | ☑ | ☐ |
| Linear Gradient | ☑ | ☐ |
| Radial Gradient | ☐ | ☑ |
| Gradient Editing | ☐ | ☑ |
| Color Replacement | ☐ | ☑ |
| Brightness / Contrast | ☑ | ☐ |
| Hue / Saturation | ☐ | ☑ |
| Color Balance | ☐ | ☑ |
| Curves Adjustment | ☐ | ☑ |
| Levels Adjustment | ☐ | ☑ |
| Gaussian Blur | ☑ | ☐ |
| Motion Blur | ☐ | ☑ |
| Radial Blur | ☐ | ☑ |
| Drop Shadow | ☐ | ☑ |
| Glow Effects | ☐ | ☑ |
| Bevel Effects | ☐ | ☑ |
| Inner / Outer Glow | ☐ | ☑ |
| Outline / Stroke Effects | ☐ | ☑ |
| Noise Effects | ☐ | ☑ |
| Pixelation Effects | ☐ | ☑ |
| Glitch Effects | ☐ | ☑ |
| Chromatic Aberration | ☐ | ☑ |
| Distortion Effects | ☐ | ☑ |
| Artistic Filters | ☐ | ☑ |
| Sharpening | ☐ | ☑ |
| Emboss / Relief | ☐ | ☑ |
| Text Tool | ☑ | ☐ |
| Editable Text | ☐ | ☑ |
| Font Selection | ☐ | ☑ |
| Font Size | ☑ | ☐ |
| Bold / Italic | ☐ | ☑ |
| Text Color | ☑ | ☐ |
| Text Alignment | ☐ | ☑ |
| Letter Spacing | ☐ | ☑ |
| Line Spacing | ☐ | ☑ |
| Paragraph Formatting | ☐ | ☑ |
| Text Rotation | ☑ | ☐ |
| Text Transformation | ☑ | ☐ |
| Text Outlines | ☐ | ☑ |
| Text Shadows | ☐ | ☑ |
| Text on a Path | ☐ | ☑ |
| Vertical Text | ☐ | ☑ |
| Dynamic Text | ☐ | ☑ |
| Input Text Fields | ☐ | ☑ |
| Text Animation | ☐ | ☑ |
| Font Importing | ☐ | ☑ |
| Custom Fonts | ☐ | ☑ |
| Grid | ☑ | ☐ |
| Customizable Grid | ☐ | ☑ |
| Rulers | ☐ | ☑ |
| Horizontal / Vertical Guides | ☐ | ☑ |
| Perspective Ruler | ☐ | ☑ |
| Symmetry Ruler | ☐ | ☑ |
| Radial Ruler | ☐ | ☑ |
| Circular Ruler | ☐ | ☑ |
| Parallel Ruler | ☐ | ☑ |
| Ellipse Ruler | ☐ | ☑ |
| Snap to Guides | ☐ | ☑ |
| Zoom | ☑ | ☐ |
| Pan Canvas | ☑ | ☐ |
| Rotate Canvas | ☑ | ☐ |
| Full-Screen Workspace | ☐ | ☑ |
| Customizable Workspace | ☐ | ☑ |
| Floating Panels | ☐ | ☑ |
| Keyboard Shortcuts | ☐ | ☑ |
| Touch Gestures | ☑ | ☐ |
| Stylus Support | ☑ | ☐ |
| Pressure Customization | ☑ | ☐ |
| Reference Image Window | ☐ | ☑ |
| Color History | ☑ | ☐ |
| Customizable Shortcuts | ☐ | ☑ |
| PNG Import / Export | ☑ | ☐ |
| JPG Import / Export | ☐ | ☑ |
| GIF Import / Export | ☑ | ☐ |
| SVG Import / Export | ☐ | ☑ |
| PSD Import / Export | ☐ | ☑ |
| AI Import | ☐ | ☑ |
| EPS Import / Export | ☐ | ☑ |
| PDF Export | ☐ | ☑ |
| MP4 Export | ☑ | ☐ |
| MOV Export | ☐ | ☑ |
| XML Export | ☑ | ☐ |
| Audio Import / Export | ☐ | ☑ |
| Video Import | ☑ | ☐ |
| Image Sequence Export | ☑ | ☐ |
| Transparent Background Export | ☑ | ☐ |
| Export Selected Layers | ☐ | ☑ |
| Symbols Library | ☐ | ☑ |
| Reusable Graphic Symbols | ☐ | ☑ |
| Movie Clip Symbols | ☐ | ☑ |
| Interactive Button Symbols | ☐ | ☑ |
| Nested Timelines | ☐ | ☑ |
| Motion Tween Editor | ☑ | ☐ |
| Shape Tween Editor | ☐ | ☑ |
| Classic Tween Editor | ☐ | ☑ |
| Motion Path Editing | ☐ | ☑ |
| Motion Presets | ☐ | ☑ |
| Custom Easing Curves | ☑ | ☐ |
| Bone Tool | ☐ | ☑ |
| Inverse Kinematics | ☐ | ☑ |
| Character Rigging | ☐ | ☑ |
| Parenting System | ☐ | ☑ |
| Camera System | ☐ | ☑ |
| Scene Management | ☐ | ☑ |
| Multiple Scenes | ☐ | ☑ |
| Library Asset Management | ☐ | ☑ |
| Reusable Components | ☐ | ☑ |
| Interactive Animation | ☐ | ☑ |
| JavaScript Actions | ☐ | ☑ |
| ActionScript Support | ☐ | ☑ |
| Code Editor | ☐ | ☑ |
| Syntax Highlighting | ☐ | ☑ |
| Code Snippets | ☐ | ☑ |
| HTML5 Canvas Publishing | ☐ | ☑ |
| WebGL Publishing | ☐ | ☑ |
| Brush Library | ☑ | ☐ |
| Downloadable Brushes | ☐ | ☑ |
| Material Library | ☐ | ☑ |
| Material Search | ☐ | ☑ |
| Manga Screentones | ☐ | ☑ |
| Manga Panel Tools | ☐ | ☑ |
| Comic Creation Tools | ☐ | ☑ |
| Drawing Process Recording | ☐ | ☑ |
| Drawing Process Playback | ☐ | ☑ |
| Drawing Process Sharing | ☐ | ☑ |
| AI Background Removal | ☐ | ☑ |
| 3D Materials | ☐ | ☑ |
| Smart Shape | ☐ | ☑ |
| Vector Selection | ☐ | ☑ |
| Recently Deleted Artworks | ☐ | ☑ |
| Artwork Gallery | ☑ | ☐ |
| Cloud Synchronization | ☐ | ☑ |
| Online Artwork Community | ☐ | ☑ |
| Custom Canvas Dimensions | ☑ | ☐ |
| Canvas Presets | ☑ | ☐ |
| DPI / Resolution Settings | ☐ | ☑ |
| Project Duplication | ☑ | ☐ |
| Project Renaming | ☑ | ☐ |
| Project Gallery | ☑ | ☐ |
| Recent Projects | ☑ | ☐ |
| Project Thumbnails | ☑ | ☐ |
| Autosave | ☑ | ☐ |
| Undo History | ☑ | ☐ |
| Redo History | ☑ | ☐ |
| Crash Recovery | ☑ | ☐ |
| Backup and Restore | ☐ | ☑ |
| Asset Library | ☐ | ☑ |
| Cloud Storage | ☐ | ☑ |
| Project Sharing | ☐ | ☑ |
| Export Settings Presets | ☐ | ☑ |
| Five-Step Crash-Resistant Undo Recovery | ☑ | ☐ |
| Automatic Project Saving | ☑ | ☐ |
| Drawing / Animation Workspace Switching | ☐ | ☑ |
| Shared Drawing and Animation Layer System | ☑ | ☐ |
| Drawing-to-Animation Conversion | ☐ | ☑ |
| Animation-to-Spritesheet Conversion | ☑ | ☐ |
| Spritesheet Metadata Generation | ☑ | ☐ |
| Sprite Atlas Packing | ☑ | ☐ |
| Animation Tagging | ☑ | ☐ |
| Animation Asset Library | ☐ | ☑ |
| Reusable Animation Components | ☐ | ☑ |
| Multiple Project Tabs | ☐ | ☑ |
| Project Version History | ☐ | ☑ |
| Background Project Backups | ☐ | ☑ |
| Performance Monitoring | ☐ | ☑ |
