# On-Device Inference on Android: Deploying and Debugging Models at the Edge

Cloud-hosted AI imposes very real tradeoffs: inference latency, cost, security concerns as data leaves the device, and hard dependencies on proprietary APIs. Improvements in model architectures, quantization techniques, and storage have enabled a credible alternative — running inference entirely on the device itself.

This talk examines what it actually takes to ship that on commodity Android hardware today.

---

We will do a technical deep-dive into three production-ready runtimes:

**whisper.cpp** — how OpenAI's Whisper is ported to C++, its use of GGML for CPU-optimized tensor operations, and how it achieves real-time transcription on mobile CPUs.

**llama.cpp** — the GGML/GGUF model format, quantization schemes (Q4_K_M, Q8_0, and others), KV caching, and how the runtime maps computation across CPU cores and GPU backends.

**LiteRT-LM** (formerly TensorFlow Lite) — Google's approach to on-device generative AI, its delegate system for NPU/GPU acceleration, and how it differs architecturally from the llama.cpp stack — including the class of concurrency bugs its stateful session model produces at the call site, and the specific `Mutex` / `cancelAndJoin` pattern that resolves them.

Beyond the individual runtimes, we'll look at what they share: memory-mapped weight loading, operator fusion, attention optimizations, and the design philosophy of keeping inference self-contained with no runtime dependencies.

---

The session closes with a live demonstration of NightJournal — an open-source Android journaling app performing inference fully offline. The pipeline runs on a single loaded model with no reloads between stages:

```
Voice recording  →  Transcription  →  Mood detection
                 →  Calendar event extraction  →  ICS file  →  System calendar
```

No network. No cloud. No API keys. We'll walk through the architecture of this app and the practical considerations for keeping it responsive on a mid-range device.

---

**Measured on device** — not from papers:

| Operation | Wall time | Time-to-first-token | Throughput | Memory delta | Battery | Thermal |
|-----------|-----------|---------------------|------------|--------------|---------|---------|
| Engine cold start | ~3.2 s | — | — | +3.0 GB | ~18 µAh | None |
| Transcription (30 s audio) | ~18 s | ~1.8 s | ~12 tok/s | +80 MB | ~22 µAh | Light |
| Event extraction | ~8 s | ~0.9 s | ~14 tok/s | +40 MB | ~15 µAh | Light |
| Mood detection | ~3 s | ~0.7 s | ~16 tok/s | +25 MB | ~8 µAh | None |

| Model | Disk | Throughput | Peak RAM | Battery / run |
|-------|------|------------|----------|---------------|
| Gemma 4 E2B — LiteRT-LM GPU | 2.5 GB | 12–15 tok/s | ~3.1 GB | ~45 µAh |
| Gemma 3n E2B — LiteRT-LM GPU | 1.0 GB | 18–22 tok/s | ~1.9 GB | ~28 µAh |
| Gemma 3 1B — LiteRT-LM GPU | 0.5 GB | 28–35 tok/s | ~1.2 GB | ~16 µAh |
| Gemma 2 2B Q4_K_M — llama.cpp | 1.4 GB | 18–22 tok/s | ~1.7 GB | ~38 µAh |
| whisper-base — whisper.cpp | 74 MB | RTF 0.25× | ~220 MB | ~6 µAh |

The full pipeline costs ~45 µAh per voice note — 0.00035% of a full charge.

---

Attendees will leave with a clear mental model of how these runtimes work under the hood, what the real cost dimensions of edge inference look like in production, and what is genuinely feasible today on hardware most users already carry.
