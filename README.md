# وضوح — Wodooh

An Android photo app where every enhancement is a real neural model running **on the phone**.
No account, no payment tier, no upload of the photo. Package `com.wodooh.app`, minSdk 30, arm64.

Twelve tools, each one a card he picks himself. The neutral tools stay neutral; the cinematic look is a choice, never applied by default:

| الأداة | What it does | Engine | Size |
| --- | --- | --- | --- |
| تحسين | noise, detail and colour in one pass (neutral, the default) | Real-ESRGAN general x4 v3 | 4.9 MB, inside the APK |
| تكبير ×4 | 4x upscale, colours untouched | Real-ESRGAN general x4 v3 | inside the APK |
| تكبير خارق | ×16 for small photos: the model runs twice | Real-ESRGAN general x4 v3 | inside the APK |
| تكبير قوي | stronger detail on ordinary photos | Real-ESRGAN x4plus | 69 MB, download |
| إزالة التشويش | real-photo denoise, no resize | SCUNet (color real GAN) | 77 MB, download |
| ترميم الوجوه | face restoration on detected faces | CodeFormer (fp16) or GFPGAN v1.4 | 180 / 340 MB, download |
| مسح شيء | erase what he paints over | LaMa | 208 MB, download |
| تلوين | black and white to colour | siggraph17 colouriser | 130 MB, download |
| تحسين الألوان | white balance, vibrance, tone | image pipeline, no model | 0 |
| سينمائي | a punchy look: shadows down, midtones up, highlights rolled off, saturation -10 | image pipeline, no model | 0 |
| تباين ووضوح | local contrast and clarity | image pipeline, no model | 0 |
| إزالة الضباب | dark-channel-prior dehazing | image pipeline, no model | 0 |

Small models ship in the APK; the heavy ones are downloaded once into the app's own storage and
then run offline. The models screen shows each model's real size, its state, and lets him delete it.

## How the engines work

- **Tiled ONNX runner** (`engine/Tiled.kt`): a fully convolutional model is run over the photo in
  overlapping 256 px tiles, each tile's float output written straight into the result bitmap, so a
  phone never holds a whole 4x float tensor. Handles the 4x upscalers and the 1x denoiser alike.
- **Faces** (`engine/FaceEngine.kt`): ML Kit finds the faces, each is cut out at 1.7x the box,
  resized to 512, restored, and blended back through a soft oval so the seam never shows.
- **Erase** (`engine/InpaintEngine.kt`): the photo and the painted mask are letterboxed to LaMa's
  fixed 512x512, inpainted, then composited back only where the mask is.
- **Colourise** (`engine/ColorizeEngine.kt`): the model sees only lightness and predicts the two
  colour channels, which are upscaled and recombined with the original lightness, so detail is kept.
- **Pipelines** (`engine/Pipelines.kt`): grey-world white balance, tone curves, vibrance, multi-scale
  local contrast and dark-channel-prior dehazing (He et al.) at full resolution.
- **Session** (`engine/SessionStore.kt`): the photo, the result, the mask, the chosen tool and the
  split position are on disk, so leaving the app or the process being killed resumes exactly where
  he was.

## Build

`.github/workflows/build-apk.yml` on GitHub Actions (public repo). It verifies the bundled model is a
real ONNX graph that upscales 4x, builds a signed release, then on an Android 11 (API 30) emulator:
installs and launches the release APK, runs the instrumentation suite (every engine, plus a real
download of SCUNet from the network and a denoise run), and drives the UI end to end with screenshots.

The release keystore lives in the private repo `9nndr/wodooh-signing` and in this repo's Actions
secrets. Every future build must use it or updates will not install over an existing install.

## Licences

Real-ESRGAN (general x4v3, x4plus) — BSD-3-Clause, © Xintao Wang. SCUNet — Apache-2.0.
CodeFormer — NTU S-Lab 1.0. GFPGAN — Apache-2.0. LaMa — Apache-2.0. siggraph17 colouriser —
BSD-2-Clause (Zhang et al.). ML Kit face detection — Google Play services terms.
