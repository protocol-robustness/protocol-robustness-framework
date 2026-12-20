#!/usr/bin/env python3
"""Report dead relative Markdown links in current (non-archived) documentation.

Usage: python3 -I scripts/check_doc_links.py [--strict]

Scans every tracked-style Markdown file outside docs/archive/ and archived
benchmark/evidence trees, resolves each relative link target against the
containing file, and reports targets that do not exist. External URLs,
in-page anchors and mailto links are ignored. Exit status is 1 when any
dead link is found in the scanned set, so it can gate CI.
"""
import os
import re
import sys

ROOT = os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))
SKIP_DIRS = {".git", ".jj", "node_modules", "target", ".pytest_cache", ".profile-view",
             ".kilo", "out", "cache"}
# Historical trees whose links are intentionally not maintained.
SKIP_PREFIXES = ("docs/archive/", "evaluation/benchmarks/archived/", "evidence/",
                 "examples/", "etc/deployments/", "CHANGELOG.md")
# Dead targets already recorded in docs/research/DOCUMENTATION_GAP_REGISTER.md.
# Keep in step with that register; a fixed link must be removed from here.
KNOWN_GAPS = {
    ("docs/architecture/RESERVATION_GAP_AUDIT.md", "/home/user/Code/prf-evm/src/applications/shortfall/SourceBoundProRataControllerV2.sol:85"),
    ("docs/architecture/RESERVATION_GAP_AUDIT.md", "/home/user/Code/prf-evm/src/applications/shortfall/SourceBoundProRataRatificationControllerV2.sol:93"),
    ("docs/architecture/RESERVATION_GAP_AUDIT.md", "/home/user/Code/prf-evm/src/applications/shortfall/OnchainShortfallReserveV2.sol:372"),
    ("docs/architecture/RESERVATION_GAP_AUDIT.md", "/home/user/Code/prf-evm/src/applications/shortfall/OnchainShortfallReserveV2.sol:140"),
    ("docs/architecture/RESERVATION_GAP_AUDIT.md", "/home/user/Code/prf-evm/src/applications/shortfall/OnchainShortfallReserveV1.sol:295"),
    ("docs/architecture/RESERVATION_GAP_AUDIT.md", "/home/user/Code/prf-evm/src/applications/pro-rata/ProductionProRataAllocatorV2.sol:75"),
    ("docs/architecture/RESERVATION_GAP_AUDIT.md", "/home/user/Code/prf-evm/src/applications/pro-rata/ProductionProRataAllocatorV2.sol:134"),
    ("docs/architecture/RESERVATION_GAP_AUDIT.md", "/tmp/prf-reservation-audit-2bjfgnhr/build-root/test/ReservationGapAudit.t.sol"),
    ("docs/architecture/RESERVATION_GAP_AUDIT.md", "/tmp/prf-reservation-audit-2bjfgnhr/build-root/source-hashes.json"),
    ("docs/architecture/RESERVATION_GAP_AUDIT.md", "/tmp/prf-reservation-gap-audit-20261006.log"),
    ("docs/architecture/SEW_PROTOCOL_MODEL_CROSSWALK.md", "../../../sew-protocol/contracts/core/BaseEscrow.sol"),
    ("docs/architecture/SEW_PROTOCOL_MODEL_CROSSWALK.md", "../../../sew-protocol/contracts/core/EscrowYield.sol"),
    ("docs/evidence/detailed/F10-cascade-escalation.md", "../../../results/evidence/f10-run.json"),
    ("docs/evidence/detailed/F3-governance-sandwich.md", "../../../results/evidence/f3-run.json"),
    ("docs/evidence/detailed/F7-profit-threshold-strike.md", "../../../results/evidence/f7-run.json"),
    ("evaluation/benchmarks/packs/sew/REVERSAL_SLASHING_REVIEW.md", "../../../src/resolver_sim/scenario/suites.clj"),
    ("evaluation/benchmarks/packs/sew/REVERSAL_SLASHING_REVIEW.md", "../../../protocols_src/resolver_sim/protocols/sew/resolution.clj"),
    ("evaluation/benchmarks/packs/sew/REVERSAL_SLASHING_REVIEW.md", "../../../src/resolver_sim/benchmark/claims.clj"),
    ("framework/test/integration/cartesi/README_CARTESI.md", "../README.md"),
    ("framework/test/integration/cartesi/README_CARTESI.md", "REPO_ORGANIZATION_PLAN.md"),
}
LINK = re.compile(r"\]\((?!https?:|mailto:|#)([^)\s#]+)(?:#[^)\s]*)?\)")


def markdown_files():
    for d, ds, fs in os.walk(ROOT):
        ds[:] = [x for x in ds if x not in SKIP_DIRS]
        for f in fs:
            if not f.endswith(".md"):
                continue
            rel = os.path.relpath(os.path.join(d, f), ROOT)
            if rel.startswith(SKIP_PREFIXES):
                continue
            yield rel


def main():
    dead = []
    for rel in sorted(markdown_files()):
        base = os.path.dirname(os.path.join(ROOT, rel))
        with open(os.path.join(ROOT, rel), encoding="utf8", errors="replace") as fh:
            text = fh.read()
        for target in LINK.findall(text):
            if os.path.exists(os.path.normpath(os.path.join(base, target))):
                continue
            if (rel, target) in KNOWN_GAPS:
                continue
            dead.append((rel, target))
    matched = {(r, t) for r, t in KNOWN_GAPS}
    print(f"{len(matched)} known gap(s) recorded in DOCUMENTATION_GAP_REGISTER.md (not failing)")
    for rel, target in dead:
        print(f"{rel}: dead link -> {target}")
    print(f"{len(dead)} dead link(s) outside the known-gap register")
    return 1 if dead else 0


if __name__ == "__main__":
    sys.exit(main())
