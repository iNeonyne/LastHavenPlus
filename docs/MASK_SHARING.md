# Addon mask buffer sharing

Each intercepted pthread worker needs the compact block-index mask at boot.
The page builds one mask per addon-bundle revision and caches it
(`maskBootstrapCache` in `worker-overlay.js`).

## Buffer strategy

- When the page runtime exposes `SharedArrayBuffer`, the cached mask is built
  into a single `SharedArrayBuffer` and **the same buffer** is posted to every
  intercepted worker. It is never placed in a `postMessage` transfer list
  (transferring a shared buffer throws), and the parent never writes to it
  after publishing, so workers observe an immutable snapshot with no shared
  mutable state.
- Without `SharedArrayBuffer` (no cross-origin isolation), the page falls back
  to the previous behavior: one `ArrayBuffer` copy per worker, transferred so
  each worker owns its buffer exclusively.
- Worker-side validation accepts both buffer kinds with identical checks
  (size bound, 16-byte alignment, span and folder-index validation). Index
  parsing, masking semantics, origin checks and XPI worker compatibility are
  unchanged.

## Measured vs theoretical sizes

`core.maskBootstrapStats()` reports the live numbers for diagnostics:

| field | meaning |
| --- | --- |
| `maskBytes` | size of the mask for the current bundle (16 bytes per index row: 2 spans × 4 uint32) |
| `maxMaskBytes` | theoretical per-mask cap: 32,768 records × 2 × 16 = 1 MiB |
| `bootsServed` | workers booted with the current bundle's mask |
| `fallbackCopies` | per-worker copies made in fallback mode |
| `aggregateMaskBytesAllocated` | shared mode: `maskBytes` once; fallback mode: `maskBytes × (fallbackCopies + 1)` |

Measured (synthetic test fixture, `scripts/test-addon-worker-overlay.mjs`):
an 8-folder index produces a 256-byte mask; 16 booted workers allocate
**256 bytes total** with sharing vs **4,352 bytes** in fallback mode.

Theoretical maximum: at the 1 MiB mask cap and the 512-worker cap, the
previous copy-per-worker scheme could reach **512 MiB** of mask buffers;
the shared path caps that at **1 MiB**, and the fallback path remains
bounded by `maskBytes × (workers + 1)` ≤ 512 MiB + 1 MiB. These are bounds,
not measured gameplay usage; no in-game memory numbers are claimed.

The stats surface is counts and sizes only (no payloads) and is intended to
be consumed by the Settings worker diagnostics (issue #293).
