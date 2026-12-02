# Synthetic history scale diagnostic — 2026-11-03

This is an opt-in Android instrumentation fixture, not a release gate. It creates a separate database with synthetic notification records at 10,000, 50,000 and 100,000 rows. It measures the first 40 items for Now and All and search predicates matching common, sparse (one in 1,000) and no titles. Each case warms up once and reports three individual wall-clock samples. The process PSS reported with each case is a point-in-time total for the test process, not peak memory or memory attributable to a particular operation.

Environment: API 34 `audit34` Android emulator, debug build, shared Windows host. The host had substantial and variable memory pressure, so these observations are exploratory, not representative device numbers. They exclude UI rendering, cold startup, capture throughput, battery and release-build behavior. Three samples cannot establish a p95. A physical baseline device, controlled environment, larger samples, peak memory and battery measurements are still required by the release plan.

Run after building and installing the debug and instrumentation APKs:

```sh
adb shell am instrument -w -r -e notiflowScale true -e class com.premraj.notiflow.data.HistoryScaleInstrumentedTest com.premraj.notiflow.test/androidx.test.runner.AndroidJUnitRunner
```

The test is skipped without `-e notiflowScale true`. Raw status lines contain the individual timings and PSS observations. An interrupted initial 10,000-row run of the original implementation showed variable sparse samples of 11707.0, 5601.1 and 5861.4 ms and no-match samples of 1366.2, 1074.1 and 1033.6 ms, under severe host memory pressure; do not treat these as controlled comparisons.

A single-cursor experiment was tested and then reverted because its effect on common search and overall performance was not established. Its complete raw output is in `HISTORY_SCALE_CURSOR_EXPERIMENT_2026_11_03.txt` and does not describe the current implementation. All 23 store instrumentation tests passed against that experiment, including sparse search with tied timestamps and structured constraints; this does not prove the experimental approach is faster. The original batched implementation was retained at that point; the later index-bound change is documented below.

## Baseline results: existing batched search

The completed raw run is in `HISTORY_SCALE_BASELINE_2026_11_03.txt`. Values below are ranges of the three warm samples, in milliseconds; ranges are descriptive and are not percentiles.

| Rows | Now first page | All first page | Common search | Sparse search | No-match search |
| ---: | ---: | ---: | ---: | ---: | ---: |
| 10,000 | 70.4–338.9 | 88.1–281.7 | 121.8–580.3 | 1,657.1–6,285.7 | 741.0–1,154.5 |
| 50,000 | 56.5–98.9 | 26.4–36.8 | 6.7–10.9 | 2,848.9–3,501.3 | 3,937.3–4,578.1 |
| 100,000 | 62.1–66.5 | 44.5–111.9 | 15.3–18.2 | 4,824.7–5,669.5 | 9,599.5–11,363.1 |

The test passed its expected result-count assertions. Initial 10,000-row timings are particularly unstable, likely affected by emulator startup; the source of variation was not isolated. At 50,000 and 100,000 rows common searches were much faster than sparse or no-match scans. The raw PSS values ranged roughly 162–168 MiB in this run, but are whole-process snapshots and do not establish peak memory. The results justify investigating long scans and comparing any change against the common case, while preserving correctness for tied timestamps, filters, pagination and cancellation. They do not determine whether the plan’s physical-device 50,000-row p95 target is met.



## Index-bound search continuation

The batched search continuation now adds an equivalent upper bound on `posted_at`, allowing an indexed range seek without changing timestamp/ID ordering, batch size or predicate semantics. A new instrumentation test covers 600 rows with large timestamp ties, sparse matches across multiple batches and paginated results. All 24 store instrumentation tests passed after the change.

On the same API 34 emulator fixture, the following are ranges of three warm samples. Raw measurements and the completed test result are in `HISTORY_SCALE_BOUNDED_SEEK_2026_11_03.txt`.

| Rows | Now first page | All first page | Common search | Sparse search | No-match search |
| ---: | ---: | ---: | ---: | ---: | ---: |
| 10,000 | 26.1–78.5 | 24.4–39.7 | 126.3–203.1 | 710.8–1,318.6 | 465.7–503.2 |
| 50,000 | 37.3–54.5 | 21.0–26.8 | 5.6–7.8 | 1,317.2–1,403.7 | 1,351.6–1,621.9 |
| 100,000 | 51.0–54.7 | 45.1–53.0 | 13.0–20.6 | 1,106.5–1,401.2 | 2,775.2–3,568.8 |

The long-scan samples are lower than the preceding baseline and common searches remain fast in these runs, but the separate, noisy emulator sessions do not support a precise speedup estimate. Sparse and absent searches still take more than one second at 50,000 rows in this diagnostic. Further optimization and controlled physical-device p95, peak memory and battery testing remain open; the release performance gate has not been established.

## Adaptive-batch experiment (reverted)

A follow-up experiment scanned the first 128 rows and then used cursor-backed batches of 1,024 rows. The full 24-test store suite and the synthetic scale fixture passed against that experiment, including a 1,600-row test with large timestamp ties and sparse matches. The experiment did not establish a meaningful speed improvement over the index-bound 128-row implementation, so the production traversal was restored. `HISTORY_SCALE_ADAPTIVE_BATCH_2026_11_03.txt` preserves the experimental raw results; it does not describe the current production code.

At 50,000 rows, the experimental three-sample ranges were 4.9–7.7 ms common, 1,175.3–1,640.2 ms sparse and 1,491.5–2,210.7 ms no-match. At 100,000, the ranges were 3.8–6.9 ms, 1,184.3–1,702.4 ms and 2,537.5–3,353.8 ms respectively. These overlap the prior long-scan ranges in a noisy emulator and do not prove an improvement. The broader tie/batch regression remains in the test suite. Search still needs further investigation; physical-device p95, peak memory and battery checks remain outstanding.

After restoring the index-bound implementation, both debug APKs rebuilt successfully and the expanded 1,600-row tied-timestamp regression passed again on the API 34 emulator.

## Text filtering before object construction — 2026-11-05

Search now checks mandatory text tokens against the same Kotlin-lowercased
fields before constructing a full notification object. The scan still advances
in bounded 128-row batches and checks cancellation per row. This preserves
Unicode matching rather than relying on SQLite's ASCII-only case folding.
The API 34 emulator passed all 25 store instrumentation tests, including a new
comparison of filtered and unfiltered results for Unicode, category labels,
missing text and pages with tied timestamps.

The [raw 50,000-row run](HISTORY_SCALE_TEXT_2026_11_05.txt) compares the same
text predicate with and without the early filter in one emulator session. Each
range contains three warm samples, in milliseconds:

| Search | Without early filter | With early filter |
| --- | ---: | ---: |
| Common | 11.9–17.9 | 9.6–13.6 |
| Sparse | 2,299.9–3,092.8 | 1,634.1–2,101.9 |
| No match | 2,327.6–2,580.5 | 1,945.5–2,450.2 |

The sparse samples were lower in this run; the no-match ranges overlap and the
small sample does not establish a general speedup or p95. These are debug
emulator results on a shared host, not physical-device, release-build, memory
peak or battery evidence. Search still exceeds the proposed 500 ms p95 goal
in these scenarios, so the performance gate remains open.
