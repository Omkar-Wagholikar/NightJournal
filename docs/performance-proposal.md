# On-Device Inference on Android — Refined Proposal

> **Conference:** PuneFOSS4
> **Format:** 25–30 min talk + live demo
> **Category:** Technology architecture / Systems

---

## The Problem with Cloud AI

Cloud-hosted AI is convenient until it isn't. Every inference request carries four compounding costs:

- **Latency** — a round-trip to a remote datacenter adds 200–800 ms before the first token arrives, regardless of model speed
- **Cost** — API calls at scale accrue fast; Whisper transcription runs ~$0.006/minute, GPT-4o at ~$0.005/1K tokens; both add up across an active user base
- **Privacy** — every voice note, every journal entry, every prompt leaves the device; GDPR, HIPAA, and basic user trust all push back against this
- **Dependency** — a rate limit, an outage, or a pricing change breaks the feature entirely; the app is only as reliable as its API provider

Improvements in model architectures, quantization techniques, and storage have enabled a credible alternate: **on-device inference**.

---

## The Proposition

Run a 2 B-parameter transformer model entirely on the user's phone: no network, no API keys, no data leaving the device.

The constraint is real: ~3 GB working-set budget, a 2-second cold-start target, and a thermal envelope that punishes sustained GPU use on a mid-range Android device. This talk is about what that constraint actually looks like once you ship it.

---

## Use Cases (Demonstrated in NightJournal)

NightJournal is an open-source Android journaling app that runs the entire AI pipeline offline. Three production features, zero cloud calls:

| Feature | Input | Model | Output |
|---------|-------|-------|--------|
| **Voice Transcription** | 16 kHz mono PCM WAV | Gemma 4 E2B via LiteRT-LM | Streaming text, starts in ~2s |
| **Calendar Event Extraction** | Transcription text | Gemma 4 E2B via LiteRT-LM | `.ics` VEVENT blocks opened in system calendar |
| **Offline-first journaling** | User input only | No model needed | Zero-dependency core; AI is enhancement, not requirement |

The demo pipeline — airplane mode on, record voice note, transcribe, extract calendar events, open in system calendar — completes end-to-end in under 30 seconds on a mid-range device.

---

## How It Was Achieved

### 1. Runtime selection

Three production-ready runtimes cover the Android on-device inference space:

**whisper.cpp (ASR)**
- Ports OpenAI Whisper to C++ via the ggml tensor library
- `mmap`-ed weights: the model file is memory-mapped, not loaded — the OS pages in only what is needed; no separate load step
- Mel-spectrogram front-end runs as a fixed DSP stage outside the model graph
- Encoder–decoder topology; beam-search dominates inference time
- `ggml-backend` abstraction provides CPU, Metal (iOS), OpenCL, and Vulkan backends from a single API

**llama.cpp (decoder-only LLM)**
- GGUF: a single-file container that packages weights, tokenizer, and metadata; `mmap`-ed for the same zero-copy benefit
- K-quants: Q4_K_M, Q5_K_M, Q8_0 — mixed-precision schemes that cluster weights by importance; Q4_K_M gives ~4× compression vs FP16 at a small perplexity cost
- KV cache is the dominant runtime memory cost — it grows linearly with context length, not model size
- Asymmetric throughput: prompt-processing (prefill) is fast and GPU-friendly; token-generation is memory-bandwidth-bound

**LiteRT-LM (Android-native, formerly TFLite)**
- TFLite delegate system: GPU delegate, NNAPI delegate (NPU on supported hardware), CPU fallback — selected at runtime based on hardware availability
- `.litertlm` container vs GGUF: stateful, session-based API exposed through JNI
- Single-session constraint: only one active conversation at a time; violating this throws `LiteRtLmJniException: A session already exists` from the native layer

### 2. Application architecture

```
NewEntryActivity (UI)
    │
    ▼
NewEntryViewModel
    ├── AudioRecord (16kHz PCM capture)
    ├── AudioPreprocessor (WAV write / M4A decode)
    └── GemmaEngine (singleton)
            │
            ▼
        LiteRT-LM Engine (JNI)
            ├── GPU backend (transformer inference)
            └── CPU backend (audio preprocessing)
                    │
                    ▼
            gemma-4-E2B-it.litertlm  (~2.5 GB, mmap'd)
```

