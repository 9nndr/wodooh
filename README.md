# وضوح — Wodooh

An Android photo-enhancement app that runs a real neural network on the phone.
No account, no upload, no quota, no payment tier: the app has no network permission at all.

Package `com.wodooh.app`, label **وضوح**, minSdk 30, arm64-v8a.

## What it does

Three taps: pick a photo (camera or gallery) → enhance → compare and save.

- **ذكي (AI)** — Real-ESRGAN general x4 v3 (SRVGGNetCompact, 4.87 MB ONNX) through ONNX Runtime
  Android. The photo is scaled to a 896 px working side, run through the model in overlapping
  256 px tiles, stitched, then given a light auto-white-balance pass. Output is 4x the working
  size (up to 3584 px long side).
- **فوري (instant)** — no model: auto white balance, percentile tone stretch, edge-aware smoothing
  and halo-clamped unsharp detail on the full resolution, in well under a second. Three strengths.
- Before/after split view with a draggable divider, save to `Pictures/Wodooh`, share sheet,
  recent results strip.

Tiling matters: a full 4x float tensor for a phone photo would be hundreds of megabytes. Each
tile's float output is written straight into the output bitmap and dropped, so peak memory stays
around one tile plus the result bitmap (`largeHeap` is declared for big photos).

## Why on-device

The hosted options (Hugging Face ZeroGPU Spaces: 5 GPU-minutes/day on a free account, 2 minutes
unauthenticated; Claid.ai and Cloudinary: expiring trial credits) cannot carry a photo app that
gets used daily, and they need a card. The model runs locally, offline, unlimited.

## Build

CI: `.github/workflows/build-apk.yml` (GitHub Actions, public repo).

- verifies the bundled model is a valid ONNX graph that really upscales 4x (`ci/check_model.py`)
- builds a signed release (arm64) plus a universal release for the emulator
- on an Android 11 (API 30) emulator: installs and launches the release APK, runs the engine
  instrumentation test, then drives the whole UI (`ci/emu_check.py`): open a photo, enhance, save,
  check MediaStore — with screenshots as an artifact

The release keystore is not in this repo. It lives in the private repo `9nndr/wodooh-signing` and
in this repo's Actions secrets (`KEYSTORE_B64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`).
Every future build must use it, or updates will not install over an existing install.

## Model attribution

`app/src/main/assets/model.onnx` is an ONNX export of `realesr-general-x4v3` from
[xinntao/Real-ESRGAN](https://github.com/xinntao/Real-ESRGAN), BSD-3-Clause, © Xintao Wang.
