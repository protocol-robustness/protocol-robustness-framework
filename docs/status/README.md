# Capability status inventories

The JSON file named `<domain>.json` is the current machine-checkable capability
status record for that domain. Each domain has one file; the validator rejects
duplicate domain declarations and filenames that do not match their declared
domain.

Use the inventory for current implementation status. Historical assessments,
research logs, test checklists, shipping proposals, and architecture documents
may preserve useful context or evidence, but they are not competing current
status records. When a current capability claim needs more detail, add evidence
and limits to the domain inventory and link to it from the related document.

Validate all inventories with:

```sh
python3 scripts/check_capability_status.py
```

Each inventory uses schema version 1, a unique domain identifier, and a
non-empty `capabilities` array. Every capability has a unique `id`, one of
`implemented`, `partial`, `missing`, `proposed`, or `out_of_scope` as its
`status`, and evidence references containing a repository path and exactly one
marker: `contains` proves a required source string is present, while
`not_contains` proves an implementation symbol is absent from the referenced
source file. Use absence checks for bounded implementation claims, not as proof
that no equivalent implementation exists elsewhere. Keep summaries and limits
concise; they explain what the status means and where its boundaries are.
