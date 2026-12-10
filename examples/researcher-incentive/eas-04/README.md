# EAS-04 forensic and accounting fixture

`investigator-input.edn` pins the existing partial-fill accounting-review V2
bundle and contains the evidence visible to reconstruction. It reuses the
retained gross 80 / available 70 / restricted 10 source and the existing
35/21/14 accepted allocation. Candidate B (40/24/16) is marked as a generated
proposal; it conserves the gross total but spends the restricted 10 and is not
an observed settlement. The source review already verifies it with the
independent exact pro-rata verifier and rejects its policy classification.

`oracle-control.edn` is a separate simulator-only expected-result file. The
investigator path must run from `investigator-input.edn` and pinned evidence
alone; it must not read this file. The expected labels exist to confirm fixture
behavior, not to authorize a real disposition.

The fixture carries starting, validation, progression, recovery-starting and
recovery-closing phases. It keeps economic reserve state distinct from research
custody, reward obligations/payments and external utility. Unknown research
amounts stay explicitly unknown rather than being inferred from protocol
capital. Its recovery branch reuses the retained stale-assurance recovery case:
the separate one-unit hold remains after claims close, and failed terminal
finalization preserves the captured state digest and that obligation.

Withdrawal coverage reuses the existing Sew `withdrawals` and
`withdrawal-adversarial` suites plus the Withdrawal Simulation V1 contract's
WD-01–15 matrix. The retained positive source supports the fixed-entitlement
profile. Rolling recovery remains a separate, explicitly selected profile; this
fixture does not silently carry fixed entitlements into it. WD-15 composition
with EAS-001, challenge outcomes and ratification is completed by the later
withdrawal/composition tasks.

The forensic source remains under
`examples/partial-fill/accounting-review/evidence-v2`. Its trust pins and source
files are not rewritten. The existing accounting review tests cover retained
manifest pins, candidate A/B, purpose-separated allocation and realized
settlement, evidence substitution, missing settlement fields, and
cross-history binding. Deterministic in-memory variants belong in those tests
and do not alter the retained source evidence.

Focused fixture assertions are in
`framework/test/resolver_sim/research/eas04_forensic_fixture_test.clj`; the
underlying signed accounting and pin checks remain in
`framework/test/resolver_sim/accounting/partial_fill_review_test.clj`. Together
they cover independent 35/21/14 reconstruction, gross conservation for both
candidates, restricted-capital rejection, missing/unreadable evidence,
source-manifest immutability, and non-resetting recovery. They do not turn the
local Foundry evidence into external or production qualification.