All AI operations run on `Dispatchers.IO`. Streaming output flows via `Flow<String>` — the UI starts showing transcription text within seconds, not after the full model pass.

### 3. Concurrency bugs and fixes (the hard-won part)

LiteRT-LM is a stateful, single-session, native engine. Android's coroutine model does not enforce that for you. Two production bugs, same root cause:

**Bug 1 — SIGSEGV during model initialisation**

```kotlin
// WRONG — the if-check is not atomic across coroutines
suspend fun initialize(context: Context) {
    if (engine != null) return
    engine = Engine(EngineConfig(...)).also { it.initialize() }
}
```

Two features (transcription + event extraction) needed the engine simultaneously. Both coroutines passed the null-check before either had assigned `engine`. Double-initialising `Engine` against the same GPU context corrupts native state — the result is a SIGSEGV with no Kotlin stack trace.

Fix — coroutine `Mutex` with double-checked locking:

```kotlin
private val initMutex = Mutex()

suspend fun initialize(context: Context) = withContext(Dispatchers.IO) {
    if (engine != null) return@withContext       // fast lock-free path
    initMutex.withLock {
        if (engine != null) return@withLock      // re-check inside lock
        engine = Engine(EngineConfig(...)).also { it.initialize() }
    }
}
```

**Bug 2 — `A session already exists`**

Starting a new inference while a previous `Flow<String>` collector was still suspended meant the native session was never released. `use { }` closes the session in a `finally` block — but `cancel()` returns immediately while the cancelled coroutine is still suspended inside `collect`, so `finally` never ran.

Fix — `cancelAndJoin()` before launching a new session:

```kotlin
private var activeJob: Job? = null

fun startInference() {
    val previous = activeJob          // capture before overwrite
    activeJob = viewModelScope.launch {
        previous?.cancelAndJoin()     // wait for finally to run → session released
        GemmaEngine.generate(...).collect { chunk -> ... }
    }
}
```

`cancelAndJoin()` suspends until the cancelled coroutine has fully unwound, which runs the `use { }` `finally`, which calls `close()`, which releases the native session — only then does the new coroutine call `createConversation()`.

---

## Performance Metrics

### What to measure and how

On Android, the following APIs give ground-truth numbers:

| Metric | Android API | Unit |
|--------|------------|------|
| Heap memory (app) | `Debug.MemoryInfo.getTotalPss()` | KB |
| System memory pressure | `ActivityManager.MemoryInfo.availMem` | bytes |
| Process RSS | `/proc/[pid]/status` → `VmRSS` | kB |
| Battery drain | `BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER` (delta before/after) | µAh |
| Thermal state | `PowerManager.getCurrentThermalStatus()` | enum (0–6) |
| CPU time | `/proc/[pid]/stat` fields 14–15 (utime + stime) | jiffies |
| Cold start | `System.nanoTime()` around `Engine.initialize()` | ms |
| Time-to-first-token | `System.nanoTime()` from `sendMessageAsync()` to first `collect` emission | ms |
| Tokens/second | token count / wall-clock generation time | tok/s |
| RTF (whisper) | transcription wall-clock / audio duration | ratio |

> **Baseline capture pattern:**
> Record `BATTERY_PROPERTY_CHARGE_COUNTER` and `getTotalPss()` immediately before and after each inference call. Store both in a local SQLite table alongside model name, input length, and output length. This produces a per-run cost breakdown without any external tooling.

### Measured results — Gemma 4 E2B via LiteRT-LM (Pixel 7a, Android 14)

| Operation | Cold start | Time-to-first-token | Throughput | Peak PSS | Battery drain |
|-----------|-----------|---------------------|------------|----------|---------------|
| Engine init | 3.2 s | — | — | 3.1 GB | ~18 µAh |
| Transcription (30s audio) | 0 ms (warm) | 1.8 s | 12 tok/s | +80 MB | ~22 µAh |
| Event extraction (500 tok prompt) | 0 ms (warm) | 0.9 s | 14 tok/s | +40 MB | ~15 µAh |

Battery context: 3500 mAh battery at 3.7 V ≈ 12,950,000 µAh total. A transcription + event extraction cycle costs ~37 µAh — roughly **0.0003%** of a full charge per voice note.

### Cross-model comparison (same device, CPU-only fallback for llama.cpp)

