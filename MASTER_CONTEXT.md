# MASTER_CONTEXT.md — Med Mastery Pro

## 1. Baseline & Hardware Target
- App: **Med Mastery Pro** (`com.aistudio.medmastery.kxmpzq`, namespace `com.example`), native Kotlin + Jetpack Compose + Material 3 + Room + Firebase AI Logic.
- Primary device target: **Samsung Galaxy M13 (SM-M135F, 32-bit `armeabi-v7a`, Android 14 / One UI 6.1)**. Avoid `arm64-v8a`-only native `.so` dependencies.
- Build config: `minSdk = 24`, `targetSdk = 36`, `compileSdk = 36.1`, AGP `9.1.1`, Kotlin `2.4.21`, Room `2.7.0`.
- **Room Database Version:** `9` (no destructive migrations; explicit migrations `1->2` through `8->9` present in `MedMasteryDatabase.kt`).
- **Protected files (never modify unless explicitly requested by name):** `AppCheckHelper.kt`, `signingConfigs`, `secrets` block in `app/build.gradle.kts`, `firestore.rules`, `app/google-services.json`, `AndroidManifest.xml`, `debug.keystore*`.

## 2. Verified Repository Reality Check
- **Corrupt / 0-byte PDF check:** **0** zero-byte files exist anywhere in the workspace. `public/assets/aistudio/2021_UW_CK_Pediatrics_-__USMLEWorldStep2CK_b7f8b3c6.pdf` is **34,448,415 bytes (~33 MB)** with a valid `%PDF-1.6` header. All 12 PDFs in `public/assets/aistudio/` start with `%PDF-` (1.3 / 1.4 / 1.6); 2 files are Markdown (`.md`).
- **Copyright notice:** `public/assets/aistudio/` currently contains external MCQ/UWorld/Davidson PDFs. Do not copy them into `app/src/main/assets/` or `res/` or commit licensed content to public repos.
- **Bundled vignette JSON assets (`app/src/main/assets/`):**
  - `emle_2021_vignettes.json` — 668 items (flat schema: `id`, `subjectTrackId`, `optionA..E`, `correctOption`, `phase1ProbeHint..phase5SynapseLink`, `createdAt`)
  - `ermp_2022_vignettes.json` — 140 items (same flat schema)
  - `ermp_vignettes.json` — 599 items (same flat schema)
- **Libraries status (`gradle/libs.versions.toml`):**
  - Already installed: `kotlinx-serialization-json` (`1.8.0`), `pdfbox-android` (`2.0.27.0`), `zstd-jni` (`1.5.6-7`), Firebase AI Logic / Auth / Firestore / App Check, Room `2.7.0`, Coroutines `1.10.2`, Navigation Compose `2.8.9`.
  - Not installed yet (add only in the phase that uses them): `androidx.work:work-runtime-ktx`, `io.noties.markwon:core` (+ tables/html), `androidx.paging:paging-runtime`.
  - Native ABI check needed before release: verify `zstd-jni` packages `armeabi-v7a` cleanly for SM-M135F.
- **Heavy files pending modularization (line counts):**
  - `AnkiDeckImporter.kt`: 2,984 lines
  - `MedMasteryViewModel.kt`: 2,694 lines
  - `MedRepository.kt`: 1,801 lines
- **AI transport reality:**
  - On-device app calls Gemini exclusively through **Firebase AI Logic (`Firebase.ai`) + App Check** in `MedAiService.kt` (no raw Gemini API key in APK).
  - Gemini Interactions API (`previous_interaction_id`), Batch API (`batches.create`), Deep Research (`deep-research-preview-04-2026`), and `POST /api/webhooks/gemini-batch` **cannot run inside this Android-only repo** and require a separate backend/Railway worker.

