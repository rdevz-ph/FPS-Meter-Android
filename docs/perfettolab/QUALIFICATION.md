# Device evidence and future qualification

These are representative results from separately identified historical candidates. The current handoff does not add a physical test.

| Environment | Observed | Unconfirmed or out of scope |
|---|---|---|
| Samsung Galaxy A15 4G | Modern exact-session capture and retention on earlier candidates, including a five-second Diagnostic V2 smoke run. The historical Coverage candidate produced 141 scheduler, 48 presentation and 51 blocking exact projected rows over frozen inputs. | Sustained modern regression against the final integration, full retained receipt and report-export verification, and whole-trace completeness. |
| Huawei Nova Y63 | Restricted-visibility legacy representative, Android 12. B2 natural and scripted release were observed with the owner/observer contrast. Five-second retained Light and Diagnostic V2 succeeded on earlier builds. Same-boot retirement and re-entry with scripted cancellation were observed. One short Diagnostic trace was retained and analyzed with matching identity and a partial report. Platform candidate matched the same three frozen reference projections. | Live VMStat Contract eligibility, 30/60-second legacy capture, production acceptance, complete attribution, actual manual cancellation, prior-artifact byte verification and active-recording app death. |
| Huawei pre-binding recovery | Earlier debug candidate showed process recreation on the same boot, refusal while fenced and later-boot readmission. Qualification history survived. | Release/recovery after active perfetto ownership is a separate experiment. |
| Honor X6b | Archived capability and VMStat observations helped reproduce and replay a parser layout. | No managed-recording, release or production compatibility inferred from archive replay. |
| Redmi observations | Supplementary source/context and hardware research. | No candidate-specific recording, resource or parity qualification. |

The three Android reference comparisons total 240 exact rows for selected projections. They establish numerical agreement at those boundaries. A partial report, empty target rows or a parser warning can coexist with a correctly written trace. The retained five-second results precede VMStat Contract and do not prove sustained live operation.

## Qualification sequence for a future integrated candidate

1. Record the installed APK identity, native ABI support, runtime/route grant, profile and current recovery status. Preserve prior valid artifacts. Start with read-only inspection of the recorder service and resource strategy in the actual privilege context. On denial, malformed telemetry, stale observation, unsupported methods, unclear identity or unresolved ownership, stop.
2. On a qualified legacy peer in a quiet environment, exercise a 30-second Diagnostic capture before attempting 60 seconds. Save actual elapsed time, source startup/release observations, size and receipt. Require matching same-boot profile and resource strategy plus output margin for the conditional longer run. An attempt returning unknown release stays fenced even if bytes were written.
3. On appropriate approved debug controls, verify manual cancellation and confirm the prior recording receipt and bytes still match. A resource stop or cancel must complete the applicable terminal and release contract. Compare an ordinary modern sustained run if a shared resource or recorder path changed.
4. After normal release is established, test the explicit active-interruption control on appropriate dedicated test hardware. Require proof of phase before exit, same-boot refusal, no overwritten prior artifact, then verified later-boot recovery. A pre-binding process recreation result is insufficient for this gate.
5. On an eligible worker, analyze the retained trace and verify matching digest, report attempt, partial evidence and metadata, then reopen and export. Record retention, health, attribution, report provenance and analytical completeness as separate outcomes.

Use only a device, workload and data you are authorized to inspect. Avoid uncontrolled privileged debugging, real memory exhaustion and sharing raw traces. Stop on ambiguous release, changed peer, contradictory receipt, stale observation or incomplete bounds. Never clear a recovery journal manually, force a disputed session, stop unrelated Perfetto sessions or retry through a different route after unresolved dispatch.