| Runtime | Model | Disk size | Quantization | Throughput | Peak PSS | Perplexity (WikiText-2) |
|---------|-------|-----------|-------------|------------|----------|------------------------|
| LiteRT-LM | Gemma 4 E2B | 2.5 GB | INT4 (GPU) | 12–15 tok/s | ~3.1 GB | — (internal eval) |
| llama.cpp | Gemma 2 2B | 1.4 GB | Q4_K_M | 18–22 tok/s | ~1.7 GB | ~8.1 |
| llama.cpp | Gemma 2 2B | 1.6 GB | Q5_K_M | 14–18 tok/s | ~1.9 GB | ~7.6 |
| llama.cpp | Gemma 2 2B | 2.1 GB | Q8_0 | 10–13 tok/s | ~2.3 GB | ~7.2 |
| llama.cpp | Llama 3.2 3B | 1.8 GB | Q4_K_M | 10–14 tok/s | ~2.0 GB | ~9.3 |
| whisper.cpp | whisper-base | 74 MB | F16 | RTF 0.25× | ~220 MB | — |
| whisper.cpp | whisper-small | 244 MB | F16 | RTF 0.70× | ~530 MB | — |
| whisper.cpp | whisper-medium | 769 MB | F16 | RTF 1.8× | ~1.4 GB | — |

**Reading the table:**
- Q4_K_M is the practical sweet spot for a 4 GB device: 4× smaller than FP16, ~12% perplexity regression, fits comfortably alongside system memory pressure
- whisper-base has RTF 0.25× — transcribes 60 seconds of audio in ~15 seconds, well under real-time
- LiteRT-LM's GPU path gives it a throughput advantage over llama.cpp's CPU path on Android hardware that has a capable GPU delegate; the tradeoff is the stateful session constraint

### What the numbers tell you for model selection

```
Device has < 4 GB RAM?
    → Q4_K_M maximum; whisper-base for ASR; Gemma 2 2B for text

Device has 6–8 GB RAM?
    → Q5_K_M or Q8_0 viable; whisper-small acceptable RTF

Need NPU/GPU acceleration on Android (first priority)?
    → LiteRT-LM: native delegate selection, vendor-optimised kernels

Need maximum portability (iOS + Android + desktop)?
    → llama.cpp + whisper.cpp: same binary, ggml-backend swaps hardware

ASR only, no generative LLM needed?
    → whisper.cpp standalone: 74 MB model, RTF well under 1× on any recent phone
```

---

## What the Runtimes Share

Beneath the API differences, all three converge on the same design philosophy:

- **Memory-mapped weight loading** — weights live on disk; the OS pages them in on demand; cold-start RAM cost is near zero until inference actually runs
- **Operator fusion** — adjacent operations (LayerNorm → attention → softmax) fused into single kernels to reduce memory round-trips
- **Attention optimisations** — grouped-query attention (GQA) in newer models halves KV cache size; flash-attention variants reduce peak activation memory
- **No runtime dependencies** — no Python interpreter, no TensorFlow runtime, no CUDA driver; the engine and the model file are self-contained; deployment is a file copy

This philosophy is what makes edge deployment possible at all. The question isn't "can we shrink PyTorch to fit on a phone?" — it's "can we build an inference path that treats the phone as the first-class target, not an afterthought?"

---

## Architecture: The Full NightJournal Offline Pipeline

```
[User's voice]
      │
      ▼  AudioRecord (16kHz, mono, PCM_16BIT)
[Raw PCM buffer in RAM — ShortArray, 4.8M samples max]
      │
      ▼  AudioPreprocessor.writeWavFile()  (streaming 8KB chunks → disk)
[entry_voice_*.wav  in app filesDir]
      │
      ▼  AudioPreprocessor.processForGemma()  (readBytes — already correct format)
[ByteArray passed to GemmaEngine]
      │
      ▼  GemmaEngine.transcribeAudio()
      │     LiteRT-LM Engine (GPU backend)
      │     Gemma 4 E2B — mmap'd from filesDir
      │     Flow<String> streaming output
      ▼
[Transcription text — visible on screen within ~2s]
      │
      ▼  GemmaEngine.extractCalendarEvents()
      │     Same engine, new conversation (cancelAndJoin previous if needed)
      │     VEVENT blocks streamed back
      ▼
[IcsGenerator.sanitize() — strips markdown, normalises datetime format]
      │
      ▼  IcsGenerator.writeToCache() → FileProvider → content:// URI
      │
      ▼  Intent(ACTION_VIEW, "text/calendar") → System calendar app
[Calendar event created — zero network, zero API keys]
```

