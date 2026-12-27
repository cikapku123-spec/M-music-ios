# Liquid Glass bottom navigation (real library)

This folder holds the working integration of the real Liquid Glass library
(`com.github.QWEA0:liquidglass:v2.0.11`, from
`C:\Users\Revan Pc\Pictures\Liquid-Glass-Android-main`) into the M-Music bottom
navigation.

It is kept here instead of being pasted into `app/src` because another process
was actively editing the same files (`LiquidGlassBar.kt`, `AppRoot.kt`, ...)
while this was being built. Overwriting them would have mixed two half-finished
implementations.

## What it does

- `LiquidGlassNavBar.kt` replaces the hand-made glass approximation with the
  library's real widgets:
  - `LiquidGlassTabBar` - the iOS-26 style bar whose selection indicator is a
    refracting glass droplet that slides with overshoot + liquid stretch (and
    can be dragged between tabs).
  - `LiquidGlassFab` - the search button, same glass material.
- The app content behind the bar is recorded into a Compose `GraphicsLayer`
  and replayed by a tiny `LayerBackdropView`; the glass samples that view.
- The library's per-frame dynamic redraw is only enabled while something is
  moving (scroll / tab change / nav collapse), so idle frames cost nothing.

## Why not `backdropSource = activity content view`?

That is the obvious wiring - and it crashes:

```
java.lang.IllegalStateException: Recording currently in progress - missing #endRecording() call?
  at android.graphics.RenderNode.beginRecording
  at androidx.compose.ui.graphics.layer.GraphicsLayerV29.record
  ...
  at com.example.liquidglass.BackdropCapture.drawContent
```

The glass draws inside Compose's own draw pass. Capturing an ancestor that
contains the Compose hierarchy re-enters Compose drawing while its graphics
layers are still being recorded. Replaying an already-recorded layer from a
sibling view (what `LayerBackdropView` does) avoids the re-entry entirely and
keeps the AGSL lens pipeline.

## How to apply

1. Copy `LiquidGlassNavBar.kt` into
   `app/src/main/java/com/mmusic/ui/components/`.
2. Remove/replace the old `LiquidNavBar` definition (currently in
   `LiquidGlassBar.kt`) and keep the other composables from it if they are used.
3. In `AppRoot.kt` (see `reference/AppRoot.kt` for the full version):
   - `val backdropLayer = rememberGraphicsLayer()`
   - `val glassBackdrop = remember { GlassBackdrop(backdropLayer) }`
   - wrap the tab content (not the nav bar) in a `Box` with
     `.drawWithContent { backdropLayer.record(this, layoutDirection, IntSize(...)) { drawContent() }; drawLayer(backdropLayer) }`
   - call `LiquidNavBar(..., backdrop = glassBackdrop, dynamic = glassDynamic)`
   - pulse `glassDynamic` on scroll (`navScrollConnection`), tab change and
     nav collapse (700 ms timeout).
4. `implementation("com.github.QWEA0:liquidglass:v2.0.11")` is already in
   `app/build.gradle.kts`, and `com.github.QWEA0` is allowed in the JitPack
   repository block in `settings.gradle.kts`.

## APK

`M-Music-liquidglass-nav-debug.apk` is the build of this implementation
(versionCode 7363 / 7.3.14, debug-signed like the rest). The phone dropped off
ADB during the final install, so install it with:

```
adb install -r pending-liquid-glass\M-Music-liquidglass-nav-debug.apk
```

(or copy it to the phone and open it - it upgrades the existing app because it
uses the same signing key).
