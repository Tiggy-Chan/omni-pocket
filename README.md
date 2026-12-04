<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/assets/logo-dark.png" />
    <img src="docs/assets/logo.png" width="120" height="120" alt="Omni Pocket Logo" />
  </picture>
</p>

<h1 align="center">Omni Pocket</h1>

<p align="center">
  <strong>Eight AI modalities. One pocket. Zero cloud.</strong><br />
  On-device Chat (with Live Voice Call), Decision, Image &amp; Edit, Music, Video, Voice (TTS), Transcribe (ASR) &amp; Scan (OCR) Studio for Android (<code>arm64-v8a</code>).
</p>

<p align="center">
  <a href="https://github.com/Tiggy-Chan/omni-pocket/releases/tag/v0.2.5"><img src="https://img.shields.io/badge/release-v0.2.5-3A6FE0?style=flat-square" alt="Release v0.2.5" /></a>
  <img src="https://img.shields.io/badge/Android-9%2B%20(arm64--v8a)-1F2328?style=flat-square" alt="Android 9+ arm64-v8a" />
  <img src="https://img.shields.io/badge/Inference-100%25%20On--Device-2E7D32?style=flat-square" alt="100% On-Device" />
  <img src="https://img.shields.io/badge/Languages-14-5B6678?style=flat-square" alt="14 Languages" />
  <a href="#upstream--licenses"><img src="https://img.shields.io/badge/License-Apache--2.0-3A6FE0?style=flat-square" alt="License Apache-2.0" /></a>
</p>

<p align="center">
  <a href="README.md"><strong>English</strong></a> · <a href="README_CN.md">简体中文</a> · <a href="https://github.com/Tiggy-Chan/omni-pocket/releases">Download APK</a>
</p>

<p align="center">
  <img src="docs/assets/showcase/hero-en.png" width="100%" alt="Omni Pocket — Chat, Decision, Image, Music, and Video running locally on Android" />
</p>

**Omni Pocket** turns an Android phone into a completely self-contained multimodal AI studio. Every token, probability distribution, painting, 48 kHz audio track, and video frame is computed directly on your device — **no cloud accounts, no API keys, no remote workstation, and no internet connection required after downloading weights**.

---

## Real On-Device Demos

Every screenshot, animation, image, and video clip below was captured live on a retail Android phone (`arm64-v8a`, Snapdragon 8 Gen 3, 24 GB RAM) running Omni Pocket completely locally.

<table>
  <tr>
    <td align="center" width="25%">
      <img src="docs/assets/showcase/demo-chat-en.gif" width="100%" alt="Live on-device streaming chat demo" /><br />
      <strong>Streaming Local Chat</strong><br />
      <sub><code>Qwen3-0.6B GGUF</code> · live <code>&lt;think&gt;</code> trace · ~26–30 tok/s</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/assets/showcase/output-qwen-image.jpg" width="100%" alt="On-device Qwen-Image 2.1 generated artwork" /><br />
      <strong>On-Device Artwork</strong><br />
      <sub><code>Qwen-Image 2.1</code> · 512×512 rendered locally via OpenCL</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/assets/showcase/demo-video-wan22.gif" width="100%" alt="On-device Wan2.2-TI2V-5B generated sunset ocean video" /><br />
      <strong>On-Device Video</strong><br />
      <sub><code>Wan2.2-TI2V-5B</code> · 480×832 · 25 frames rendered on phone</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/assets/showcase/demo-hub-en.gif" width="100%" alt="Live Model Hub and Artificial Analysis Leaderboards walkthrough" /><br />
      <strong>Model Hub &amp; Leaderboards</strong><br />
      <sub>Live Artificial Analysis rankings &amp; 1-tap HF downloads</sub>
    </td>
  </tr>
</table>

---

## Eight Local Modalities, One Unified Studio

