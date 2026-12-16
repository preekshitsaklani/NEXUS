# NEXUS

A local-first personal AI assistant for Android, being rebuilt from scratch as a native Kotlin app.

> **Status: pre-alpha. Nothing works yet.** This branch (`newer_changes`) is the rebuild.
> The earlier prototype lives on `main` (commit `9cf7dd4`) and is not reused as code.

## What it is meant to become

- Chat with a language model that runs on the phone, offline.
- A private long-term memory with source attribution: share anything to NEXUS, ask about it
  later, and get answers that cite what you saved.
- User-authorised tools (reminders, calendar, capture, meeting notes, and more), each gated
  by an explicit confirmation.
- Local by default. Any feature that touches the network is switched on individually by the
  user and every request is written to a ledger the user can read. A fresh install makes zero
  network requests.

## Where the build is

| Phase | What | State |
|---|---|---|
| 0. Ground truth | N-00 device speed test (`spike-litertlm/`), N-01 scaffold and CI | In progress |
| 1. Private chat | Encrypted database, inference engines, model manager, chat | Not started |
| 2. Agent and automation | Resource governor, tools, reminders | Not started |
| 3. Memory and knowledge | Hybrid search, Share-to-NEXUS, citations | Not started |
| 4. Voice, vision, capture | Speech, images, fast capture, meetings | Not started |
| 5. Life modules | Calendar, email, bucket list, health, focus | Not started |
| 6. Hardening | Fuzzing, soak tests, accessibility, release | Not started |

Every number in this repository that describes speed, memory, heat or battery must come from a
measurement on a real device, with the raw data committed next to it. Until a measurement
exists, a figure is labelled a target, not a result.

## Working agreements

- One pull request per batch, opened as a draft into `newer_changes`.
- Nothing is merged to `main` until the owner decides to.
- No secrets, model weights or signing keys are ever committed.
