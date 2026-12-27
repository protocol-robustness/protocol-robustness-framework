# Suites

Suite directories define scenario collections with lifecycle scripts
(run, verify, clean, report) and pinned expected outputs.

| Suite | Status | Protocols | Scenarios | Notes |
|---|---|---|---|---|
| `reference-validation-v1` | **Canonical** | prf-core | 7 | Flagship suite; Makefile-integrated |
| `yield-reference-v1` | **Canonical** | yield | 13 | Makefile-integrated |
| `liquid-lending-v1` | **Canonical** | yield | 7 | Recent; fully operational |

Protocol-specific external suites are maintained and invoked by their owning
extension repositories; they are not part of this repository's suite inventory.
