# ORION Alex avatar modes — implementation foundation

## User-facing selection
- Two selectable presentations: 2D (default, lightweight) and 3D (on-demand asset).
- Preference is persisted in app-private SharedPreferences.
- The current presence stage is still the animated ORION orb; Alex's 2D portrait/animation is not yet attached.
- Visual preference control (Performance / Balanced / Quality) is persisted separately. It maps target FPS, render scale, texture scale, shadows and anti-aliasing parameters for the future renderer.
- 3D selection currently reports the asset/renderer status. It does not pretend a model is available.

## Model delivery
- Future model format: GLB / glTF 2.0, downloaded once into `files/alex_avatar/alex_avatar.glb`.
- Downloader accepts HTTPS only, rejects HTTP downgrade redirects, limits assets to 80 MB, verifies GLB magic, supports optional SHA-256, writes a temporary file and installs only after validation.
- Model source is deliberately not configured yet: no real Alex rigged/optimized GLB has been supplied or generated/hosted. Do not ship a dummy model or fabricated URL.

## Synchronization and memory
- TTS playback envelope is the planned lip-sync source. `AlexLipSyncEnvelope.mouthOpen()` clamps playback amplitude and returns zero when not speaking; the 2D/3D renderers will consume the same signal.
- 3D activation guard uses available RAM and a conservative estimate (3x asset size, minimum 96 MB; ceiling 220 MB) and must additionally respond to Android memory pressure. Selection itself never loads a native renderer or model.
- On call end, renderer/GPU resources must be destroyed; the GLB remains on disk. A model reload must be user-initiated and happen only when memory checks pass.

## Remaining integration
1. Receive Alex's reference video and create/obtain the rigged GLB with facial morphs (visemes) and idle/listening/thinking/speaking animations.
2. Add a real 2D portrait plus mouth/eye/head animation assets.
3. Integrate renderer (candidate: Filament glTF) behind a renderer interface; test native/GPU allocations on the Samsung A17-class device.
4. Connect TTS PCM/playback level and viseme timing; avoid a separate TTS stream.
5. Profile RAM, GPU memory, frame time, thermal behavior; add safe fallback to 2D and teardown on pressure.

No 3D renderer library is added yet, to avoid APK size/native RAM overhead before an actual model is available.
