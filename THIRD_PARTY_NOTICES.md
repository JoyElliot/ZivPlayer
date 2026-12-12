# Third-party notices

This file tracks the dependency families intentionally approved for
ZivPlayer. Exact resolved versions, artifact checksums, source revisions, and
transitive components are generated and reviewed with the build lockfiles and
SBOM before distribution.

The current Android application uses AndroidX Media3 ExoPlayer 1.11.1
(Apache-2.0), including its exoplayer, common, container, datasource, extractor, decoder,
database, session and UI modules. ASS/SSA output uses libass-android 0.5.1
(`ass-media` and `ass-kt`, MIT; Copyright (c) 2025 peerless2012), with the separate
libass/font stack embedded in that AAR. Its exact native bytes and JNI contract
are recorded in `tools/libass-lock.json`. It does not bundle the retired mpv/FFmpeg
stack. The native build descriptions and mpv-related component rows below
remain the inventory for historical libmpv artifacts and retained source
tooling. AndroidX (including DataStore), UI and language runtime rows still
apply to the current APK. The application license remains GPL-3.0-or-later.

The intended native source closure is now locked in
[`native/source-manifest.toml`](native/source-manifest.toml). It records exact
archive bytes, revisions, licenses, linkage roles, and upstream submodules, but
does not replace the release SBOM, generated notices, or corresponding-source
bundle.

The builder-root and Ubuntu package closure is separately locked in
[`native/toolchain-manifest.toml`](native/toolchain-manifest.toml), including
the signed resolver indexes and exact `.deb` bytes. That supply-chain lock is
not a license inventory for the installed build environment and does not make
the pending Android license files, system notices, retention bundle, release
SBOM, or corresponding-source package complete.

The exact base-plus-APT stage is now reproducibly materialized and records its
194-package installed projection. This is build-environment provenance only:
it does not promote build-time Ubuntu/OpenJDK components into distributed app
dependencies, and it does not replace the still-pending generated system
license/notices inventory for the controlled builder.

The locked Android SDK/NDK and Meson wheel also have a reproducible standalone
builder projection. Its receipt inventories the 26 projected NOTICE/LICENSE/
COPYING-style builder files with archive-member mappings, but explicitly marks
that inventory as builder-tool retention only. It is not Android SDK license
acceptance evidence and is not the product notices bundle. Official package
metadata, real operator acceptance evidence, the source manifest's declared
license files, and the actual linked product graph remain separate gates.

The isolated composition receipt binds the builder root and tool projection for
a fixed runtime smoke only. It introduces no new distributed dependency and
does not change the standalone SDK receipt, accept a license, or complete any
notice/retention obligation. Its successful WSL inspection therefore leaves the
release SBOM, corresponding source, Android license evidence, and generated
product notices as explicit pending gates.