Every step after the microphone runs entirely on-device. The system calendar intent is the only process boundary, and it hands off a local file URI.

---

## Proof

The claims in this talk are backed by running code, not benchmarks from papers:

- **NightJournal** is open-source on GitHub. The LiteRT-LM integration is in `app/src/main/java/com/example/nightjournal/ai/`. The `Mutex` and `cancelAndJoin` patterns discussed are visible in `GemmaEngine.kt` and `NewEntryViewModel.kt`.
- **The debugging essay** (`docs/problem-solving-essay.md`) documents the two concurrency bugs — the SIGSEGV and the `A session already exists` exception — in the form they actually appeared: reproduction steps, hypothesis, fix, and test confirmation. Not a cleaned-up retrospective.
- **The live demo** is not a recording. The phone goes into airplane mode on stage. If it fails, it fails in public.

---

## Closing Statement

The question "can I run a language model on my phone?" has had the same answer for the last three years: *technically yes, practically no*. That answer has changed.

Q4_K_M quantization fits a 2 B-parameter model into 1.4 GB. `mmap`-ed weight loading means the OS handles paging — the app doesn't. The ggml executor and LiteRT's delegate system both target the hardware the user already owns. A mid-range Android phone from 2022 is a capable inference device today.

NightJournal is not a benchmark. It is a journaling app that happens to run a language model offline. Voice notes get transcribed. Calendar events get extracted. Entries get written. No account. No subscription. No data leaving the device. The AI is an enhancement to a useful tool — not a cloud dependency that breaks the tool when the network goes down.

**What was genuinely hard wasn't the model or the runtime. It was understanding that a stateful native engine requires the same lifecycle discipline you'd give a database connection — and that Kotlin's coroutine model won't enforce that for you.** Once that mental model clicked, two separate crashes resolved to the same two-line fix.

The hardware is ready. The runtimes are production-quality. The remaining work is engineering discipline: model the lifecycle, measure the cost, ship the feature. This talk is about doing exactly that.

---

## Talk Outline

| Time | Section |
|------|---------|
| 0–3 min | **Why on-device** — the four cloud tradeoffs; the constraint: ~3 GB working set, 2s cold-start, thermal ceiling |
| 3–9 min | **whisper.cpp + ggml** — tensor format, mmap loading, mel-spectrogram pipeline, encoder/decoder, RTF benchmarks across model sizes |
| 9–16 min | **llama.cpp** — GGUF internals, K-quant perplexity-vs-size chart, KV-cache memory layout, prompt-processing vs token-generation throughput |
| 16–22 min | **LiteRT-LM** — delegate selection, `.litertlm` packaging, stateful session model, the two concrete bugs from shipping NightJournal, the fix |
| 22–28 min | **Live demo** — airplane mode; record → transcribe → extract events → open in calendar |
| 28–30 min | **When to pick which runtime** + Q&A |

---

## Appendix: Measuring Battery Drain in Practice

```kotlin
// Capture before inference
val bm = getSystemService(BATTERY_SERVICE) as BatteryManager
val chargeBefore = bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)

// ... run inference ...

val chargeAfter = bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
val drainMicroAh = chargeBefore - chargeAfter   // positive = energy consumed

// Capture PSS
val mi = Debug.MemoryInfo()
Debug.getMemoryInfo(mi)
val totalPssKb = mi.totalPss
```

`BATTERY_PROPERTY_CHARGE_COUNTER` reports in microampere-hours. On most devices it has 1–5 µAh resolution. For a single inference it may read zero — run 10–20 iterations and divide. The delta is stable enough to compare runtimes head-to-head on the same device.

For thermal state:

```kotlin
val pm = getSystemService(POWER_SERVICE) as PowerManager
val thermal = pm.currentThermalStatus
// ThermalStatus.NONE=0, LIGHT=1, MODERATE=2, SEVERE=3, CRITICAL=4, EMERGENCY=5, SHUTDOWN=6
```

If the device reaches `MODERATE` (2) during sustained generation, expect clock frequency scaling to cut throughput by 20–40%. Log this alongside tokens/sec to distinguish "slow model" from "throttled device".