| Modality | Built-in & Community Models | Local Runtime & Acceleration | Key Capabilities |
| :--- | :--- | :--- | :--- |
| **Chat & Live Voice** | Built-in `Qwen3.5 0.8B / 2B / 4B` (MNN), `Inkling-2-Mini` (MoE + Vision), **LFM3-Audio 2B** (Native S2S) + any single-file **GGUF** (`Qwen3.5`, `Qwen3-VL`, `MiniCPM5`, `Gemma 4`, `Qwen3`, `Llama 3`, `DeepSeek-R1`) with paired **`mmproj`**, MNN bundles, and GGUF Embeddings | `libMNN.so` + `llama.cpp` (`mtmd` vision + **Arm KleidiAI**, Hexagon HTP NPU / Vulkan / OpenCL) + `libyue2_jni.so` (`audio.cpp`) | Streaming replies, `<think>` trace, per-conversation prompts, Vision chat, **1-tap Offline Voice Input**, **Offline Live Voice Call** (Cascaded any-LLM or native `LFM3-Audio` S2S), Reading Summary, **Local RAG**, Markdown / PDF export |
| **Decision** | Built-in [`baselabs/elephant-1`](https://huggingface.co/baselabs/elephant-1) 9B (`Q4_K_M`) + community **OneJev 1.6 (0.8B / 4B / 9B)** & **Elephant-1** GGUFs (`qev-labels-v2`) | `llama.cpp` + Arm KleidiAI (block-bidirectional full-attention, ARMv8.2 dotprod+fp16, configurable threads) | Single-pass calibrated probabilities & confidence scores for **Choice**, **Yes/No**, and **Score** prompts, Markdown / PDF export |
| **Image & Edit** | **Qwen-Image 2.1**, **MOSS-Image SFT**, **Real-ESRGAN 4×** (17 MB), **BiRefNet-lite** (109 MB, MIT), plus community **FLUX.3/2-Klein**, **ERNIE-Image-Turbo**, **Z-Image-Turbo**, and **SD 1.5 / SDXL** | MNN + unified 16KB-aligned `libsd_jni.so` (`stable-diffusion.cpp` OpenCL + `--mmap` + disk streaming + ESRGAN) + 16KB-aligned `onnxruntime-android` | Text-to-image, img2img & reference editing, **4× Super-Resolution**, **Hair-level Smart Cutout (transparent PNG)**, **Finger-Paint Inpaint Mask**, **ControlNet Canny**, JSON layouts |
| **Music** | Built-in **YuE2-3B** + downloadable **ACE-Step 1.5 Turbo/Base**, **HeartMuLa 3B**, and **Stable Audio 3 Small/Medium** GGUFs | Unified 16KB-aligned `libyue2_jni.so` ([audio.cpp](https://github.com/0xShug0/audio.cpp), `armv8.2-a+dotprod` CPU + **Vulkan GPU** in `:engine` process) | 48 kHz stereo WAV synthesis, vocals/instrumentals/SFX, melody CoT with readable **ABC musical notation**, **`.abc` & Standard MIDI (`.mid`) export** for DAWs, native `MediaCodec` `.m4a` export |
| **Video** | Built-in **Wan2.2-TI2V-5B-Turbo** + community **MiniMax-H3 (pi-H3 2/4-step AV)**, **Wan2.2-5B**, and **Wan2.1-1.3B** GGUF DiT weights | Unified 16KB-aligned `libsd_jni.so` (`SD_WEBM=ON`, `pi-Flow` scheduler, **universal `--mmap` + disk weight streaming** with 12 GB / 16 GB RAM budgets, `diffusion=GPUOpenCL, te=CPU, vae=CPU` in `:engine` process) | Text-to-video, first-frame / reference-image video (`FL2VA` / `Ref2VA`), joint audio+video (24 fps WebM), native `MediaCodec` H.264/AAC `.mp4` sharing, VAE tiling |
| **Voice (TTS)** | Built-in **Ming-3.0-tts 0.5B** (MIT, 44.1 kHz, Q8_0 1.62 GB) + downloadable **MOSS-TTS-Nano 100M** (184 MB), **Breeze TTS 2**, **VoxCPM2**, **Qwen3-TTS 12Hz**, and **Phonon 31M (EN, 81 MB)** single-file GGUFs | Unified 16KB-aligned `libyue2_jni.so` ([audio.cpp](https://github.com/0xShug0/audio.cpp), `armv8.2-a+dotprod` CPU + **Vulkan GPU** in `:engine` process, zero `espeak-ng`/Python deps) | Offline text-to-speech, **zero-shot voice cloning** (WAV/MP3/M4A auto-decoded via `MediaCodec`), **natural-language voice design**, 14 paralinguistic vocal tags, emotion/speed/Cantonese/Sichuanese controls, **1-tap Chat read-aloud**, and `.wav` / `.m4a` export |
| **Transcribe (ASR)** | Built-in **SenseVoice-Small** (Apache-2.0, 242 MB, 23 langs) + downloadable **Qwen3-ASR 0.6B/1.7B**, **MOSS-Transcribe-Diarize** (speaker labels + timestamps), **Parakeet-TDT 0.6B v3**, **Nemotron 3.5 ASR**, and **Fun-ASR-Nano** GGUFs | Unified 16KB-aligned `libyue2_jni.so` (`audio.cpp`, CPU NEON + Vulkan GPU in `:engine` process) + native `AudioRecord` & `MediaCodec` audio/video decoder | Real-time offline recording, audio/video import to text & **SRT subtitles**, speaker diarization, **1-tap Meeting Notes via local Chat LLM**, `.txt` / `.srt` / `.md` export |
| **Scan (OCR)** | Built-in **PaddleOCR-VL 1.5** (0.9B, Q8_0 + FP16, 1.28 GB, Apache-2.0, 109 langs) + downloadable **PaddleOCR-VL 1.8**, **DeepSeek-OCR-2**, or any installed `mmproj` Vision LLM | Reuses bundled `llama.cpp` (`mtmd` vision projector + Vulkan GPU / CPU auto-fallback, zero extra binary) + Android native `PdfRenderer` | Offline camera scan, photo & **PDF page OCR** into clean **Markdown, Tables, LaTeX Formulas, and Charts**, **1-tap Ask in Chat**, and **1-tap index into local RAG Knowledge Base** |

---

## Interface & Open Ecosystem

<p align="center">
  <img src="docs/assets/showcase/ui-decision-en.png" width="19%" alt="Decision workspace with Elephant-1 9B calibrated probabilities" />
  <img src="docs/assets/showcase/ui-music-score-en.png" width="19%" alt="Music workspace with YuE2-3B ABC musical score" />
  <img src="docs/assets/showcase/ui-leaderboard-en.png" width="19%" alt="Live Artificial Analysis Leaderboards" />
  <img src="docs/assets/showcase/ui-discover-en.png" width="19%" alt="Model Discovery for Decision GGUFs" />
  <img src="docs/assets/showcase/ui-dark-en.png" width="19%" alt="Dark Mode Settings and 14 Languages" />
</p>

- **Live Multi-Modality Leaderboards (`Reference`)**: pulls live public rankings from [Artificial Analysis](https://artificialanalysis.ai/) across 9 tracks (`Open Weights LLMs`, `Decision Index v2.1`, `Image T2I` & `Image Editing`, `Video T2V`, `Music Vocals / Instrumental`, `Text-to-Speech Controlled / Provider Voice`, `Speech-to-Speech Arena`, and `Speech-to-Text AA-WER`), plus [Jev Decision Index](https://huggingface.co/spaces/multimodalart/jev-decision-index) and [Hugging Face Open LLM Leaderboard (≤10B)](https://huggingface.co/spaces/open-llm-leaderboard/open_llm_leaderboard) — with transparent source attribution, local disk caching, offline curated fallback, real-time device RAM suitability checks, and 1-tap Hugging Face discovery.
- **Hugging Face & `hf-mirror` Model Hub**: switch seamlessly between `https://huggingface.co`, `https://hf-mirror.com` (default for China locales), or any custom HTTPS mirror, with optional gated-repo Access Token and latency test. Multi-GB weights download in the background via `ModelDownloadService` with HTTP `Range` resume, strict `Content-Range` validation, and SHA-256 / LFS OID verification.
- **Shared Model Storage, Zero-Copy Mounting & Native Sharing**: stays zero-permission in app-private storage by default, or switch to `/sdcard/Download/OmniPocket/models` / a custom directory (survives uninstall) and **zero-copy mount** shared external model folders (e.g. IRIDIS, Nightmare, Local Dream) with automatic sibling `mmproj` pairing; also supports SAF local import, on-device RAG, document summary, and native sharing as `.mp4` (H.264/AAC), `.m4a`, `.abc`, Standard MIDI (`.mid`), Markdown, or PDF.
- **Clean 16KB-Aligned Native Architecture & Android 16 Live Updates**: all native runtimes are packaged as 16 KB ELF-aligned JNI shared libraries with zero shell/subprocess execution, isolated inside a private `:engine` worker process, R8-shrunk (~41 MB APK), signed with APK Signature Schemes v1 + v2 + v3, with background keep-alive notifications that upgrade to Android 16+ Live Updates.
- **Calm Glass UI, Tabbed Settings & 14 Languages**: restrained Light & Dark themes with translucent backdrop blur (gracefully degraded on older Android versions), modality-tabbed Settings, and live switching across **14 languages** (`English`, `简体中文`, `繁體中文`, `日本語`, `한국어`, `Deutsch`, `Français`, `Español`, `Italiano`, `Português (Brasil)`, `Русский`, `Nederlands`, `Polski`, `Türkçe`).

---

## Quick Start

1. Download the signed `omni-pocket-v0.2.5-arm64-v8a.apk` and install it on an `arm64-v8a` Android 9+ phone:
   - **Official GitHub Releases**: [GitHub Releases (`v0.2.5`)](https://github.com/Tiggy-Chan/omni-pocket/releases/latest)
   - **China-friendly APK mirrors**: [Mirror 1 (`ghfast.top`)](https://ghfast.top/https://github.com/Tiggy-Chan/omni-pocket/releases/latest/download/omni-pocket-v0.2.5-arm64-v8a.apk) · [Mirror 2 (`gh-proxy.com`)](https://gh-proxy.com/https://github.com/Tiggy-Chan/omni-pocket/releases/latest/download/omni-pocket-v0.2.5-arm64-v8a.apk)
2. Open **Models → Local** to pick 1-tap starter recommendations matched to your phone's RAM (8 GB / 12 GB / 16 GB+), or tap **Storage** to link existing shared weights under `/sdcard/Download/`.
3. Switch to Airplane Mode whenever you like — every workspace runs 100% offline.

> **Upgrading tip**: Official releases are signed with a persistent release key (`com.tiggy.omnipocket`). Install newer releases directly over older ones without uninstalling (or move your storage directory to `Download/OmniPocket` so weights survive uninstalls).

---

## Build from Source

Requirements: JDK 17+, Android SDK 35, Android NDK `28.2.13676358`, CMake, Ninja.

```bash
git submodule update --init --depth 1 third_party/stable-diffusion.cpp third_party/llama.cpp
git -C third_party/stable-diffusion.cpp submodule update --init --depth 1 ggml thirdparty/libwebp thirdparty/libwebm

# Build unified stable-diffusion.cpp (Wan2.2 + MOSS + generic SD) and audio.cpp (Music + TTS)
ANDROID_HOME=<sdk> JOBS=4 bash scripts/build_sd_android.sh
ANDROID_HOME=<sdk> JOBS=4 bash scripts/build_yue2_android.sh

# Run unit tests and assemble Debug APK
./gradlew :app:testDebugUnitTest :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

### Signed Release Build & GitHub Actions

```bash
OMNI_KEYSTORE_PATH=/path/to/release.jks \
OMNI_KEYSTORE_PASSWORD='...' \
OMNI_KEY_ALIAS='...' \
OMNI_KEY_PASSWORD='...' \
./gradlew :app:testDebugUnitTest :app:assembleRelease :qwenimage21:assembleRelease
```

On every `v*` tag push, [`.github/workflows/build.yml`](.github/workflows/build.yml) compiles all native runtimes from pinned commits, executes unit and conversion tests, signs `omni-pocket-<tag>-arm64-v8a.apk` using repository secrets (`RELEASE_KEYSTORE_BASE64`, `RELEASE_KEYSTORE_PASSWORD`, `RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD`), generates `SHA256SUMS.txt`, and publishes them to the GitHub Release.

<details>
<summary><strong>Optional: Desktop USB Model Push &amp; Host Verification Scripts</strong></summary>

All models can be downloaded inside the app, or prepared on desktop and pushed over USB (set `HF_ENDPOINT=https://hf-mirror.com` when downloading from Mainland China):

```bash
HF_ENDPOINT=https://hf-mirror.com bash scripts/download_llm_models.sh qwen35-0.8b
bash scripts/push_llm_models.sh qwen35-0.8b

HF_ENDPOINT=https://hf-mirror.com bash scripts/download_moss_models.sh
bash scripts/push_moss_models.sh <serial>

HF_ENDPOINT=https://hf-mirror.com bash scripts/push_music_models.sh <serial>
bash scripts/push_video_models.sh <serial>
```

Host verification:

```bash
python3 -m unittest discover -s export -p 'test_conversion_utils.py'
bash scripts/test_llm_host.sh
bash scripts/test_decision_host.sh
```

</details>

---

## Upstream & Licenses

- [MNN](https://github.com/alibaba/MNN) — Apache-2.0 (`24c6cb21`)
- [Qwen-Image runtime](https://github.com/scsonic/libQwenImage21) — Apache-2.0
- [MOSS-Image](https://github.com/OpenMOSS/MOSS-Image) — Apache-2.0
- [stable-diffusion.cpp](https://github.com/leejet/stable-diffusion.cpp) & [ggml](https://github.com/leejet/ggml) — MIT (`95ff7623` + `patches/sd-opencl-conv3d-bias.patch` + `patches/sd-piflow-h3.patch` for [pi-Flow / pi-H3](https://github.com/Lakonik/ComfyUI-piFlow))
- [llama.cpp](https://github.com/ggml-org/llama.cpp) — MIT (`6d8a8886` + `patches/llama-elephant-decision.patch`) & [Arm KleidiAI](https://github.com/ARM-software/kleidiai) — Apache-2.0 (`v1.32.0`)
- [audio.cpp](https://github.com/0xShug0/audio.cpp) — Apache-2.0 (`3a0dd44`); [Ming-3.0-tts](https://github.com/inclusionAI/Ming-3.0-tts) weights — MIT; [YuE2](https://github.com/multimodal-art-projection/YuE) weights — CC-BY-NC-4.0
- [Elephant-1](https://huggingface.co/baselabs/elephant-1) — MIT; [OneJev](https://github.com/OmniJev/OneJev) protocol — Apache-2.0
- [Haze](https://github.com/chrisbanes/haze) — Apache-2.0
- **Omni Pocket** application code — **Apache-2.0**

---

## Support the Author

If Omni Pocket helps you run AI freely on your own device, please give this repository a **Star** on GitHub ([`Tiggy-Chan/omni-pocket`](https://github.com/Tiggy-Chan/omni-pocket)) — it means a lot and helps more developers find the project.

Omni Pocket is free, open-source, and offline-first. If you'd like to support ongoing maintenance, you can buy the author a coffee via WeChat Pay or Alipay:

<div align="center">

| WeChat Pay | Alipay |
| :---: | :---: |
| <img src="docs/assets/donate-wechat.png" width="240" alt="WeChat Pay QR Code" /> | <img src="docs/assets/donate-alipay.jpg" width="240" alt="Alipay QR Code" /> |

</div>

---

## Community

Join the Omni Pocket QQ community for release updates, on-device testing, model compatibility notes, and user discussion.

<p align="center">
  <img src="docs/assets/community-qr.jpg" width="280" alt="Omni Pocket QQ group QR code — Tiggy_Chan的小窝, group 1128661823" />
</p>

<p align="center">
  <strong>QQ group: Tiggy_Chan的小窝 · 1128661823</strong><br />
  Scan the QR code to join the discussion.
</p>
