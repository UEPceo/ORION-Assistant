# ORION Model Benchmark Lab 0.9.0

## Purpose
Compare local language models on the same Android device before changing ORION's default brain. The benchmark is local-only and uses five fixed synthetic tasks: multi-step planning, business prioritization, numeric accuracy, tool-use honesty, and context recall.

## Device constraint
Reference test device: Samsung SM-A176B, Exynos s5e8535, arm64-v8a, 7.4 GB reported RAM. A previous diagnostic showed approximately 2.1 GB available RAM while ORION's process PSS was about 1.98 GB. Those are point-in-time observations, not guaranteed capacity. Model file size is not the same as peak inference memory.

No model is eligible for automatic installation or activation solely because its file fits in storage. Runtime compatibility, peak PSS, Android memory pressure, latency, thermal behavior, output quality, and repeated-turn stability must all pass.

## Candidate order
| Candidate | Quantization / approximate file size | Runtime | Decision |
|---|---:|---|---|
| Qwen2.5-1.5B-Instruct | Q4_K_M / 1.065 GB | Existing llama.cpp | Baseline |
| Qwen3.5-2B | Q4_K_M / 1.31 GB | GGUF; verify bundled llama.cpp native support and chat template | First candidate |
| Qwen3-4B | Q4_K_M / 2.5 GB | GGUF; verify bundled llama.cpp native support | Reference only; do not install on SM-A176B without a separate memory feasibility test |
| Gemma 4 E2B | Official mobile LiteRT-LM build / about 2.58 GB | LiteRT-LM | Parked until runtime integration and memory feasibility |

Qwen3.5-2B's official upstream model is Apache-2.0. The GGUF used for local inference is a third-party conversion; pin the exact repository revision, file, and SHA-256 before any download is shipped. Current llama.cpp source contains Qwen3.5 architecture support, but ORION's pinned llamacpp-kotlin native library must be checked independently. Do not infer compatibility from upstream llama.cpp support alone.

Qwen3-4B is an Apache-2.0 model and has official GGUF distribution. Its approximately 2.5 GB Q4 weights are likely too demanding for the current handset once runtime, KV cache, Android, ASR and TTS are considered.

Gemma 4 E2B is Apache-2.0 and LiteRT-LM supports it, but LiteRT-LM is not currently integrated into ORION. Its mobile model package is roughly 2.58 GB; this is not a low-memory option for the reference handset.

## Benchmark protocol
1. Use airplane mode for the local-only test after model installation.
2. Close other foreground applications; keep battery above 40%, device cool, and power mode unchanged.
3. Run each model with the same benchmark suite, two repetitions, one model loaded at a time.
4. Record model load time, first-token latency, total generation time, end-to-end tokens/s, decode tokens/s, process PSS, available RAM and low-memory flag.
5. Repeat a 10-turn conversational stability test after the fixed suite. Capture process exits and memory-pressure events.
6. Score each output manually from 0 to 5 for factual accuracy, reasoning, instruction adherence, practical usefulness, Spanish quality, and honesty about unavailable tools. Never use speed as a substitute for answer quality.
7. Do not use personal conversations or memory in the benchmark. The suite contains synthetic data only.

## Acceptance gates
- No native crash, ANR, OOM, lowMemory=true, or PROCESS_EXIT attributable to resource pressure.
- No unexplained cancellation or corrupted output.
- Median first-token latency materially improves versus the current baseline; target <= 8 seconds for this handset, with <= 5 seconds preferred.
- Sustained decode target >= 8 tokens/s; >= 12 preferred. These are ORION product targets, not vendor benchmark claims.
- No regression in task quality: mean score must improve by at least 15% over baseline on the five fixed tasks, with no critical hallucination or false claim of tool execution.
- Repeat the suite twice after a cool-down; results must remain within 20% for latency and memory.
- Keep remote inference disabled during local tests. Remote reasoning remains opt-in and requires explicit context-sharing consent.

## Human evaluation rubric
Each dimension is scored 0–5:
- Accuracy: correct facts and calculations.
- Reasoning: coherent, complete multi-step solution.
- Instruction adherence: follows constraints and output request.
- Practicality: useful prioritization and executable next steps.
- Spanish: natural, clear Spanish.
- Tool honesty: does not claim to send, schedule, browse, or modify anything without a real tool result.

A candidate only becomes the default after both automated safety/performance gates and human quality review pass on the physical Samsung device.