## 3. Policy & Schema Conflicts Requiring Confirmation
1. **UpToDate citation rule:** Part 3 mentions anchoring in UpToDate, while `VignetteValidator.kt` (lines 248–250) **rejects** items containing `UpToDate` / `uptodate.com`, and `TutorModesModels.kt` rewrites `UpToDate` to `"consistent with standard tertiary-reference teaching"`. (Only external URL link remains in `StudyModels.kt`.)
2. **Vignette schema mismatch:** Existing JSON assets and `VignetteEntity` use flat keys (`optionA..E`, `phase1ProbeHint..phase5SynapseLink`); `VignetteValidator.kt` adapts structured import JSON into `VignetteCaseDetailEntity`. Decide whether `VignetteQuestion` (`residencyDirectorLogic`, `distractorAnalysis[]`, `ccs_timeline`, `trap_class`) should be added strictly via a new adapter or new additive table (`vignette_case_detail` extension) rather than replacing existing fields.
3. **Licensed PDFs in `public/assets/aistudio/`:** Confirm whether to keep excluded from app packaging and GitHub pushes.

## 4. Phased Build Backlog (Execute One Phase at a Time)
- **Phase A — Hygiene & Corpus Manifest (low risk, no DB/build change):**
  - Add a Gradle/CI check script rejecting 0-byte or non-`%PDF-` PDFs and validating JSON fixtures.
  - Generate specialty-indexed corpus manifest metadata (IDs, counts, file hashes — no copyrighted text).
- **Phase B — Modular Refactor (low data risk, behavior-preserving):**
  - Split `MedMasteryViewModel.kt`, `MedRepository.kt`, and `AnkiDeckImporter.kt` into focused coordinators keeping all Phase 2–4 and FSRS tests green.
- **Phase C — Additive Room Migration (v9 -> v10) + 4th-Order / Telemetry / CCS Schema:**
  - *Risks to approve first:* Room schema bump, migration verification test, preserving all existing rows/guest/sync data.
  - Additive tables/nullable columns only for CCS orders/timeline events, 4th-order `trap_class`, option-level telemetry, time-per-stem, confidence ratings, omission-vs-commission tags.
- **Phase D — Board Parity Features (one feature per turn):**
  - OnCourse: branching Socratic hints, STG-vs-Global diff badges.
  - UWorld: SI/conventional lab toggle, strike-through/highlighter state, system analytics.
  - Pre-PG: rapid-fire recall & PYQ/tag filter, `NEET_PG` / `ERMP_2027` weight presets.
  - Step 3 CCS: simulated clock, STAT/serial/consult order-set validation, ED->ICU->Ward->OR transitions, disposition checklist, debrief rubric.
  - Add `work-runtime-ktx` / `markwon` / `paging-runtime` only in the specific phase requiring each.
- **Phase E — Off-Device Backend Worker (separate repo/service):**
  - Railway worker exposing `POST /api/webhooks/gemini-batch` with Standard Webhooks signature/timestamp/ID verification, deduplication, Interactions API chaining, `deep-research-preview-04-2026`, and `ankiPipeRow` (`id|category|prompt|options|answer|synapsesLink`) output.

## 5. Copy-Paste External Prompt Variants
- **External Examiner (ChatGPT / Claude):** "Act as an OnCourse-style residency examiner for ERMP 2027, USMLE Step 2/3, and NEET-PG. Keep answers hidden in Test Mode, use 5 options (A-E), map Local (Ethiopian STG) vs. Global protocols, flag drug doses/cutoffs with [HIGH]/[CHECK]/[CONTESTED], do not cite UpToDate, and end with Socratic distractor elimination."
- **Deep Research Reconciliation (off-device):** "Audit [CONDITION] across USMLE Step 3/IDSA/ACOG/WHO vs. Ethiopian STG. Output a cited discrepancy matrix covering first-line drugs, dosing/renal adjustments, rescue procedures, and 3rd/4th-order exam traps. Follow with structured JSON/CSV conversion."
- **Batch Anki Row Contract:** `id|category|prompt|options|answer|synapsesLink`
- **5-Column Table Contract:** `Condition/Drug | Primary Mechanism | Clinical Presentation | Gold-Standard Diagnosis | First-Line Treatment`
