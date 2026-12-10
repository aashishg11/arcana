# Arcana

**A privacy-first Android companion for serious collectors — powered by on-device AI.**

Arcana catalogs a collection of *anything* — Funko Pops, FigPins, trading cards, sneakers — and uses **on-device Gemini Nano** to do what cloud apps can't or won't: "chat with your collection," value tracking over time, weekly AI summaries, and (soon) instant in-store identification. Every inference attempts on-device first; the cloud is a fallback, never the default. Your collection's data stays on your device.

> **Status: ✅ Feature-complete — the full 12-week build, built in the open.** A portfolio piece demonstrating production-grade on-device AI on Android. **All eight Google `ai-samples` on-device capabilities are shipped**, and both halves of the measurement story are now in place — **latency *and* accuracy**. See [What works today](#what-works-today) for exactly what runs, the [benchmark](#benchmark-three-engines-measured) for measured latency across three engines, and [Accuracy](#accuracy-measured-not-asserted) for how often it's *right*.

<p align="center">
  <img src="docs/media/capture-ondevice.gif" width="300" alt="Capture: point at a Funko box, the cascade runs visibly, and it identifies an owned pop entirely on-device" />
  &nbsp;&nbsp;
  <img src="docs/media/capture-cloud.gif" width="300" alt="Capture: an unowned pop escalating to cloud, with the on-device→cloud badge flip" />
</p>

<p align="center"><em>The capture flow — point the phone at a Funko box and watch the AI happen in front of you: the segmentation outline snaps on, the <code>#NNN</code> OCR callout lands, the catalog chain walks, and the identity settles. An <strong>owned</strong> pop resolves <strong>entirely on-device</strong> in ~1.6&nbsp;s, no network (left); an <strong>unowned</strong> pop <strong>escalates to cloud</strong> — the badge flips on-device→cloud (right) — then saves into your collection with a live eBay value.</em></p>

<p align="center">
  <img src="docs/media/portfolio.png" width="250" alt="Portfolio home: tracked value $30,327, up $755 this week, a 90-day sparkline, and an on-device weekly summary" />
  &nbsp;
  <img src="docs/media/collection.png" width="250" alt="Collection list: items with thumbnails, Pop numbers, gold NFT badges, and per-item 30-day value deltas" />
  &nbsp;
  <img src="docs/media/detail.png" width="250" alt="Item detail: tracked value with a last-synced label, alongside the separate eBay median active listing" />
</p>

<p align="center"><em>The value-first home (a real tracked total with an <strong>on-device</strong> weekly summary), the collection browser (per-item deltas, gold NFT badges), and item detail (tracked value vs. live eBay median, clearly distinguished).</em></p>

---

## Why this project

- **Privacy by construction.** The whole point is that inference happens on the device. Where each call executed (`OnDevice` vs `Cloud`) is captured as first-class telemetry, read straight from the SDK — not an afterthought, and not guessed.
- **Real data, not toy data.** Bootstrapped from a real ~500-item HobbyDB export (~$29k tracked value, 60% digital/NFT). The importer survives real-world CSV quirks (`=HYPERLINK()` wrappers, comma-separated multi-value fields, leading-zero UPCs), not a clean fixture.
- **Measurement rigor.** On-device isn't a checkbox — it's measured. The in-app [benchmark](#benchmark-three-engines-measured) sweeps Nano vs my own Gemma vs cloud and reports p50/p95 first-token and total latency, cold vs warm, forced onto each engine through the same interface the app uses.

## What works today

Weeks 1–10, all verified on a physical **Pixel 10 Pro XL** (Tensor G5, Gemini Nano on-device):

- **Capture → identify → save (the hero).** Point the camera at a Funko box and the identification cascade runs **visibly**: on-device subject **segmentation** (masked outline + scanline), **OCR** of the Pop number (the floating `#NNN` callout), on-device **Gemini Nano** multimodal read, a **catalog chain** (your collection → cloud multimodal), and the **on-device↔cloud badge** flipping on escalation. An owned pop settles **on-device in ~1.6 s with no network**; an unowned pop escalates to cloud. Then **save it** into a chosen list with a live eBay value — or "Add another" if you already own it. Four `ai-samples` capabilities light up in one feature (subject segmentation, on-device multimodal, text recognition, cloud multimodal). A single-frame OCR glyph misread is caught by a **majority vote across a burst of frames**.
- **Live eBay market value.** A real **eBay Browse** integration (OAuth app token, `item_summary/search`) prices each pop from the actual market — median active listing + the cheapest current listings by total (price + shipping). Queries disambiguate generic names by **product line and franchise** (a box's "Freddy Funko *as Popeye* #32" prices the right pop, not every Freddy Funko).
- **Import → portfolio.** HobbyDB CSV → Room → a value-first portfolio home: tracked total, week-over-week delta, a live sparkline, and a duplicate-aware per-list breakdown.
- **"Ask Arcana," on three engines with hybrid retrieval.** A grounded chat over your collection that **streams token-by-token on-device**, with a badge showing where each answer ran. The engine is a **live, user-selectable choice** — Gemini Nano (default), **my own self-deployed Gemma 3 1B**, or cloud. Retrieval is **hybrid** (Week 10): counting/filter questions are answered by exact SQL, fuzzy ones by **on-device semantic search** (EmbeddingGemma via LiteRT). See [Hybrid retrieval](#ask-arcana-hybrid-retrieval-why-rag-alone-cant-count).
- **Draft a listing, on-device.** Detail → *Draft a listing* writes eBay-ready sale copy from the item's own details via **ML Kit GenAI Rewriting** (`genai-writing-assistance`) — the **eighth** `ai-samples` capability. The eBay median price is shown beside the draft for pricing but is **never fed to the model** (per eBay's 2025 API terms on AI use).
- **My own model, shipped.** A self-quantized **Gemma 3 1B (INT4)** runs in-process on the device via **LiteRT / MediaPipe LLM Inference** (CPU), behind the exact same `GeminiService` interface as Nano and cloud. Pick it in Settings → Ask Arcana streams from it with a gold "Your Gemma" badge. (See [Bringing my own model on-device](#bringing-my-own-model-on-device).)
- **On-device weekly summary.** A "what moved this week" card generated on-device via **ML Kit GenAI Summarization** (with a Gemini Nano fallback), narrating your own tracked price deltas — never an external feed.
- **Value tracking.** A `PriceProvider` seam (real eBay Browse, mock fallback) writing a `ValueSnapshot` time-series; per-item 90-day charts; a weekly background sync worker.
- **Three-engine benchmark.** Tap *Run benchmark* → live per-cell progress → a designed p50/p95 results surface comparing **Nano vs my Gemma vs cloud**, first-token vs total, cold-start called out separately.
- **Settings.** The engine picker, a working background-sync toggle, on-device AI readiness readout, live light/dark theme.

Hybrid inference is real: under `PREFER_ON_DEVICE` the SDK runs Nano on-device and transparently falls back to cloud (`gemini-2.5-flash-lite`) when the model isn't provisioned — and the app reports which one actually served, per call.

<p align="center">
  <img src="docs/media/engine-picker.png" width="300" alt="Settings engine picker: Gemini Nano, Your Gemma, or Cloud" />
</p>
<p align="center"><em>The engine picker in Settings — Nano stays the default (zero app-resident memory); "Your Gemma" is opt-in and presence-gated on the side-loaded model.</em></p>

## Bringing my own model on-device

Nano is Google's model. The harder question a portfolio should answer is: **can *you* take an open model, quantize it yourself, and ship it on-device behind the same interface?** Arcana does — and the interesting part is what the measurement said.

I self-quantized **Gemma 3 1B to INT4** and deployed it two ways — first with **ExecuTorch** (Week 5), then evaluated Google's **LiteRT-LM** (Week 6) — and benchmarked both against Nano on the Pixel's **Tensor G5**. The verdict is a **negative result reached by measurement**, which is the whole story:

- **The TPU is a dead end for decode.** The Tensor G5 NPU *does* engage (the Google-Tensor dispatch delegate loads and claims partitions), then fails with `contradictory buffer requirements` / `InvalidArgument` and falls back to CPU — [LiteRT #7787](https://github.com/google-ai-edge/LiteRT/issues/7787), reproduced **in-app** through the shipping MediaPipe AAR, not just my from-source build.
- **The GPU is a dead end too.** The G5's GPU is an Imagination **PowerVR**, and LiteRT disables GPU weight-prep for PowerVR/Mali/Broadcom — decode collapses to ~6 tok/s.
- **So the win came from the boring layer.** LiteRT's **CPU** path (XNNPACK, INT4) beats my ExecuTorch build on *both* axes — **27.4 tok/s / 1077 MB** vs 19.9 tok/s / 1477 MB — because its per-layer-embedder design keeps the embedding from materializing to fp32. "Use the vendor runtime on the vendor's chip" was right, for an unglamorous reason. Two independent toolchains (my Bazel build and Google's AAR) reach the identical CPU-only conclusion.

**Week 13 closes the loop, cross-vendor.** On a **Snapdragon 8 Elite Gen 5** (Galaxy S26, Hexagon Arch V81), the same LiteRT-LM stack runs **Gemma-4-E2B (2B) at 44.5 tok/s decode / 293 tok/s prefill on the NPU** — **~1.7× the decode and ~9× the prefill of the same model on CPU** (26 tok/s), from a toolchain (runner + dispatch + compiler plugin) built from source. The accelerator win the Tensor G5 couldn't deliver *does* exist; it just needed a different vendor's silicon. Measured surprises: on-device **JIT compilation fails** (976 subgraphs exhaust the NSP), so the win is a **pre-compiled AOT** context; the published **sm8750 (V79) context runs forward-compatibly on the S26's V81**; and on memory — the wall that keeps the own-model off the default path — resident RAM is ~2 GB on both backends, but the *unreclaimable* heap drops **~1.1 GB → ~0.85 GB** CPU→NPU (AOT mmaps weights instead of dequantizing to fp32 heap). Faster and lighter, but still not Nano's separate-process ~0.

**The ship decision:** Nano stays the **default** — it runs out-of-process in AICore, so it costs **zero app-resident memory**; a permanently-resident 1 GB own-model shouldn't be forced on every user. The own-model is a **user-selectable** engine, proving the *producer* capability without paying its footprint by default. Model delivery is a dev **side-load** (the ~584 MB INT4 file isn't bundled in the APK); the picker presence-gates the option accordingly.

The payoff for the architecture: this was a **full rewrite of the inference layer** — native runtime, a streaming listener bridged to a `Flow`, a single-inference `Mutex`, side-load lifecycle — that dropped in behind the **unchanged** `GeminiService` interface. The call sites, the benchmark, and the badge didn't move. That's the abstraction earning its keep.

## Ask Arcana: hybrid retrieval (why RAG alone can't count)

Week 10 replaced Ask's keyword grounding with on-device RAG — and the interesting part is a limit I hit and designed around, not the embeddings themselves.

**Semantic search matches *meaning*, but it structurally cannot count.** *"How many Marvel do I own?"* over 504 items is not a similarity question — top-k vector search returns 5 Marvels, never the true total, and cranking `k` until it can is just a worse `SELECT COUNT(*)`. So the real design is a **hybrid retriever** with a small, **rules-based, inspectable router** (no LLM call — a classifier you can read and defend):

- **Aggregate / filter / rank** ("how many Marvel", "which are NFT-redeemable", "most valuable", "added in 2023") → **structured SQL**. The count is computed over the whole collection and handed to the model as an *authoritative fact*, so it states the real number instead of counting rows it only partly sees.
- **Fuzzy / semantic** ("any pops with dragons?", "spooky horror characters") → **vector search**.
- **No model side-loaded** → clean **lexical fallback**, so Ask still works for anyone who clones the repo.

Measured on the real 504-item collection, on-device:

| Question | Path | Answer |
|---|---|---|
| "how many Marvel do I own?" | **structured** | **100 Pops** (124 incl. duplicates), $2,136 |
| "which are NFT redeemable" | **structured** | **141 Pops**, $15,702 |
| "any pops with dragons?" | **semantic** | Daemon Targaryen, Daenerys, **Vhagar** |
| "spooky horror characters" | **semantic** | Pennywise, Annabelle, Freddy |

The keyword-free match is the point: **"dragons" surfaces Vhagar** — a dragon whose name contains no form of the word "dragon" — from meaning alone.

<p align="center">
  <img src="docs/media/ask-marvel.png" width="300" alt="Ask Arcana answering 'how many Marvel do I own?' on-device: 'Verified facts state you own 100 Pops matching marvel (124 incl. duplicates)', with an on-device badge, latency line, and eight grounding chips" />
</p>

<p align="center"><em>The router in action: <em>"how many Marvel do I own?"</em> takes the <strong>structured</strong> path — the count is computed in SQL and handed to the model as a <strong>verified fact</strong> ("100 Pops … 124 incl. duplicates"), answered <strong>on-device</strong> in ~5.2 s, grounded in the eight most valuable matches.</em></p>

**The embedding stack, and what I chose *not* to build:**
- **EmbeddingGemma-300M** runs directly on the **LiteRT interpreter** (the AI Edge RAG SDK ships no EmbeddingGemma embedder, and its vector store over-engineers 504 items). The gated model is **side-loaded** and **presence-gated** — its absence is the lexical-fallback path, not a crash.
- **A pure-Kotlin Gemma SentencePiece BPE tokenizer**, written from scratch (parses the 262k-token vocab from `sentencepiece.model`) — because every off-the-shelf option needs a native library that downloads its `.so` at runtime, which doesn't fit a shipped app. Zero native deps, fully JVM-tested.
- **Dimension chosen by measurement:** EmbeddingGemma emits 768 dims; truncating to **256** (Matryoshka) left top-1 retrieval *identical* on-device, at ⅓ the storage — so 256 ships.
- **No vector DB.** 504 vectors × 256 dims is a **sub-millisecond brute-force cosine** scan in Room. Resisting the vector database is the correct call at this scale.

The whole index (all 504 items, ~355 ms/item warm) builds in the background and stays current on import/capture — incrementally, re-embedding only what changed.

## Benchmark: three engines, measured

Measured through the in-app benchmark on the Pixel 10 Pro XL — the same `GeminiService` seam that powers the app, forced onto each engine via `RoutingHint`. p50/p95 over warm samples (small N — *indicative, not production-grade statistics*); cold-start is the first call in the process, reported separately.

| Prompt | Engine | First-token (p50) | Total (p50) | Output tokens |
|---|---|--:|--:|--:|
| Grounded | **Nano** (on-device) | **0.43 s** | 2.70 s | n/a¹ |
| Grounded | **Your Gemma** (LiteRT INT4, CPU) | 1.88 s | 3.05 s | 31 |
| Grounded | **Cloud** (2.5 Flash-Lite) | 0.68 s | **0.69 s** | 33 |
| Short | **Nano** (on-device) | **0.38 s** | 3.35 s | n/a¹ |
| Short | **Your Gemma** (LiteRT INT4, CPU) | 0.60 s | 1.87 s | 31 |
| Short | **Cloud** (2.5 Flash-Lite) | 0.68 s | **0.77 s** | 33 |

**What the numbers say:** there's no free lunch. **Nano** gives the fastest first token (no network, TPU prefill) but can't report token counts. **Cloud** wins wall-clock total when the network is good. **My Gemma** is the honest middle — competitive decode, real token counts, and a first-token that scales with prompt length because CPU prefill is linear in tokens (0.60 s short → 1.88 s grounded). It's the *engineering* answer, not the fastest number: my own model, running privately, on a phone. Shipping the benchmark — rather than asserting "it's fast" — is the point.

¹ Nano never reports token counts (a Firebase-AI on-device limitation); the UI renders "n/a", never a misleading 0. My Gemma (`sizeInTokens`) and cloud both do. Your Gemma's one-time ~3 s model load is amortized once per process and excluded from these figures.

| Engine picker → live switch | Three-engine results | On-device answer |
|---|---|---|
| ![Settings engine picker](docs/media/engine-picker.png) | ![p50/p95 results across Nano, Your Gemma, Cloud](docs/media/benchmark-3engine.png) | ![Ask Arcana answering from Your Gemma with the gold badge](docs/media/ask-yourgemma.png) |

## Accuracy: measured, not asserted

The benchmark above answers *how fast*. The other half of an honest measurement story is *how often it's right* — a fast wrong answer is worthless. So the app ships an **accuracy eval harness** beside the latency one: labeled fixtures, a runner, a scorer, and a committed results table ([EVAL_RESULTS.md](EVAL_RESULTS.md); scoring definitions in [EVAL_METHODOLOGY.md](EVAL_METHODOLOGY.md)). It turns failure *anecdotes* into failure *rates*.

| Suite | What it scores | Result |
|---|---|--:|
| Router path | question → correct retrieval strategy | **34/34** real queries (35/37 incl. adversarial baits) |
| Structured retrieval | counts/totals vs. *independently*-derived ground truth | **18/18** exact — "how many Marvel?" → 100, to the dollar |
| Semantic retrieval | right item at rank 1 / in top-5 | **46% / 77%** over 13 fuzzy queries |
| Cascade — OCR | reads the box's Pop number | **23/37 (62%)** over 37 real box photos |
| Cascade — identify | resolves a full owned identity on-device | **14/34 (41%)**; unowned → cloud **3/3** |

**The value is in the honesty.** The numbers are unflattering exactly where the hardware is: on-device semantic search has good recall but weak top-1 precision (it can't resolve "web slinger" → Spider-Man), and the cascade reads a Pop number far more often than it resolves a full identity — because Funko's low-contrast grey corner numbers defeat ML Kit OCR outright (**0/7** on one box), and resolution needs the franchise/character corroboration the number alone can't give. Both are *why the pipelines are hybrid* — semantic **+** SQL, on-device **+** cloud.

**Building the harness caught three real, user-facing bugs** that the unit tests and manual use had missed — a follow-up question that silently misrouted, a "how many items?" that returned 0, and a box parser that let an edition size beat the Pop number — each fixed with a measured before/after delta. And every accuracy number was **pre-registered as a prediction before the run**; the predictions were mostly wrong, which is the point of pre-registering. The router and structured suites reproduce from a clean checkout; the semantic and cascade suites need the gated model / private photos, stated plainly.

## Architecture

All model access sits behind one honest abstraction, so features never touch Firebase (or ML Kit, or ExecuTorch) types directly — swapping the backend is a DI binding change, not a call-site rewrite:

```kotlin
interface GeminiService {
    fun generateText(prompt: String, routingHint: RoutingHint = RoutingHint.Auto): Flow<InferenceResult>
}

data class InferenceMetadata(
    val executedOn: InferenceLocation,     // OnDevice | OnDeviceOwnModel | Cloud — read from the SDK/runtime per call
    val totalLatencyMs: Long,
    val firstTokenLatencyMs: Long?,        // kept separate — Nano's cold start lives here
    val outputTokenCount: Int?,
)
```

The abstraction has now been proven the hard way: three concrete engines live behind that one interface — `HybridGeminiService` (Nano + cloud), `LiteRtGeminiService` (my self-quantized Gemma via the LiteRT/MediaPipe runtime), and a `DelegatingGeminiService` that routes to whichever the Settings picker selected. The picker, the benchmark's third column, and the badge's third colour all fell out of that one seam **with no call-site changes**. The same pattern applies to five pluggable interfaces (`GeminiService`, `CollectibleRepository`, `CollectionImporter`, `CatalogProvider`, `PriceProvider`) and one sealed domain model (`Collectible`).

The identification centerpiece — the **capture cascade** — ships as a **confidence-based `Flow<CascadeState>`** that short-circuits early and only reaches the cloud when on-device confidence is too low: OCR → on-device subject segmentation → on-device Nano multimodal read (off the critical path) → a `CatalogProvider` chain (your collection → cloud multimodal) → settle. The composed-confidence gate keeps an owned pop entirely on-device; the UI is a pure *rendering* of that stream. See [DESIGN.md](DESIGN.md) for the full architecture and [SCREENS.md](SCREENS.md) for the screen/state model.

## Tech stack

- **Android:** Kotlin, Jetpack Compose, Material 3, Hilt, Room, Coroutines/Flow, WorkManager, Coil, **CameraX**
- **On-device AI (now):** Firebase AI Logic hybrid inference (`firebase-ai` + `firebase-ai-ondevice`), Gemini Nano via AICore (text + **multimodal** via the ML Kit GenAI **Prompt API**); ML Kit **Summarization**, **Rewriting** (the listing writer), **subject segmentation**, **text recognition**, **barcode scanning**; **EmbeddingGemma-300M** on the **LiteRT interpreter** for on-device RAG (a hand-written Gemma SentencePiece tokenizer, brute-force cosine in Room); a self-quantized **Gemma 3 1B (INT4)** via **LiteRT / MediaPipe LLM Inference** (`tasks-genai`), CPU, as a same-interface engine
- **Market data:** real **eBay Browse** API (OAuth app token) behind the `PriceProvider` seam; credentials stay in a gitignored `ebay.properties`. eBay data is never fed to any on-device model (per eBay's 2025 API terms on AI use)
- **On-device AI:** cross-vendor NPU benchmark (Snapdragon / Hexagon) — **done** (Week 13): own-model Gemma-4-E2B at **44.5 tok/s** on the Galaxy S26's Hexagon NPU (AOT)
- **Testing:** JUnit, Turbine, coroutines-test, device-free fakes for every seam; a device **latency** benchmark and an **accuracy** eval harness (labeled fixtures + scorer + committed results) for retrieval and cascade identification

## Requirements & setup

**Build:** Android Studio with AGP 9.2 / Gradle 9.4.1 / JDK 21, `compileSdk 37`. From the CLI, prefix the JDK: `JAVA_HOME=".../Android Studio/jbr" ./gradlew :app:installDebug`.

**On-device inference:** a physical device with AICore + Gemini Nano (Pixel 9/10 series; a Tensor-G5 Pixel 10 for Nano v3). The Nano model is provisioned through Google Play system updates and can un-provision across updates — the app checks readiness and can trigger a re-download. Emulators won't run the on-device path.

**Firebase config (bring your own):** `google-services.json` is intentionally **not committed**. To build:
1. Create a Firebase project and add an Android app with package `com.aashishgodambe.arcana`.
2. Enable **Firebase AI Logic** (Gemini Developer API provider).
3. Drop the downloaded `google-services.json` into `app/`.

**eBay Browse (optional — for live prices):** copy `ebay.properties.example` → `ebay.properties` (gitignored) and add your **production** eBay App ID / Cert ID; Gradle reads them into `BuildConfig`. Without it the app builds fine and value tracking falls back to the deterministic mock provider.

## Roadmap

| Week | Milestone | Status |
|---|---|---|
| 1–2 | CSV import → Room → portfolio grid → "Ask Arcana" answers streamed on-device | ✅ |
| 3 | Firebase hybrid escalation; on-device weekly summary (ML Kit GenAI) | ✅ |
| 4 | p50/p95 on-device-vs-cloud benchmark screen, Settings, README | ✅ |
| 5–7 | Self-quantize & deploy **Gemma 3 1B** on-device (ExecuTorch → LiteRT); measure across the Tensor G5's TPU/GPU/CPU; user-selectable engine picker; three-engine benchmark | ✅ |
| 8 | **Capture cascade engine** — segmentation → Nano multimodal → OCR → catalog → cloud fallback, as a per-stage `Flow<CascadeState>` (headless + dev harness) | ✅ |
| 9 | **Capture UI** — camera → animated Review (the cascade running visibly) → identify → **save to collection**; real **eBay Browse** price integration | ✅ |
| 10 | On-device **hybrid RAG** for Ask (EmbeddingGemma via LiteRT + a rules router: SQL for counts, vectors for meaning); **listing writer** (`genai-writing-assistance`) — **8/8 `ai-samples` capabilities** | ✅ |
| 11 | **Accuracy eval harness** — labeled fixtures + runner + scorer + committed results for retrieval *and* cascade identification; caught 3 real bugs, all fixed with measured deltas | ✅ |
| 12 | Real value-tracking (as-of price series + WorkManager sync) + design-apply pass (`arcana-wireframes_3`) | ✅ |
| 13 | **Cross-vendor NPU benchmark** — Snapdragon 8 Elite Gen 5 / Hexagon V81: own-model **Gemma-4-E2B at 44.5 tok/s** on the NPU (AOT); JIT→AOT pivot, built from source | ✅ |

## Open questions & known limitations

Stated plainly — surfacing these reads as rigor, not gaps.

- **The value-history chart runs on seeded synthetic history, not real price history.** Current values are real (the HobbyDB import baseline); the *time series* behind the portfolio sparkline, the per-item chart, and every weekly / 30-day delta is deterministically seeded (`SeedMockHistory` / `MockPriceModel`, anchored on the real import value) so the feature is demonstrable on first open instead of a flat line on an empty axis. The tracking architecture is real and accumulates genuine history going forward via `WeeklyPriceSyncWorker`.
  - **Why not just pull it from eBay?** eBay's APIs don't expose a usable price series. **Browse** (what Arcana calls) returns *current active listings only*. **Marketplace Insights** — the sole sold/price-history endpoint — returns only a **rolling last-90-days** window of sold comps, is **Limited Release** (application-gated), and its Restricted-API terms bar feeding the data to an LLM. Retroactive long-run history would come from a paid source like **PriceCharting** (the documented `PriceProvider` upgrade path). So: current values real, tracking real and forward-accumulating, retroactive history unavailable without a paid feed.
- **Cross-vendor NPU benchmark (Snapdragon / Hexagon) — answered (Week 13).** With a Galaxy S26 (Snapdragon 8 Elite Gen 5, Hexagon V81), the own-model Gemma-4-E2B runs at **44.5 tok/s decode / 293 prefill** on the NPU via an **AOT** context — **~1.7× the decode / ~9× the prefill** of the same model on CPU (26 tok/s). The Tensor G5 TPU remains a measured dead end ([LiteRT #7787](https://github.com/google-ai-edge/LiteRT/issues/7787)); the Hexagon NPU clears the bar it didn't. On memory: ~2 GB resident on both backends, but the unreclaimable heap drops ~1.1 GB → ~0.85 GB CPU→NPU (still short of Nano's separate-process ~0). Caveats: **on-device JIT fails** (the NSP can't hold all 976 subgraphs — AOT is required); this used the forward-compatible sm8750 (V79) context, not an sm8850-native compile; and it's a standalone-runner benchmark, not yet wired into the app.

## About

Built by **Aashish Godambe** ([@aashishg11](https://github.com/aashishg11)) — Senior Android Engineer focused on on-device AI. Companion project: [Ansa Aura](https://github.com/aashishg11/ansa-aura), a private family AI home platform (edge AI/systems, complementary to Arcana's mobile-first focus).
