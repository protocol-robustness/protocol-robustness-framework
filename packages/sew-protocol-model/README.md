# Sew protocol model test fixtures

The runtime sources live in the pinned Sew-owned package. This directory keeps
PRF-side tests for that package; it is not a runtime package or dependency
manifest.

From the PRF repository root, run `bash scripts/test_extension_packages.sh`.
That script resolves the pinned package checkout from the root test classpath
and runs its full in-tree test suite with its declared test aliases.
