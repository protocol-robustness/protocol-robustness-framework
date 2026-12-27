# Suites

Suite directories define scenario collections with lifecycle scripts
(run, verify, clean, report) and pinned expected outputs.

| Suite | Status | Protocols | Scenarios | Notes |
|---|---|---|---|---|
| `prf-reference-v1` | **Canonical** | yield | 4 | Protocol-neutral replacement for the Sew-owned `reference-validation-v1`; Makefile-integrated |
| `yield-reference-v1` | **Canonical** | yield | 13 | Makefile-integrated |
| `liquid-lending-v1` | **Canonical** | yield | 7 | Recent; fully operational |

Protocol-specific external suites are maintained and invoked by their owning
extension repositories; they are not part of this repository's suite inventory.
