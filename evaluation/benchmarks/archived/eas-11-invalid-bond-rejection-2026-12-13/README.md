# EAS-11 invalid-bond event rejection control

This archive retains an ordinary bin/prf run-scenario execution of the conformance fixture evaluation/conformance/fixtures/eas-11-invalid-negative-bond.edn. The command completed and sealed a package with scenario outcome pass. Its single transition was rejected because a negative bond amount is invalid, and the persisted event evidence records the error and unchanged world.

This is a retained rejected-event control, not a semantic-failure package. The package verdict is pass because the simulation safely rejected the invalid transition; it must not be presented as a failing research outcome.

Run ID: run-20261213T165730Z-06fbf178-424

Bundle semantic root: d05eaf9e3a38ea456bca120f82036be9f6fa2d430d6991931d99f420065979de

Run package index SHA-256: 1e7f4867b4505c09c4697b80d6f1338de76c2146855f1593e0b8b10065664872

Rejected transition evidence SHA-256: 844168372dc69bf9d5c4d2badff017fcdafbb1138c4de45eca31a2af7eb6a47b

Archive SHA-256: 8ae93b343d17efda706d06a0bfa227abe9510794d4e171152af3ee251fb87b91

Extract under /tmp so the run directory is /tmp/eas11-invalid-bond-rejection-final-2026-12-13. The evidence is local synthetic and unsigned; it does not establish operator identity, runtime isolation, or qualification.
