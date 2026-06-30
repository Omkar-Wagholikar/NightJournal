# PuneFOSS4 — CFP Draft

**Conference:** PuneFOSS4 — https://fossunited.org/dashboard/cfp/all/pune/punefoss4
**Format:** Description in bullet points, max 300 words. Double-blind review.
**Topic category:** Technology architecture
**Length:** 25–30 minutes

> **Reminder:** PuneFOSS guidelines discourage AI-written proposals. This draft is scaffolding only — rewrite in your own voice before submitting. The single highest-leverage rewrite is the LiteRT-LM bullet: replace the generic "lifecycle bugs at the call site" line with one concrete sentence about the `Mutex` / `cancelAndJoin` bug you actually hit. That sentence is what tells a reviewer the speaker has shipped this.

---

## Title

**On-device inference at the edge: deploying and debugging models on Android**

---

## Proposal description (bullets, ~280 words — starting point, rewrite in your own voice)

- "On-device inference at the edge" means running a 2 B-parameter transformer model entirely on a user's phone — no network, ~3 GB working-set budget, ~2-second cold-start budget, and a thermal envelope that punishes sustained GPU use. The talk is about what that constraint actually looks like once you ship it, and how three production runtimes — **whisper.cpp**, **llama.cpp**, and **LiteRT-LM** — each solve it differently.

- **whisper.cpp (ggml core, ASR):** the ggml tensor format and graph executor; `mmap`-ed weights instead of a load step; mel-spectrogram front-end as a fixed DSP stage outside the model; encoder–decoder topology and why beam-search dominates inference time; the `ggml-backend` abstraction (CPU, Metal, OpenCL, Vulkan).

- **llama.cpp (ggml core, decoder-only LLM):** GGUF as a single-file container with metadata; K-quants (Q4_K_M, Q5_K_M, Q8_0) and the perplexity-vs-size curve they actually buy you; KV cache as the dominant runtime memory cost; the asymmetric throughput of prompt-processing vs token-generation.

- **LiteRT-LM (TFLite delegates, Android-native):** the TFLite delegate model (GPU, NNAPI, NPU); the `.litertlm` container vs GGUF; a single-session stateful API exposed through JNI, and why that shape *forces* a specific class of concurrency bugs at the call site that ggml-based runtimes don't have.

- **The debugging half of "deploying and debugging":** a stateful native engine bound to coroutines is one of the easiest places in modern Android to get a SIGSEGV with no Kotlin stack trace. The talk walks through two real bugs from shipping NightJournal — a race during engine `initialize()`, and a "session already exists" error from torn-down-but-still-suspended `Flow` collectors — and the lifecycle pattern (`Mutex` around init, `cancelAndJoin` between sessions) that resolves both.

- **Live demo:** NightJournal — open-source Android journaling app running Gemma 4 E2B via LiteRT-LM. Phone in airplane mode: record a voice journal entry, transcribe it on-device, extract calendar events from the transcript, open them in the system calendar.

- **Audience:** engineers shipping or evaluating on-device ML; Android / embedded developers; anyone curious about the ggml ecosystem and how it compares to vendor runtimes.

---

## Key takeaways (starting point — rewrite in your own voice)

Attendees will leave with:

- **A concrete mental model of the on-device inference path** — from a quantised model file on disk, through `mmap` and delegate selection, through the KV cache and per-token decode loop, to text on screen.
- **What ggml does differently from PyTorch / TensorFlow**, and why those differences are what make edge deployment possible at all (single-file containers, `mmap`-ed weights, no Python runtime, pluggable backends).
- **Practical understanding of quantisation tradeoffs** — Q4_K_M vs Q5_K_M vs Q8_0, what each costs in perplexity, what each saves in RAM, and which one to pick for a 4 GB phone vs an 8 GB phone.
- **The real cost dimensions of edge inference** beyond model size: cold-start latency, sustained-token throughput, KV-cache memory growth, thermal throttling, and battery draw.
- **A reusable pattern for binding stateful native engines to Kotlin coroutines** — when a `Mutex` is the right tool, why `cancelAndJoin()` (not `cancel()`) is required between sessions, and how to recognise the class of bugs that ggml's stateless context API avoids by design.
- **A clear answer to "which runtime should I pick?"** for three common situations: ASR-only on any platform (whisper.cpp), generative LLM with maximum portability (llama.cpp), generative LLM with Android GPU/NPU acceleration as the first-class target (LiteRT-LM).

---

## Detailed outline (paste in the outline field if present)

| Time | Section | Content |
|------|---------|---------|
| 0–3 min | **Why on-device** | Privacy, latency, offline. The constraint: ~3 GB working set on a phone with a 2-second cold-start budget. |
| 3–9 min | **whisper.cpp + ggml** | Tensor format, mmap loading, graph executor, mel-spectrogram pipeline, encoder/decoder split. |
| 9–16 min | **llama.cpp** | GGUF format internals, K-quant tradeoffs (with a concrete perplexity-vs-size chart), KV-cache layout, prompt-processing vs token-generation throughput, multi-backend dispatch. |
| 16–22 min | **LiteRT-LM** | TFLite delegate selection, `.litertlm` packaging, the single-session stateful session model, and the concrete class of concurrency bugs it produces in real apps (engine-init races, session-teardown ordering). This is where I bring in the specific bugs I hit shipping NightJournal and how I solved them. |
| 22–28 min | **Live demo** | Phone in airplane mode. Record a journal entry → on-device transcription → on-device calendar event extraction → open in system calendar. |
| 28–30 min | **Q&A pointer** | When to pick which runtime. |

---

## Prerequisites

- Comfort reading C-ish or Kotlin code.
- No ML background required — transformer inference is covered from the runtime side, not the training side.

## Talk type & level

- **Category:** Technology architecture
- **Level:** Intermediate
- **Duration:** 25–30 minutes + Q&A

---

## Reference links

- **NightJournal repo** — *(paste your GitHub URL)*
- **whisper.cpp** — https://github.com/ggerganov/whisper.cpp
- **llama.cpp** — https://github.com/ggerganov/llama.cpp
- **ggml** — https://github.com/ggerganov/ggml
- **LiteRT-LM** — https://github.com/google-ai-edge/LiteRT-LM
- **GGUF format spec** — https://github.com/ggerganov/ggml/blob/master/docs/gguf.md
- **Gemma 4 E2B (LiteRT build)** — https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm
- **Debugging writeup** — *(publish `docs/problem-solving-essay.md` and link it here — your strongest evidence of expertise under double-blind review)*

---

## Pre-submit checklist

- [ ] Rewrote every bullet in your own voice (no AI-shaped prose).
- [ ] Replaced the LiteRT-LM bullet's generic phrasing with one concrete sentence about the actual `Mutex` / `cancelAndJoin` bug.
- [ ] Filled in the NightJournal repo URL.
- [ ] Published the debugging essay somewhere linkable, and added that link.
- [ ] Word count of the description is ≤ 300.
- [ ] Removed any speaker-identifying detail from the description (double-blind).