| Component | Intended use | Upstream license | Distribution note |
| --- | --- | --- | --- |
| AndroidX and Jetpack Compose | Android application and UI runtime | Apache-2.0 | Preserve notices required by resolved artifacts. |
| AndroidX Media3 ExoPlayer 1.11.1 | Active playback engine, extractors, decoders, session and UI captions | Apache-2.0 | Pinned via `gradle/libs.versions.toml` and verified by `tools/verify-android-artifact.py` across debug, preview and release lockfiles. |
| libass-android 0.5.1 (`ass-media`, `ass-kt`) | Active ASS/SSA subtitle renderer and native `libass.so`/`libasskt.so` bridge | MIT (wrapper) + embedded libass/font stack | Exact AAR/ELF hashes, SONAME/NEEDED and 19 JNI methods are pinned in `tools/libass-lock.json`; requires its own full source/license/notice inventory before distribution. |
| AndroidX DataStore 1.3.0 | Persistent player settings, including its native shared-counter helper | Apache-2.0 | The two ABI helper libraries come from the locked `datastore-core-android` AAR and are verified separately from the libmpv execution receipt. |
| Protocol Buffers runtime relocated by DataStore | Preferences serialization | BSD-3-Clause | Preserve the bundled `datastore-preferences-external-protobuf/LICENSE.txt`. |
| Okio | DataStore storage dependencies | Apache-2.0 | Exact transitive versions and artifacts remain locked and checksum-verified. |
| kotlinx.serialization | Serialization runtime used by AndroidX components | Apache-2.0 | Resolved transitive versions are recorded in the lockfiles. |
| Kotlin, kotlinx.coroutines and AtomicFU | Language tooling, asynchronous runtime and atomic operations | Apache-2.0 | Compiler tooling is build-time; runtime artifacts remain inventoried. |
| Kotlin Symbol Processing (KSP) | Build-time Room code generation | Apache-2.0 | Build-time only; pin and verify the Gradle plugin and processor artifacts. |
| compose-miuix-ui, miuix-blur 0.9.4 | MIUIX-inspired Compose design system and live backdrop blur/highlights | Apache-2.0 | Community project, not an official Xiaomi SDK. APIs are experimental. The Android home shell uses the locked blur artifact; the rounded lens shader is ZivPlayer source. |
| FangFeishu liquid navigation / Kyant0 AndroidLiquidGlass adaptations | Press/drag animation, refracted tab capture, lens, highlights and inner shadow | Apache-2.0 | Ported from FangFeishu `8676095d`, retaining its attribution to [Kyant0/AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass). Source files retain notices and mark ZivPlayer modifications. See the [license](licenses/Apache-2.0.txt); license and notice are also packaged in the UI module's `assets/licenses`. |
| FangFeishu layered page navigation | Page-cover motion, parent scale/translation and per-layer scrims | Apache-2.0 | Adapted from `FfPageStack.kt` and the shared transition parameters in FangFeishu `8676095d`. ZivPlayer owns the route-state implementation, saved-state handling, input isolation and physical window corner tracking. Source attribution and the notice are packaged in the UI module. |
| mpv-android upstream sources | Locked build scripts and Android integration reference; Maven bootstrap retired | MIT for the reviewed subset | ZivPlayer now builds its own GPL-3.0-or-later JNI bridge. The complete locked mpv-android source also contains MPL-2.0/LGPL-3.0-or-later file-picker files, Apache-2.0 Gradle bootstrap code, and a Mozilla-derived CA bundle whose redistribution notice/license remains a release gate; the upstream wrapper license does not cover those files or the embedded native dependency stack. |
| mpv/libmpv | Historical libmpv playback engine | GPL-2.0-or-later in the selected GPL-compatible libmpv build | Corresponding source and build configuration must accompany distributions. |
| FFmpeg | Demuxing and codecs | GPL-3.0-or-later in the selected GPL + version3 build | `--enable-nonfree` is prohibited. Exact configuration must be published. |
| libass | ASS/SSA subtitle renderer | ISC AND Unlicense for the selected source set | Preserve the ISC notice and the compiled wyhash Unlicense notice. |
| libplacebo | GPU rendering and color processing | LGPL-2.1-or-later | Preserve license and corresponding-source obligations for the chosen linkage. |
| dav1d | AV1 decoding used by FFmpeg | BSD-2-Clause | Preserve copyright and license text. |
| mbedTLS | TLS used by curl and FFmpeg | Apache-2.0 OR GPL-2.0-or-later | Preserve the selected license and notices; it is statically linked in the reviewed graph. |
| curl | Network transport used by libmpv | curl | Preserve the curl license and copyright notice. |
| libxml2 | XML support used by FFmpeg and fontconfig | MIT | Preserve copyright and permission notice. |
| FreeType, Fontconfig, FriBidi, HarfBuzz, libunibreak | Font discovery, rasterization, shaping, bidi, and line breaking | FTL/GPL, MIT AND HPND, LGPL, MIT, Zlib respectively | Preserve every component's own notice; the reviewed graph links these statically. |
| Lua | libmpv scripting runtime | MIT | Preserve copyright and permission notice. |
| gas-preprocessor | Build-time FFmpeg assembly helper | GPL-2.0-or-later | Build-time only; ZivPlayer replaces the upstream floating fetch with a full commit pin. |
| libplacebo and FreeType submodules | Build helpers, generated/source inputs, and disabled upstream source closure | Component-specific permissive licenses | Exact commits and whether each input is built or disabled are recorded in the native manifest. |

This inventory is not a substitute for the generated release SBOM or the
complete corresponding-source bundle.

The libass-android AAR is a separate dependency from the historical native
execution receipt. Its bundled libass and font dependencies require their own
complete source, license and notice inventory before distribution; the historical
mpv build receipt does not attest to these Maven artifacts.
