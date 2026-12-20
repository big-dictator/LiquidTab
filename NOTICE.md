# Third-party software notices

## Rendering attribution: Kyant0 / AndroidLiquidGlass

Special thanks to Kyant (kyant0), author of AndroidLiquidGlass (Backdrop):
https://github.com/Kyant0/AndroidLiquidGlass

LiquidTab's liquid-glass refraction implementation draws on and adapts this
project's open-source rendering work. These upstream contributions are not
claimed as original LiquidTab work. AndroidLiquidGlass is licensed under the
Apache License 2.0; the license text is included at `licenses/Apache-2.0.txt`.
Attribution does not mean that the complete upstream library is bundled, or
that all blur, highlighting, native View integration and app adaptation code
originates from this one project. Preserve upstream copyright and license
headers wherever upstream source is adapted.


LiquidTab's own source code is distributed under GNU GPL v3; see `LICENSE`.
The Smart Assistant widget contour uses the octant fit from Flutter Impeller's
`RoundSuperellipseParam`. The Flutter engine license accompanies the APK at
`assets/flutter_engine_license.txt`.

The following direct dependencies are distributed under Apache License 2.0:

| Component | Use | License |
|---|---|---|
| AndroidX Activity Compose and Jetpack Compose (Animation, Foundation, Material, Material 3, UI, Tooling Preview) | Module UI and animation | Apache-2.0 |
| AndroidX Navigation 3 Runtime/UI and Navigation Event Compose | Module secondary-page navigation | Apache-2.0 |
| AndroidX Graphics Shapes | Smoothed corner geometry | Apache-2.0 |
| Miuix Compose UI, Icons, Preference, Blur, Squircle and Navigation 3 | MIUIX-style module UI and shared effects | Apache-2.0 |
| LSPosed AndroidHiddenApiBypass 6.1 | Access to Android hidden APIs where required | Apache-2.0 |

The Apache License 2.0 text is included at `licenses/Apache-2.0.txt`.

The native View lens bridge in `rendering/KyantLensShader.kt` includes an
adaptation of Kyant0/AndroidLiquidGlass's rounded-rectangle refraction shader,
Copyright 2025 Kyant, Apache-2.0. Upstream:
https://github.com/Kyant0/AndroidLiquidGlass (backdrop/internal/Shaders.kt).
The adaptation exposes the shader to Android RenderEffect instead of Compose.

The Xposed declarations in `xposed-stubs/` are minimal compile-time API
signatures and are excluded from the APK. The module relies on the runtime
provided by the user's LSPosed installation; LSPosed itself is not bundled.

The optional iOS-style manager controls in `ui/ios/` adapt the upstream
catalog LiquidToggle, LiquidSlider and DampedDragAnimation (Kyant,
Apache-2.0). They retain the upstream drag/press animation and control geometry,
with a Miuix Backdrop bridge, Android monotonic timing, current-state callbacks,
accessibility semantics and cancellation handling. Continuous card outlines
reuse LiquidTab's shared bottom-bar shape. Preserve the source headers.

`ui/RootPermissionNotice.kt` adapts the Backdrop Catalog `DialogContent.kt`
from https://github.com/Kyant0/AndroidLiquidGlass (Kyant, Apache-2.0).
Its glass material, lens parameters and capsule-button layout are bridged to
Miuix Backdrop; LiquidTab adds bounded background Root checks and a same-window
modal overlay. Preserve its attribution when modifying or redistributing it.

Dependency versions are declared in `app/build.gradle.kts`. Their upstream
license texts and notices remain authoritative. Apart from the attributed
shader and catalog-control adaptations above, no dependency source tree or binary archive is
redistributed in this repository, except the XZ Embedded decoder below.

The desktop native runtime bundles XZ Embedded to read the actual engine's
compressed ELF semantic metadata. Copyright (C) The XZ Embedded authors and
contributors, 0BSD. Source: https://github.com/tukaani-project/xz-embedded.
The original notice is retained in
`app/src/main/java/io/github/offlineglass/hook/adapters/mi_home/native/inprocess/xz/COPYING`.
The decoder performs bounded, local initialization only; it has no online or
external-command dependency.

## Glasmio

The Xiaohongshu navigation option uses [Glasmio 0.1.6](https://github.com/NEORUAA/Glasmio),
Copyright 2026 NEORUAA, under [Apache-2.0](licenses/Apache-2.0.txt).
The Xiaomi desktop and its assistant widgets adapt Glasmio's regular glass
geometry, refraction, diffusion and face response for the launcher's Impeller
and Android RuntimeShader backdrops. They use the host contours and a compact
sampling kernel in place of the Compose renderer's blur pyramid.
See [upstream third-party notices](https://github.com/NEORUAA/Glasmio/blob/6a9b62003084610da966e41abafc511a29021710/THIRD_PARTY_NOTICES.md)
for its dependencies and separate symbol asset terms. Demo fonts and wallpapers are not included.
