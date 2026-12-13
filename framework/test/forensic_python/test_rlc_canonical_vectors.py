"""Independent Python conformance checks for RLC canonical root vectors.

This intentionally does not call or launch the Clojure implementation. The
small encoder below implements only the canonical v1 value types used here.
"""
from __future__ import annotations

import hashlib
import json
import base64
import re
from datetime import datetime, timezone
from dataclasses import dataclass
from pathlib import Path

from jsonschema import Draft202012Validator, ValidationError
from nacl.signing import SigningKey, VerifyKey
import pytest


@dataclass(frozen=True)
class Keyword:
    name: str


def _varuint(value: int) -> bytes:
    out = bytearray()
    while value >= 0x80:
        out.append((value & 0x7F) | 0x80)
        value >>= 7
    out.append(value)
    return bytes(out)


def canonical(value) -> bytes:
    if value is None:
        return b"\x00"
    if value is False:
        return b"\x01"
    if value is True:
        return b"\x02"
    if isinstance(value, int):
        zigzag = 2 * value if value >= 0 else -2 * value - 1
        return b"\x10" + _varuint(zigzag)
    if isinstance(value, str):
        raw = value.encode("utf-8")
        return b"\x20" + _varuint(len(raw)) + raw
    if isinstance(value, Keyword):
        raw = value.name.encode("utf-8")
        return b"\x22" + _varuint(len(raw)) + raw
    if isinstance(value, (list, tuple)):
        return b"\x30" + _varuint(len(value)) + b"".join(canonical(v) for v in value)
    if isinstance(value, dict):
        pairs = sorted(((canonical(k), v) for k, v in value.items()), key=lambda p: p[0])
        if any(not isinstance(k, (str, Keyword)) for k in value):
            raise TypeError("canonical map keys must be strings or keywords")
        return b"\x31" + _varuint(len(pairs)) + b"".join(k + canonical(v) for k, v in pairs)
    raise TypeError(f"unsupported canonical type: {type(value).__name__}")


def domain_hash(domain: str, value) -> str:
    return "sha256:" + hashlib.sha256(domain.encode("utf-8") + canonical(value)).hexdigest()


def root(label) -> str:
    return domain_hash("RLC_TEST", {Keyword("label"): label})


def domain_root(domain: str, value) -> str:
    return domain_hash(domain, value)


def stable_group_key(value):
    """Group malformed EDN-like values without letting them crash closure replay."""
    try:
        return ("canonical", canonical(value))
    except Exception:
        return ("unencodable", type(value).__qualname__, repr(value))


def independently_validate_method_artifact(artifact, evidence, verifier, trusted_verifier_root, result):
    """Independent method-artifact integrity and binding check, not method execution."""
    fields = {
        Keyword("schema/version"), Keyword("method/target-root"),
        Keyword("method/policy-root"), Keyword("method/method-root"),
        Keyword("method/implementation-root"), Keyword("method/fixtures-root"),
        Keyword("method/evidence-root"), Keyword("method/expected-result-root"),
        Keyword("method/observed-result-root"), Keyword("method/verifier-root"),
        Keyword("method/verification-class"), Keyword("method/status"),
        Keyword("method/limitations"), Keyword("method/root"),
    }
    if set(artifact) != fields:
        return False
    if artifact[Keyword("schema/version")] != "prf/research-method-verification.v1":
        return False
    artifact_body = {key: value for key, value in artifact.items()
                     if key != Keyword("method/root")}
    if artifact[Keyword("method/root")] != domain_hash(
        "PRF_RESEARCH_METHOD_VERIFICATION_V1", artifact_body
    ):
        return False
    evidence_root = domain_hash("PRF_RESEARCH_METHOD_EVIDENCE_V1", evidence)
    if artifact[Keyword("method/evidence-root")] != evidence_root:
        return False
    verifier_root = artifact[Keyword("method/verifier-root")]
    if verifier_root != trusted_verifier_root:
        return False
    bindings = {
        "verifier-root": verifier_root,
        "method-root": artifact[Keyword("method/method-root")],
        "implementation-root": artifact[Keyword("method/implementation-root")],
        "fixtures-root": artifact[Keyword("method/fixtures-root")],
        "verification-class": artifact[Keyword("method/verification-class")],
    }
    if any(verifier.get(key) != value for key, value in bindings.items()):
        return False
    if artifact[Keyword("method/verification-class")] != Keyword("independent-reimplementation"):
        return False
    result_root = domain_hash("PRF_RESEARCH_METHOD_RESULT_V1", result)
    return (
        artifact[Keyword("method/status")] == Keyword("verified")
        and artifact[Keyword("method/expected-result-root")] == result_root
        and artifact[Keyword("method/observed-result-root")] == result_root
    )


def independently_verify_method_artifact(
    artifact, evidence, trusted_verifier_root, verifier_registry
):
    """Replay the pinned independent method callback and verify its artifact."""
    if not isinstance(artifact, dict):
        return {"valid": False, "status": Keyword("not-comparable"),
                "errors": ["invalid-artifact"]}
    fields = {
        Keyword("schema/version"), Keyword("method/target-root"),
        Keyword("method/policy-root"), Keyword("method/method-root"),
        Keyword("method/implementation-root"), Keyword("method/fixtures-root"),
        Keyword("method/evidence-root"), Keyword("method/expected-result-root"),
        Keyword("method/observed-result-root"), Keyword("method/verifier-root"),
        Keyword("method/verification-class"), Keyword("method/status"),
        Keyword("method/limitations"), Keyword("method/root"),
    }
    valid_root = lambda value: isinstance(value, str) and re.fullmatch(
        r"sha256:[0-9a-f]{64}", value
    )
    shape_errors = []
    if set(artifact) != fields:
        shape_errors.append("invalid-fields")
    if artifact.get(Keyword("schema/version")) != "prf/research-method-verification.v1":
        shape_errors.append("unsupported-schema")
    root_fields = (
        "method/target-root", "method/policy-root", "method/method-root",
        "method/implementation-root", "method/fixtures-root", "method/evidence-root",
        "method/verifier-root", "method/root",
    )
    if any(not valid_root(artifact.get(Keyword(field))) for field in root_fields):
        shape_errors.append("invalid-root")
    if artifact.get(Keyword("method/verification-class")) not in {
        Keyword("independent-reimplementation"), Keyword("same-implementation-replay")
    }:
        shape_errors.append("invalid-verification-class")
    if artifact.get(Keyword("method/status")) not in {
        Keyword("verified"), Keyword("failed"), Keyword("not-comparable")
    }:
        shape_errors.append("invalid-status")
    if (artifact.get(Keyword("method/status")) == Keyword("verified")
            and (artifact.get(Keyword("method/verification-class"))
                 != Keyword("independent-reimplementation")
                 or not valid_root(artifact.get(Keyword("method/expected-result-root")))
                 or artifact.get(Keyword("method/expected-result-root"))
                 != artifact.get(Keyword("method/observed-result-root")))):
        shape_errors.append("verified-independent-result-required")
    if not (isinstance(artifact.get(Keyword("method/limitations")), list)
            and all(isinstance(value, str)
                    for value in artifact.get(Keyword("method/limitations"), []))):
        shape_errors.append("invalid-limitations")
    body = {key: value for key, value in artifact.items()
            if key != Keyword("method/root")}
    artifact_root = domain_hash("PRF_RESEARCH_METHOD_VERIFICATION_V1", body)
    if artifact.get(Keyword("method/root")) != artifact_root:
        shape_errors.append("root-mismatch")
    if shape_errors:
        return {"valid": False, "status": Keyword("not-comparable"),
                "artifact/root": artifact.get(Keyword("method/root")),
                "errors": shape_errors}
    verifier_root = artifact.get(Keyword("method/verifier-root"))
    verifier = verifier_registry.get(verifier_root) if isinstance(verifier_registry, dict) else None
    try:
        evidence_root = domain_hash("PRF_RESEARCH_METHOD_EVIDENCE_V1", evidence)
    except Exception:
        return {"valid": False, "status": Keyword("not-comparable"),
                "artifact/root": artifact_root,
                "errors": ["malformed-method-replay-input"]}
    binding_valid = (
        verifier_root == trusted_verifier_root
        and artifact.get(Keyword("method/evidence-root")) == evidence_root
        and isinstance(verifier, dict)
        and verifier.get("verifier-root") == verifier_root
        and verifier.get("method-root") == artifact.get(Keyword("method/method-root"))
        and verifier.get("implementation-root")
            == artifact.get(Keyword("method/implementation-root"))
        and verifier.get("fixtures-root") == artifact.get(Keyword("method/fixtures-root"))
        and verifier.get("verification-class")
            == artifact.get(Keyword("method/verification-class"))
        and callable(verifier.get("verify"))
        and evidence is not None
    )
    result = None
    result_root = None
    if binding_valid:
        try:
            result = verifier["verify"](evidence)
            result_root = domain_hash("PRF_RESEARCH_METHOD_RESULT_V1", result)
        except Exception:
            return {"valid": False, "status": Keyword("not-comparable"),
                    "artifact/root": artifact_root,
                    "errors": ["malformed-method-replay-input"]}
    independent = artifact.get(Keyword("method/verification-class")) == \
        Keyword("independent-reimplementation")
    status = (Keyword("not-comparable") if not binding_valid or not independent else
              Keyword("failed") if result is None else
              Keyword("verified") if result_root ==
              artifact.get(Keyword("method/expected-result-root")) else Keyword("failed"))
    errors = []
    if not binding_valid:
        errors.append("evidence-or-verifier-binding-invalid")
    if binding_valid and not independent:
        errors.append("independent-method-verification-required")
    if binding_valid and result_root != artifact.get(Keyword("method/observed-result-root")):
        errors.append("observed-result-root-mismatch")
    if binding_valid and status != artifact.get(Keyword("method/status")):
        errors.append("persisted-status-mismatch")
    return {"valid": binding_valid and independent and status == Keyword("verified")
            and status == artifact.get(Keyword("method/status"))
            and result_root == artifact.get(Keyword("method/expected-result-root"))
            and result_root == artifact.get(Keyword("method/observed-result-root")),
            "status": status, "artifact/root": artifact_root, "errors": errors,
            "replayed-result-root": result_root}


def independently_verify_remediation_artifact(artifact, evidence, verifier_registry):
    """Recompute a remediation result with an explicitly pinned verifier callback."""
    fields = {
        Keyword("schema/version"), Keyword("remediation/outcome-kind"),
        Keyword("remediation/target-root"), Keyword("remediation/challenge-root"),
        Keyword("remediation/disposition-root"), Keyword("remediation/prior-revision-root"),
        Keyword("remediation/successor-revision-root"), Keyword("remediation/method-root"),
        Keyword("remediation/evidence-root"), Keyword("remediation/expected-effect-root"),
        Keyword("remediation/observed-effect-root"), Keyword("remediation/verifier-root"),
        Keyword("remediation/status"), Keyword("remediation/limitations"),
        Keyword("remediation/root"),
    }
    root_pattern = re.compile(r"sha256:[0-9a-f]{64}")
    valid_root = lambda value: isinstance(value, str) and root_pattern.fullmatch(value)
    if not isinstance(artifact, dict):
        return {"valid": False, "status": Keyword("not-comparable"),
                "errors": ["invalid-fields"]}
    shape_errors = []
    if set(artifact) != fields:
        shape_errors.append("invalid-fields")
    if artifact.get(Keyword("schema/version")) != "prf/research-remediation-verification.v1":
        shape_errors.append("unsupported-schema")
    if artifact.get(Keyword("remediation/outcome-kind")) not in {
        Keyword("corrective-change"), Keyword("claim-scope-withdrawal")
    }:
        shape_errors.append("invalid-outcome-kind")
    root_fields = (
        "remediation/target-root", "remediation/challenge-root",
        "remediation/disposition-root", "remediation/prior-revision-root",
        "remediation/successor-revision-root", "remediation/method-root",
        "remediation/evidence-root", "remediation/verifier-root", "remediation/root",
    )
    if not all(valid_root(artifact.get(Keyword(field))) for field in root_fields):
        shape_errors.append("invalid-root")
    if artifact.get(Keyword("remediation/status")) not in {
        Keyword("verified"), Keyword("failed"), Keyword("not-comparable")
    }:
        shape_errors.append("invalid-status")
    if (artifact.get(Keyword("remediation/status")) == Keyword("verified")
            and not all(valid_root(artifact.get(Keyword(field))) for field in (
                "remediation/expected-effect-root", "remediation/observed-effect-root"))):
        shape_errors.append("verified-effect-roots-required")
    if (artifact.get(Keyword("remediation/status")) == Keyword("verified")
            and artifact.get(Keyword("remediation/expected-effect-root"))
                != artifact.get(Keyword("remediation/observed-effect-root"))):
        shape_errors.append("verified-effect-roots-mismatch")
    limitations = artifact.get(Keyword("remediation/limitations"))
    if not (isinstance(limitations, list) and all(isinstance(value, str) for value in limitations)):
        shape_errors.append("invalid-limitations")
    try:
        body = {key: value for key, value in artifact.items()
                if key != Keyword("remediation/root")}
        artifact_root = domain_hash("PRF_RESEARCH_REMEDIATION_VERIFICATION_V1", body)
        if artifact.get(Keyword("remediation/root")) != artifact_root:
            shape_errors.append("root-mismatch")
    except Exception:
        return {"valid": False, "status": Keyword("not-comparable"),
                "errors": ["malformed-remediation-replay-input"]}
    if shape_errors:
        return {"valid": False, "status": Keyword("not-comparable"),
                "artifact/root": artifact_root, "errors": shape_errors}
    try:
        evidence_root = domain_hash("PRF_RESEARCH_REMEDIATION_EVIDENCE_V1", evidence)
    except Exception:
        return {"valid": False, "status": Keyword("not-comparable"),
                "artifact/root": artifact_root,
                "errors": ["malformed-remediation-replay-input"]}
    verifier_root = artifact[Keyword("remediation/verifier-root")]
    verifier = verifier_registry.get(verifier_root) if isinstance(verifier_registry, dict) else None
    binding_valid = (
        evidence is not None
        and artifact[Keyword("remediation/root")] == artifact_root
        and artifact[Keyword("remediation/evidence-root")] == evidence_root
        and isinstance(verifier, dict)
        and verifier.get("verifier-root") == verifier_root
        and verifier.get("method-root") == artifact[Keyword("remediation/method-root")]
        and callable(verifier.get("verify"))
    )
    if not binding_valid:
        return {"valid": False, "status": Keyword("not-comparable"),
                "artifact/root": artifact_root,
                "errors": ["evidence-or-verifier-binding-invalid"]}
    try:
        effect = verifier["verify"](evidence)
    except Exception:
        return {"valid": False, "status": Keyword("not-comparable"),
                "artifact/root": artifact_root,
                "errors": ["malformed-remediation-replay-input"]}
    try:
        effect_root = domain_hash("PRF_RESEARCH_REMEDIATION_EFFECT_V1", effect)
    except Exception:
        return {"valid": False, "status": Keyword("not-comparable"),
                "artifact/root": artifact_root,
                "errors": ["malformed-remediation-replay-input"]}
    kind = artifact[Keyword("remediation/outcome-kind")]
    effect_valid = isinstance(effect, dict) and effect.get(Keyword("effect/kind")) == kind
    if kind == Keyword("claim-scope-withdrawal") and effect_valid:
        withdrawn = effect.get(Keyword("effect/withdrawn-scope-roots"))
        retained = effect.get(Keyword("effect/retained-scope-roots"))
        effect_valid = (
            isinstance(withdrawn, list) and bool(withdrawn)
            and isinstance(retained, list)
            and all(valid_root(value) for value in withdrawn + retained)
            and withdrawn == sorted(set(withdrawn))
            and retained == sorted(set(retained))
            and not (set(withdrawn) & set(retained))
        )
    elif kind != Keyword("corrective-change"):
        effect_valid = False
    status = Keyword("verified") if (
        effect_valid
        and artifact[Keyword("remediation/expected-effect-root")] == effect_root
    ) else Keyword("failed")
    errors = []
    if artifact[Keyword("remediation/observed-effect-root")] != effect_root:
        errors.append("observed-effect-root-mismatch")
    if artifact[Keyword("remediation/status")] != status:
        errors.append("persisted-status-mismatch")
    if status == Keyword("failed"):
        errors.append("independent-remediation-replay-failed")
    return {"valid": status == Keyword("verified")
            and artifact[Keyword("remediation/status")] == Keyword("verified")
            and artifact[Keyword("remediation/observed-effect-root")] == effect_root,
            "status": status,
            "artifact/root": artifact_root,
            "replayed-effect-root": effect_root, "errors": errors}


def _independently_reconstruct_ratification(target, policy, contributions, key_bindings):
    """Rebuild the signed contribution quorum without the Clojure ratifier."""
    root_pattern = re.compile(r"sha256:[0-9a-f]{64}")
    valid_root = lambda value: isinstance(value, str) and root_pattern.fullmatch(value)
    target_fields = {
        Keyword("schema/version"), Keyword("target/domain"),
        Keyword("target/subject-root"), Keyword("target/evidence-root"),
        Keyword("target/round-root"), Keyword("target/policy-root"),
        Keyword("target/schema"), Keyword("target/predecessor-root"),
        Keyword("target/root"),
    }
    policy_fields = {
        Keyword("schema/version"), Keyword("policy/id"),
        Keyword("policy/authority-root"), Keyword("policy/eligible-principals"),
        Keyword("policy/threshold"), Keyword("policy/allow-dissent?"),
        Keyword("policy/challenges-block?"), Keyword("policy/root"),
    }
    if (not isinstance(target, dict) or not isinstance(policy, dict)
            or not isinstance(contributions, list) or not isinstance(key_bindings, dict)
            or set(target) != target_fields or set(policy) != policy_fields):
        return {"valid": False, "error": "invalid-ratification-input-shape"}
    target_body = {key: value for key, value in target.items()
                   if key != Keyword("target/root")}
    target_root = domain_hash("RESEARCH_RATIFICATION_TARGET_V1", target_body)
    round_root = target[Keyword("target/round-root")]
    round_valid = (valid_root(round_root) or (
        isinstance(round_root, str)
        and re.fullmatch(r"review-round:[0-9a-f]{64}", round_root) is not None
    ))
    if (target.get(Keyword("schema/version")) != "prf/research-target.v1"
            or target.get(Keyword("target/root")) != target_root
            or not valid_root(target.get(Keyword("target/subject-root")))
            or not valid_root(target.get(Keyword("target/evidence-root")))
            or not round_valid
            or not valid_root(target.get(Keyword("target/policy-root")))
            or not isinstance(target.get(Keyword("target/domain")), Keyword)
            or not isinstance(target.get(Keyword("target/schema")), str)
            or (target.get(Keyword("target/predecessor-root")) is not None
                and not valid_root(target[Keyword("target/predecessor-root")]))):
        return {"valid": False, "error": "invalid-ratification-target"}
    eligible = policy.get(Keyword("policy/eligible-principals"))
    policy_body = {key: value for key, value in policy.items()
                   if key != Keyword("policy/root")}
    policy_body[Keyword("policy/eligible-principals")] = sorted(
        eligible, key=lambda value: value.name if isinstance(value, Keyword) else str(value)
    ) if isinstance(eligible, list) else eligible
    policy_root = domain_hash("RESEARCH_RATIFICATION_POLICY_V1", policy_body)
    threshold = policy.get(Keyword("policy/threshold"))
    if (policy.get(Keyword("schema/version")) != "prf/research-ratification-policy.v1"
            or policy.get(Keyword("policy/root")) != policy_root
            or not valid_root(policy.get(Keyword("policy/authority-root")))
            or not isinstance(eligible, list) or not eligible
            or len(eligible) != len(set(eligible))
            or not isinstance(threshold, int) or isinstance(threshold, bool)
            or threshold < 1 or threshold > len(eligible)
            or not isinstance(policy.get(Keyword("policy/allow-dissent?")), bool)
            or not isinstance(policy.get(Keyword("policy/challenges-block?")), bool)
            or target[Keyword("target/policy-root")] != policy_root):
        return {"valid": False, "error": "invalid-ratification-policy"}

    contribution_fields = {
        Keyword("schema/version"), Keyword("contribution/target-root"),
        Keyword("contribution/principal-id"), Keyword("contribution/kind"),
        Keyword("contribution/decision"), Keyword("contribution/evidence-root"),
        Keyword("contribution/root"),
    }
    allowed_kinds = {Keyword(value) for value in
                     ("approve", "dissent", "challenge", "reproduction")}
    valid_decisions = []
    for contribution in contributions:
        if not isinstance(contribution, dict) or set(contribution) != contribution_fields:
            return {"valid": False, "error": "invalid-contribution-fields"}
        body = {key: value for key, value in contribution.items()
                if key != Keyword("contribution/root")}
        if (contribution.get(Keyword("schema/version")) != "prf/research-contribution.v1"
                or contribution.get(Keyword("contribution/root")) !=
                    domain_hash("RESEARCH_CONTRIBUTION_V1", body)
                or contribution.get(Keyword("contribution/target-root")) != target_root
                or contribution.get(Keyword("contribution/principal-id")) not in eligible
                or contribution.get(Keyword("contribution/kind")) not in allowed_kinds):
            return {"valid": False, "error": "invalid-contribution-binding"}
        decision = contribution[Keyword("contribution/decision")]
        if not isinstance(decision, dict):
            return {"valid": False, "error": "invalid-signed-decision"}
        researcher = decision.get(Keyword("researcher/id"))
        binding = key_bindings.get(researcher)
        if not isinstance(binding, dict):
            return {"valid": False, "error": "missing-researcher-key-binding"}
        kind = contribution[Keyword("contribution/kind")]
        decision_kind = decision.get(Keyword("decision"))
        if decision_kind not in {Keyword("approve"), Keyword("dissent")}:
            return {"valid": False, "error": "unsupported-signed-decision"}
        if decision_kind != (Keyword("approve") if kind == Keyword("approve") else Keyword("dissent")):
            return {"valid": False, "error": "contribution-kind-decision-mismatch"}
        if kind in {Keyword("challenge"), Keyword("reproduction")} and not valid_root(
            contribution.get(Keyword("contribution/evidence-root"))
        ):
            return {"valid": False, "error": "missing-contribution-evidence"}
        if not (valid_root(contribution.get(Keyword("contribution/evidence-root")))
                or contribution.get(Keyword("contribution/evidence-root")) is None):
            return {"valid": False, "error": "invalid-contribution-evidence"}
        subject = {
            Keyword("contribution/target-root"): target_root,
            Keyword("contribution/principal-id"): contribution[Keyword("contribution/principal-id")],
            Keyword("contribution/kind"): kind,
            Keyword("contribution/evidence-root"): contribution[Keyword("contribution/evidence-root")],
        }
        expected_outcome = domain_hash("RESEARCH_CONTRIBUTION_SUBJECT_V1", subject)
        preimage = {
            Keyword("researcher/id"): researcher,
            Keyword("authorisation/id"): decision.get(Keyword("authorisation/id")),
            Keyword("authorisation/request-root"): decision.get(Keyword("authorisation/request-root")),
            Keyword("review-round/hash"): decision.get(Keyword("review-round/hash")),
            Keyword("outcome/root"): decision.get(Keyword("outcome/root")),
            Keyword("decision"): decision_kind,
        }
        signing_key_id = decision.get(Keyword("signing-key/id"))
        if signing_key_id is not None:
            preimage[Keyword("signing-key/id")] = signing_key_id
        dissent_reason = decision.get(Keyword("dissent/reason"))
        if decision_kind == Keyword("dissent") and dissent_reason is not None:
            preimage[Keyword("dissent/reason")] = dissent_reason
        decision_hash = domain_hash("RESEARCHER_DECISION_V2", preimage)
        public_content = binding.get(Keyword("public-key-content"))
        try:
            public_der = base64.b64decode("".join(
                line for line in public_content.splitlines() if not line.startswith("-----")
            ), validate=True)
            VerifyKey(public_der[-32:]).verify(
                decision_hash[7:].encode("ascii"),
                bytes.fromhex(decision[Keyword("signature")][Keyword("value")]),
            )
        except Exception:
            return {"valid": False, "error": "invalid-researcher-signature"}
        if (decision.get(Keyword("schema-version")) != "researcher-decision.v2"
                or decision.get(Keyword("decision/hash")) != decision_hash
                or decision.get(Keyword("outcome/root")) != expected_outcome
                or decision.get(Keyword("authorisation/request-root")) != target_root
                or decision.get(Keyword("review-round/hash")) != round_root
                or decision.get(Keyword("decision")) not in {Keyword("approve"), Keyword("dissent")}
                or decision.get(Keyword("signature"), {}).get(Keyword("algorithm")) != Keyword("ed25519")
                or binding.get(Keyword("researcher/id")) != researcher
                or binding.get(Keyword("principal/id")) != contribution[Keyword("contribution/principal-id")]
                or (binding.get(Keyword("signing-key/id")) is not None
                    and binding[Keyword("signing-key/id")] != signing_key_id)):
            return {"valid": False, "error": "signed-decision-binding-mismatch"}
        valid_decisions.append((contribution, decision))
    researchers = [decision.get(Keyword("researcher/id")) for _, decision in valid_decisions]
    principals = [item[Keyword("contribution/principal-id")] for item, _ in valid_decisions]
    if len(researchers) != len(set(researchers)) or len(principals) != len(set(principals)):
        return {"valid": False, "error": "duplicate-researcher-or-principal"}

    approvals = [(item, decision) for item, decision in valid_decisions
                 if decision.get(Keyword("decision")) == Keyword("approve")]
    dissents = [(item, decision) for item, decision in valid_decisions
                if decision.get(Keyword("decision")) == Keyword("dissent")]
    challenges = [item for item, _ in valid_decisions
                  if item.get(Keyword("contribution/kind")) == Keyword("challenge")]
    complete = set(eligible) == set(principals)
    if len(approvals) < threshold:
        status = Keyword("rejected") if complete else Keyword("contested-unresolved")
    elif policy[Keyword("policy/challenges-block?")] and challenges:
        status = Keyword("contested-unresolved")
    elif dissents and not policy[Keyword("policy/allow-dissent?")]:
        status = Keyword("contested-unresolved")
    elif dissents:
        status = Keyword("ratified-with-dissent")
    else:
        status = Keyword("ratified")
    artifact = {
        Keyword("schema/version"): "prf/research-ratification.v1",
        Keyword("ratification/target-root"): target_root,
        Keyword("ratification/policy-root"): policy_root,
        Keyword("ratification/contribution-roots"): sorted(
            item[Keyword("contribution/root")] for item, _ in valid_decisions
        ),
        Keyword("ratification/approval-count"): len(approvals),
        Keyword("ratification/dissent-count"): len(dissents),
        Keyword("ratification/challenge-roots"): sorted(
            item[Keyword("contribution/evidence-root")] for item in challenges
        ),
        Keyword("ratification/status"): status,
        Keyword("ratification/operational-authority?"): False,
    }
    artifact[Keyword("ratification/root")] = domain_hash("RESEARCH_RATIFICATION_V1", artifact)
    return {"valid": True, "artifact": artifact}


def independently_reconstruct_ratification(target, policy, contributions, key_bindings):
    """Fail closed for malformed ratification inputs instead of leaking errors."""
    try:
        return _independently_reconstruct_ratification(
            target, policy, contributions, key_bindings
        )
    except Exception:
        return {"valid": False, "error": "malformed-ratification-input"}


def independently_validate_resolution_policy(policy, trusted_policy_root):
    """Match the Clojure policy's canonical ordering and sequence constraints."""
    root_pattern = re.compile(r"sha256:[0-9a-f]{64}")
    valid_root = lambda value: isinstance(value, str) and root_pattern.fullmatch(value)
    if not isinstance(policy, dict):
        return {"valid": False, "error": "invalid-policy-fields"}
    fields = {
        Keyword("schema/version"), Keyword("policy/target-root"),
        Keyword("policy/method-root"), Keyword("policy/intake-sources"),
        Keyword("policy/disposition-authority-root"),
        Keyword("policy/exception-authority-root"),
        Keyword("policy/ratification-policy-root"), Keyword("policy/root"),
    }
    if set(policy) != fields:
        return {"valid": False, "error": "invalid-policy-fields"}
    if policy[Keyword("schema/version")] != "prf/research-resolution-policy.v1":
        return {"valid": False, "error": "unsupported-policy-schema"}
    body = {key: value for key, value in policy.items() if key != Keyword("policy/root")}
    if domain_hash("PRF_RESEARCH_RESOLUTION_POLICY_V1", body) != policy[Keyword("policy/root")]:
        return {"valid": False, "error": "policy-root-mismatch"}
    if policy[Keyword("policy/root")] != trusted_policy_root:
        return {"valid": False, "error": "untrusted-policy-root"}
    try:
        validate_schema_payload("prf-research-resolution-policy.v1.json", policy)
    except Exception:
        return {"valid": False, "error": "invalid-policy-schema"}
    for field in (
        "policy/target-root", "policy/method-root",
        "policy/disposition-authority-root", "policy/exception-authority-root",
        "policy/ratification-policy-root",
    ):
        if not valid_root(policy[Keyword(field)]):
            return {"valid": False, "error": "invalid-policy-root-field"}
    sources = policy[Keyword("policy/intake-sources")]
    source_ids = [source[Keyword("source/id")] for source in sources]
    if source_ids != sorted(source_ids):
        return {"valid": False, "error": "noncanonical-source-order"}
    if len(source_ids) != len(set(source_ids)):
        return {"valid": False, "error": "duplicate-source-id"}
    source_fields = {
        Keyword("source/id"), Keyword("source/genesis-root"),
        Keyword("source/cutoff-sequence"), Keyword("source/cutoff-root"),
        Keyword("source/scope-rule"), Keyword("source/keys"),
    }
    key_fields = {
        Keyword("key/id"), Keyword("key/principal-root"),
        Keyword("key/public-key-content"), Keyword("key/valid-from-sequence"),
        Keyword("key/revoked-from-sequence"),
    }
    for source in sources:
        if set(source) != source_fields:
            return {"valid": False, "error": "invalid-source-fields"}
        sequence = source[Keyword("source/cutoff-sequence")]
        if (not source[Keyword("source/id")].strip()
                or not valid_root(source[Keyword("source/genesis-root")])
                or not valid_root(source[Keyword("source/cutoff-root")])
                or not isinstance(sequence, int) or isinstance(sequence, bool)
                or sequence < 0
                or source[Keyword("source/scope-rule")] != Keyword("exact-target-root")
                or (sequence == 0 and source[Keyword("source/cutoff-root")]
                    != source[Keyword("source/genesis-root")])):
            return {"valid": False, "error": "invalid-source-policy"}
        keys = source[Keyword("source/keys")]
        key_ids = [key.get(Keyword("key/id")) for key in keys]
        if key_ids != sorted(key_ids) or len(key_ids) != len(set(key_ids)):
            return {"valid": False, "error": "noncanonical-or-duplicate-source-keys"}
        for key in keys:
            if set(key) != key_fields:
                return {"valid": False, "error": "invalid-source-key-fields"}
            valid_from = key[Keyword("key/valid-from-sequence")]
            revoked_from = key[Keyword("key/revoked-from-sequence")]
            if (not isinstance(key[Keyword("key/id")], str)
                    or not key[Keyword("key/id")].strip()
                    or not valid_root(key[Keyword("key/principal-root")])
                    or not isinstance(key[Keyword("key/public-key-content")], str)
                    or not key[Keyword("key/public-key-content")].strip()
                    or not isinstance(valid_from, int) or isinstance(valid_from, bool)
                    or valid_from < 0
                    or (revoked_from is not None
                        and (not isinstance(revoked_from, int)
                             or isinstance(revoked_from, bool)
                             or revoked_from < valid_from))):
                return {"valid": False, "error": "invalid-source-key-policy"}
    return {"valid": True}


def _producer_resolution_policy_errors(policy):
    """Reconstruct the producer's accumulated resolution-policy errors."""
    root_pattern = re.compile(r"sha256:[0-9a-f]{64}")
    valid_root = lambda value: isinstance(value, str) and root_pattern.fullmatch(value)
    policy_fields = {
        Keyword("schema/version"), Keyword("policy/target-root"),
        Keyword("policy/method-root"), Keyword("policy/intake-sources"),
        Keyword("policy/disposition-authority-root"),
        Keyword("policy/exception-authority-root"),
        Keyword("policy/ratification-policy-root"), Keyword("policy/root"),
    }
    source_fields = {
        Keyword("source/id"), Keyword("source/genesis-root"),
        Keyword("source/cutoff-sequence"), Keyword("source/cutoff-root"),
        Keyword("source/scope-rule"), Keyword("source/keys"),
    }
    key_fields = {
        Keyword("key/id"), Keyword("key/principal-root"),
        Keyword("key/public-key-content"), Keyword("key/valid-from-sequence"),
        Keyword("key/revoked-from-sequence"),
    }
    if not isinstance(policy, dict):
        return ["invalid-policy-fields", "unsupported-policy-schema",
                "invalid-policy-target-root", "invalid-policy-method-root",
                "invalid-disposition-authority-root", "invalid-exception-authority-root",
                "invalid-ratification-policy-root", "empty-or-invalid-required-source-universe"]

    errors = []
    if set(policy) != policy_fields:
        errors.append("invalid-policy-fields")
    if policy.get(Keyword("schema/version")) != "prf/research-resolution-policy.v1":
        errors.append("unsupported-policy-schema")
    for field, error in (
        ("policy/target-root", "invalid-policy-target-root"),
        ("policy/method-root", "invalid-policy-method-root"),
        ("policy/disposition-authority-root", "invalid-disposition-authority-root"),
        ("policy/exception-authority-root", "invalid-exception-authority-root"),
        ("policy/ratification-policy-root", "invalid-ratification-policy-root"),
    ):
        if not valid_root(policy.get(Keyword(field))):
            errors.append(error)

    sources = policy.get(Keyword("policy/intake-sources"))
    source_ids = [source.get(Keyword("source/id")) if isinstance(source, dict) else None
                  for source in sources] if isinstance(sources, list) else []
    if not isinstance(sources, list) or not sources:
        errors.append("empty-or-invalid-required-source-universe")
    if isinstance(sources, list):
        try:
            if source_ids != sorted(source_ids):
                errors.append("noncanonical-source-order")
        except TypeError:
            errors.append("malformed-policy")
        try:
            if len(source_ids) != len(set(source_ids)):
                errors.append("duplicate-source-id")
        except TypeError:
            errors.append("malformed-policy")

    source_invalid = False
    if isinstance(sources, list):
        for source in sources:
            if not isinstance(source, dict):
                source_invalid = True
                continue
            source_id = source.get(Keyword("source/id"))
            sequence = source.get(Keyword("source/cutoff-sequence"))
            keys = source.get(Keyword("source/keys"))
            if (set(source) != source_fields
                    or not isinstance(source_id, str) or not source_id.strip()
                    or not valid_root(source.get(Keyword("source/genesis-root")))
                    or not valid_root(source.get(Keyword("source/cutoff-root")))
                    or not isinstance(sequence, int) or isinstance(sequence, bool)
                    or sequence < 0
                    or source.get(Keyword("source/scope-rule")) != Keyword("exact-target-root")
                    or not isinstance(keys, list) or not keys
                    or (sequence == 0 and source.get(Keyword("source/genesis-root"))
                        != source.get(Keyword("source/cutoff-root")))):
                source_invalid = True
                continue
            key_ids = [key.get(Keyword("key/id")) if isinstance(key, dict) else None
                       for key in keys]
            try:
                if key_ids != sorted(key_ids) or len(key_ids) != len(set(key_ids)):
                    source_invalid = True
            except TypeError:
                errors.append("malformed-policy")
            for key in keys:
                if not isinstance(key, dict):
                    source_invalid = True
                    continue
                valid_from = key.get(Keyword("key/valid-from-sequence"))
                revoked_from = key.get(Keyword("key/revoked-from-sequence"))
                if (set(key) != key_fields
                        or not isinstance(key.get(Keyword("key/id")), str)
                        or not key[Keyword("key/id")].strip()
                        or not valid_root(key.get(Keyword("key/principal-root")))
                        or not isinstance(key.get(Keyword("key/public-key-content")), str)
                        or not key[Keyword("key/public-key-content")].strip()
                        or not isinstance(valid_from, int) or isinstance(valid_from, bool)
                        or valid_from < 0
                        or (revoked_from is not None
                            and (not isinstance(revoked_from, int)
                                 or isinstance(revoked_from, bool)
                                 or revoked_from < valid_from))):
                    source_invalid = True
    if source_invalid:
        errors.append("invalid-source-policy")
    if policy.get(Keyword("policy/root")):
        try:
            body = {key: value for key, value in policy.items()
                    if key != Keyword("policy/root")}
            if domain_hash("PRF_RESEARCH_RESOLUTION_POLICY_V1", body) != policy[Keyword("policy/root")]:
                errors.append("policy-root-mismatch")
        except Exception:
            errors.append("policy-root-mismatch")
    return errors


def independently_validate_disposition_authority(authority, trusted_authority_root):
    """Check authority root, canonical signer order, scope and sequence bounds."""
    root_pattern = re.compile(r"sha256:[0-9a-f]{64}")
    valid_root = lambda value: isinstance(value, str) and root_pattern.fullmatch(value)
    if not isinstance(authority, dict):
        return {"valid": False, "error": "invalid-authority-fields"}
    fields = {
        Keyword("schema/version"), Keyword("authority/disposition-signers"),
        Keyword("authority/root"),
    }
    if set(authority) != fields:
        return {"valid": False, "error": "invalid-authority-fields"}
    if authority[Keyword("schema/version")] != "prf/research-resolution-authority.v1":
        return {"valid": False, "error": "unsupported-authority-schema"}
    body = {key: value for key, value in authority.items()
            if key != Keyword("authority/root")}
    authority_root = domain_hash("PRF_RESEARCH_RESOLUTION_AUTHORITY_V1", body)
    if authority[Keyword("authority/root")] != authority_root:
        return {"valid": False, "error": "authority-root-mismatch"}
    if authority_root != trusted_authority_root:
        return {"valid": False, "error": "untrusted-authority-root"}
    try:
        validate_schema_payload("prf-research-resolution-authority.v1.json", authority)
    except Exception:
        return {"valid": False, "error": "invalid-authority-schema"}
    signers = authority[Keyword("authority/disposition-signers")]
    signer_ids = [(signer[Keyword("authority/principal-root")],
                   signer[Keyword("authority/key-id")]) for signer in signers]
    if signer_ids != sorted(signer_ids):
        return {"valid": False, "error": "noncanonical-authority-order"}
    if len(signer_ids) != len(set(signer_ids)):
        return {"valid": False, "error": "duplicate-authority-key"}
    statuses = {Keyword(value) for value in (
        "upheld", "partially-upheld", "dismissed", "inconclusive",
        "withdrawn", "superseded", "duplicate",
    )}
    signer_fields = {
        Keyword("authority/principal-root"), Keyword("authority/key-id"),
        Keyword("authority/role"), Keyword("authority/allowed-dispositions"),
        Keyword("authority/challenge-roots"),
        Keyword("authority/public-key-content"),
        Keyword("authority/valid-from-sequence"),
        Keyword("authority/revoked-from-sequence"),
    }
    for signer in signers:
        scope = signer[Keyword("authority/challenge-roots")]
        allowed = signer[Keyword("authority/allowed-dispositions")]
        valid_from = signer[Keyword("authority/valid-from-sequence")]
        revoked_from = signer[Keyword("authority/revoked-from-sequence")]
        if set(signer) != signer_fields:
            return {"valid": False, "error": "invalid-authority-signer-fields"}
        if (not valid_root(signer[Keyword("authority/principal-root")])
                or not isinstance(signer[Keyword("authority/key-id")], str)
                or not signer[Keyword("authority/key-id")].strip()
                or signer[Keyword("authority/role")] not in {
                    Keyword("disposition-reviewer"), Keyword("claimant")
                }
                or not isinstance(allowed, list) or not allowed
                or allowed != sorted(set(allowed), key=lambda item: item.name)
                or not set(allowed) <= statuses
                or not isinstance(scope, list)
                or not all(valid_root(item) for item in scope)
                or scope != sorted(set(scope))
                or (signer[Keyword("authority/role")] == Keyword("claimant") and not scope)
                or not isinstance(signer[Keyword("authority/public-key-content")], str)
                or not signer[Keyword("authority/public-key-content")].strip()
                or not isinstance(valid_from, int) or isinstance(valid_from, bool)
                or valid_from < 0
                or (revoked_from is not None
                    and (not isinstance(revoked_from, int)
                         or isinstance(revoked_from, bool)
                         or revoked_from < valid_from))):
            return {"valid": False, "error": "invalid-disposition-authority"}
    return {"valid": True, "root": authority_root}


def independently_validate_exception_authority(authority, trusted_exception_authority_root):
    """Validate the fixed 2-of-3 exception authority snapshot independently."""
    root_pattern = re.compile(r"sha256:[0-9a-f]{64}")
    valid_root = lambda value: isinstance(value, str) and root_pattern.fullmatch(value)
    if not isinstance(authority, dict):
        return {"valid": False, "error": "invalid-exception-authority-fields"}
    fields = {
        Keyword("schema/version"), Keyword("exception-authority/threshold"),
        Keyword("exception-authority/signers"), Keyword("exception-authority/root"),
    }
    if set(authority) != fields:
        return {"valid": False, "error": "invalid-exception-authority-fields"}
    body = {key: value for key, value in authority.items()
            if key != Keyword("exception-authority/root")}
    authority_root = domain_hash("PRF_RESEARCH_EXCEPTION_AUTHORITY_V1", body)
    if authority[Keyword("exception-authority/root")] != authority_root:
        return {"valid": False, "error": "exception-authority-root-mismatch"}
    if authority_root != trusted_exception_authority_root:
        return {"valid": False, "error": "untrusted-exception-authority-root"}
    try:
        validate_schema_payload("prf-research-exception-authority.v1.json", authority)
    except Exception:
        return {"valid": False, "error": "invalid-exception-authority-schema"}
    signers = authority[Keyword("exception-authority/signers")]
    threshold = authority[Keyword("exception-authority/threshold")]
    if not (threshold == 2 and len(signers) == 3):
        return {"valid": False, "error": "exception-authority-must-be-2-of-3"}
    signer_fields = {
        Keyword("exception-authority/principal-root"),
        Keyword("exception-authority/key-id"),
        Keyword("exception-authority/challenge-roots"),
        Keyword("exception-authority/public-key-content"),
        Keyword("exception-authority/valid-from-sequence"),
        Keyword("exception-authority/revoked-from-sequence"),
    }
    signer_ids = []
    principals = []
    public_key_fingerprints = []
    for signer in signers:
        if set(signer) != signer_fields:
            return {"valid": False, "error": "invalid-exception-authority-signer-fields"}
        principal = signer[Keyword("exception-authority/principal-root")]
        key_id = signer[Keyword("exception-authority/key-id")]
        scope = signer[Keyword("exception-authority/challenge-roots")]
        valid_from = signer[Keyword("exception-authority/valid-from-sequence")]
        revoked_from = signer[Keyword("exception-authority/revoked-from-sequence")]
        key_content = signer[Keyword("exception-authority/public-key-content")]
        if (not valid_root(principal)
                or not isinstance(key_id, str) or not key_id.strip()
                or not isinstance(scope, list)
                or not all(valid_root(item) for item in scope)
                or scope != sorted(set(scope))
                or not isinstance(key_content, str)
                or not key_content.strip()
                or not isinstance(valid_from, int) or isinstance(valid_from, bool)
                or valid_from < 0
                or (revoked_from is not None
                    and (not isinstance(revoked_from, int)
                         or isinstance(revoked_from, bool)
                         or revoked_from < valid_from))):
            return {"valid": False, "error": "invalid-exception-authority-signer"}
        try:
            if key_content.strip().startswith("ssh-ed25519 "):
                ssh = base64.b64decode(key_content.strip().split()[1], validate=True)
                key_offset = 4 + int.from_bytes(ssh[:4], "big")
                key_length = int.from_bytes(ssh[key_offset:key_offset + 4], "big")
                raw_public_key = ssh[key_offset + 4:key_offset + 4 + key_length]
                if (ssh[:4] != len(b"ssh-ed25519").to_bytes(4, "big")
                        or ssh[4:key_offset] != b"ssh-ed25519"
                        or key_length != 32 or len(raw_public_key) != 32):
                    raise ValueError("invalid Ed25519 OpenSSH key length")
            else:
                der = base64.b64decode("".join(
                    line.strip() for line in key_content.splitlines()
                    if line.strip() and not line.strip().startswith("-----")
                ), validate=True)
                raw_public_key = der[-32:]
                if (len(der) != 44 or der[:12] != bytes.fromhex("302a300506032b6570032100")
                        or len(raw_public_key) != 32):
                    raise ValueError("invalid Ed25519 public key encoding")
        except Exception:
            return {"valid": False, "error": "invalid-exception-authority-public-key"}
        signer_ids.append((principal, key_id))
        principals.append(principal)
        public_key_fingerprints.append(hashlib.sha256(raw_public_key).hexdigest())
    if signer_ids != sorted(signer_ids):
        return {"valid": False, "error": "noncanonical-exception-authority-order"}
    if len(signer_ids) != len(set(signer_ids)):
        return {"valid": False, "error": "duplicate-exception-authority-key"}
    if len(principals) != len(set(principals)):
        return {"valid": False, "error": "exception-authority-principals-not-distinct"}
    if len(public_key_fingerprints) != len(set(public_key_fingerprints)):
        return {"valid": False, "error": "duplicate-exception-authority-public-key"}
    return {"valid": True, "root": authority_root}


def independently_reconstruct_intake_event_errors(event, source, previous_root,
                                                 sequence, target_root):
    """Reconstruct the producer's ordered event-error vector independently."""
    if not isinstance(event, dict):
        return [
            "invalid-event-fields", "unsupported-event-schema", "foreign-source",
            "sequence-gap-or-reordering", "predecessor-mismatch", "invalid-target-root",
            "invalid-classification", "invalid-key-id", "event-root-mismatch",
            "missing-signature",
        ]
    errors = []
    allowed = {Keyword("included"), Keyword("excluded"),
               Keyword("quarantined"), Keyword("duplicate")}
    classification = event.get(Keyword("event/classification"))
    same_target = event.get(Keyword("event/target-root")) == target_root
    challenge = event.get(Keyword("event/challenge-root"))
    alias = event.get(Keyword("event/alias-root"))
    supersedes = event.get(Keyword("event/supersedes-challenge-root"))
    reason = event.get(Keyword("event/reason-code"))
    valid_root = lambda value: (
        isinstance(value, str) and re.fullmatch(r"sha256:[0-9a-f]{64}", value)
    )
    event_fields = {
        Keyword("schema/version"), Keyword("event/source-id"),
        Keyword("event/sequence"), Keyword("event/previous-root"),
        Keyword("event/target-root"), Keyword("event/classification"),
        Keyword("event/challenge-root"), Keyword("event/supersedes-challenge-root"),
        Keyword("event/alias-root"), Keyword("event/reason-code"),
        Keyword("event/key-id"), Keyword("event/root"), Keyword("event/signature"),
    }
    if set(event) != event_fields:
        errors.append("invalid-event-fields")
    if event.get(Keyword("schema/version")) != "prf/research-challenge-intake-event.v1":
        errors.append("unsupported-event-schema")
    if event.get(Keyword("event/source-id")) != source.get(Keyword("source/id")):
        errors.append("foreign-source")
    if event.get(Keyword("event/sequence")) != sequence:
        errors.append("sequence-gap-or-reordering")
    if event.get(Keyword("event/previous-root")) != previous_root:
        errors.append("predecessor-mismatch")
    if not valid_root(event.get(Keyword("event/target-root"))):
        errors.append("invalid-target-root")
    if classification not in allowed:
        errors.append("invalid-classification")
    if not isinstance(event.get(Keyword("event/key-id")), str):
        errors.append("invalid-key-id")
    body = {key: value for key, value in event.items()
            if key not in {Keyword("event/root"), Keyword("event/signature")}}
    try:
        event_root_matches = event.get(Keyword("event/root")) == domain_hash(
            "PRF_RESEARCH_CHALLENGE_INTAKE_EVENT_V1", body
        )
    except Exception:
        event_root_matches = False
    if not event_root_matches:
        errors.append("event-root-mismatch")
    if not isinstance(event.get(Keyword("event/signature")), str):
        errors.append("missing-signature")
    if same_target and classification in allowed and not valid_root(challenge):
        errors.append("missing-challenge-root")
    if not (supersedes is None or valid_root(supersedes)):
        errors.append("invalid-supersession-reference")
    if supersedes is not None and classification != Keyword("included"):
        errors.append("supersession-requires-included-challenge")
    if supersedes is not None and challenge == supersedes:
        errors.append("self-supersession")
    if classification == Keyword("duplicate") and not valid_root(alias):
        errors.append("missing-duplicate-alias")
    if classification != Keyword("duplicate") and alias is not None:
        errors.append("unexpected-alias-root")
    valid_reason = isinstance(reason, Keyword) and "/" in reason.name
    if classification in {Keyword("excluded"), Keyword("quarantined")} and not valid_reason:
        errors.append("missing-exclusion-reason")
    if (not same_target and classification in {Keyword("included"), Keyword("duplicate")}):
        errors.append("out-of-scope-entry-not-excluded")
    if classification == Keyword("included") and reason is not None:
        errors.append("unexpected-included-reason")
    if classification == Keyword("included") and alias is not None:
        errors.append("included-entry-has-alias")
    return errors


def independently_verify_source_prefix(policy, trusted_policy_root, events,
                                       defer_global_aliases=False):
    """Replay one declared, signed, linear intake prefix independently."""
    valid_root = lambda value: (
        isinstance(value, str) and len(value) == 71 and value.startswith("sha256:")
        and all(char in "0123456789abcdef" for char in value[7:])
    )
    root_field = Keyword("policy/root")
    policy_body = {key: value for key, value in policy.items() if key != root_field}
    if policy.get(root_field) != trusted_policy_root:
        return {"valid": False, "error": "untrusted-policy-root"}
    if domain_hash("PRF_RESEARCH_RESOLUTION_POLICY_V1", policy_body) != trusted_policy_root:
        return {"valid": False, "error": "policy-root-mismatch"}
    policy_validation = independently_validate_resolution_policy(policy, trusted_policy_root)
    if not policy_validation["valid"]:
        return policy_validation
    sources = policy_body.get(Keyword("policy/intake-sources"), [])
    if len(sources) != 1:
        return {"valid": False, "error": "unsupported-source-universe"}
    source = sources[0]
    if source.get(Keyword("source/scope-rule")) != Keyword("exact-target-root"):
        return {"valid": False, "error": "unsupported-scope-rule"}
    if (not isinstance(source.get(Keyword("source/id")), str)
            or not source[Keyword("source/id")]
            or not valid_root(source.get(Keyword("source/genesis-root")))
            or not valid_root(source.get(Keyword("source/cutoff-root")))
            or not isinstance(source.get(Keyword("source/cutoff-sequence")), int)
            or source[Keyword("source/cutoff-sequence")] < 0):
        return {"valid": False, "error": "invalid-source-cutoff"}
    if len(events) != source[Keyword("source/cutoff-sequence")]:
        return {"valid": False, "error": "cutoff-count-mismatch"}
    head = source[Keyword("source/genesis-root")]
    target = policy_body[Keyword("policy/target-root")]
    if not valid_root(target):
        return {"valid": False, "error": "invalid-policy-target"}
    classified = {name: [] for name in ("included", "rejected", "quarantined", "duplicates")}
    included_at_sequence = {}
    supersession_links = []
    event_fields = {
        Keyword("schema/version"), Keyword("event/source-id"),
        Keyword("event/sequence"), Keyword("event/previous-root"),
        Keyword("event/target-root"), Keyword("event/classification"),
        Keyword("event/challenge-root"), Keyword("event/supersedes-challenge-root"),
        Keyword("event/alias-root"), Keyword("event/reason-code"),
        Keyword("event/key-id"), Keyword("event/root"), Keyword("event/signature"),
    }
    for sequence, event in enumerate(events, 1):
        producer_errors = independently_reconstruct_intake_event_errors(
            event, source, head, sequence, target
        )
        if producer_errors:
            if "invalid-event-fields" in producer_errors:
                error = "invalid-event-fields"
            elif "event-root-mismatch" in producer_errors:
                error = "event-root-mismatch"
            else:
                error = "event-lineage-or-scope-mismatch"
            return {"valid": False, "error": error,
                    "source/id": source[Keyword("source/id")],
                    "producer-errors": producer_errors + ["cutoff-root-mismatch"]}
        body = {key: value for key, value in event.items()
                if key not in {Keyword("event/root"), Keyword("event/signature")}}
        event_root = domain_hash("PRF_RESEARCH_CHALLENGE_INTAKE_EVENT_V1", body)
        key = next((candidate for candidate in source[Keyword("source/keys")]
                    if candidate[Keyword("key/id")] == event[Keyword("event/key-id")]), None)
        if key is None:
            return {"valid": False, "error": "invalid-event-signature",
                    "source/id": source[Keyword("source/id")],
                    "producer-errors": ["unauthorized-or-invalid-signature",
                                        "cutoff-root-mismatch"]}
        valid_from = key[Keyword("key/valid-from-sequence")]
        revoked_from = key[Keyword("key/revoked-from-sequence")]
        if (not isinstance(key.get(Keyword("key/id")), str)
                or not key[Keyword("key/id")]
                or not valid_root(key.get(Keyword("key/principal-root")))
                or not isinstance(valid_from, int) or valid_from < 0
                or (revoked_from is not None
                    and (not isinstance(revoked_from, int) or revoked_from < 0))):
            return {"valid": False, "error": "invalid-source-key-policy"}
        if sequence < valid_from or (revoked_from is not None and sequence >= revoked_from):
            return {"valid": False, "error": "inactive-source-key"}
        key_text = key[Keyword("key/public-key-content")]
        der = base64.b64decode("".join(
            line for line in key_text.splitlines() if not line.startswith("-----")
        ))
        try:
            VerifyKey(der[-32:]).verify(event_root[7:].encode("ascii"),
                                        bytes.fromhex(event[Keyword("event/signature")]))
        except Exception:
            return {"valid": False, "error": "invalid-event-signature",
                    "source/id": source[Keyword("source/id")],
                    "producer-errors": ["unauthorized-or-invalid-signature",
                                        "cutoff-root-mismatch"]}
        classification = event[Keyword("event/classification")]
        challenge_root = event[Keyword("event/challenge-root")]
        supersedes = event[Keyword("event/supersedes-challenge-root")]
        alias_root = event[Keyword("event/alias-root")]
        reason_code = event[Keyword("event/reason-code")]
        event_target = event[Keyword("event/target-root")]
        same_target = event_target == target
        valid_reason = (
            isinstance(reason_code, Keyword)
            and re.fullmatch(r"[a-z0-9-]+/[a-z0-9-]+", reason_code.name)
        )
        if classification not in {Keyword("included"), Keyword("excluded"),
                                  Keyword("quarantined"), Keyword("duplicate")}:
            return {"valid": False, "error": "invalid-classification"}
        if classification in {Keyword("included"), Keyword("duplicate")} and not same_target:
            return {"valid": False, "error": "out-of-scope-included-or-duplicate"}
        if (same_target and classification in {Keyword("included"), Keyword("excluded"),
                                  Keyword("quarantined"), Keyword("duplicate")}
                and not valid_root(challenge_root)):
            return {"valid": False, "error": "missing-challenge-root"}
        if (supersedes is not None and
                (classification != Keyword("included") or not valid_root(supersedes)
                 or supersedes == challenge_root)):
            return {"valid": False, "error": "invalid-supersession-lineage"}
        if classification == Keyword("included"):
            if not same_target or alias_root is not None or reason_code is not None:
                return {"valid": False, "error": "invalid-included-event-fields"}
            if challenge_root in included_at_sequence and not defer_global_aliases:
                return {"valid": False, "error": "duplicate-included-challenge"}
            included_at_sequence[challenge_root] = sequence
            classified["included"].append(challenge_root)
            if supersedes is not None:
                supersession_links.append({
                    Keyword("challenge/root"): challenge_root,
                    Keyword("supersedes/challenge-root"): supersedes,
                    Keyword("event/root"): event_root,
                })
        elif classification == Keyword("duplicate"):
            if (not valid_root(alias_root)
                    or (reason_code is not None and not valid_reason)):
                return {"valid": False, "error": "invalid-duplicate-event"}
            classified["duplicates"].append(challenge_root)
        else:
            if not valid_reason:
                return {"valid": False, "error": "missing-exclusion-reason"}
            if classification == Keyword("excluded"):
                if alias_root is not None:
                    return {"valid": False, "error": "excluded-entry-has-alias"}
                if same_target and challenge_root:
                    classified["rejected"].append(challenge_root)
            else:
                if alias_root is not None:
                    return {"valid": False, "error": "quarantined-entry-has-alias"}
                if same_target and challenge_root:
                    classified["quarantined"].append(challenge_root)
        head = domain_hash(
            "PRF_RESEARCH_CHALLENGE_INTAKE_LINK_V1",
            {Keyword("source/id"): source[Keyword("source/id")],
             Keyword("source/sequence"): sequence,
             Keyword("source/previous-root"): head,
             Keyword("source/event-root"): event_root},
        )
    if head != source[Keyword("source/cutoff-root")]:
        return {"valid": False, "error": "cutoff-root-mismatch", "head": head}
    included_roots = classified["included"]
    duplicate_aliases = [event[Keyword("event/alias-root")] for event in events
                         if event[Keyword("event/classification")] == Keyword("duplicate")]
    if (not defer_global_aliases
            and len(included_roots) != len(set(included_roots))):
        return {"valid": False, "error": "duplicate-included-challenge"}
    if (not defer_global_aliases
            and any(alias not in set(included_roots) for alias in duplicate_aliases)):
        return {"valid": False, "error": "duplicate-alias-not-included"}
    predecessor_roots = [link[Keyword("supersedes/challenge-root")]
                         for link in supersession_links]
    successor_roots = [link[Keyword("challenge/root")] for link in supersession_links]
    if (not defer_global_aliases
            and len(predecessor_roots) != len(set(predecessor_roots))):
        return {"valid": False, "error": "supersession-fork"}
    if (not defer_global_aliases
            and len(successor_roots) != len(set(successor_roots))):
        return {"valid": False, "error": "supersession-merge"}
    supersession_links.sort(key=lambda link: (
        link[Keyword("supersedes/challenge-root")], link[Keyword("challenge/root")]
    ))
    return {
        "valid": True, "head": head,
        "challenge-roots": sorted(set(classified["included"])),
        "rejected-challenge-roots": sorted(set(classified["rejected"])),
        "quarantined-challenge-roots": sorted(set(classified["quarantined"])),
        "duplicate-challenge-roots": sorted(set(classified["duplicates"])),
        "supersession-links": supersession_links,
    }


def independently_verify_source_universe(policy, trusted_policy_root, histories):
    """Replay every policy-declared source and reconstruct completeness V1."""
    root_pattern = re.compile(r"sha256:[0-9a-f]{64}")
    valid_root = lambda value: isinstance(value, str) and root_pattern.fullmatch(value)
    policy_validation = independently_validate_resolution_policy(policy, trusted_policy_root)
    if not policy_validation["valid"]:
        producer_errors = _producer_resolution_policy_errors(policy)
        if policy_validation.get("error") == "untrusted-policy-root":
            producer_errors.append("untrusted-policy-root")
        policy_sources = (policy.get(Keyword("policy/intake-sources"), [])
                          if isinstance(policy, dict) else [])
        declared_ids = {
            source.get(Keyword("source/id")) for source in policy_sources
            if isinstance(source, dict)
        } if isinstance(policy_sources, list) else set()
        if not isinstance(histories, dict):
            producer_errors.append("invalid-source-history-map")
        elif set(histories) - declared_ids:
            producer_errors.append("undeclared-source-history")
        if producer_errors:
            return {"valid": False, "error": producer_errors[0],
                    "producer-errors": producer_errors}
        return policy_validation
    policy_body = {key: value for key, value in policy.items()
                   if key != Keyword("policy/root")}
    sources = policy_body.get(Keyword("policy/intake-sources"))
    if not isinstance(sources, list) or not sources:
        return {"valid": False, "error": "empty-required-source-universe"}
    source_ids = [source.get(Keyword("source/id")) for source in sources]
    if (len(source_ids) != len(set(source_ids))
            or not all(isinstance(source_id, str) and source_id for source_id in source_ids)):
        return {"valid": False, "error": "invalid-or-duplicate-source-id"}
    if not isinstance(histories, dict) or set(histories) != set(source_ids):
        return {"valid": False, "error": "source-history-universe-mismatch"}

    replayed = []
    all_events = []
    source_failures = []
    for source in sources:
        single_source_body = {
            **policy_body,
            Keyword("policy/intake-sources"): [source],
        }
        single_policy_root = domain_hash(
            "PRF_RESEARCH_RESOLUTION_POLICY_V1", single_source_body
        )
        single_policy = {**single_source_body, Keyword("policy/root"): single_policy_root}
        events = histories[source[Keyword("source/id")]]
        if not isinstance(events, list):
            source_id = source[Keyword("source/id")]
            producer_errors = []
            if source[Keyword("source/cutoff-sequence")] != 0:
                producer_errors.append("cutoff-count-mismatch")
            producer_errors.append("missing-required-source-history")
            source_failures.append({"source/id": source_id,
                                    "producer-errors": producer_errors})
            continue
        result = independently_verify_source_prefix(
            single_policy, single_policy_root, events, defer_global_aliases=True
        )
        if not result["valid"]:
            producer_errors = result.get("producer-errors")
            if not producer_errors:
                if result.get("error") == "cutoff-count-mismatch":
                    producer_errors = ["cutoff-count-mismatch", "cutoff-root-mismatch"]
                else:
                    producer_errors = [result.get("error", "source-prefix-invalid")]
            source_failures.append({"source/id": source[Keyword("source/id")],
                                    "producer-errors": producer_errors})
            continue
        replayed.append((source, result))
        all_events.extend(events)

    if source_failures:
        first = source_failures[0]
        return {"valid": False, "error": first["producer-errors"][0],
                "source/id": first["source/id"],
                "producer-errors": first["producer-errors"],
                "source-errors": source_failures}

    target = policy_body[Keyword("policy/target-root")]
    included = [event for event in all_events
                if event[Keyword("event/classification")] == Keyword("included")]
    duplicates = [event for event in all_events
                  if event[Keyword("event/classification")] == Keyword("duplicate")]
    included_roots = [event[Keyword("event/challenge-root")] for event in included]
    included_set = set(included_roots)
    global_errors = []
    if len(included_roots) != len(included_set):
        global_errors.append("duplicate-included-challenge")
    if any(event[Keyword("event/alias-root")] not in included_set for event in duplicates):
        global_errors.append("duplicate-alias-not-included")

    supersession_links = [link for _, result in replayed
                         for link in result["supersession-links"]]
    predecessors = [link[Keyword("supersedes/challenge-root")]
                    for link in supersession_links]
    successors = [link[Keyword("challenge/root")] for link in supersession_links]
    if any(predecessor not in included_set for predecessor in predecessors):
        global_errors.append("supersession-predecessor-not-included")
    event_by_challenge = {
        event[Keyword("event/challenge-root")]: event for event in included
    }
    event_by_root = {event[Keyword("event/root")]: event for event in included}
    for link in supersession_links:
        predecessor = event_by_challenge.get(link[Keyword("supersedes/challenge-root")])
        successor = event_by_root.get(link[Keyword("event/root")])
        if (predecessor is not None and successor is not None
                and not (predecessor[Keyword("event/source-id")]
                         == successor[Keyword("event/source-id")]
                         and predecessor[Keyword("event/sequence")]
                         < successor[Keyword("event/sequence")])):
            global_errors.append("supersession-predecessor-not-prior")
    if len(predecessors) != len(set(predecessors)):
        global_errors.append("supersession-fork")
    if len(successors) != len(set(successors)):
        global_errors.append("supersession-merge")
    next_by_predecessor = {
        link[Keyword("supersedes/challenge-root")]: link[Keyword("challenge/root")]
        for link in supersession_links
    }
    for start in next_by_predecessor:
        visited = set()
        current = start
        while current in next_by_predecessor:
            if current in visited:
                global_errors.append("supersession-cycle")
                break
            visited.add(current)
            current = next_by_predecessor[current]
    global_errors = list(dict.fromkeys(global_errors))
    if global_errors:
        return {"valid": False, "error": global_errors[0],
                "producer-errors": global_errors}
    supersession_links.sort(key=lambda link: (
        link[Keyword("supersedes/challenge-root")], link[Keyword("challenge/root")]
    ))

    excluded = [event for event in all_events
                if event[Keyword("event/classification")] == Keyword("excluded")]
    quarantined = [event for event in all_events
                   if event[Keyword("event/classification")] == Keyword("quarantined")]
    body = {
        Keyword("schema/version"): "prf/research-challenge-completeness.v1",
        Keyword("completeness/policy-root"): trusted_policy_root,
        Keyword("completeness/target-root"): target,
        Keyword("completeness/status"): Keyword("complete-within-declared-universe"),
        Keyword("completeness/source-receipts"): [
            {
                Keyword("source/id"): source[Keyword("source/id")],
                Keyword("source/cutoff-sequence"): source[Keyword("source/cutoff-sequence")],
                Keyword("source/cutoff-root"): source[Keyword("source/cutoff-root")],
                Keyword("source/replayed-root"): result["head"],
            }
            for source, result in replayed
        ],
        Keyword("completeness/challenge-roots"): sorted(included_set),
        Keyword("completeness/rejected-challenge-roots"): sorted({
            event[Keyword("event/challenge-root")] for event in excluded
            if event[Keyword("event/target-root")] == target
        }),
        Keyword("completeness/quarantined-challenge-roots"): sorted({
            event[Keyword("event/challenge-root")] for event in quarantined
            if event[Keyword("event/target-root")] == target
        }),
        Keyword("completeness/duplicate-challenge-roots"): sorted({
            event[Keyword("event/challenge-root")] for event in duplicates
            if event[Keyword("event/target-root")] == target
        }),
        Keyword("completeness/included-event-roots"): sorted(
            event[Keyword("event/root")] for event in included
        ),
        Keyword("completeness/excluded"): sorted(({
            Keyword("event/root"): event[Keyword("event/root")],
            Keyword("event/challenge-root"): event[Keyword("event/challenge-root")],
            Keyword("event/reason-code"): event[Keyword("event/reason-code")],
        } for event in excluded), key=lambda item: item[Keyword("event/root")]),
        Keyword("completeness/quarantined"): sorted(({
            Keyword("event/root"): event[Keyword("event/root")],
            Keyword("event/challenge-root"): event[Keyword("event/challenge-root")],
            Keyword("event/reason-code"): event[Keyword("event/reason-code")],
        } for event in quarantined), key=lambda item: item[Keyword("event/root")]),
        Keyword("completeness/duplicates"): sorted(({
            Keyword("event/root"): event[Keyword("event/root")],
            Keyword("event/alias-root"): event[Keyword("event/alias-root")],
        } for event in duplicates), key=lambda item: item[Keyword("event/root")]),
        Keyword("completeness/supersession-links"): supersession_links,
        Keyword("completeness/universe-limit"):
            "Only the required source prefixes committed by the frozen policy are covered; this does not establish universal absence of objections.",
        Keyword("completeness/operational-authority?"): False,
    }
    completeness_root = domain_hash("PRF_RESEARCH_CHALLENGE_COMPLETENESS_V1", body)
    completeness = {**body, Keyword("completeness/root"): completeness_root}
    try:
        validate_schema_payload("prf-research-challenge-completeness.v1.json", completeness)
    except Exception:
        return {"valid": False, "error": "reconstructed-completeness-schema-invalid"}
    return {"valid": True, "artifact": completeness}


def independently_verify_disposition_snapshot(
    policy_context, completeness_context, authority, dispositions, manifest,
    trusted_policy_root, trusted_authority_root, trusted_completeness_root,
    trusted_manifest_root, allow_resolved_blocked_report=False,
    allow_invalid_signature_blocked_report=False,
    allow_manifest_lineage_mismatch_blocked_report=False,
    allow_invalid_manifest_root_list_blocked_report=False,
):
    """Replay signed disposition history against separately pinned upstream roots."""
    root_pattern = re.compile(r"sha256:[0-9a-f]{64}")
    valid_root = lambda value: isinstance(value, str) and root_pattern.fullmatch(value)
    if (not isinstance(policy_context, dict)
            or not isinstance(completeness_context, dict)
            or not isinstance(authority, dict)
            or not isinstance(dispositions, list)
            or not all(isinstance(item, dict) for item in dispositions)
            or not isinstance(manifest, dict)):
        return {"valid": False, "error": "malformed-disposition-input"}
    policy_validation = independently_validate_resolution_policy(
        policy_context, trusted_policy_root
    )
    if not policy_validation["valid"]:
        return policy_validation
    authority_validation = independently_validate_disposition_authority(
        authority, trusted_authority_root
    )
    if not authority_validation["valid"]:
        return authority_validation
    try:
        validate_schema_payload("prf-research-challenge-completeness.v1.json", completeness_context)
    except Exception:
        return {"valid": False, "error": "trusted-context-schema-invalid"}
    authority_root = authority_validation["root"]
    policy_fields = {
        Keyword("schema/version"), Keyword("policy/target-root"),
        Keyword("policy/method-root"), Keyword("policy/intake-sources"),
        Keyword("policy/disposition-authority-root"),
        Keyword("policy/exception-authority-root"),
        Keyword("policy/ratification-policy-root"), Keyword("policy/root"),
    }
    policy_body = {key: value for key, value in policy_context.items()
                   if key != Keyword("policy/root")}
    reconstructed_policy_root = domain_hash(
        "PRF_RESEARCH_RESOLUTION_POLICY_V1", policy_body
    )
    completeness_fields = {
        Keyword("schema/version"), Keyword("completeness/policy-root"),
        Keyword("completeness/target-root"), Keyword("completeness/status"),
        Keyword("completeness/source-receipts"),
        Keyword("completeness/challenge-roots"),
        Keyword("completeness/rejected-challenge-roots"),
        Keyword("completeness/quarantined-challenge-roots"),
        Keyword("completeness/duplicate-challenge-roots"),
        Keyword("completeness/included-event-roots"),
        Keyword("completeness/excluded"), Keyword("completeness/quarantined"),
        Keyword("completeness/duplicates"), Keyword("completeness/supersession-links"),
        Keyword("completeness/universe-limit"),
        Keyword("completeness/operational-authority?"),
        Keyword("completeness/root"),
    }
    completeness_body = {key: value for key, value in completeness_context.items()
                         if key != Keyword("completeness/root")}
    reconstructed_completeness_root = domain_hash(
        "PRF_RESEARCH_CHALLENGE_COMPLETENESS_V1", completeness_body
    )
    if (authority.get(Keyword("authority/root")) != authority_root
            or authority_root != trusted_authority_root
            or set(policy_context) != policy_fields
            or policy_context.get(Keyword("schema/version"))
                != "prf/research-resolution-policy.v1"
            or policy_context.get(Keyword("policy/root")) != reconstructed_policy_root
            or reconstructed_policy_root != trusted_policy_root
            or policy_context.get(Keyword("policy/disposition-authority-root"))
                != trusted_authority_root
            or set(completeness_context) != completeness_fields
            or completeness_context.get(Keyword("schema/version"))
                != "prf/research-challenge-completeness.v1"
            or completeness_context.get(Keyword("completeness/status"))
                != Keyword("complete-within-declared-universe")
            or completeness_context.get(Keyword("completeness/operational-authority?")) is not False
            or completeness_context.get(Keyword("completeness/policy-root"))
                != trusted_policy_root
            or completeness_context.get(Keyword("completeness/root"))
                != reconstructed_completeness_root
            or completeness_context.get(Keyword("completeness/root"))
                != trusted_completeness_root
            or completeness_context.get(Keyword("completeness/target-root"))
                != policy_context.get(Keyword("policy/target-root"))):
        return {"valid": False, "error": "trusted-context-mismatch"}
    challenge_roots = completeness_context.get(Keyword("completeness/challenge-roots"))
    if (not isinstance(challenge_roots, list)
            or not all(valid_root(item) for item in challenge_roots)
            or len(challenge_roots) != len(set(challenge_roots))
            or challenge_roots != sorted(challenge_roots)):
        return {"valid": False, "error": "invalid-completeness-challenges"}
    disposition_fields = {
        Keyword("schema/version"), Keyword("disposition/policy-root"),
        Keyword("disposition/authority-root"), Keyword("disposition/target-root"),
        Keyword("disposition/completeness-root"), Keyword("disposition/challenge-root"),
        Keyword("disposition/status"), Keyword("disposition/sequence"),
        Keyword("disposition/reason-code"), Keyword("disposition/explanation-root"),
        Keyword("disposition/evidence-roots"), Keyword("disposition/accepted-scope-root"),
        Keyword("disposition/residual-scope-root"), Keyword("disposition/authority-role"),
        Keyword("disposition/principal-root"), Keyword("disposition/key-id"),
        Keyword("disposition/predecessor-root"),
        Keyword("disposition/superseded-by-challenge-root"),
        Keyword("disposition/duplicate-of-challenge-root"),
        Keyword("disposition/root"), Keyword("disposition/signature"),
    }
    status_values = {Keyword(value) for value in (
        "upheld", "partially-upheld", "dismissed", "inconclusive",
        "withdrawn", "superseded", "duplicate",
    )}
    seen_roots = set()
    ordered_roots = []
    disposition_errors = []
    for item in sorted(dispositions, key=lambda entry: entry.get(Keyword("disposition/sequence"), -1)):
        if set(item) != disposition_fields:
            return {"valid": False, "error": "invalid-disposition-fields"}
        try:
            validate_schema_payload("prf-research-challenge-disposition.v1.json", item)
        except ValidationError:
            # The producer deliberately emits a blocked historical report for
            # a signed :resolved label. Preserve only the status-enum failure
            # needed to reconstruct that report. A :resolved record with any
            # other malformed field must remain an immediate schema failure.
            disposition_schema = json.loads(
                (Path("framework/schemas") / "prf-research-challenge-disposition.v1.json").read_text()
            )
            schema_errors = list(Draft202012Validator(disposition_schema).iter_errors(
                _json_value(item)
            ))
            resolved_status_only = (
                len(schema_errors) == 1
                and schema_errors[0].validator == "enum"
                and list(schema_errors[0].absolute_path) == ["disposition/status"]
            )
            if (not allow_resolved_blocked_report
                    or item.get(Keyword("disposition/status")) != Keyword("resolved")
                    or not resolved_status_only):
                return {"valid": False, "error": "invalid-disposition-schema"}
        body = {key: value for key, value in item.items()
                if key not in {Keyword("disposition/root"), Keyword("disposition/signature")}}
        item_root = domain_hash("PRF_RESEARCH_CHALLENGE_DISPOSITION_V1", body)
        if (item[Keyword("schema/version")] != "prf/research-challenge-disposition.v1"
                or item[Keyword("disposition/root")] != item_root
                or item[Keyword("disposition/policy-root")] != trusted_policy_root
                or item[Keyword("disposition/authority-root")] != trusted_authority_root
                or item[Keyword("disposition/completeness-root")] != trusted_completeness_root
                or item[Keyword("disposition/target-root")]
                    != policy_context.get(Keyword("policy/target-root"))):
            return {"valid": False, "error": "disposition-binding-or-root-mismatch"}
        challenge = item[Keyword("disposition/challenge-root")]
        status = item[Keyword("disposition/status")]
        role = item[Keyword("disposition/authority-role")]
        sequence = item[Keyword("disposition/sequence")]
        if challenge not in challenge_roots:
            if (allow_resolved_blocked_report
                    and any(entry.get(Keyword("disposition/status")) == Keyword("resolved")
                            for entry in dispositions)):
                disposition_errors.append(Keyword("unknown-disposition-challenge"))
            else:
                return {"valid": False, "error": "disposition-challenge-coverage-mismatch"}
        if (status not in status_values or not isinstance(sequence, int)
                or isinstance(sequence, bool) or sequence < 1):
            if status == Keyword("resolved") and isinstance(sequence, int) and sequence >= 1:
                disposition_errors.append(Keyword("invalid-disposition-status"))
            else:
                return {"valid": False, "error": "invalid-disposition-status-or-sequence"}
        if not valid_root(item[Keyword("disposition/explanation-root")]):
            return {"valid": False, "error": "invalid-disposition-explanation"}
        reason = item[Keyword("disposition/reason-code")]
        if not isinstance(reason, Keyword) or not re.fullmatch(r"[a-z0-9-]+/[a-z0-9-]+", reason.name):
            return {"valid": False, "error": "invalid-disposition-reason"}
        evidence = item[Keyword("disposition/evidence-roots")]
        if (not valid_root(item[Keyword("disposition/principal-root")])
                or not isinstance(item[Keyword("disposition/key-id")], str)
                or not item[Keyword("disposition/key-id")]
                or not isinstance(evidence, list)
                or not all(valid_root(value) for value in evidence)
                or evidence != sorted(set(evidence))):
            return {"valid": False, "error": "invalid-disposition-evidence"}
        if status in {Keyword("upheld"), Keyword("partially-upheld"),
                      Keyword("dismissed"), Keyword("inconclusive")} and not evidence:
            return {"valid": False, "error": "missing-disposition-evidence"}
        if (status == Keyword("partially-upheld")
                and not all(valid_root(item.get(Keyword(key))) for key in (
                    "disposition/accepted-scope-root", "disposition/residual-scope-root"))):
            return {"valid": False, "error": "missing-partial-scope"}
        if (status != Keyword("partially-upheld")
                and (item[Keyword("disposition/accepted-scope-root")] is not None
                     or item[Keyword("disposition/residual-scope-root")] is not None)):
            return {"valid": False, "error": "unexpected-partial-scope"}
        predecessor = item[Keyword("disposition/predecessor-root")]
        successor = item[Keyword("disposition/superseded-by-challenge-root")]
        duplicate_of = item[Keyword("disposition/duplicate-of-challenge-root")]
        if predecessor is not None and not valid_root(predecessor):
            return {"valid": False, "error": "invalid-disposition-predecessor"}
        if status == Keyword("superseded"):
            if not valid_root(successor) or successor not in challenge_roots or successor == challenge:
                return {"valid": False, "error": "invalid-supersession-target"}
        elif successor is not None:
            return {"valid": False, "error": "unexpected-supersession-target"}
        if status == Keyword("duplicate"):
            if not valid_root(duplicate_of) or duplicate_of not in challenge_roots or duplicate_of == challenge:
                return {"valid": False, "error": "invalid-duplicate-target"}
        elif duplicate_of is not None:
            return {"valid": False, "error": "unexpected-duplicate-target"}
        signer = next((candidate for candidate in
                       authority.get(Keyword("authority/disposition-signers"), [])
                       if candidate.get(Keyword("authority/principal-root"))
                           == item[Keyword("disposition/principal-root")]
                       and candidate.get(Keyword("authority/key-id"))
                           == item[Keyword("disposition/key-id")]
                       and candidate.get(Keyword("authority/role")) == role), None)
        if signer is None:
            return {"valid": False, "error": "unauthorized-disposition-signer"}
        if status not in signer.get(Keyword("authority/allowed-dispositions"), []):
            if status == Keyword("resolved"):
                disposition_errors.append(Keyword("disposition-not-permitted-for-signer"))
            else:
                return {"valid": False, "error": "unauthorized-disposition-signer"}
        valid_from = signer[Keyword("authority/valid-from-sequence")]
        revoked_from = signer[Keyword("authority/revoked-from-sequence")]
        if sequence < valid_from or (revoked_from is not None and sequence >= revoked_from):
            return {"valid": False, "error": "inactive-disposition-key"}
        if status == Keyword("withdrawn"):
            if (role != Keyword("claimant") or challenge not in signer.get(
                    Keyword("authority/challenge-roots"), [])):
                return {"valid": False, "error": "unauthorized-claimant-withdrawal"}
        elif role == Keyword("claimant"):
            return {"valid": False, "error": "claimant-review-disposition"}
        public_lines = signer[Keyword("authority/public-key-content")].splitlines()
        public_der = base64.b64decode("".join(
            line for line in public_lines if not line.startswith("-----")
        ))
        try:
            VerifyKey(public_der[-32:]).verify(
                item_root[7:].encode("ascii"),
                bytes.fromhex(item[Keyword("disposition/signature")]),
            )
        except Exception:
            if allow_invalid_signature_blocked_report:
                disposition_errors.append(Keyword("invalid-disposition-signature"))
            else:
                return {"valid": False, "error": "invalid-disposition-signature"}
        if item_root in seen_roots:
            return {"valid": False, "error": "duplicate-disposition-root"}
        seen_roots.add(item_root)
        ordered_roots.append((sequence, item_root))
    by_challenge = {}
    by_root = {}
    for item in dispositions:
        by_challenge.setdefault(item[Keyword("disposition/challenge-root")], []).append(item)
        by_root[item[Keyword("disposition/root")]] = item
    if not disposition_errors and set(by_challenge) != set(challenge_roots):
        return {"valid": False, "error": "disposition-coverage-incomplete"}
    ordered_sequences = sorted(sequence for sequence, _ in ordered_roots)
    if ordered_sequences != list(range(1, len(dispositions) + 1)):
        return {"valid": False, "error": "disposition-sequence-not-contiguous"}
    terminal_by_challenge = {}
    for challenge, records in by_challenge.items():
        children = {}
        for record in records:
            predecessor = record[Keyword("disposition/predecessor-root")]
            if predecessor is not None:
                parent = by_root.get(predecessor)
                if (parent is None
                        or parent[Keyword("disposition/challenge-root")] != challenge):
                    return {"valid": False, "error": "broken-disposition-lineage"}
                children.setdefault(predecessor, []).append(record)
        if any(len(descendants) != 1 for descendants in children.values()):
            return {"valid": False, "error": "forked-disposition-lineage"}
        starts = [record for record in records
                  if record[Keyword("disposition/predecessor-root")] is None]
        if len(starts) != 1:
            return {"valid": False, "error": "invalid-disposition-lineage"}
        current = starts[0]
        visited = set()
        while current[Keyword("disposition/root")] not in visited:
            current_root = current[Keyword("disposition/root")]
            visited.add(current_root)
            descendants = children.get(current_root, [])
            if not descendants:
                break
            next_record = descendants[0]
            if next_record[Keyword("disposition/sequence")] <= current[Keyword("disposition/sequence")]:
                return {"valid": False, "error": "nonmonotonic-disposition-lineage"}
            current = next_record
        if visited != {record[Keyword("disposition/root")] for record in records}:
            return {"valid": False, "error": "disconnected-disposition-lineage"}
        terminal_by_challenge[challenge] = current

    supersession_links = completeness_context.get(
        Keyword("completeness/supersession-links"), []
    )
    supersession_by_challenge = {}
    for link in supersession_links:
        predecessor = link.get(Keyword("supersedes/challenge-root"))
        successor = link.get(Keyword("challenge/root"))
        if (predecessor not in challenge_roots or successor not in challenge_roots
                or predecessor == successor or predecessor in supersession_by_challenge):
            return {"valid": False, "error": "invalid-completeness-supersession-links"}
        supersession_by_challenge[predecessor] = successor
    for challenge, terminal in terminal_by_challenge.items():
        status = terminal[Keyword("disposition/status")]
        successor = terminal[Keyword("disposition/superseded-by-challenge-root")]
        if ((challenge in supersession_by_challenge
             and (status != Keyword("superseded")
                  or successor != supersession_by_challenge[challenge]))
                or (status == Keyword("superseded")
                    and supersession_by_challenge.get(challenge) != successor)):
            return {"valid": False, "error": "supersession-disposition-mismatch"}

    manifest_fields = {
        Keyword("schema/version"), Keyword("manifest/policy-root"),
        Keyword("manifest/authority-root"), Keyword("manifest/target-root"),
        Keyword("manifest/completeness-root"), Keyword("manifest/cutoff-label"),
        Keyword("manifest/cutoff-sequence"), Keyword("manifest/disposition-roots"),
        Keyword("manifest/authority-principal-root"), Keyword("manifest/key-id"),
        Keyword("manifest/root"), Keyword("manifest/signature"),
    }
    if (set(manifest) != manifest_fields
            or manifest.get(Keyword("schema/version"))
                != "prf/research-challenge-disposition-manifest.v1"):
        return {"valid": False, "error": "invalid-manifest-fields"}
    invalid_manifest_root_list = False
    try:
        validate_schema_payload("prf-research-challenge-disposition-manifest.v1.json", manifest)
    except ValidationError:
        manifest_schema = json.loads(
            (Path("framework/schemas")
             / "prf-research-challenge-disposition-manifest.v1.json").read_text()
        )
        schema_errors = list(Draft202012Validator(manifest_schema).iter_errors(
            _json_value(manifest)
        ))
        invalid_manifest_root_list = (
            allow_invalid_manifest_root_list_blocked_report
            and bool(schema_errors)
            and all(list(error.absolute_path)[:1] == ["manifest/disposition-roots"]
                    for error in schema_errors)
        )
        if not invalid_manifest_root_list:
            return {"valid": False, "error": "invalid-manifest-schema"}
    except Exception:
        return {"valid": False, "error": "invalid-manifest-schema"}
    manifest_body = {key: value for key, value in manifest.items()
                     if key not in {Keyword("manifest/root"), Keyword("manifest/signature")}}
    manifest_root = domain_hash(
        "PRF_RESEARCH_CHALLENGE_DISPOSITION_MANIFEST_V1", manifest_body
    )
    sorted_roots = [value for _, value in sorted(ordered_roots)]
    manifest_cutoff = manifest.get(Keyword("manifest/cutoff-sequence"))
    manifest_disposition_roots = manifest.get(Keyword("manifest/disposition-roots"))
    lineage_errors = []
    if invalid_manifest_root_list:
        lineage_errors.append(Keyword("invalid-disposition-root-list"))
    else:
        if manifest_cutoff != len(dispositions):
            lineage_errors.append(Keyword("disposition-cutoff-sequence-mismatch"))
        if manifest_disposition_roots != sorted_roots:
            lineage_errors.append(Keyword("manifest-disposition-order-mismatch"))
        if set(manifest_disposition_roots) != set(sorted_roots):
            lineage_errors.append(Keyword("manifest-disposition-set-mismatch"))
    manifest_binding_invalid = (manifest.get(Keyword("manifest/root")) != manifest_root
            or manifest_root != trusted_manifest_root
            or manifest.get(Keyword("manifest/policy-root")) != trusted_policy_root
            or manifest.get(Keyword("manifest/authority-root")) != trusted_authority_root
            or manifest.get(Keyword("manifest/target-root"))
                != policy_context.get(Keyword("policy/target-root"))
            or manifest.get(Keyword("manifest/completeness-root")) != trusted_completeness_root
            or not isinstance(manifest.get(Keyword("manifest/cutoff-label")), str)
            or not manifest[Keyword("manifest/cutoff-label")].strip()
            or not isinstance(manifest.get(Keyword("manifest/cutoff-sequence")), int)
            or isinstance(manifest.get(Keyword("manifest/cutoff-sequence")), bool)
            or (not invalid_manifest_root_list
                and (not isinstance(manifest_disposition_roots, list)
                     or len(manifest_disposition_roots)
                         != len(set(manifest_disposition_roots)))))
    if (manifest_binding_invalid
            or (lineage_errors and not allow_manifest_lineage_mismatch_blocked_report)):
        return {"valid": False, "error": "manifest-binding-cutoff-or-order-mismatch"}
    manifest_signer = next((candidate for candidate in
                            authority.get(Keyword("authority/disposition-signers"), [])
                            if candidate.get(Keyword("authority/principal-root"))
                                == manifest.get(Keyword("manifest/authority-principal-root"))
                            and candidate.get(Keyword("authority/key-id"))
                                == manifest.get(Keyword("manifest/key-id"))
                            and candidate.get(Keyword("authority/role"))
                                == Keyword("disposition-reviewer")), None)
    if manifest_signer is None:
        return {"valid": False, "error": "unauthorized-manifest-signer"}
    cutoff = manifest[Keyword("manifest/cutoff-sequence")]
    revoked_from = manifest_signer[Keyword("authority/revoked-from-sequence")]
    if (cutoff < manifest_signer[Keyword("authority/valid-from-sequence")]
            or (revoked_from is not None and cutoff >= revoked_from)):
        return {"valid": False, "error": "inactive-manifest-key"}
    public_lines = manifest_signer[Keyword("authority/public-key-content")].splitlines()
    public_der = base64.b64decode("".join(
        line for line in public_lines if not line.startswith("-----")
    ))
    try:
        VerifyKey(public_der[-32:]).verify(
            manifest_root[7:].encode("ascii"),
            bytes.fromhex(manifest[Keyword("manifest/signature")]),
        )
    except Exception:
        if allow_invalid_signature_blocked_report:
            disposition_errors.append(Keyword("invalid-disposition-manifest-signature"))
        else:
            return {"valid": False, "error": "invalid-manifest-signature"}
    if lineage_errors and not disposition_errors:
        return {"valid": False, "error": lineage_errors[0].name,
                "errors": lineage_errors,
                "effective-dispositions": None}
    return {"valid": not disposition_errors, "errors": disposition_errors,
            "effective-dispositions": {
        challenge: item[Keyword("disposition/root")]
        for challenge, item in terminal_by_challenge.items()
    }}


def independently_verify_accepted_risk_exception(
    policy, completeness, disposition_inputs, exception_authority, exception,
    trusted_policy_root, trusted_completeness_root,
    trusted_exception_authority_root, trusted_exception_cutoff_sequence,
):
    """Verify a scoped 2-of-3 exception against the independently replayed disposition set."""
    root_pattern = re.compile(r"sha256:[0-9a-f]{64}")
    valid_root = lambda value: isinstance(value, str) and root_pattern.fullmatch(value)
    if (not isinstance(policy, dict) or not isinstance(completeness, dict)
            or not isinstance(disposition_inputs, dict)
            or not isinstance(exception, dict)):
        return {"valid": False, "error": "malformed-exception-input"}
    policy_validation = independently_validate_resolution_policy(policy, trusted_policy_root)
    if not policy_validation["valid"]:
        return policy_validation
    try:
        validate_schema_payload("prf-research-challenge-completeness.v1.json", completeness)
    except Exception:
        return {"valid": False, "error": "invalid-completeness-schema"}
    completeness_body = {key: value for key, value in completeness.items()
                         if key != Keyword("completeness/root")}
    completeness_root = domain_hash(
        "PRF_RESEARCH_CHALLENGE_COMPLETENESS_V1", completeness_body
    )
    if (completeness.get(Keyword("completeness/root")) != completeness_root
            or completeness_root != trusted_completeness_root
            or completeness.get(Keyword("completeness/policy-root")) != trusted_policy_root
            or completeness.get(Keyword("completeness/target-root"))
                != policy.get(Keyword("policy/target-root"))):
        return {"valid": False, "error": "untrusted-completeness-context"}
    authority_validation = independently_validate_exception_authority(
        exception_authority, trusted_exception_authority_root
    )
    if not authority_validation["valid"]:
        return authority_validation
    if (policy.get(Keyword("policy/exception-authority-root"))
            != trusted_exception_authority_root
            or exception.get(Keyword("exception/authority-root"))
                != trusted_exception_authority_root):
        return {"valid": False, "error": "untrusted-exception-authority-root"}

    disposition_verification = independently_verify_disposition_snapshot(
        policy,
        completeness,
        disposition_inputs.get("authority"),
        disposition_inputs.get("dispositions"),
        disposition_inputs.get("manifest"),
        trusted_policy_root,
        disposition_inputs.get("trusted-authority-root"),
        trusted_completeness_root,
        disposition_inputs.get("trusted-manifest-root"),
    )
    if not disposition_verification["valid"]:
        return {"valid": False, "error": "unverified-disposition-set",
                "detail": disposition_verification.get("error")}
    if (disposition_inputs.get("trusted-authority-root")
            != policy.get(Keyword("policy/disposition-authority-root"))):
        return {"valid": False, "error": "disposition-policy-context-mismatch"}

    exception_fields = {
        Keyword("schema/version"), Keyword("exception/policy-root"),
        Keyword("exception/authority-root"), Keyword("exception/target-root"),
        Keyword("exception/completeness-root"), Keyword("exception/challenge-root"),
        Keyword("exception/disposition-root"), Keyword("exception/impact-root"),
        Keyword("exception/affected-scope-root"), Keyword("exception/evidence-roots"),
        Keyword("exception/limitations-root"), Keyword("exception/review-condition-root"),
        Keyword("exception/sequence"), Keyword("exception/expires-at-sequence"),
        Keyword("exception/approvals"), Keyword("exception/root"),
    }
    if set(exception) != exception_fields:
        return {"valid": False, "error": "invalid-accepted-risk-fields"}
    try:
        validate_schema_payload("prf-research-challenge-accepted-risk.v1.json", exception)
    except Exception:
        return {"valid": False, "error": "invalid-accepted-risk-schema"}
    exception_body = {key: value for key, value in exception.items()
                      if key != Keyword("exception/root")}
    root_body = {
        **exception_body,
        Keyword("exception/approvals"): [
            {key: value for key, value in approval.items()
             if key != Keyword("approval/signature")}
            for approval in exception[Keyword("exception/approvals")]
        ],
    }
    exception_root = domain_hash("PRF_RESEARCH_CHALLENGE_ACCEPTED_RISK_V1", root_body)
    if exception.get(Keyword("exception/root")) != exception_root:
        return {"valid": False, "error": "accepted-risk-root-mismatch"}

    challenge = exception[Keyword("exception/challenge-root")]
    disposition_root = exception[Keyword("exception/disposition-root")]
    effective_root = disposition_verification["effective-dispositions"].get(challenge)
    disposition = next((item for item in disposition_inputs["dispositions"]
                        if item.get(Keyword("disposition/root")) == effective_root), None)
    if (exception.get(Keyword("exception/policy-root")) != trusted_policy_root
            or exception.get(Keyword("exception/target-root"))
                != policy.get(Keyword("policy/target-root"))
            or exception.get(Keyword("exception/completeness-root"))
                != trusted_completeness_root
            or challenge not in completeness.get(Keyword("completeness/challenge-roots"), [])
            or disposition is None or disposition_root != effective_root
            or disposition.get(Keyword("disposition/challenge-root")) != challenge
            or disposition.get(Keyword("disposition/status")) not in {
                Keyword("upheld"), Keyword("partially-upheld"), Keyword("inconclusive")
            }):
        return {"valid": False, "error": "accepted-risk-not-bound-to-unresolved-disposition"}

    sequence = exception[Keyword("exception/sequence")]
    expiry = exception[Keyword("exception/expires-at-sequence")]
    if (not isinstance(sequence, int) or isinstance(sequence, bool)
            or not isinstance(expiry, int) or isinstance(expiry, bool)
            or not isinstance(trusted_exception_cutoff_sequence, int)
            or isinstance(trusted_exception_cutoff_sequence, bool)
            or not (1 <= sequence <= trusted_exception_cutoff_sequence <= expiry)):
        return {"valid": False, "error": "accepted-risk-expired-or-invalid-sequence"}
    for field in ("exception/impact-root", "exception/affected-scope-root",
                  "exception/limitations-root", "exception/review-condition-root"):
        if not valid_root(exception[Keyword(field)]):
            return {"valid": False, "error": "invalid-accepted-risk-root-field"}
    evidence = exception[Keyword("exception/evidence-roots")]
    if (not evidence or not all(valid_root(item) for item in evidence)
            or evidence != sorted(set(evidence))):
        return {"valid": False, "error": "invalid-exception-evidence-roots"}
    if (disposition[Keyword("disposition/status")] == Keyword("partially-upheld")
            and exception[Keyword("exception/affected-scope-root")]
                != disposition[Keyword("disposition/residual-scope-root")]):
        return {"valid": False, "error": "accepted-risk-does-not-cover-exact-residual-scope"}

    signer_by_identity = {
        (item[Keyword("exception-authority/principal-root")],
         item[Keyword("exception-authority/key-id")]): item
        for item in exception_authority[Keyword("exception-authority/signers")]
    }
    approvals = exception[Keyword("exception/approvals")]
    approval_principals = [approval[Keyword("approval/principal-root")]
                           for approval in approvals]
    if (not 2 <= len(approvals) <= 3
            or approval_principals != sorted(set(approval_principals))):
        return {"valid": False, "error": "exception-approvals-must-be-distinct-and-canonical"}
    if any(principal == disposition[Keyword("disposition/principal-root")]
           for principal in approval_principals):
        return {"valid": False, "error": "exception-approver-must-be-independent-of-disposition-reviewer"}
    for approval in approvals:
        signer = signer_by_identity.get((
            approval[Keyword("approval/principal-root")],
            approval[Keyword("approval/key-id")],
        ))
        if signer is None:
            return {"valid": False, "error": "missing-exception-authority"}
        revoked = signer[Keyword("exception-authority/revoked-from-sequence")]
        if (challenge not in signer[Keyword("exception-authority/challenge-roots")]
                or sequence < signer[Keyword("exception-authority/valid-from-sequence")]
                or (revoked is not None and sequence >= revoked)):
            return {"valid": False, "error": "invalid-exception-approval-scope-or-sequence"}
        public_lines = signer[Keyword("exception-authority/public-key-content")].splitlines()
        public_der = base64.b64decode("".join(
            line for line in public_lines if not line.startswith("-----")
        ))
        try:
            VerifyKey(public_der[-32:]).verify(
                exception_root[7:].encode("ascii"),
                bytes.fromhex(approval[Keyword("approval/signature")]),
            )
        except Exception:
            return {"valid": False, "error": "invalid-exception-approval-signature"}
    artifact = {
        Keyword("schema/version"): "prf/research-accepted-risk-verification.v1",
        Keyword("verification/policy-root"): trusted_policy_root,
        Keyword("verification/exception-authority-root"): trusted_exception_authority_root,
        Keyword("verification/target-root"): policy.get(Keyword("policy/target-root")),
        Keyword("verification/completeness-root"): trusted_completeness_root,
        Keyword("verification/challenge-root"): challenge,
        Keyword("verification/disposition-root"): disposition_root,
        Keyword("verification/exception-root"): exception_root,
        Keyword("verification/cutoff-sequence"): trusted_exception_cutoff_sequence,
        Keyword("verification/operational-authority?"): False,
    }
    try:
        validate_schema_payload("prf-research-accepted-risk-verification.v1.json", artifact)
    except Exception:
        return {"valid": False, "error": "invalid-accepted-risk-verification-artifact"}
    return {"valid": True, "artifact": artifact}


def independently_derive_unresolved_dispositions(
    terminal_roots, dispositions, exception_roots, remediation_roots,
):
    disposition_by_root = {
        item[Keyword("disposition/root")]: item for item in dispositions
    }
    unresolved_statuses = {
        Keyword("upheld"), Keyword("partially-upheld"), Keyword("inconclusive")
    }
    return [
        {Keyword("challenge/root"): challenge, Keyword("disposition/status"): status}
        for challenge, disposition_root in sorted(terminal_roots.items())
        for status in [disposition_by_root[disposition_root][Keyword("disposition/status")]]
        if status in unresolved_statuses
        and challenge not in exception_roots
        and challenge not in remediation_roots
    ]


def independently_verify_closed_report(persisted, inputs):
    """Reconstruct a successful historical closure report from retained evidence.

    It reconstructs successful outcomes and the canonical empty-input blocked
    report. Other blocked outcomes remain fail-closed until every producer
    error vocabulary is independently reconstructed.
    """
    if not isinstance(persisted, dict) or not isinstance(inputs, dict):
        return {"valid": False, "error": "malformed-closure-input"}
    try:
        validate_schema_payload("prf-research-resolution-closure-report.v1.json", persisted)
    except Exception:
        return {"valid": False, "error": "invalid-closure-report-schema"}
    if not inputs:
        empty_blocked_report = {
            Keyword("schema/version"): "prf/research-resolution-closure-report.v1",
            Keyword("closure/status"): Keyword("blocked"),
            Keyword("closure/policy-root"): None,
            Keyword("closure/target-root"): None,
            Keyword("closure/completeness-root"): None,
            Keyword("closure/disposition-manifest-root"): None,
            Keyword("closure/ratification-root"): None,
            Keyword("closure/accepted-risk-exception-roots"): [],
            Keyword("closure/accepted-risk-exception-errors"): [],
            Keyword("closure/remediation-verification-roots"): [],
            Keyword("closure/remediation-verification-errors"): [],
            Keyword("closure/method-verification-roots"): [],
            Keyword("closure/method-verification-errors"):
                [Keyword("method-verification-required")],
            Keyword("closure/unresolved-dispositions"): [],
            Keyword("closure/blockers"): [
                Keyword(value) for value in (
                    "empty-or-invalid-disposition-authorities",
                    "empty-or-invalid-required-source-universe",
                    "invalid-authority-fields",
                    "invalid-disposition-authority-root",
                    "invalid-exception-authority-root",
                    "invalid-policy-fields",
                    "invalid-policy-method-root",
                    "invalid-policy-target-root",
                    "invalid-ratification-policy-root",
                    "invalid-source-history-map",
                    "method-provenance-and-independent-verification-not-qualified",
                    "missing-ratification-inputs",
                    "unsupported-authority-schema",
                    "unsupported-policy-schema",
                )
            ],
            Keyword("closure/root"): None,
            Keyword("closure/operational-authority?"): False,
        }
        empty_blocked_report[Keyword("report/root")] = domain_hash(
            "PRF_RESEARCH_RESOLUTION_CLOSURE_REPORT_V1", empty_blocked_report
        )
        return {"valid": persisted == empty_blocked_report,
                "artifact": empty_blocked_report,
                "error": None if persisted == empty_blocked_report
                else "closure-report-reconstruction-mismatch"}

    required_input_fields = (
        "policy", "trusted-policy-root", "disposition-authority",
        "trusted-disposition-authority-root", "dispositions",
        "disposition-manifest", "trusted-disposition-manifest-root",
        "ratification-inputs", "exception-authority",
        "trusted-exception-authority-root", "trusted-exception-cutoff-sequence",
        "trusted-method-verifier-root",
    )
    missing_input_fields = [field for field in required_input_fields if field not in inputs]
    if missing_input_fields:
        return {"valid": False, "error": "missing-closure-input-fields",
                "fields": missing_input_fields}
    ratification_inputs = inputs["ratification-inputs"]
    if not isinstance(ratification_inputs, dict):
        return {"valid": False, "error": "malformed-ratification-inputs"}
    if persisted.get(Keyword("closure/status")) not in {
        Keyword("closed"), Keyword("closed-with-accepted-exceptions"),
        Keyword("blocked"),
    }:
        return {"valid": False, "error": "blocked-reports-not-yet-independently-reconstructed"}

    optional_record_vectors = {}
    for field in ("accepted-risk-exceptions", "remediation-verification-inputs",
                  "method-verification-inputs"):
        records = inputs.get(field)
        if records is None:
            records = []
        if not isinstance(records, list):
            return {"valid": False, "error": "malformed-closure-record-vector",
                    "field": field}
        optional_record_vectors[field] = records

    policy = inputs["policy"]
    if not isinstance(policy, dict):
        return {"valid": False, "error": "malformed-closure-policy"}
    trusted_policy_root = inputs["trusted-policy-root"]
    completeness_policy_root = inputs.get("completeness-trusted-policy-root")
    if completeness_policy_root is None:
        completeness_policy_root = policy.get(Keyword("policy/root"))
    completeness_result = independently_verify_source_universe(
        policy, completeness_policy_root, inputs.get("source-histories")
    )
    completeness_errors = []
    completeness = None
    trusted_completeness_root = None
    if completeness_result["valid"]:
        replayed_completeness = completeness_result["artifact"]
        if inputs.get("completeness") == replayed_completeness:
            completeness = replayed_completeness
            trusted_completeness_root = completeness[Keyword("completeness/root")]
        else:
            # The Clojure producer continues deriving the closure report when
            # a persisted completeness artifact differs from trusted replay.
            # Keep the artifact out of downstream authority bindings and
            # reconstruct the resulting blocked report instead of returning
            # early on this ordinary tamper case.
            completeness_errors = [Keyword("completeness-artifact-mismatch")]
    elif completeness_result.get("source-errors"):
        completeness_errors = [
            Keyword(f"{failure['source/id']}-{error}")
            for failure in completeness_result["source-errors"]
            for error in failure["producer-errors"]
        ]
    elif completeness_result.get("producer-errors"):
        source_id = completeness_result.get("source/id")
        producer_errors = completeness_result.get("producer-errors")
        if not isinstance(producer_errors, list) or not producer_errors:
            return {"valid": False, "error": "independent-completeness-replay-failed",
                    "detail": completeness_result.get("error")}
        if isinstance(source_id, str) and source_id:
            completeness_errors = [Keyword(f"{source_id}-{error}")
                                   for error in producer_errors]
        else:
            completeness_errors = [Keyword(error) for error in producer_errors]
    elif completeness_result.get("error") == "cutoff-count-mismatch":
        source_id = completeness_result.get("source/id")
        if not isinstance(source_id, str) or not source_id:
            return {"valid": False, "error": "independent-completeness-replay-failed",
                    "detail": completeness_result.get("error")}
        completeness_errors = [
            Keyword(f"{source_id}-cutoff-count-mismatch"),
            Keyword(f"{source_id}-cutoff-root-mismatch"),
        ]
    elif completeness_result.get("error") == "untrusted-policy-root":
        completeness_errors = [Keyword("untrusted-policy-root")]
    elif completeness_result.get("error") == "policy-root-mismatch":
        completeness_errors = [Keyword("policy-root-mismatch")]
    elif completeness_result.get("error") == "invalid-policy-fields":
        completeness_errors = [Keyword("invalid-policy-fields")]
    elif completeness_result.get("error") == "unsupported-policy-schema":
        completeness_errors = [Keyword("unsupported-policy-schema")]
    elif completeness_result.get("error") == "invalid-source-policy":
        completeness_errors = [Keyword("invalid-source-policy")]
    elif completeness_result.get("error") == "noncanonical-source-order":
        completeness_errors = [Keyword("noncanonical-source-order")]
    elif completeness_result.get("error") == "duplicate-source-id":
        completeness_errors = [Keyword("duplicate-source-id")]
    elif completeness_result.get("error") in {
        "invalid-source-fields", "invalid-source-key-fields",
        "noncanonical-or-duplicate-source-keys",
    }:
        completeness_errors = [Keyword("invalid-source-policy")]
    elif completeness_result.get("error") == "invalid-policy-root-field":
        root_errors = []
        for field, error in (
            ("policy/target-root", "invalid-policy-target-root"),
            ("policy/method-root", "invalid-policy-method-root"),
            ("policy/disposition-authority-root", "invalid-disposition-authority-root"),
            ("policy/exception-authority-root", "invalid-exception-authority-root"),
            ("policy/ratification-policy-root", "invalid-ratification-policy-root"),
        ):
            if not re.fullmatch(r"sha256:[0-9a-f]{64}", str(policy.get(Keyword(field)))):
                root_errors.append(Keyword(error))
        completeness_errors = root_errors
    elif completeness_result.get("error") == "source-history-universe-mismatch":
        policy_sources = policy.get(Keyword("policy/intake-sources"), [])
        required_ids = {item.get(Keyword("source/id")) for item in policy_sources}
        supplied_histories = inputs.get("source-histories")
        supplied_ids = set(supplied_histories) if isinstance(supplied_histories, dict) else set()
        missing_ids = required_ids - supplied_ids
        extra_ids = supplied_ids - required_ids
        if not isinstance(supplied_histories, dict):
            completeness_errors.append(Keyword("invalid-source-history-map"))
            for source in policy_sources:
                source_id = source.get(Keyword("source/id"))
                if source.get(Keyword("source/cutoff-sequence")) != 0:
                    completeness_errors.append(
                        Keyword(f"{source_id}-cutoff-count-mismatch")
                    )
                completeness_errors.append(
                    Keyword(f"{source_id}-missing-required-source-history")
                )
        else:
            if extra_ids:
                completeness_errors.append(Keyword("undeclared-source-history"))
            for source in policy_sources:
                source_id = source.get(Keyword("source/id"))
                if source_id not in missing_ids:
                    continue
                if source.get(Keyword("source/cutoff-sequence")) != 0:
                    completeness_errors.append(
                        Keyword(f"{source_id}-cutoff-count-mismatch")
                    )
                completeness_errors.append(
                    Keyword(f"{source_id}-missing-required-source-history")
                )
    else:
        return {"valid": False, "error": "independent-completeness-replay-failed",
                "detail": completeness_result.get("error")}

    authority = inputs["disposition-authority"]
    trusted_authority_root = inputs["trusted-disposition-authority-root"]
    dispositions = inputs["dispositions"]
    manifest = inputs["disposition-manifest"]
    trusted_manifest_root = inputs["trusted-disposition-manifest-root"]
    if completeness is None:
        disposition_errors = list(completeness_errors)
        if (policy.get(Keyword("policy/root")) != trusted_policy_root
                or policy.get(Keyword("policy/disposition-authority-root"))
                    != inputs.get("trusted-disposition-authority-root")):
            disposition_errors.append(Keyword("untrusted-policy-or-authority-root"))
        disposition_result = {"valid": False, "errors": disposition_errors,
                              "effective-dispositions": None}
        reconstructable_resolved_status = False
        reconstructable_trust_failure = False
        reconstructable_disposition_failure = False
    else:
        disposition_result = independently_verify_disposition_snapshot(
            policy, completeness, authority, dispositions, manifest,
            trusted_policy_root, trusted_authority_root, trusted_completeness_root,
            trusted_manifest_root, allow_resolved_blocked_report=True,
            allow_invalid_signature_blocked_report=True,
            allow_manifest_lineage_mismatch_blocked_report=True,
            allow_invalid_manifest_root_list_blocked_report=True,
        )
        if disposition_result.get("error") in {
            "untrusted-policy-root", "untrusted-disposition-authority-root",
            "untrusted-authority-root",
        }:
            disposition_result = {
                "valid": False,
                "errors": [Keyword("untrusted-policy-or-authority-root")],
                "effective-dispositions": None,
            }
        reconstructable_trust_failure = (
            not disposition_result["valid"]
            and disposition_result.get("errors") == [
                Keyword("untrusted-policy-or-authority-root")
            ]
        )
        reconstructable_disposition_failure = (
            not disposition_result["valid"]
            and disposition_result.get("errors") in ([
                Keyword("invalid-disposition-signature")
            ], [Keyword("invalid-disposition-manifest-signature")], [
                Keyword("disposition-cutoff-sequence-mismatch")
            ], [Keyword("invalid-disposition-root-list")
            ], [Keyword("manifest-disposition-order-mismatch"),
                Keyword("manifest-disposition-set-mismatch")], [
                Keyword("manifest-disposition-order-mismatch")
            ])
            or (not disposition_result["valid"] and disposition_result.get("error")
                in {"invalid-disposition-signature", "invalid-manifest-signature"})
        )
        reconstructable_resolved_status = (
        not disposition_result["valid"]
        and set(disposition_result.get("errors", [])) <= {
            Keyword("unknown-disposition-challenge"),
            Keyword("invalid-disposition-status"),
            Keyword("disposition-not-permitted-for-signer"),
        }
        and Keyword("invalid-disposition-status") in disposition_result.get("errors", [])
        and Keyword("disposition-not-permitted-for-signer") in disposition_result.get("errors", [])
        and any(item.get(Keyword("disposition/status")) == Keyword("resolved")
                for item in dispositions)
        )
        if (not disposition_result["valid"] and not reconstructable_resolved_status
                and not reconstructable_trust_failure
                and not reconstructable_disposition_failure):
            return {"valid": False, "error": "independent-disposition-replay-failed",
                    "detail": disposition_result.get("error")}
    disposition_inputs = {
        "authority": authority, "dispositions": dispositions, "manifest": manifest,
        "trusted-authority-root": trusted_authority_root,
        "trusted-manifest-root": trusted_manifest_root,
    }

    ratification_inputs = inputs["ratification-inputs"]
    missing_ratification_fields = [field for field in (
        "target", "policy", "contributions", "key-bindings",
    ) if field not in ratification_inputs]
    malformed_ratification_errors = []
    if missing_ratification_fields == ["policy", "contributions", "key-bindings"]:
        # Match the producer's typed reconstruction for a target-only nested
        # input: nil policy validation emits every independent policy error,
        # followed by the target/policy-root mismatch.
        malformed_ratification_errors = [Keyword(value) for value in (
            "policy-unsupported-policy-schema", "policy-invalid-policy-id",
            "policy-invalid-policy-authority-root", "policy-invalid-eligible-principals",
            "policy-empty-eligible-principals", "policy-invalid-threshold",
            "policy-invalid-dissent-policy", "policy-invalid-challenge-policy",
            "target-policy-mismatch",
        )]
        ratification_result = {"valid": False, "error": "invalid-inputs"}
    elif missing_ratification_fields:
        return {"valid": False, "error": "missing-ratification-input-fields",
                "fields": missing_ratification_fields}
    else:
        ratification_result = independently_reconstruct_ratification(
            ratification_inputs["target"], ratification_inputs["policy"],
            ratification_inputs["contributions"], ratification_inputs["key-bindings"],
        )
    if not ratification_result["valid"] and not malformed_ratification_errors:
        return {"valid": False, "error": "independent-ratification-replay-failed",
                "detail": ratification_result.get("error")}
    reconstructed_ratification = (ratification_result["artifact"]
                                  if ratification_result["valid"] else None)
    ratification = inputs.get("ratification-artifact")
    ratification_errors = list(malformed_ratification_errors)
    ratification_valid = (
        isinstance(ratification, dict)
        and isinstance(ratification_inputs, dict)
        and ratification == reconstructed_ratification
    )
    if not isinstance(ratification, dict) or not isinstance(ratification_inputs, dict):
        ratification_errors.append(Keyword("missing-ratification-inputs"))
    elif not ratification_valid and not malformed_ratification_errors:
        ratification_errors.extend((
            Keyword("ratification-mismatch"),
            Keyword("ratification-root-mismatch"),
        ))
    ratified = (ratification_valid
            and ratification[Keyword("ratification/status")] in {
            Keyword("ratified"), Keyword("ratified-with-dissent")
        }
            and ratification[Keyword("ratification/policy-root")]
                == policy[Keyword("policy/ratification-policy-root")]
            and ratification[Keyword("ratification/target-root")]
                == policy[Keyword("policy/target-root")]
            and ratification_inputs["target"][Keyword("target/root")]
                == policy[Keyword("policy/target-root")])
    if ratification_valid and not ratified:
        ratification_errors.append(Keyword(
            "ratification-target-policy-or-status-mismatch"
        ))

    exception_authority = inputs["exception-authority"]
    trusted_exception_authority_root = inputs["trusted-exception-authority-root"]
    exception_records = optional_record_vectors["accepted-risk-exceptions"]
    exception_roots = {}
    exception_errors = []
    exception_groups = {}
    for exception in exception_records:
        challenge = (exception.get(Keyword("exception/challenge-root"))
                    if isinstance(exception, dict) else None)
        group_key = stable_group_key(challenge)
        grouped_record = {"challenge": challenge, "root": None}
        exception_groups.setdefault(group_key, []).append(grouped_record)
        if not isinstance(exception, dict):
            exception_errors.append({
                Keyword("accepted-risk-exception-invalid"): None,
                Keyword("errors"): [Keyword(error) for error in (
                    "untrusted-exception-authority-root",
                    "invalid-accepted-risk-fields",
                    "unsupported-accepted-risk-schema",
                    "accepted-risk-policy-mismatch",
                    "accepted-risk-target-mismatch",
                    "accepted-risk-completeness-mismatch",
                    "accepted-risk-unknown-challenge",
                    "accepted-risk-not-bound-to-unresolved-disposition",
                    "accepted-risk-expired-or-invalid-sequence",
                    "invalid-exception-impact-root",
                    "invalid-exception-affected-scope-root",
                    "invalid-exception-evidence-roots",
                    "invalid-exception-limitations-root",
                    "invalid-exception-review-condition-root",
                    "exception-requires-two-of-three-approvals",
                    "accepted-risk-root-mismatch",
                )],
            })
            continue
        if not exception:
            exception_errors.append({
                Keyword("accepted-risk-exception-invalid"): None,
                Keyword("errors"): [Keyword(error) for error in (
                    "untrusted-exception-authority-root",
                    "invalid-accepted-risk-fields",
                    "unsupported-accepted-risk-schema",
                    "accepted-risk-policy-mismatch",
                    "accepted-risk-target-mismatch",
                    "accepted-risk-completeness-mismatch",
                    "accepted-risk-unknown-challenge",
                    "accepted-risk-not-bound-to-unresolved-disposition",
                    "accepted-risk-expired-or-invalid-sequence",
                    "invalid-exception-impact-root",
                    "invalid-exception-affected-scope-root",
                    "invalid-exception-evidence-roots",
                    "invalid-exception-limitations-root",
                    "invalid-exception-review-condition-root",
                    "exception-requires-two-of-three-approvals",
                    "accepted-risk-root-mismatch",
                )],
            })
            continue
        result = independently_verify_accepted_risk_exception(
            policy, completeness, disposition_inputs, exception_authority, exception,
            trusted_policy_root, trusted_completeness_root,
            trusted_exception_authority_root, inputs["trusted-exception-cutoff-sequence"],
        )
        if not result["valid"]:
            exception_errors.append({
                Keyword("accepted-risk-exception-invalid"):
                    exception.get(Keyword("exception/root")),
                Keyword("errors"): [Keyword(result.get(
                    "error", "independent-exception-replay-failed"
                ))],
            })
            continue
        grouped_record["root"] = exception[Keyword("exception/root")]
    duplicate_exception = False
    for records in exception_groups.values():
        if len(records) > 1:
            duplicate_exception = True
        elif records[0]["root"] is not None:
            exception_roots[records[0]["challenge"]] = records[0]["root"]
    if duplicate_exception:
        exception_errors.insert(0, Keyword("duplicate-accepted-risk-exception"))

    terminal_roots = (disposition_result["effective-dispositions"]
                      if disposition_result["valid"] else None)
    remediation_inputs = optional_record_vectors["remediation-verification-inputs"]
    remediation_registry = inputs.get("remediation-verifier-registry", {})
    remediation_roots = {}
    remediation_errors = []
    remediation_groups = {}
    for item in remediation_inputs:
        if not isinstance(item, dict):
            artifact = None
            replay_errors = [Keyword("malformed-remediation-replay-input"),
                             Keyword("remediation-case-binding-mismatch")]
            challenge = None
            binding_valid = False
            remediation_root = None
        else:
            artifact = item.get("artifact")
            evidence = item.get("evidence")
            replay = independently_verify_remediation_artifact(
                artifact, evidence, remediation_registry
            )
            replay_errors = [Keyword(error) for error in replay.get("errors", [])]
            challenge = (artifact.get(Keyword("remediation/challenge-root"))
                         if isinstance(artifact, dict) else None)
            effective_terminal_roots = (
                terminal_roots if isinstance(terminal_roots, dict) else {}
            )
            complete_challenges = (
                completeness.get(Keyword("completeness/challenge-roots"), [])
                if isinstance(completeness, dict) else []
            )
            try:
                expected_disposition_root = effective_terminal_roots.get(challenge)
            except TypeError:
                expected_disposition_root = None
            challenge_is_complete = (
                isinstance(complete_challenges, (list, tuple))
                and challenge in complete_challenges
            )
            binding_valid = (
                isinstance(artifact, dict)
                and artifact.get(Keyword("remediation/target-root"))
                    == policy[Keyword("policy/target-root")]
                and artifact.get(Keyword("remediation/disposition-root"))
                    == expected_disposition_root
                and challenge_is_complete
            )
            if not binding_valid:
                replay_errors.append(Keyword("remediation-case-binding-mismatch"))
            if replay["valid"] and binding_valid:
                remediation_root = artifact[Keyword("remediation/root")]
            else:
                remediation_root = None
        remediation_groups.setdefault(stable_group_key(challenge), []).append(
            (challenge, remediation_root)
        )
        if replay_errors:
            remediation_errors.append({
                Keyword("remediation-verification-invalid"):
                    challenge if (isinstance(challenge, str)
                                  and re.fullmatch(r"sha256:[0-9a-f]{64}", challenge))
                    else None,
                Keyword("errors"): replay_errors,
            })
    if any(len(roots) > 1 for roots in remediation_groups.values()):
        remediation_errors.insert(0, Keyword("duplicate-remediation-verification"))
    remediation_roots = {
        roots[0][0]: roots[0][1]
        for roots in remediation_groups.values()
        if len(roots) == 1 and roots[0][1] is not None
    }

    method_inputs = optional_record_vectors["method-verification-inputs"]
    method_registry = inputs.get("method-verifier-registry", {})
    trusted_method_root = inputs["trusted-method-verifier-root"]
    method_roots = []
    method_errors = []
    if not method_inputs:
        method_errors.append(Keyword("method-verification-required"))
    else:
        if len(method_inputs) > 1:
            method_errors.append(Keyword("duplicate-method-verification"))
        for method_item in method_inputs:
            if not isinstance(method_item, dict):
                method_artifact, evidence = None, None
            else:
                method_artifact = method_item.get("artifact")
                evidence = method_item.get("evidence")
            replay_errors = []
            method_valid = False
            binding_valid = (
                isinstance(method_artifact, dict)
                and method_artifact.get(Keyword("method/target-root"))
                    == policy[Keyword("policy/target-root")]
                and method_artifact.get(Keyword("method/policy-root"))
                    == policy.get(Keyword("policy/root"))
                and method_artifact.get(Keyword("method/method-root"))
                    == policy[Keyword("policy/method-root")]
            )
            if not isinstance(method_artifact, dict):
                replay_errors.append("malformed-method-replay-input")
            else:
                method_fields = {
                    Keyword("schema/version"), Keyword("method/target-root"),
                    Keyword("method/policy-root"), Keyword("method/method-root"),
                    Keyword("method/implementation-root"), Keyword("method/fixtures-root"),
                    Keyword("method/evidence-root"), Keyword("method/expected-result-root"),
                    Keyword("method/observed-result-root"), Keyword("method/verifier-root"),
                    Keyword("method/verification-class"), Keyword("method/status"),
                    Keyword("method/limitations"), Keyword("method/root"),
                }
                if set(method_artifact) != method_fields:
                    replay_errors.append("invalid-fields")
                if method_artifact.get(Keyword("schema/version")) != \
                        "prf/research-method-verification.v1":
                    replay_errors.append("unsupported-schema")
                root_fields = (
                    "method/target-root", "method/policy-root", "method/method-root",
                    "method/implementation-root", "method/fixtures-root",
                    "method/evidence-root", "method/verifier-root", "method/root",
                )
                if any(not isinstance(method_artifact.get(Keyword(field)), str)
                       or not re.fullmatch(r"sha256:[0-9a-f]{64}",
                                           method_artifact.get(Keyword(field), ""))
                       for field in root_fields):
                    replay_errors.append("invalid-root")
                if method_artifact.get(Keyword("method/verification-class")) not in {
                    Keyword("same-implementation-replay"),
                    Keyword("independent-reimplementation")
                }:
                    replay_errors.append("invalid-verification-class")
                if method_artifact.get(Keyword("method/status")) not in {
                    Keyword("verified"), Keyword("failed"), Keyword("not-comparable")
                }:
                    replay_errors.append("invalid-status")
                if (method_artifact.get(Keyword("method/status")) == Keyword("verified")
                        and (method_artifact.get(Keyword("method/verification-class"))
                             != Keyword("independent-reimplementation")
                             or not re.fullmatch(r"sha256:[0-9a-f]{64}", str(
                                 method_artifact.get(Keyword("method/expected-result-root"), "")))
                             or method_artifact.get(Keyword("method/expected-result-root"))
                             != method_artifact.get(Keyword("method/observed-result-root")))):
                    replay_errors.append("verified-independent-result-required")
                if not (isinstance(method_artifact.get(Keyword("method/limitations")), list)
                        and all(isinstance(item, str) for item in
                                method_artifact.get(Keyword("method/limitations"), []))):
                    replay_errors.append("invalid-limitations")
                body = {key: value for key, value in method_artifact.items()
                        if key != Keyword("method/root")}
                if method_artifact.get(Keyword("method/root")) != domain_hash(
                        "PRF_RESEARCH_METHOD_VERIFICATION_V1", body):
                    replay_errors.append("root-mismatch")
                if not replay_errors:
                    method_result = independently_verify_method_artifact(
                        method_artifact, evidence, trusted_method_root, method_registry
                    )
                    if not method_result["valid"]:
                        replay_errors.extend(
                            "evidence-or-verifier-binding-invalid"
                            if error == "untrusted-or-mismatched-method-verifier"
                            else error
                            for error in method_result.get("errors", [])
                        )
                        if not replay_errors:
                            replay_errors.append("evidence-or-verifier-binding-invalid")
                    else:
                        method_valid = True
            if not binding_valid:
                method_valid = False
                replay_errors.append("method-case-policy-binding-mismatch")
            if method_valid:
                method_roots.append(method_artifact[Keyword("method/root")])
            else:
                method_errors.append({
                    Keyword("method-verification-invalid"):
                        (method_artifact.get(Keyword("method/root"))
                         if isinstance(method_artifact, dict) else None),
                    Keyword("errors"): [Keyword(error) for error in replay_errors],
                })
        if len(method_roots) != 1:
            method_roots = []

    unresolved = (independently_derive_unresolved_dispositions(
        terminal_roots, dispositions, exception_roots, remediation_roots
    ) if terminal_roots is not None else [])
    accepted_roots = [exception_roots[key] for key in sorted(exception_roots)]
    remediation_artifact_roots = [remediation_roots[key] for key in sorted(remediation_roots)]
    blockers = []
    blockers.extend(ratification_errors)
    if (completeness is None or reconstructable_resolved_status
            or reconstructable_trust_failure or reconstructable_disposition_failure):
        blockers.extend(disposition_result["errors"])
    if exception_errors:
        blockers.append(Keyword("accepted-risk-exception-verification-failed"))
    if method_errors:
        blockers.append(Keyword(
            "method-provenance-and-independent-verification-not-qualified"
        ))
    if unresolved:
        blockers.append(Keyword("verified-remediation-or-authorized-exception-required"))
    if remediation_errors:
        blockers.append(Keyword("remediation-verification-failed"))
    closure_status = (Keyword("blocked") if blockers else
                      Keyword("closed-with-accepted-exceptions") if accepted_roots else
                      Keyword("closed"))
    report = {
        Keyword("schema/version"): "prf/research-resolution-closure-report.v1",
        Keyword("closure/status"): closure_status,
        Keyword("closure/policy-root"): policy.get(Keyword("policy/root")),
        Keyword("closure/target-root"): policy[Keyword("policy/target-root")],
        Keyword("closure/completeness-root"): trusted_completeness_root,
        Keyword("closure/disposition-manifest-root"):
            manifest[Keyword("manifest/root")] if disposition_result["valid"] else None,
        Keyword("closure/ratification-root"):
            ratification[Keyword("ratification/root")] if ratification_valid else None,
        Keyword("closure/accepted-risk-exception-roots"): accepted_roots,
        Keyword("closure/accepted-risk-exception-errors"): exception_errors,
        Keyword("closure/remediation-verification-roots"): remediation_artifact_roots,
        Keyword("closure/remediation-verification-errors"): remediation_errors,
        Keyword("closure/method-verification-roots"): method_roots,
        Keyword("closure/method-verification-errors"): [],
        Keyword("closure/unresolved-dispositions"): unresolved,
        Keyword("closure/blockers"): blockers,
        Keyword("closure/root"): None,
        Keyword("closure/operational-authority?"): False,
    }
    if method_errors:
        report[Keyword("closure/method-verification-errors")] = method_errors
    blockers = sorted(set(blockers), key=lambda value: value.name)
    report[Keyword("closure/blockers")] = blockers
    closure_basis = {key: report[key] for key in (
        Keyword("schema/version"), Keyword("closure/policy-root"),
        Keyword("closure/target-root"), Keyword("closure/completeness-root"),
        Keyword("closure/disposition-manifest-root"), Keyword("closure/ratification-root"),
        Keyword("closure/accepted-risk-exception-roots"),
        Keyword("closure/remediation-verification-roots"),
        Keyword("closure/method-verification-roots"),
    )}
    if closure_status != Keyword("blocked"):
        report[Keyword("closure/root")] = domain_hash(
            "PRF_RESEARCH_HISTORICAL_CLOSURE_V1", closure_basis
        )
    report[Keyword("report/root")] = domain_hash(
        "PRF_RESEARCH_RESOLUTION_CLOSURE_REPORT_V1", report
    )
    try:
        validate_schema_payload("prf-research-resolution-closure-report.v1.json", report)
    except Exception as exc:
        return {"valid": False, "error": "independent-closure-report-schema-invalid",
                "detail": str(exc), "artifact": report}
    return {"valid": persisted == report, "artifact": report,
            "error": None if persisted == report else "closure-report-reconstruction-mismatch"}


def _json_value(value):
    if isinstance(value, Keyword):
        return value.name
    if isinstance(value, dict):
        return {_json_value(key): _json_value(item) for key, item in value.items()}
    if isinstance(value, (list, tuple)):
        return [_json_value(item) for item in value]
    return value


def validate_schema_payload(filename: str, payload):
    schema = json.loads((Path("framework/schemas") / filename).read_text())
    Draft202012Validator(schema).validate(_json_value(payload))


def independently_verify_resolution_receipt(
    receipt, view, evidence_bundle, verifier_registry, trusted_trust_root,
    trusted_verifier_root,
):
    """Replay a pinned readback verifier and reconstruct its receipt result."""
    receipt_fields = {
        Keyword("schema/version"), Keyword("receipt/view-root"),
        Keyword("receipt/trust-root"), Keyword("receipt/verifier-root"),
        Keyword("receipt/sub-verdicts"), Keyword("receipt/status"),
        Keyword("receipt/authority?"), Keyword("receipt/root"),
    }
    result_fields = {
        Keyword("result/view-root"), Keyword("result/trust-root"),
        Keyword("result/verifier-root"), Keyword("result/sub-verdicts"),
    }
    required_verdicts = {
        Keyword(value) for value in (
            "structure", "authority", "history-completeness", "disposition-coverage",
            "remediation", "ratification", "method-provenance", "historical-closure",
            "current-applicability",
        )
    }
    allowed_verdicts = {Keyword(value) for value in ("pass", "fail", "not-established")}
    allowed_remediation = allowed_verdicts | {Keyword("not-applicable")}
    errors = []
    try:
        validate_schema_payload("prf-research-resolution-verification-receipt.v1.json", receipt)
    except Exception:
        return {"valid": False, "errors": ["invalid-receipt-schema"]}
    if set(receipt) != receipt_fields:
        errors.append("invalid-receipt-fields")
    view_validation = independently_validate_resolution_view(view)
    if not view_validation["valid"]:
        return {"valid": False, "errors": ["invalid-bound-view", *view_validation["errors"]]}
    view_root = view_validation["root"]
    if receipt.get(Keyword("receipt/view-root")) != view_root:
        errors.append("receipt-view-root-mismatch")
    if (view.get(Keyword("view/closure-status"))
            not in {Keyword("historically-closed"),
                    Keyword("historically-closed-with-accepted-exceptions")}
            and receipt.get(Keyword("receipt/sub-verdicts"), {}).get(
                Keyword("historical-closure")) == Keyword("pass")):
        errors.append("closure-verdict-incompatible-with-view")
    if (view.get(Keyword("view/applicability-status")) != Keyword("current-observed")
            and receipt.get(Keyword("receipt/sub-verdicts"), {}).get(
                Keyword("current-applicability")) == Keyword("pass")):
        errors.append("applicability-verdict-incompatible-with-view")

    verifier = (verifier_registry.get(trusted_verifier_root)
                if isinstance(verifier_registry, dict) else None)
    replay = None
    if (isinstance(verifier, dict)
            and verifier.get("verifier-root") == trusted_verifier_root
            and verifier.get("trust-root") == trusted_trust_root
            and callable(verifier.get("verify"))):
        try:
            replay = verifier["verify"]({
                "view": view, "evidence-bundle": evidence_bundle,
                "trust-root": trusted_trust_root,
                "verifier-root": trusted_verifier_root,
            })
        except Exception:
            replay = None
    if not isinstance(replay, dict):
        errors.append("trusted-verifier-replay-failed")
    elif set(replay) != result_fields:
        errors.append("invalid-verifier-result-fields")
    else:
        replayed_verdicts = replay.get(Keyword("result/sub-verdicts"))
        if (replay.get(Keyword("result/view-root")) != view_root
                or replay.get(Keyword("result/trust-root")) != trusted_trust_root
                or replay.get(Keyword("result/verifier-root")) != trusted_verifier_root):
            errors.append("verifier-result-binding-mismatch")
        if (not isinstance(replayed_verdicts, dict)
                or set(replayed_verdicts) != required_verdicts
                or any(value not in allowed_verdicts for key, value in replayed_verdicts.items()
                       if key != Keyword("remediation"))
                or replayed_verdicts.get(Keyword("remediation")) not in allowed_remediation):
            errors.append("invalid-verifier-sub-verdicts")
        else:
            passing = (
                replayed_verdicts.get(Keyword("historical-closure")) == Keyword("pass")
                and replayed_verdicts.get(Keyword("current-applicability")) == Keyword("pass")
                and all(value == Keyword("pass") for key, value in replayed_verdicts.items()
                        if key not in {Keyword("remediation"),
                                       Keyword("historical-closure"),
                                       Keyword("current-applicability")})
                and replayed_verdicts.get(Keyword("remediation"))
                    in {Keyword("pass"), Keyword("not-applicable")}
            )
            expected_status = Keyword("pass") if passing else Keyword("not-established")
            if receipt.get(Keyword("receipt/trust-root")) != trusted_trust_root:
                errors.append("receipt-trust-root-mismatch")
            if receipt.get(Keyword("receipt/verifier-root")) != trusted_verifier_root:
                errors.append("receipt-verifier-root-mismatch")
            if receipt.get(Keyword("receipt/sub-verdicts")) != replayed_verdicts:
                errors.append("receipt-verdicts-do-not-match-replay")
            if receipt.get(Keyword("receipt/status")) != expected_status:
                errors.append("receipt-status-does-not-match-replay")
    body = {key: value for key, value in receipt.items() if key != Keyword("receipt/root")}
    if receipt.get(Keyword("receipt/root")) != domain_hash(
            "PRF_RESEARCH_RESOLUTION_VERIFICATION_RECEIPT_V1", body):
        errors.append("receipt-root-mismatch")
    if receipt.get(Keyword("receipt/authority?")) is not False:
        errors.append("receipt-cannot-grant-authority")
    return {"valid": not errors, "errors": errors,
            "replayed-sub-verdicts": (replay.get(Keyword("result/sub-verdicts"))
                                      if isinstance(replay, dict) else None)}


def independently_validate_resolution_view(view):
    """Reconstruct v2 readback invariants before using it as receipt context."""
    fields = {
        Keyword("schema/version"), Keyword("view/subject-root"),
        Keyword("view/claim-root"), Keyword("view/policy-root"),
        Keyword("view/scope-root"), Keyword("view/cutoff-root"),
        Keyword("view/method-root"), Keyword("view/source-roots"),
        Keyword("view/challenge-total"), Keyword("view/disposition-counts"),
        Keyword("view/undisposed-count"), Keyword("view/closure-status"),
        Keyword("view/closure-root"), Keyword("view/outstanding-roots"),
        Keyword("view/exception-roots"), Keyword("view/remediation-roots"),
        Keyword("view/vote-roots"), Keyword("view/eligible-vote-count"),
        Keyword("view/dissent-roots"), Keyword("view/dissent-count"),
        Keyword("view/applicability-status"), Keyword("view/applicability-root"),
        Keyword("view/as-of"), Keyword("view/as-of-epoch-seconds"),
        Keyword("view/observation-observed-at-epoch-seconds"),
        Keyword("view/observation-age-seconds"), Keyword("view/limitations"),
        Keyword("view/root"),
    }
    root_pattern = re.compile(r"sha256:[0-9a-f]{64}")
    valid_root = lambda value: isinstance(value, str) and root_pattern.fullmatch(value)
    root_list_fields = (
        "view/source-roots", "view/outstanding-roots", "view/exception-roots",
        "view/remediation-roots", "view/vote-roots", "view/dissent-roots",
    )
    errors = []
    if not isinstance(view, dict):
        return {"valid": False, "errors": ["invalid-view-fields"]}
    try:
        validate_schema_payload("prf-research-resolution-view.v2.json", view)
    except Exception:
        errors.append("invalid-view-schema")
    if set(view) != fields:
        errors.append("invalid-view-fields")
    if view.get(Keyword("schema/version")) != "prf/research-resolution-view.v2":
        errors.append("unsupported-view-schema")
    if not all(valid_root(view.get(Keyword(field))) for field in (
        "view/subject-root", "view/claim-root", "view/policy-root", "view/scope-root",
        "view/cutoff-root", "view/method-root", "view/closure-root",
        "view/applicability-root",
    )):
        errors.append("invalid-view-binding-root")
    for field in root_list_fields:
        values = view.get(Keyword(field))
        if (not isinstance(values, list) or not all(valid_root(value) for value in values)
                or values != sorted(set(values))):
            errors.append("invalid-view-root-list")
            break
    challenge_total = view.get(Keyword("view/challenge-total"))
    undisposed = view.get(Keyword("view/undisposed-count"))
    counts = view.get(Keyword("view/disposition-counts"))
    count_statuses = {Keyword(value) for value in (
        "upheld", "partially-upheld", "dismissed", "inconclusive",
        "withdrawn", "superseded", "duplicate",
    )}
    integer = lambda value: isinstance(value, int) and not isinstance(value, bool)
    counts_valid = (
        isinstance(counts, dict) and set(counts) == count_statuses
        and all(integer(value) and value >= 0 for value in counts.values())
    )
    if not integer(challenge_total) or challenge_total < 0:
        errors.append("invalid-challenge-total")
    if not counts_valid:
        errors.append("invalid-disposition-counts")
    count_total = sum(counts.values()) if counts_valid else None
    if (counts_valid and integer(challenge_total) and challenge_total >= 0
            and count_total > challenge_total):
        errors.append("disposition-counts-exceed-challenge-total")
    expected_undisposed = (challenge_total - count_total
                           if counts_valid and integer(challenge_total)
                           and challenge_total >= count_total else None)
    if undisposed != expected_undisposed:
        errors.append("undisposed-count-mismatch")
    if not integer(undisposed) or undisposed < 0:
        errors.append("invalid-undisposed-count")
    vote_roots = view.get(Keyword("view/vote-roots"))
    dissent_roots = view.get(Keyword("view/dissent-roots"))
    if (not isinstance(vote_roots, list)
            or not integer(view.get(Keyword("view/eligible-vote-count")))
            or view.get(Keyword("view/eligible-vote-count")) != len(vote_roots)):
        errors.append("eligible-vote-count-mismatch")
    if (not isinstance(dissent_roots, list)
            or not integer(view.get(Keyword("view/dissent-count")))
            or view.get(Keyword("view/dissent-count")) != len(dissent_roots)):
        errors.append("dissent-count-mismatch")
    closure_status = view.get(Keyword("view/closure-status"))
    closed_statuses = {Keyword("historically-closed"),
                       Keyword("historically-closed-with-accepted-exceptions")}
    if closure_status not in {
        Keyword("open"), Keyword("under-review"), Keyword("blocked"), *closed_statuses
    }:
        errors.append("invalid-closure-status")
    exception_roots = view.get(Keyword("view/exception-roots"))
    outstanding_roots = view.get(Keyword("view/outstanding-roots"))
    if (closure_status == Keyword("historically-closed-with-accepted-exceptions")
            and not exception_roots):
        errors.append("exception-closure-requires-exception-roots")
    if closure_status == Keyword("historically-closed") and exception_roots:
        errors.append("ordinary-closure-cannot-carry-accepted-exception-roots")
    if (closure_status in closed_statuses
            and (undisposed != 0 or not isinstance(outstanding_roots, list)
                 or outstanding_roots)):
        errors.append("closed-view-has-outstanding-items")
    applicability_status = view.get(Keyword("view/applicability-status"))
    if applicability_status not in {Keyword(value) for value in (
        "current-observed", "stale-or-unknown", "superseded", "expired",
        "invalidated", "conflicting",
    )}:
        errors.append("invalid-applicability-status")
    as_of = view.get(Keyword("view/as-of"))
    as_of_epoch = None
    try:
        parsed_as_of = datetime.fromisoformat(as_of.replace("Z", "+00:00"))
        if parsed_as_of.tzinfo is None:
            raise ValueError("timezone required")
        epoch_delta = parsed_as_of.astimezone(timezone.utc) - datetime(1970, 1, 1,
                                                                       tzinfo=timezone.utc)
        as_of_epoch = epoch_delta.days * 86400 + epoch_delta.seconds
    except Exception:
        errors.append("invalid-as-of")
    if not integer(view.get(Keyword("view/as-of-epoch-seconds"))) or view.get(
            Keyword("view/as-of-epoch-seconds")) != as_of_epoch:
        errors.append("as-of-time-binding-mismatch")
    observed_at = view.get(Keyword("view/observation-observed-at-epoch-seconds"))
    age = view.get(Keyword("view/observation-age-seconds"))
    if observed_at is not None and not integer(observed_at):
        errors.append("invalid-observation-time")
    if age is not None and not integer(age):
        errors.append("invalid-observation-age")
    if integer(observed_at) and integer(as_of_epoch) and observed_at > as_of_epoch:
        errors.append("observation-after-as-of")
    expected_age = (as_of_epoch - observed_at
                    if integer(observed_at) and integer(as_of_epoch)
                    and observed_at <= as_of_epoch else None)
    if age != expected_age:
        errors.append("observation-age-mismatch")
    if (applicability_status == Keyword("current-observed")
            and not integer(observed_at)):
        errors.append("current-observation-time-required")
    limitations = view.get(Keyword("view/limitations"))
    if not (isinstance(limitations, list)
            and all(isinstance(item, str) for item in limitations)):
        errors.append("invalid-limitations")
    view_body = {key: value for key, value in view.items() if key != Keyword("view/root")}
    view_root = domain_hash("PRF_RESEARCH_RESOLUTION_VIEW_V2", view_body)
    if view.get(Keyword("view/root")) != view_root:
        errors.append("view-root-mismatch")
    return {"valid": not errors, "errors": errors, "root": view_root}


def _load_test_signing_key_pair():
    key_dir = Path("framework/test/fixtures/signing-keys/research-policy-approvers")
    private_der = base64.b64decode("".join(
        line for line in (key_dir / "member-a.key").read_text().splitlines()
        if not line.startswith("-----")
    ))
    public_der = base64.b64decode("".join(
        line for line in (key_dir / "member-a.pub").read_text().splitlines()
        if not line.startswith("-----")
    ))
    return SigningKey(private_der[-32:]), VerifyKey(public_der[-32:])


def _load_test_signing_key_pair_named(name):
    key_dir = Path("framework/test/fixtures/signing-keys/research-policy-approvers")
    private_der = base64.b64decode("".join(
        line for line in (key_dir / f"{name}.key").read_text().splitlines()
        if not line.startswith("-----")
    ))
    public_der = base64.b64decode("".join(
        line for line in (key_dir / f"{name}.pub").read_text().splitlines()
        if not line.startswith("-----")
    ))
    return SigningKey(private_der[-32:]), VerifyKey(public_der[-32:])


def schema_copy(body, root_key, root_value, signature_key=None):
    payload = {**body, root_key: root_value}
    if signature_key is not None:
        payload[signature_key] = "a" * 128
    return payload


def test_root_helper_vector():
    assert root("golden-target") == (
        "sha256:449d2fb7990d29de20ba1fdb4c0ef3e95a988fbc19648984bd105f8d7a66893a"
    )


def test_independent_ratification_reconstructs_signed_quorum():
    signing_key, _ = _load_test_signing_key_pair_named("member-a")
    principal = Keyword("principal/a")
    researcher = "researcher-a"
    policy_body = {
        Keyword("schema/version"): "prf/research-ratification-policy.v1",
        Keyword("policy/id"): Keyword("research/policy"),
        Keyword("policy/authority-root"): domain_hash("RLC_RATIFICATION_TEST", "ratification-authority"),
        Keyword("policy/eligible-principals"): [principal],
        Keyword("policy/threshold"): 1,
        Keyword("policy/allow-dissent?"): True,
        Keyword("policy/challenges-block?"): True,
    }
    policy_root = domain_hash("RESEARCH_RATIFICATION_POLICY_V1", policy_body)
    policy = {**policy_body, Keyword("policy/root"): policy_root}
    target_body = {
        Keyword("schema/version"): "prf/research-target.v1",
        Keyword("target/domain"): Keyword("prf/research"),
        Keyword("target/subject-root"): domain_hash("RLC_RATIFICATION_TEST", "ratification-subject"),
        Keyword("target/evidence-root"): domain_hash("RLC_RATIFICATION_TEST", "ratification-evidence"),
        Keyword("target/round-root"): domain_hash("RLC_RATIFICATION_TEST", "ratification-round"),
        Keyword("target/policy-root"): policy_root,
        Keyword("target/schema"): "claim.v1",
        Keyword("target/predecessor-root"): None,
    }
    target_root = domain_hash("RESEARCH_RATIFICATION_TARGET_V1", target_body)
    target = {**target_body, Keyword("target/root"): target_root}
    outcome_root = domain_hash("RESEARCH_CONTRIBUTION_SUBJECT_V1", {
        Keyword("contribution/target-root"): target_root,
        Keyword("contribution/principal-id"): principal,
        Keyword("contribution/kind"): Keyword("approve"),
        Keyword("contribution/evidence-root"): None,
    })
    decision_body = {
        Keyword("researcher/id"): researcher,
        Keyword("authorisation/id"): target_root,
        Keyword("authorisation/request-root"): target_root,
        Keyword("review-round/hash"): target_body[Keyword("target/round-root")],
        Keyword("outcome/root"): outcome_root,
        Keyword("decision"): Keyword("approve"),
        Keyword("signing-key/id"): "researcher-a-key",
    }
    decision_hash = domain_hash("RESEARCHER_DECISION_V2", decision_body)
    decision = {
        Keyword("schema-version"): "researcher-decision.v2",
        **decision_body,
        Keyword("decision/hash"): decision_hash,
        Keyword("signature"): {
            Keyword("algorithm"): Keyword("ed25519"),
            Keyword("value"): signing_key.sign(decision_hash[7:].encode("ascii")).signature.hex(),
            Keyword("signed-at"): "2026-01-01T00:00:00Z",
        },
    }
    contribution_body = {
        Keyword("schema/version"): "prf/research-contribution.v1",
        Keyword("contribution/target-root"): target_root,
        Keyword("contribution/principal-id"): principal,
        Keyword("contribution/kind"): Keyword("approve"),
        Keyword("contribution/decision"): decision,
        Keyword("contribution/evidence-root"): None,
    }
    contribution_root = domain_hash("RESEARCH_CONTRIBUTION_V1", contribution_body)
    contribution = {**contribution_body, Keyword("contribution/root"): contribution_root}
    key_bindings = {researcher: {
        Keyword("researcher/id"): researcher,
        Keyword("principal/id"): principal,
        Keyword("signing-key/id"): "researcher-a-key",
        Keyword("public-key-content"):
            Path("framework/test/fixtures/signing-keys/research-policy-approvers/member-a.pub").read_text(),
    }}
    result = independently_reconstruct_ratification(
        target, policy, [contribution], key_bindings
    )
    assert result["valid"] is True, result
    assert result["artifact"][Keyword("ratification/status")] == Keyword("ratified")
    assert result["artifact"][Keyword("ratification/root")] == (
        "sha256:fed9926348ac5094734883bba188ab7399917bb66dcf7b0142bfd553720a7523"
    )

    bad_decision = dict(decision)
    bad_decision[Keyword("signature")] = {
        **decision[Keyword("signature")], Keyword("value"): "0" * 128,
    }
    bad_contribution_body = {**contribution_body,
                             Keyword("contribution/decision"): bad_decision}
    bad_contribution = {
        **bad_contribution_body,
        Keyword("contribution/root"):
            domain_hash("RESEARCH_CONTRIBUTION_V1", bad_contribution_body),
    }
    assert independently_reconstruct_ratification(
        target, policy, [bad_contribution], key_bindings
    )["error"] == "invalid-researcher-signature"
    assert independently_reconstruct_ratification(None, None, None, None)["valid"] is False


def test_disposition_and_manifest_vectors():
    disposition = {
        Keyword("schema/version"): "prf/research-challenge-disposition.v1",
        Keyword("disposition/policy-root"): root(Keyword("policy")),
        Keyword("disposition/authority-root"): root(Keyword("authority")),
        Keyword("disposition/target-root"): root(Keyword("target")),
        Keyword("disposition/completeness-root"): root(Keyword("completeness")),
        Keyword("disposition/challenge-root"): root(Keyword("challenge")),
        Keyword("disposition/status"): Keyword("upheld"),
        Keyword("disposition/sequence"): 7,
        Keyword("disposition/reason-code"): Keyword("review/upheld"),
        Keyword("disposition/explanation-root"): root(Keyword("explanation")),
        Keyword("disposition/evidence-roots"): [root(Keyword("evidence"))],
        Keyword("disposition/accepted-scope-root"): None,
        Keyword("disposition/residual-scope-root"): None,
        Keyword("disposition/authority-role"): Keyword("disposition-reviewer"),
        Keyword("disposition/principal-root"): root(Keyword("reviewer")),
        Keyword("disposition/key-id"): "reviewer-key",
        Keyword("disposition/predecessor-root"): None,
        Keyword("disposition/superseded-by-challenge-root"): None,
        Keyword("disposition/duplicate-of-challenge-root"): None,
    }
    manifest = {
        Keyword("schema/version"): "prf/research-challenge-disposition-manifest.v1",
        Keyword("manifest/policy-root"): root(Keyword("policy")),
        Keyword("manifest/authority-root"): root(Keyword("authority")),
        Keyword("manifest/target-root"): root(Keyword("target")),
        Keyword("manifest/completeness-root"): root(Keyword("completeness")),
        Keyword("manifest/cutoff-label"): "golden-cutoff",
        Keyword("manifest/cutoff-sequence"): 7,
        Keyword("manifest/disposition-roots"): [root(Keyword("disposition"))],
        Keyword("manifest/authority-principal-root"): root(Keyword("reviewer")),
        Keyword("manifest/key-id"): "reviewer-key",
    }
    assert domain_hash("PRF_RESEARCH_CHALLENGE_DISPOSITION_V1", disposition) == (
        "sha256:67124865c4efbef632319b3d1d79c69a68ddade349d29d17da9ebaaa5efce940"
    )
    assert domain_hash("PRF_RESEARCH_CHALLENGE_DISPOSITION_MANIFEST_V1", manifest) == (
        "sha256:4193a31331165a27e9b2ebf16d5806dcf1056540cd7450d302296dfa22261bff"
    )
    disposition_root = domain_hash("PRF_RESEARCH_CHALLENGE_DISPOSITION_V1", disposition)
    manifest_root = domain_hash(
        "PRF_RESEARCH_CHALLENGE_DISPOSITION_MANIFEST_V1", manifest
    )
    signer, verifier = _load_test_signing_key_pair()
    disposition_signature = signer.sign(disposition_root[7:].encode("ascii")).signature.hex()
    manifest_signature = signer.sign(manifest_root[7:].encode("ascii")).signature.hex()
    assert disposition_signature == (
        "68e0c69233dd804cf02342c8b3ace838ded1655666730100b779fa364254b9e7"
        "2c31dfac1ddf41202958e20cd5e2eca030cda65d80a91e9dc6363b6142bf7d0e"
    )
    assert manifest_signature == (
        "139fae6b100efd07d73df5b6ed66d1eeabf75bbc468cad4242f1ed33c33009d"
        "2960d52a9bbd8dec15968333ccd5109b3d1efd0a007202803bd1fe92e0f94ef02"
    )
    verifier.verify(disposition_root[7:].encode("ascii"),
                    bytes.fromhex(disposition_signature))
    verifier.verify(manifest_root[7:].encode("ascii"), bytes.fromhex(manifest_signature))
    tampered_signature_rejected = False
    try:
        verifier.verify(disposition_root[7:].encode("ascii"),
                        bytes.fromhex("0" * 128))
    except Exception:
        tampered_signature_rejected = True
    assert tampered_signature_rejected
    validate_schema_payload(
        "prf-research-challenge-disposition.v1.json",
        {**disposition, Keyword("disposition/root"): disposition_root,
         Keyword("disposition/signature"): disposition_signature},
    )
    validate_schema_payload(
        "prf-research-challenge-disposition-manifest.v1.json",
        {**manifest, Keyword("manifest/root"): manifest_root,
         Keyword("manifest/signature"): manifest_signature},
    )


def _signed_disposition_snapshot():
    signer, verifier = _load_test_signing_key_pair()
    challenge = root("snapshot-challenge")
    target = root("snapshot-target")
    exception_signers = []
    for name in ("member-a", "member-b", "member-c"):
        _, exception_verifier = _load_test_signing_key_pair_named(name)
        exception_signers.append({
            Keyword("exception-authority/principal-root"): root(f"exception-{name}"),
            Keyword("exception-authority/key-id"): f"{name}-key",
            Keyword("exception-authority/challenge-roots"): [challenge],
            Keyword("exception-authority/public-key-content"):
                Path(f"framework/test/fixtures/signing-keys/research-policy-approvers/{name}.pub").read_text(),
            Keyword("exception-authority/valid-from-sequence"): 1,
            Keyword("exception-authority/revoked-from-sequence"): None,
        })
    exception_authority_body = {
        Keyword("schema/version"): "prf/research-exception-authority.v1",
        Keyword("exception-authority/threshold"): 2,
        Keyword("exception-authority/signers"): sorted(
            exception_signers, key=lambda item: (
                item[Keyword("exception-authority/principal-root")],
                item[Keyword("exception-authority/key-id")],
            )
        ),
    }
    exception_authority_root = domain_hash(
        "PRF_RESEARCH_EXCEPTION_AUTHORITY_V1", exception_authority_body
    )
    exception_authority = {
        **exception_authority_body,
        Keyword("exception-authority/root"): exception_authority_root,
    }
    authority_body = {
        Keyword("schema/version"): "prf/research-resolution-authority.v1",
        Keyword("authority/disposition-signers"): [{
            Keyword("authority/principal-root"): root("reviewer"),
            Keyword("authority/key-id"): "reviewer-key",
            Keyword("authority/role"): Keyword("disposition-reviewer"),
            Keyword("authority/allowed-dispositions"): sorted(
                [Keyword(value) for value in (
                    "upheld", "partially-upheld", "dismissed", "inconclusive",
                    "withdrawn", "superseded", "duplicate",
                )], key=lambda item: item.name
            ),
            Keyword("authority/challenge-roots"): [],
            Keyword("authority/public-key-content"):
                Path("framework/test/fixtures/signing-keys/research-policy-approvers/member-a.pub").read_text(),
            Keyword("authority/valid-from-sequence"): 1,
            Keyword("authority/revoked-from-sequence"): None,
        }],
    }
    authority_root = domain_hash("PRF_RESEARCH_RESOLUTION_AUTHORITY_V1", authority_body)
    authority = {**authority_body, Keyword("authority/root"): authority_root}
    public_content = Path(
        "framework/test/fixtures/signing-keys/research-policy-approvers/member-a.pub"
    ).read_text()
    genesis = root("snapshot-genesis")
    policy_body = {
        Keyword("schema/version"): "prf/research-resolution-policy.v1",
        Keyword("policy/target-root"): target,
        Keyword("policy/method-root"): root("snapshot-method"),
        Keyword("policy/intake-sources"): [{
            Keyword("source/id"): "snapshot-register",
            Keyword("source/genesis-root"): genesis,
            Keyword("source/cutoff-sequence"): 0,
            Keyword("source/cutoff-root"): genesis,
            Keyword("source/scope-rule"): Keyword("exact-target-root"),
            Keyword("source/keys"): [{
                Keyword("key/id"): "source-key",
                Keyword("key/principal-root"): root("source-principal"),
                Keyword("key/public-key-content"): public_content,
                Keyword("key/valid-from-sequence"): 0,
                Keyword("key/revoked-from-sequence"): None,
            }],
        }],
        Keyword("policy/disposition-authority-root"): authority_root,
        Keyword("policy/exception-authority-root"): exception_authority_root,
        Keyword("policy/ratification-policy-root"): root("snapshot-ratification-policy"),
    }
    policy_root = domain_hash("PRF_RESEARCH_RESOLUTION_POLICY_V1", policy_body)
    policy_context = {**policy_body, Keyword("policy/root"): policy_root}
    completeness_body = {
        Keyword("schema/version"): "prf/research-challenge-completeness.v1",
        Keyword("completeness/policy-root"): policy_root,
        Keyword("completeness/target-root"): target,
        Keyword("completeness/status"): Keyword("complete-within-declared-universe"),
        Keyword("completeness/source-receipts"): [],
        Keyword("completeness/challenge-roots"): [challenge],
        Keyword("completeness/rejected-challenge-roots"): [],
        Keyword("completeness/quarantined-challenge-roots"): [],
        Keyword("completeness/duplicate-challenge-roots"): [],
        Keyword("completeness/included-event-roots"): [],
        Keyword("completeness/excluded"): [],
        Keyword("completeness/quarantined"): [],
        Keyword("completeness/duplicates"): [],
        Keyword("completeness/supersession-links"): [],
        Keyword("completeness/universe-limit"): "fixture-only declared universe",
        Keyword("completeness/operational-authority?"): False,
    }
    completeness = domain_hash(
        "PRF_RESEARCH_CHALLENGE_COMPLETENESS_V1", completeness_body
    )
    completeness_context = {
        **completeness_body, Keyword("completeness/root"): completeness,
    }
    body = {
        Keyword("schema/version"): "prf/research-challenge-disposition.v1",
        Keyword("disposition/policy-root"): policy_root,
        Keyword("disposition/authority-root"): authority_root,
        Keyword("disposition/target-root"): target,
        Keyword("disposition/completeness-root"): completeness,
        Keyword("disposition/challenge-root"): challenge,
        Keyword("disposition/status"): Keyword("upheld"),
        Keyword("disposition/sequence"): 1,
        Keyword("disposition/reason-code"): Keyword("review/upheld"),
        Keyword("disposition/explanation-root"): root("explanation"),
        Keyword("disposition/evidence-roots"): [root("evidence")],
        Keyword("disposition/accepted-scope-root"): None,
        Keyword("disposition/residual-scope-root"): None,
        Keyword("disposition/authority-role"): Keyword("disposition-reviewer"),
        Keyword("disposition/principal-root"): root("reviewer"),
        Keyword("disposition/key-id"): "reviewer-key",
        Keyword("disposition/predecessor-root"): None,
        Keyword("disposition/superseded-by-challenge-root"): None,
        Keyword("disposition/duplicate-of-challenge-root"): None,
    }
    disposition_root = domain_hash("PRF_RESEARCH_CHALLENGE_DISPOSITION_V1", body)
    signature = signer.sign(disposition_root[7:].encode("ascii")).signature.hex()
    disposition = {**body, Keyword("disposition/root"): disposition_root,
                   Keyword("disposition/signature"): signature}
    manifest_body = {
        Keyword("schema/version"): "prf/research-challenge-disposition-manifest.v1",
        Keyword("manifest/policy-root"): policy_root,
        Keyword("manifest/authority-root"): authority_root,
        Keyword("manifest/target-root"): target,
        Keyword("manifest/completeness-root"): completeness,
        Keyword("manifest/cutoff-label"): "snapshot-cutoff",
        Keyword("manifest/cutoff-sequence"): 1,
        Keyword("manifest/disposition-roots"): [disposition_root],
        Keyword("manifest/authority-principal-root"): root("reviewer"),
        Keyword("manifest/key-id"): "reviewer-key",
    }
    manifest_root = domain_hash("PRF_RESEARCH_CHALLENGE_DISPOSITION_MANIFEST_V1", manifest_body)
    manifest = {**manifest_body, Keyword("manifest/root"): manifest_root,
                Keyword("manifest/signature"):
                    signer.sign(manifest_root[7:].encode("ascii")).signature.hex()}
    def result(ds=None, m=None, a=None, cc=None, trusted_m=None, trusted_c=None,
               pc=None, trusted_p=None):
        ds = [disposition] if ds is None else ds
        m = manifest if m is None else m
        a = authority if a is None else a
        cc = completeness_context if cc is None else cc
        trusted_m = manifest_root if trusted_m is None else trusted_m
        trusted_c = cc[Keyword("completeness/root")] if trusted_c is None else trusted_c
        pc = policy_context if pc is None else pc
        trusted_p = policy_root if trusted_p is None else trusted_p
        return independently_verify_disposition_snapshot(
            pc, cc, a, ds, m, trusted_p, authority_root,
            trusted_c, trusted_m,
        )
    return (result, disposition, manifest, authority, policy_context,
            completeness_context, exception_authority)


def test_independent_disposition_snapshot_checks_authority_coverage_and_cutoff():
    verify, disposition, manifest, authority, policy, completeness, _ = _signed_disposition_snapshot()
    assert verify()["valid"] is True
    assert verify(ds=["not-a-disposition"])["error"] == "malformed-disposition-input"

    altered_policy = dict(policy)
    altered_policy[Keyword("policy/target-root")] = root("substituted-target")
    assert verify(pc=altered_policy)["error"] == "policy-root-mismatch"

    altered_completeness = dict(completeness)
    altered_completeness[Keyword("completeness/supersession-links")] = [{
        Keyword("challenge/root"): root("other-successor"),
        Keyword("supersedes/challenge-root"): root("other-predecessor"),
        Keyword("event/root"): root("other-event"),
    }]
    assert verify(cc=altered_completeness)["error"] == "trusted-context-mismatch"

    tampered = dict(disposition)
    tampered[Keyword("disposition/signature")] = "0" * 128
    assert verify([tampered])["error"] == "invalid-disposition-signature"

    unauthorized = dict(disposition)
    unauthorized[Keyword("disposition/status")] = Keyword("withdrawn")
    body = {key: value for key, value in unauthorized.items()
            if key not in {Keyword("disposition/root"), Keyword("disposition/signature")}}
    unauthorized_root = domain_hash("PRF_RESEARCH_CHALLENGE_DISPOSITION_V1", body)
    unauthorized[Keyword("disposition/root")] = unauthorized_root
    unauthorized[Keyword("disposition/signature")] = _load_test_signing_key_pair()[0].sign(
        unauthorized_root[7:].encode("ascii")
    ).signature.hex()
    assert verify([unauthorized])["error"] == "unauthorized-claimant-withdrawal"

    resolved = dict(disposition)
    resolved[Keyword("disposition/status")] = Keyword("resolved")
    body = {key: value for key, value in resolved.items()
            if key not in {Keyword("disposition/root"), Keyword("disposition/signature")}}
    resolved_root = domain_hash("PRF_RESEARCH_CHALLENGE_DISPOSITION_V1", body)
    resolved[Keyword("disposition/root")] = resolved_root
    resolved[Keyword("disposition/signature")] = _load_test_signing_key_pair()[0].sign(
        resolved_root[7:].encode("ascii")
    ).signature.hex()
    resolved_manifest_body = {
        key: value for key, value in manifest.items()
        if key not in {Keyword("manifest/root"), Keyword("manifest/signature")}
    }
    resolved_manifest_body[Keyword("manifest/cutoff-sequence")] = 1
    resolved_manifest_body[Keyword("manifest/disposition-roots")] = [resolved_root]
    resolved_manifest_root = domain_hash(
        "PRF_RESEARCH_CHALLENGE_DISPOSITION_MANIFEST_V1", resolved_manifest_body
    )
    resolved_manifest = {
        **resolved_manifest_body,
        Keyword("manifest/root"): resolved_manifest_root,
        Keyword("manifest/signature"): _load_test_signing_key_pair()[0].sign(
            resolved_manifest_root[7:].encode("ascii")
        ).signature.hex(),
    }
    assert verify([resolved], m=resolved_manifest)["error"] == (
        "invalid-disposition-schema"
    )
    malformed_resolved = dict(resolved)
    malformed_resolved[Keyword("disposition/key-id")] = ""
    assert verify([malformed_resolved], m=resolved_manifest)["error"] == (
        "invalid-disposition-schema"
    )

    omitted = dict(manifest)
    omitted[Keyword("manifest/disposition-roots")] = []
    omitted_body = {key: value for key, value in omitted.items()
                    if key not in {Keyword("manifest/root"), Keyword("manifest/signature")}}
    omitted_root = domain_hash("PRF_RESEARCH_CHALLENGE_DISPOSITION_MANIFEST_V1", omitted_body)
    omitted[Keyword("manifest/root")] = omitted_root
    omitted[Keyword("manifest/signature")] = _load_test_signing_key_pair()[0].sign(
        omitted_root[7:].encode("ascii")
    ).signature.hex()
    assert verify(m=omitted)["error"] == "manifest-binding-cutoff-or-order-mismatch"

    forged_manifest_signature = dict(manifest)
    forged_manifest_signature[Keyword("manifest/signature")] = "0" * 128
    assert verify(m=forged_manifest_signature)["error"] == "invalid-manifest-signature"

    wrong_cutoff = dict(manifest)
    wrong_cutoff[Keyword("manifest/cutoff-sequence")] = 2
    wrong_cutoff_body = {key: value for key, value in wrong_cutoff.items()
                         if key not in {Keyword("manifest/root"), Keyword("manifest/signature")}}
    wrong_cutoff_root = domain_hash(
        "PRF_RESEARCH_CHALLENGE_DISPOSITION_MANIFEST_V1", wrong_cutoff_body
    )
    wrong_cutoff[Keyword("manifest/root")] = wrong_cutoff_root
    wrong_cutoff[Keyword("manifest/signature")] = _load_test_signing_key_pair()[0].sign(
        wrong_cutoff_root[7:].encode("ascii")
    ).signature.hex()
    assert verify(m=wrong_cutoff)["error"] == "manifest-binding-cutoff-or-order-mismatch"


def test_independent_disposition_replay_reconstructs_revision_lineage_and_supersession():
    verify, first, manifest, authority, _, base_completeness, _ = _signed_disposition_snapshot()
    signer, _ = _load_test_signing_key_pair()
    challenge_a = first[Keyword("disposition/challenge-root")]
    challenge_b = root("snapshot-successor-challenge")
    completeness_body = {
        key: value for key, value in base_completeness.items()
        if key != Keyword("completeness/root")
    }
    completeness_body[Keyword("completeness/challenge-roots")] = sorted(
        [challenge_a, challenge_b]
    )
    completeness_body[Keyword("completeness/supersession-links")] = [{
        Keyword("supersedes/challenge-root"): challenge_a,
        Keyword("challenge/root"): challenge_b,
        Keyword("event/root"): root("supersession-event"),
    }]
    completeness_root = domain_hash(
        "PRF_RESEARCH_CHALLENGE_COMPLETENESS_V1", completeness_body
    )
    completeness = {
        **completeness_body, Keyword("completeness/root"): completeness_root,
    }
    predecessor = first[Keyword("disposition/root")]

    def signed(body):
        item_root = domain_hash("PRF_RESEARCH_CHALLENGE_DISPOSITION_V1", body)
        return {
            **body,
            Keyword("disposition/root"): item_root,
            Keyword("disposition/signature"):
                signer.sign(item_root[7:].encode("ascii")).signature.hex(),
        }

    first_body = {key: value for key, value in first.items()
                  if key not in {Keyword("disposition/root"),
                                 Keyword("disposition/signature")}}
    first_body[Keyword("disposition/completeness-root")] = completeness_root
    first = signed(first_body)
    predecessor = first[Keyword("disposition/root")]
    superseded_body = dict(first_body)
    superseded_body.update({
        Keyword("disposition/status"): Keyword("superseded"),
        Keyword("disposition/sequence"): 2,
        Keyword("disposition/predecessor-root"): predecessor,
        Keyword("disposition/superseded-by-challenge-root"): challenge_b,
    })
    superseded = signed(superseded_body)
    successor_body = dict(superseded_body)
    successor_body.update({
        Keyword("disposition/challenge-root"): challenge_b,
        Keyword("disposition/status"): Keyword("dismissed"),
        Keyword("disposition/sequence"): 3,
        Keyword("disposition/reason-code"): Keyword("review/rebutted"),
        Keyword("disposition/explanation-root"): root("successor-explanation"),
        Keyword("disposition/evidence-roots"): [root("successor-evidence")],
        Keyword("disposition/predecessor-root"): None,
        Keyword("disposition/superseded-by-challenge-root"): None,
    })
    successor = signed(successor_body)
    dispositions = [first, superseded, successor]
    disposition_roots = [item[Keyword("disposition/root")] for item in dispositions]
    manifest_body = {
        key: value for key, value in manifest.items()
        if key not in {Keyword("manifest/root"), Keyword("manifest/signature")}
    }
    manifest_body[Keyword("manifest/completeness-root")] = completeness_root
    manifest_body[Keyword("manifest/cutoff-sequence")] = 3
    manifest_body[Keyword("manifest/disposition-roots")] = disposition_roots
    manifest_root = domain_hash(
        "PRF_RESEARCH_CHALLENGE_DISPOSITION_MANIFEST_V1", manifest_body
    )
    signed_manifest = {
        **manifest_body,
        Keyword("manifest/root"): manifest_root,
        Keyword("manifest/signature"):
            signer.sign(manifest_root[7:].encode("ascii")).signature.hex(),
    }
    valid = verify(ds=dispositions, m=signed_manifest, cc=completeness,
                   trusted_m=manifest_root, trusted_c=completeness_root)
    assert valid["valid"] is True
    assert valid["effective-dispositions"] == {
        challenge_a: superseded[Keyword("disposition/root")],
        challenge_b: successor[Keyword("disposition/root")],
    }

    reversed_manifest_body = dict(manifest_body)
    reversed_manifest_body[Keyword("manifest/disposition-roots")] = list(
        reversed(reversed_manifest_body[Keyword("manifest/disposition-roots")])
    )
    reversed_manifest_root = domain_hash(
        "PRF_RESEARCH_CHALLENGE_DISPOSITION_MANIFEST_V1", reversed_manifest_body
    )
    reversed_manifest = {
        **reversed_manifest_body,
        Keyword("manifest/root"): reversed_manifest_root,
        Keyword("manifest/signature"):
            signer.sign(reversed_manifest_root[7:].encode("ascii")).signature.hex(),
    }
    assert verify(ds=dispositions, m=reversed_manifest, cc=completeness,
                  trusted_m=reversed_manifest_root,
                  trusted_c=completeness_root)["error"] == (
                      "manifest-binding-cutoff-or-order-mismatch"
                  )
    assert verify(ds=dispositions, m=signed_manifest, cc=completeness,
                  trusted_m=root("substituted-trusted-manifest"),
                  trusted_c=completeness_root)["error"] == (
                      "manifest-binding-cutoff-or-order-mismatch"
                  )

    fork_body = dict(successor_body)
    fork_body.update({
        Keyword("disposition/challenge-root"): challenge_a,
        Keyword("disposition/status"): Keyword("dismissed"),
        Keyword("disposition/sequence"): 4,
        Keyword("disposition/predecessor-root"): predecessor,
        Keyword("disposition/superseded-by-challenge-root"): None,
    })
    fork = signed(fork_body)
    fork_dispositions = [first, superseded, successor, fork]
    fork_manifest_body = dict(manifest_body)
    fork_manifest_body[Keyword("manifest/cutoff-sequence")] = 4
    fork_manifest_body[Keyword("manifest/disposition-roots")] = [
        item[Keyword("disposition/root")] for item in fork_dispositions
    ]
    fork_manifest_root = domain_hash(
        "PRF_RESEARCH_CHALLENGE_DISPOSITION_MANIFEST_V1", fork_manifest_body
    )
    fork_manifest = {
        **fork_manifest_body,
        Keyword("manifest/root"): fork_manifest_root,
        Keyword("manifest/signature"):
            signer.sign(fork_manifest_root[7:].encode("ascii")).signature.hex(),
    }
    assert verify(ds=fork_dispositions, m=fork_manifest, cc=completeness,
                  trusted_m=fork_manifest_root,
                  trusted_c=completeness_root)["error"] == "forked-disposition-lineage"


def test_independent_accepted_risk_exception_requires_scoped_independent_threshold():
    verify, disposition, manifest, authority, policy, completeness, exception_authority = (
        _signed_disposition_snapshot()
    )
    exception_authority_root = exception_authority[Keyword("exception-authority/root")]
    policy_root = policy[Keyword("policy/root")]
    completeness_root = completeness[Keyword("completeness/root")]
    authority_root = authority[Keyword("authority/root")]
    manifest_root = manifest[Keyword("manifest/root")]
    challenge = disposition[Keyword("disposition/challenge-root")]
    duplicate_key_body = {
        key: value for key, value in exception_authority.items()
        if key != Keyword("exception-authority/root")
    }
    duplicate_signers = []
    for index in range(3):
        signer = dict(exception_authority[Keyword("exception-authority/signers")][0])
        signer[Keyword("exception-authority/principal-root")] = root(f"duplicate-principal-{index}")
        signer[Keyword("exception-authority/key-id")] = f"alias-key-{index}"
        signer[Keyword("exception-authority/public-key-content")] = Path(
            "framework/test/fixtures/signing-keys/research-policy-approvers/member-a.pub"
        ).read_text()
        duplicate_signers.append(signer)
    duplicate_key_body[Keyword("exception-authority/signers")] = sorted(
        duplicate_signers,
        key=lambda item: (item[Keyword("exception-authority/principal-root")],
                          item[Keyword("exception-authority/key-id")]),
    )
    duplicate_key_root = domain_hash("PRF_RESEARCH_EXCEPTION_AUTHORITY_V1", duplicate_key_body)
    duplicate_key_authority = {
        **duplicate_key_body, Keyword("exception-authority/root"): duplicate_key_root,
    }
    assert independently_validate_exception_authority(
        duplicate_key_authority, duplicate_key_root
    )["error"] == "duplicate-exception-authority-public-key"
    exception_body = {
        Keyword("schema/version"): "prf/research-challenge-accepted-risk.v1",
        Keyword("exception/policy-root"): policy_root,
        Keyword("exception/authority-root"): exception_authority_root,
        Keyword("exception/target-root"): policy[Keyword("policy/target-root")],
        Keyword("exception/completeness-root"): completeness_root,
        Keyword("exception/challenge-root"): challenge,
        Keyword("exception/disposition-root"): disposition[Keyword("disposition/root")],
        Keyword("exception/impact-root"): root("impact"),
        Keyword("exception/affected-scope-root"): root("affected-scope"),
        Keyword("exception/evidence-roots"): [root("exception-evidence")],
        Keyword("exception/limitations-root"): root("limitations"),
        Keyword("exception/review-condition-root"): root("review-condition"),
        Keyword("exception/sequence"): 1,
        Keyword("exception/expires-at-sequence"): 5,
        Keyword("exception/approvals"): [],
    }
    named_approvals = sorted([
        (name, {Keyword("approval/principal-root"): root(f"exception-{name}"),
                Keyword("approval/key-id"): f"{name}-key"})
        for name in ("member-a", "member-b")
    ], key=lambda item: item[1][Keyword("approval/principal-root")])
    exception_root_body = {
        **exception_body,
        Keyword("exception/approvals"): [approval for _, approval in named_approvals],
    }
    exception_root = domain_hash(
        "PRF_RESEARCH_CHALLENGE_ACCEPTED_RISK_V1", exception_root_body
    )
    exception_body[Keyword("exception/approvals")] = [
        {
            **approval,
            Keyword("approval/signature"):
                _load_test_signing_key_pair_named(name)[0].sign(
                    exception_root[7:].encode("ascii")
                ).signature.hex(),
        }
        for name, approval in named_approvals
    ]
    exception = {
        **exception_body,
        Keyword("exception/root"): exception_root,
    }
    disposition_inputs = {
        "authority": authority,
        "dispositions": [disposition],
        "manifest": manifest,
        "trusted-authority-root": authority_root,
        "trusted-manifest-root": manifest_root,
    }
    args = (
        policy, completeness, disposition_inputs, exception_authority, exception,
        policy_root, completeness_root, exception_authority_root, 5,
    )
    result = independently_verify_accepted_risk_exception(*args)
    assert result["valid"] is True, result
    validate_schema_payload("prf-research-accepted-risk-verification.v1.json",
                             result["artifact"])

    bad_signature = dict(exception)
    bad_approvals = list(exception[Keyword("exception/approvals")])
    bad_approvals[0] = {**bad_approvals[0], Keyword("approval/signature"): "0" * 128}
    bad_signature[Keyword("exception/approvals")] = bad_approvals
    assert independently_verify_accepted_risk_exception(
        policy, completeness, disposition_inputs, exception_authority, bad_signature,
        policy_root, completeness_root, exception_authority_root, 5,
    )["error"] == "invalid-exception-approval-signature"

    expired = dict(exception)
    expired[Keyword("exception/expires-at-sequence")] = 4
    body = {key: value for key, value in expired.items()
            if key != Keyword("exception/root")}
    root_body = {**body, Keyword("exception/approvals"): [
        {key: value for key, value in approval.items()
         if key != Keyword("approval/signature")}
        for approval in body[Keyword("exception/approvals")]
    ]}
    expired_root = domain_hash("PRF_RESEARCH_CHALLENGE_ACCEPTED_RISK_V1", root_body)
    expired_approvals = []
    for name, approval in zip(("member-a", "member-b"),
                              root_body[Keyword("exception/approvals")]):
        expired_approvals.append({
            **approval,
            Keyword("approval/signature"):
                _load_test_signing_key_pair_named(name)[0].sign(
                    expired_root[7:].encode("ascii")
                ).signature.hex(),
        })
    expired[Keyword("exception/approvals")] = expired_approvals
    expired[Keyword("exception/root")] = expired_root
    assert independently_verify_accepted_risk_exception(
        policy, completeness, disposition_inputs, exception_authority, expired,
        policy_root, completeness_root, exception_authority_root, 5,
    )["error"] == "accepted-risk-expired-or-invalid-sequence"


def test_independent_disposition_replay_accepts_all_seven_scoped_statuses():
    verify, _, _, authority, policy, base_completeness, _ = _signed_disposition_snapshot()
    signer, _ = _load_test_signing_key_pair()
    reviewer = authority[Keyword("authority/disposition-signers")][0]
    claimant_challenge = root("all-status-claimant-withdrawal")
    superseded_challenge = root("all-status-superseded")
    successor_challenge = root("all-status-successor")
    challenge_for_duplicate = root("all-status-duplicate")
    challenges = sorted([
        root("all-status-upheld"), root("all-status-partial"),
        root("all-status-dismissed"), root("all-status-inconclusive"),
        claimant_challenge, superseded_challenge, successor_challenge,
        challenge_for_duplicate,
    ])

    authority_body = {key: value for key, value in authority.items()
                      if key != Keyword("authority/root")}
    claimant = {
        Keyword("authority/principal-root"): root("claimant"),
        Keyword("authority/key-id"): "claimant-key",
        Keyword("authority/role"): Keyword("claimant"),
        Keyword("authority/allowed-dispositions"): [Keyword("withdrawn")],
        Keyword("authority/challenge-roots"): [claimant_challenge],
        Keyword("authority/public-key-content"):
            reviewer[Keyword("authority/public-key-content")],
        Keyword("authority/valid-from-sequence"): 1,
        Keyword("authority/revoked-from-sequence"): None,
    }
    authority_body[Keyword("authority/disposition-signers")] = sorted(
        [reviewer, claimant],
        key=lambda item: (item[Keyword("authority/principal-root")],
                          item[Keyword("authority/key-id")]),
    )
    authority_root = domain_hash("PRF_RESEARCH_RESOLUTION_AUTHORITY_V1", authority_body)
    authority = {**authority_body, Keyword("authority/root"): authority_root}

    policy_body = {key: value for key, value in policy.items()
                   if key != Keyword("policy/root")}
    policy_body[Keyword("policy/disposition-authority-root")] = authority_root
    policy_root = domain_hash("PRF_RESEARCH_RESOLUTION_POLICY_V1", policy_body)
    policy = {**policy_body, Keyword("policy/root"): policy_root}

    completeness_body = {key: value for key, value in base_completeness.items()
                         if key != Keyword("completeness/root")}
    completeness_body[Keyword("completeness/policy-root")] = policy_root
    completeness_body[Keyword("completeness/challenge-roots")] = challenges
    completeness_body[Keyword("completeness/supersession-links")] = [{
        Keyword("challenge/root"): successor_challenge,
        Keyword("supersedes/challenge-root"): superseded_challenge,
        Keyword("event/root"): root("all-status-supersession-event"),
    }]
    completeness_root = domain_hash(
        "PRF_RESEARCH_CHALLENGE_COMPLETENESS_V1", completeness_body
    )
    completeness = {**completeness_body, Keyword("completeness/root"): completeness_root}

    status_by_challenge = {
        root("all-status-upheld"): (Keyword("upheld"), Keyword("disposition-reviewer"), root("reviewer"), "reviewer-key"),
        root("all-status-partial"): (Keyword("partially-upheld"), Keyword("disposition-reviewer"), root("reviewer"), "reviewer-key"),
        root("all-status-dismissed"): (Keyword("dismissed"), Keyword("disposition-reviewer"), root("reviewer"), "reviewer-key"),
        root("all-status-inconclusive"): (Keyword("inconclusive"), Keyword("disposition-reviewer"), root("reviewer"), "reviewer-key"),
        claimant_challenge: (Keyword("withdrawn"), Keyword("claimant"), root("claimant"), "claimant-key"),
        superseded_challenge: (Keyword("superseded"), Keyword("disposition-reviewer"), root("reviewer"), "reviewer-key"),
        successor_challenge: (Keyword("dismissed"), Keyword("disposition-reviewer"), root("reviewer"), "reviewer-key"),
        challenge_for_duplicate: (Keyword("duplicate"), Keyword("disposition-reviewer"), root("reviewer"), "reviewer-key"),
    }
    dispositions, roots = [], []
    for sequence, challenge in enumerate(challenges, 1):
        status, role, principal, key_id = status_by_challenge[challenge]
        is_partial = status == Keyword("partially-upheld")
        body = {
            Keyword("schema/version"): "prf/research-challenge-disposition.v1",
            Keyword("disposition/policy-root"): policy_root,
            Keyword("disposition/authority-root"): authority_root,
            Keyword("disposition/target-root"): policy_body[Keyword("policy/target-root")],
            Keyword("disposition/completeness-root"): completeness_root,
            Keyword("disposition/challenge-root"): challenge,
            Keyword("disposition/status"): status,
            Keyword("disposition/sequence"): sequence,
            Keyword("disposition/reason-code"): Keyword("review/outcome"),
            Keyword("disposition/explanation-root"): root(["explanation", challenge]),
            Keyword("disposition/evidence-roots"): (
                [] if status == Keyword("withdrawn") else [root(["evidence", challenge])]
            ),
            Keyword("disposition/accepted-scope-root"):
                root("accepted-scope") if is_partial else None,
            Keyword("disposition/residual-scope-root"):
                root("residual-scope") if is_partial else None,
            Keyword("disposition/authority-role"): role,
            Keyword("disposition/principal-root"): principal,
            Keyword("disposition/key-id"): key_id,
            Keyword("disposition/predecessor-root"): None,
            Keyword("disposition/superseded-by-challenge-root"):
                successor_challenge if status == Keyword("superseded") else None,
            Keyword("disposition/duplicate-of-challenge-root"):
                root("all-status-upheld") if status == Keyword("duplicate") else None,
        }
        disposition_root = domain_hash("PRF_RESEARCH_CHALLENGE_DISPOSITION_V1", body)
        item = {
            **body,
            Keyword("disposition/root"): disposition_root,
            Keyword("disposition/signature"):
                signer.sign(disposition_root[7:].encode("ascii")).signature.hex(),
        }
        dispositions.append(item)
        roots.append(disposition_root)
    manifest_body = {
        Keyword("schema/version"): "prf/research-challenge-disposition-manifest.v1",
        Keyword("manifest/policy-root"): policy_root,
        Keyword("manifest/authority-root"): authority_root,
        Keyword("manifest/target-root"): policy_body[Keyword("policy/target-root")],
        Keyword("manifest/completeness-root"): completeness_root,
        Keyword("manifest/cutoff-label"): "all-statuses",
        Keyword("manifest/cutoff-sequence"): len(dispositions),
        Keyword("manifest/disposition-roots"): roots,
        Keyword("manifest/authority-principal-root"): root("reviewer"),
        Keyword("manifest/key-id"): "reviewer-key",
    }
    manifest_root = domain_hash(
        "PRF_RESEARCH_CHALLENGE_DISPOSITION_MANIFEST_V1", manifest_body
    )
    manifest = {
        **manifest_body,
        Keyword("manifest/root"): manifest_root,
        Keyword("manifest/signature"):
            signer.sign(manifest_root[7:].encode("ascii")).signature.hex(),
    }
    result = independently_verify_disposition_snapshot(
        policy, completeness, authority, dispositions, manifest,
        policy_root, authority_root, completeness_root, manifest_root,
    )
    assert result["valid"] is True, result
    assert len(result["effective-dispositions"]) == len(challenges)

    unsorted_authority_body = {
        key: value for key, value in authority.items()
        if key != Keyword("authority/root")
    }
    unsorted_authority_body[Keyword("authority/disposition-signers")] = list(reversed(
        authority[Keyword("authority/disposition-signers")]
    ))
    unsorted_authority_root = domain_hash(
        "PRF_RESEARCH_RESOLUTION_AUTHORITY_V1", unsorted_authority_body
    )
    unsorted_authority = {
        **unsorted_authority_body,
        Keyword("authority/root"): unsorted_authority_root,
    }
    assert independently_validate_disposition_authority(
        unsorted_authority, unsorted_authority_root
    )["error"] == "noncanonical-authority-order"


def test_intake_event_and_chain_link_vectors():
    target = root("golden-target")
    genesis = root("golden-genesis")
    event = {
        Keyword("schema/version"): "prf/research-challenge-intake-event.v1",
        Keyword("event/source-id"): "golden-register",
        Keyword("event/sequence"): 1,
        Keyword("event/previous-root"): genesis,
        Keyword("event/target-root"): target,
        Keyword("event/classification"): Keyword("included"),
        Keyword("event/challenge-root"): root("golden-challenge"),
        Keyword("event/supersedes-challenge-root"): None,
        Keyword("event/alias-root"): None,
        Keyword("event/reason-code"): None,
        Keyword("event/key-id"): "golden-key",
    }
    event_root = domain_hash("PRF_RESEARCH_CHALLENGE_INTAKE_EVENT_V1", event)
    assert event_root == "sha256:f2afd2a95738c14eae644a9dc080cc1c703f3166e25ecf3ad21daa805dff6a23"
    validate_schema_payload(
        "prf-research-challenge-intake-event.v1.json",
        schema_copy(event, Keyword("event/root"), event_root, Keyword("event/signature")),
    )
    link = {
        Keyword("source/id"): "golden-register",
        Keyword("source/sequence"): 1,
        Keyword("source/previous-root"): genesis,
        Keyword("source/event-root"): event_root,
    }
    assert domain_hash("PRF_RESEARCH_CHALLENGE_INTAKE_LINK_V1", link) == (
        "sha256:42ba14a8aa4c8fa6dbf955b284939cc6542b14853716aa7c78bfe4092a1beb7c"
    )


def test_empty_required_source_completeness_vector():
    target = root("golden-target")
    genesis = root("golden-genesis")
    completeness = {
        Keyword("schema/version"): "prf/research-challenge-completeness.v1",
        Keyword("completeness/policy-root"):
            "sha256:fccef2f8ba9f8219cc4620edf374476ef883daec6900ee87df4a364e94da33ea",
        Keyword("completeness/target-root"): target,
        Keyword("completeness/status"): Keyword("complete-within-declared-universe"),
        Keyword("completeness/source-receipts"):
            [{Keyword("source/id"): "golden-register",
              Keyword("source/cutoff-sequence"): 0,
              Keyword("source/cutoff-root"): genesis,
              Keyword("source/replayed-root"): genesis}],
        Keyword("completeness/challenge-roots"): [],
        Keyword("completeness/rejected-challenge-roots"): [],
        Keyword("completeness/quarantined-challenge-roots"): [],
        Keyword("completeness/duplicate-challenge-roots"): [],
        Keyword("completeness/supersession-links"): [],
        Keyword("completeness/included-event-roots"): [],
        Keyword("completeness/excluded"): [],
        Keyword("completeness/quarantined"): [],
        Keyword("completeness/duplicates"): [],
        Keyword("completeness/universe-limit"):
            "Only the required source prefixes committed by the frozen policy are covered; this does not establish universal absence of objections.",
        Keyword("completeness/operational-authority?"): False,
    }
    assert domain_hash("PRF_RESEARCH_CHALLENGE_COMPLETENESS_V1", completeness) == (
        "sha256:365302f82b1dafb6ebe3d17b35346c013a94f4d23ea71aeaa84e2a4d291da0b2"
    )
    validate_schema_payload(
        "prf-research-challenge-completeness.v1.json",
        schema_copy(completeness, Keyword("completeness/root"),
                    domain_hash("PRF_RESEARCH_CHALLENGE_COMPLETENESS_V1", completeness)),
    )


def test_resolution_policy_vector():
    target = root("golden-target")
    genesis = root("golden-genesis")
    exception_authority = {
        Keyword("schema/version"): "prf/research-exception-authority.v1",
        Keyword("exception-authority/threshold"): 0,
        Keyword("exception-authority/signers"): [],
    }
    policy = {
        Keyword("schema/version"): "prf/research-resolution-policy.v1",
        Keyword("policy/target-root"): target,
        Keyword("policy/method-root"): root("golden-method"),
        Keyword("policy/intake-sources"): [
            {
                Keyword("source/id"): "golden-register",
                Keyword("source/genesis-root"): genesis,
                Keyword("source/cutoff-sequence"): 0,
                Keyword("source/cutoff-root"): genesis,
                Keyword("source/scope-rule"): Keyword("exact-target-root"),
                Keyword("source/keys"): [
                    {
                        Keyword("key/id"): "golden-key",
                        Keyword("key/principal-root"): root("golden-principal"),
                        Keyword("key/public-key-content"): "PUBLIC-KEY-GOLDEN-V1",
                        Keyword("key/valid-from-sequence"): 0,
                        Keyword("key/revoked-from-sequence"): None,
                    }
                ],
            }
        ],
        Keyword("policy/disposition-authority-root"): root("golden-disposition-authority"),
        Keyword("policy/exception-authority-root"): domain_hash(
            "PRF_RESEARCH_EXCEPTION_AUTHORITY_V1", exception_authority
        ),
        Keyword("policy/ratification-policy-root"): root("golden-ratification-policy"),
    }
    assert domain_hash("PRF_RESEARCH_RESOLUTION_POLICY_V1", policy) == (
        "sha256:fccef2f8ba9f8219cc4620edf374476ef883daec6900ee87df4a364e94da33ea"
    )
    validate_schema_payload(
        "prf-research-exception-authority.v1.json",
        schema_copy(exception_authority, Keyword("exception-authority/root"),
                    domain_hash("PRF_RESEARCH_EXCEPTION_AUTHORITY_V1", exception_authority)),
    )
    validate_schema_payload(
        "prf-research-resolution-policy.v1.json",
        schema_copy(policy, Keyword("policy/root"),
                    domain_hash("PRF_RESEARCH_RESOLUTION_POLICY_V1", policy)),
    )


def test_applicability_policy_vector():
    app_root = lambda label: domain_root("RLC_APPLICABILITY_TEST", Keyword(label))
    policy = {
        Keyword("schema/version"): "prf/research-resolution-applicability-policy.v1",
        Keyword("policy/subject-root"): app_root("subject"),
        Keyword("policy/historical-closure-root"): app_root("closure"),
        Keyword("policy/current-revision-root"): app_root("revision"),
        Keyword("policy/dependency-set-root"): app_root("dependencies"),
        Keyword("policy/method-root"): app_root("method"),
        Keyword("policy/membership-root"): app_root("membership"),
        Keyword("policy/observer-authority-root"): app_root("authority"),
        Keyword("policy/time-verifier-root"): app_root("time-verifier"),
        Keyword("policy/required-observer-count"): 2,
        Keyword("policy/max-age-seconds"): 100,
    }
    assert domain_hash("PRF_RESEARCH_RESOLUTION_APPLICABILITY_POLICY_V1", policy) == (
        "sha256:c5063bf62d91c315973a6db78a248bce0f55fe9d3373c00014421a23a0da8699"
    )


def test_applicability_authority_observation_and_assessment_vectors():
    app_root = lambda label: domain_root("RLC_APPLICABILITY_TEST", Keyword(label))
    public_key = Path(
        "framework/test/fixtures/signing-keys/research-policy-approvers/member-a.pub"
    ).read_text()
    principal_root = app_root("golden-observer")
    authority_body = {
        Keyword("schema/version"): "prf/research-applicability-authority.v1",
        Keyword("authority/observers"): [
            {
                Keyword("observer/id"): "golden-observer",
                Keyword("observer/principal-root"): principal_root,
                Keyword("observer/key-id"): "golden-observer-key",
                Keyword("observer/public-key-content"): public_key,
                Keyword("observer/valid-from-sequence"): 0,
                Keyword("observer/revoked-from-sequence"): None,
            }
        ],
    }
    authority_root = domain_hash(
        "PRF_RESEARCH_APPLICABILITY_AUTHORITY_V1", authority_body
    )
    policy_body = {
        Keyword("schema/version"): "prf/research-resolution-applicability-policy.v1",
        Keyword("policy/subject-root"): app_root("golden-subject"),
        Keyword("policy/historical-closure-root"): app_root("golden-closure"),
        Keyword("policy/current-revision-root"): app_root("golden-revision"),
        Keyword("policy/dependency-set-root"): app_root("golden-dependencies"),
        Keyword("policy/method-root"): app_root("golden-method"),
        Keyword("policy/membership-root"): app_root("golden-membership"),
        Keyword("policy/observer-authority-root"): authority_root,
        Keyword("policy/time-verifier-root"): app_root("golden-time-verifier"),
        Keyword("policy/required-observer-count"): 1,
        Keyword("policy/max-age-seconds"): 100,
    }
    policy_root = domain_hash(
        "PRF_RESEARCH_RESOLUTION_APPLICABILITY_POLICY_V1", policy_body
    )
    time_context_root = domain_root(
        "RLC_APPLICABILITY_TEST", {Keyword("as-of"): 1000}
    )
    observation_body = {
        Keyword("schema/version"): "prf/research-applicability-observation.v1",
        Keyword("observation/policy-root"): policy_root,
        Keyword("observation/subject-root"): policy_body[Keyword("policy/subject-root")],
        Keyword("observation/historical-closure-root"):
            policy_body[Keyword("policy/historical-closure-root")],
        Keyword("observation/current-revision-root"):
            policy_body[Keyword("policy/current-revision-root")],
        Keyword("observation/dependency-set-root"):
            policy_body[Keyword("policy/dependency-set-root")],
        Keyword("observation/method-root"): policy_body[Keyword("policy/method-root")],
        Keyword("observation/membership-root"):
            policy_body[Keyword("policy/membership-root")],
        Keyword("observation/sequence"): 1,
        Keyword("observation/observed-at-epoch-seconds"): 950,
        Keyword("observation/expires-at-epoch-seconds"): 1100,
        Keyword("observation/status"): Keyword("current"),
        Keyword("observation/superseded-by-root"): None,
        Keyword("observation/invalidation-root"): None,
        Keyword("observation/key-id"): "golden-observer-key",
    }
    observation_root = domain_hash(
        "PRF_RESEARCH_APPLICABILITY_OBSERVATION_V1", observation_body
    )
    assessment_body = {
        Keyword("schema/version"): "prf/research-applicability-assessment.v1",
        Keyword("applicability/policy-root"): policy_root,
        Keyword("applicability/subject-root"):
            policy_body[Keyword("policy/subject-root")],
        Keyword("applicability/historical-closure-root"):
            policy_body[Keyword("policy/historical-closure-root")],
        Keyword("applicability/as-of-epoch-seconds"): 1000,
        Keyword("applicability/time-context-root"): time_context_root,
        Keyword("applicability/observation-roots"): [observation_root],
        Keyword("applicability/status"): Keyword("current-observed"),
        Keyword("applicability/reasons"): [],
        Keyword("applicability/observer-principals"): [principal_root],
        Keyword("applicability/observer-independence"): Keyword("not-established"),
        Keyword("applicability/latestness"): Keyword("not-established"),
        Keyword("applicability/operational-authority?"): False,
    }
    assessment_root = domain_hash(
        "PRF_RESEARCH_APPLICABILITY_ASSESSMENT_V1", assessment_body
    )
    assert authority_root == (
        "sha256:e352ccfe751d10ce502281bf06e8f42585e25724cacef7d9e521850c9c73355f"
    )
    assert policy_root == (
        "sha256:67f4bc858ff83726c48503323c1a74231e0f93fd38e2f692b8fbf792133afe92"
    )
    validate_schema_payload(
        "prf-research-applicability-authority.v1.json",
        schema_copy(authority_body, Keyword("authority/root"), authority_root),
    )
    validate_schema_payload(
        "prf-research-resolution-applicability-policy.v1.json",
        schema_copy(policy_body, Keyword("policy/root"), policy_root),
    )
    assert time_context_root == (
        "sha256:ed2766792e1d409d5fb2230a98b0de799ff10b079b520f4bf9385b9ef567574b"
    )
    assert observation_root == (
        "sha256:cb8d9cc6a73a4db8b233b8827b848a9567cb6b2246285cdafbebbb17978fe80c"
    )
    assert assessment_root == (
        "sha256:0f05ce98c4b9c798a0550a1b4b492d080c77a182be37dcf9d0061170733d0ab6"
    )
    validate_schema_payload(
        "prf-research-applicability-observation.v1.json",
        schema_copy(observation_body, Keyword("observation/root"), observation_root,
                    Keyword("observation/signature")),
    )
    validate_schema_payload(
        "prf-research-applicability-assessment.v1.json",
        schema_copy(assessment_body, Keyword("applicability/root"), assessment_root),
    )


def test_readback_v2_view_vector():
    readback_root = lambda label: domain_root("RLC_READBACK_TEST", Keyword(label))
    view = {
        Keyword("schema/version"): "prf/research-resolution-view.v2",
        Keyword("view/subject-root"): readback_root("subject"),
        Keyword("view/claim-root"): readback_root("claim"),
        Keyword("view/policy-root"): readback_root("policy"),
        Keyword("view/scope-root"): readback_root("scope"),
        Keyword("view/cutoff-root"): readback_root("cutoff"),
        Keyword("view/method-root"): readback_root("method"),
        Keyword("view/source-roots"): [readback_root("source")],
        Keyword("view/challenge-total"): 2,
        Keyword("view/disposition-counts"): {
            Keyword("upheld"): 1,
            Keyword("partially-upheld"): 0,
            Keyword("dismissed"): 1,
            Keyword("inconclusive"): 0,
            Keyword("withdrawn"): 0,
            Keyword("superseded"): 0,
            Keyword("duplicate"): 0,
        },
        Keyword("view/undisposed-count"): 0,
        Keyword("view/closure-status"): Keyword("historically-closed"),
        Keyword("view/closure-root"): readback_root("closure"),
        Keyword("view/outstanding-roots"): [],
        Keyword("view/exception-roots"): [],
        Keyword("view/remediation-roots"): [],
        Keyword("view/vote-roots"): [readback_root("vote")],
        Keyword("view/eligible-vote-count"): 1,
        Keyword("view/dissent-roots"): [readback_root("dissent")],
        Keyword("view/dissent-count"): 1,
        Keyword("view/applicability-status"): Keyword("expired"),
        Keyword("view/applicability-root"): readback_root("applicability"),
        Keyword("view/as-of"): "2026-12-03T00:00:00Z",
        Keyword("view/as-of-epoch-seconds"): 1796256000,
        Keyword("view/observation-observed-at-epoch-seconds"): 1796252400,
        Keyword("view/observation-age-seconds"): 3600,
        Keyword("view/limitations"): ["historical only"],
    }
    assert domain_hash("PRF_RESEARCH_RESOLUTION_VIEW_V2", view) == (
        "sha256:df70496823e253039c913ed3428f0701d318ead562b4273511fe58bf3b7729f3"
    )
    validate_schema_payload(
        "prf-research-resolution-view.v2.json",
        schema_copy(view, Keyword("view/root"),
                    domain_hash("PRF_RESEARCH_RESOLUTION_VIEW_V2", view)),
    )


def test_accepted_risk_signature_is_excluded_but_identity_is_committed():
    exception = {
        Keyword("schema/version"): "prf/research-challenge-accepted-risk.v1",
        Keyword("exception/policy-root"): root(Keyword("policy")),
        Keyword("exception/authority-root"): root(Keyword("exception-authority")),
        Keyword("exception/target-root"): root(Keyword("target")),
        Keyword("exception/completeness-root"): root(Keyword("completeness")),
        Keyword("exception/challenge-root"): root(Keyword("challenge")),
        Keyword("exception/disposition-root"): root(Keyword("disposition")),
        Keyword("exception/impact-root"): root(Keyword("impact")),
        Keyword("exception/affected-scope-root"): root(Keyword("scope")),
        Keyword("exception/evidence-roots"): [root(Keyword("exception-evidence"))],
        Keyword("exception/limitations-root"): root(Keyword("limitations")),
        Keyword("exception/review-condition-root"): root(Keyword("review-condition")),
        Keyword("exception/sequence"): 8,
        Keyword("exception/expires-at-sequence"): 12,
        Keyword("exception/approvals"): [
            {Keyword("approval/principal-root"): root(Keyword("approver-a")), Keyword("approval/key-id"): "exception-a"},
            {Keyword("approval/principal-root"): root(Keyword("approver-b")), Keyword("approval/key-id"): "exception-b"},
        ],
    }
    expected = "sha256:69ae236a6e239190557eab182015a0f11fa46461585618ee83b0b03504858293"
    digest = lambda body: domain_hash("PRF_RESEARCH_CHALLENGE_ACCEPTED_RISK_V1", body)
    assert digest(exception) == expected
    signed = {**exception, Keyword("exception/approvals"): [
        {**exception[Keyword("exception/approvals")][0], Keyword("approval/signature"): "sig-a"},
        {**exception[Keyword("exception/approvals")][1], Keyword("approval/signature"): "sig-b"},
    ]}
    strip_signatures = lambda body: {**body, Keyword("exception/approvals"): [
        {k: v for k, v in approval.items() if k != Keyword("approval/signature")}
        for approval in body[Keyword("exception/approvals")]
    ]}
    assert digest(strip_signatures(signed)) == expected
    signed_for_schema = {**signed, Keyword("exception/root"): expected,
                         Keyword("exception/approvals"): [
                             {**approval, Keyword("approval/signature"): "a" * 128}
                             for approval in signed[Keyword("exception/approvals")]
                         ]}
    validate_schema_payload(
        "prf-research-challenge-accepted-risk.v1.json", signed_for_schema
    )
    changed_identity = {**exception, Keyword("exception/approvals"): [
        {**exception[Keyword("exception/approvals")][0], Keyword("approval/key-id"): "substituted-key"},
        exception[Keyword("exception/approvals")][1],
    ]}
    assert digest(changed_identity) != expected


def test_claim_scope_withdrawal_effect_and_remediation_vectors():
    remediation_root = lambda value: domain_hash("RLC_REMEDIATION_TEST", value)
    withdrawn = remediation_root(Keyword("withdrawn-scope"))
    retained = remediation_root(Keyword("retained-scope"))
    effect = {
        Keyword("effect/kind"): Keyword("claim-scope-withdrawal"),
        Keyword("effect/withdrawn-scope-roots"): [withdrawn],
        Keyword("effect/retained-scope-roots"): [retained],
    }
    effect_root = domain_hash("PRF_RESEARCH_REMEDIATION_EFFECT_V1", effect)
    evidence = {Keyword("sample"): Keyword("scope-withdrawal")}
    body = {
        Keyword("schema/version"): "prf/research-remediation-verification.v1",
        Keyword("remediation/outcome-kind"): Keyword("claim-scope-withdrawal"),
        Keyword("remediation/target-root"): remediation_root(Keyword("target")),
        Keyword("remediation/challenge-root"): remediation_root(Keyword("challenge")),
        Keyword("remediation/disposition-root"): remediation_root(Keyword("disposition")),
        Keyword("remediation/prior-revision-root"): remediation_root(Keyword("prior")),
        Keyword("remediation/successor-revision-root"): remediation_root(Keyword("successor")),
        Keyword("remediation/method-root"): remediation_root(Keyword("method")),
        Keyword("remediation/evidence-root"):
            domain_hash("PRF_RESEARCH_REMEDIATION_EVIDENCE_V1", evidence),
        Keyword("remediation/expected-effect-root"): effect_root,
        Keyword("remediation/observed-effect-root"): effect_root,
        Keyword("remediation/verifier-root"): remediation_root(Keyword("verifier")),
        Keyword("remediation/status"): Keyword("verified"),
        Keyword("remediation/limitations"): ["cross-language vector"],
    }
    assert effect_root == (
        "sha256:81cc83c0589097cddd12ffd9e3adc877688378ce339520c586922fa9c92afbb1"
    )
    assert domain_hash("PRF_RESEARCH_REMEDIATION_VERIFICATION_V1", body) == (
        "sha256:b482120946458ca8e6725ae33ef6342b6fceb8b8dd00847684f7587b6fa653d0"
    )
    validate_schema_payload(
        "prf-research-remediation-verification.v1.json",
        schema_copy(body, Keyword("remediation/root"),
                    domain_hash("PRF_RESEARCH_REMEDIATION_VERIFICATION_V1", body)),
    )


def test_independent_remediation_replay_checks_verifier_and_effect_roots():
    r = lambda label: domain_hash("RLC_REMEDIATION_REPLAY_TEST", label)
    evidence = {Keyword("revision"): "r2", Keyword("regression-fixed?"): True}
    effect = {Keyword("effect/kind"): Keyword("corrective-change"),
              Keyword("effect/revision"): "r2",
              Keyword("effect/regression-fixed?"): True}
    verifier_root = r("verifier")
    method_root = r("method")
    evidence_root = domain_hash("PRF_RESEARCH_REMEDIATION_EVIDENCE_V1", evidence)
    effect_root = domain_hash("PRF_RESEARCH_REMEDIATION_EFFECT_V1", effect)
    body = {
        Keyword("schema/version"): "prf/research-remediation-verification.v1",
        Keyword("remediation/outcome-kind"): Keyword("corrective-change"),
        Keyword("remediation/target-root"): r("target"),
        Keyword("remediation/challenge-root"): r("challenge"),
        Keyword("remediation/disposition-root"): r("disposition"),
        Keyword("remediation/prior-revision-root"): r("prior"),
        Keyword("remediation/successor-revision-root"): r("successor"),
        Keyword("remediation/method-root"): method_root,
        Keyword("remediation/evidence-root"): evidence_root,
        Keyword("remediation/expected-effect-root"): effect_root,
        Keyword("remediation/observed-effect-root"): effect_root,
        Keyword("remediation/verifier-root"): verifier_root,
        Keyword("remediation/status"): Keyword("verified"),
        Keyword("remediation/limitations"): ["independent fixture callback"],
    }
    artifact = {**body, Keyword("remediation/root"): domain_hash(
        "PRF_RESEARCH_REMEDIATION_VERIFICATION_V1", body
    )}
    verifier = {"method-root": method_root, "verifier-root": verifier_root,
                "verify": lambda supplied: effect if supplied == evidence else None}
    registry = {verifier_root: verifier}
    result = independently_verify_remediation_artifact(artifact, evidence, registry)
    assert result["valid"] is True, result
    assert result["replayed-effect-root"] == effect_root

    substituted_verifier = {**verifier, "method-root": r("substituted-method")}
    substituted = independently_verify_remediation_artifact(
        artifact, evidence, {verifier_root: substituted_verifier}
    )
    assert substituted["valid"] is False
    assert substituted["status"] == Keyword("not-comparable")

    failed_effect = {**effect, Keyword("effect/revision"): "r3"}
    failed_registry = {verifier_root: {**verifier, "verify": lambda _: failed_effect}}
    failed = independently_verify_remediation_artifact(artifact, evidence, failed_registry)
    assert failed["valid"] is False
    assert failed["errors"] == [
        "observed-effect-root-mismatch",
        "persisted-status-mismatch",
        "independent-remediation-replay-failed",
    ]

    failed_effect_root = domain_hash(
        "PRF_RESEARCH_REMEDIATION_EFFECT_V1", failed_effect
    )
    failed_artifact_body = {
        **body,
        Keyword("remediation/expected-effect-root"): failed_effect_root,
        Keyword("remediation/observed-effect-root"): effect_root,
        Keyword("remediation/status"): Keyword("failed"),
    }
    failed_artifact = {
        **failed_artifact_body,
        Keyword("remediation/root"): domain_hash(
            "PRF_RESEARCH_REMEDIATION_VERIFICATION_V1", failed_artifact_body
        ),
    }
    persisted_failure = independently_verify_remediation_artifact(
        failed_artifact, evidence, registry
    )
    assert persisted_failure["status"] == Keyword("failed")
    assert persisted_failure["valid"] is False
    assert persisted_failure["errors"] == ["independent-remediation-replay-failed"]


def test_independent_method_verification_vector():
    method_root = lambda value: domain_hash("RLC_METHOD_TEST", value)
    result = {Keyword("tests"): 3, Keyword("status"): Keyword("pass")}
    result_root = domain_hash("PRF_RESEARCH_METHOD_RESULT_V1", result)
    body = {
        Keyword("schema/version"): "prf/research-method-verification.v1",
        Keyword("method/target-root"): method_root(Keyword("target")),
        Keyword("method/policy-root"): method_root(Keyword("policy")),
        Keyword("method/method-root"): method_root(Keyword("method")),
        Keyword("method/implementation-root"): method_root(Keyword("implementation")),
        Keyword("method/fixtures-root"): method_root(Keyword("fixtures")),
        Keyword("method/evidence-root"): method_root(Keyword("evidence")),
        Keyword("method/expected-result-root"): result_root,
        Keyword("method/observed-result-root"): result_root,
        Keyword("method/verifier-root"): method_root(Keyword("verifier")),
        Keyword("method/verification-class"): Keyword("independent-reimplementation"),
        Keyword("method/status"): Keyword("verified"),
        Keyword("method/limitations"): ["golden"],
    }
    assert result_root == (
        "sha256:659ed209b5443e6cd9e444d33a8802c3e5bee3de5c2265309c6c0c9b9aaa3fc4"
    )
    assert domain_hash("PRF_RESEARCH_METHOD_VERIFICATION_V1", body) == (
        "sha256:db8c14794d069c3bfde324f5f5e173b20c8732d2011a60922f100a61be1fa01b"
    )
    validate_schema_payload(
        "prf-research-method-verification.v1.json",
        schema_copy(body, Keyword("method/root"),
                    domain_hash("PRF_RESEARCH_METHOD_VERIFICATION_V1", body)),
    )


def test_remaining_schema_payload_vectors():
    fixture_public_key = Path(
        "framework/test/fixtures/signing-keys/research-policy-approvers/member-a.pub"
    ).read_text()
    signer = {
        Keyword("authority/principal-root"): root("authority-principal"),
        Keyword("authority/key-id"): "golden-reviewer-key",
        Keyword("authority/role"): Keyword("disposition-reviewer"),
        Keyword("authority/allowed-dispositions"): [Keyword("dismissed")],
        Keyword("authority/challenge-roots"): [],
        Keyword("authority/public-key-content"): fixture_public_key,
        Keyword("authority/valid-from-sequence"): 0,
        Keyword("authority/revoked-from-sequence"): None,
    }
    authority = {
        Keyword("schema/version"): "prf/research-resolution-authority.v1",
        Keyword("authority/disposition-signers"): [signer],
    }
    authority_root = domain_hash("PRF_RESEARCH_RESOLUTION_AUTHORITY_V1", authority)
    assert authority_root == (
        "sha256:a738c6712fddcb2fe7f4f69e8d45193975e44f93314fe6ca4e042021b6ca3d83"
    )
    validate_schema_payload(
        "prf-research-resolution-authority.v1.json",
        schema_copy(authority, Keyword("authority/root"), authority_root),
    )

    accepted_risk_verification = {
        Keyword("schema/version"): "prf/research-accepted-risk-verification.v1",
        Keyword("verification/policy-root"): root("policy"),
        Keyword("verification/exception-authority-root"): root("exception-authority"),
        Keyword("verification/target-root"): root("target"),
        Keyword("verification/completeness-root"): root("completeness"),
        Keyword("verification/challenge-root"): root("challenge"),
        Keyword("verification/disposition-root"): root("disposition"),
        Keyword("verification/exception-root"): root("exception"),
        Keyword("verification/cutoff-sequence"): 8,
        Keyword("verification/operational-authority?"): False,
    }
    validate_schema_payload(
        "prf-research-accepted-risk-verification.v1.json", accepted_risk_verification
    )

    disposition_verification = {
        Keyword("schema/version"): "prf/research-challenge-disposition-verification.v1",
        Keyword("verification/policy-root"): root("policy"),
        Keyword("verification/authority-root"): root("authority"),
        Keyword("verification/completeness-root"): root("completeness"),
        Keyword("verification/manifest-root"): root("manifest"),
        Keyword("verification/disposition-roots"): [root("disposition")],
        Keyword("verification/effective-dispositions"):
            {root("challenge"): root("disposition")},
        Keyword("verification/operational-authority?"): False,
    }
    validate_schema_payload(
        "prf-research-challenge-disposition-verification.v1.json",
        disposition_verification,
    )

    closure_report = {
        Keyword("schema/version"): "prf/research-resolution-closure-report.v1",
        Keyword("closure/status"): Keyword("blocked"),
        Keyword("closure/policy-root"): None,
        Keyword("closure/target-root"): None,
        Keyword("closure/completeness-root"): None,
        Keyword("closure/disposition-manifest-root"): None,
        Keyword("closure/ratification-root"): None,
        Keyword("closure/accepted-risk-exception-roots"): [],
        Keyword("closure/accepted-risk-exception-errors"): [],
        Keyword("closure/remediation-verification-roots"): [],
        Keyword("closure/remediation-verification-errors"): [],
        Keyword("closure/method-verification-roots"): [],
        Keyword("closure/method-verification-errors"):
            [Keyword("method-verification-required")],
        Keyword("closure/unresolved-dispositions"): [],
        Keyword("closure/blockers"): [
            Keyword(value) for value in (
                "empty-or-invalid-disposition-authorities",
                "empty-or-invalid-required-source-universe",
                "invalid-authority-fields",
                "invalid-disposition-authority-root",
                "invalid-exception-authority-root",
                "invalid-policy-fields",
                "invalid-policy-method-root",
                "invalid-policy-target-root",
                "invalid-ratification-policy-root",
                "invalid-source-history-map",
                "method-provenance-and-independent-verification-not-qualified",
                "missing-ratification-inputs",
                "unsupported-authority-schema",
                "unsupported-policy-schema",
            )
        ],
        Keyword("closure/root"): None,
        Keyword("closure/operational-authority?"): False,
    }
    closure_report[Keyword("report/root")] = domain_hash(
        "PRF_RESEARCH_RESOLUTION_CLOSURE_REPORT_V1", closure_report
    )
    assert closure_report[Keyword("report/root")] == (
        "sha256:ee6404648d06401fc92a54a30a4f5fa06631a7374baa776efb845ffcde3d531d"
    )
    assert independently_verify_closed_report(closure_report, {})["valid"] is True
    altered_blockers = dict(closure_report)
    altered_blockers[Keyword("closure/blockers")] = []
    altered_blockers.pop(Keyword("report/root"))
    altered_blockers[Keyword("report/root")] = domain_hash(
        "PRF_RESEARCH_RESOLUTION_CLOSURE_REPORT_V1", altered_blockers
    )
    assert independently_verify_closed_report(altered_blockers, {})["valid"] is False
    validate_schema_payload("prf-research-resolution-closure-report.v1.json", closure_report)

    readback_root = lambda label: domain_root("RLC_READBACK_TEST", Keyword(label))
    sub_verdicts = {
        Keyword("structure"): Keyword("pass"),
        Keyword("authority"): Keyword("pass"),
        Keyword("history-completeness"): Keyword("pass"),
        Keyword("disposition-coverage"): Keyword("pass"),
        Keyword("remediation"): Keyword("not-applicable"),
        Keyword("ratification"): Keyword("pass"),
        Keyword("method-provenance"): Keyword("pass"),
        Keyword("historical-closure"): Keyword("pass"),
        Keyword("current-applicability"): Keyword("fail"),
    }
    receipt = {
        Keyword("schema/version"): "prf/research-resolution-verification-receipt.v1",
        Keyword("receipt/view-root"):
            "sha256:df70496823e253039c913ed3428f0701d318ead562b4273511fe58bf3b7729f3",
        Keyword("receipt/trust-root"): readback_root("trust"),
        Keyword("receipt/verifier-root"): readback_root("verifier"),
        Keyword("receipt/sub-verdicts"): sub_verdicts,
        Keyword("receipt/status"): Keyword("not-established"),
        Keyword("receipt/authority?"): False,
    }
    receipt[Keyword("receipt/root")] = domain_hash(
        "PRF_RESEARCH_RESOLUTION_VERIFICATION_RECEIPT_V1", receipt
    )
    assert receipt[Keyword("receipt/root")] == (
        "sha256:5be16236d8b59fb7689e2ba05f33f167487ef93b3b07dcd462f943abe801d2d3"
    )
    validate_schema_payload("prf-research-resolution-verification-receipt.v1.json", receipt)

    statuses = ("upheld", "partially-upheld", "dismissed", "inconclusive",
                "withdrawn", "superseded", "duplicate")
    counts = {Keyword(status): int(status == "dismissed") for status in statuses}
    view_body = {
        Keyword("schema/version"): "prf/research-resolution-view.v2",
        Keyword("view/subject-root"): readback_root("subject"),
        Keyword("view/claim-root"): readback_root("claim"),
        Keyword("view/policy-root"): readback_root("policy"),
        Keyword("view/scope-root"): readback_root("scope"),
        Keyword("view/cutoff-root"): readback_root("cutoff"),
        Keyword("view/method-root"): readback_root("method"),
        Keyword("view/source-roots"): [readback_root("source")],
        Keyword("view/challenge-total"): 1,
        Keyword("view/disposition-counts"): counts,
        Keyword("view/undisposed-count"): 0,
        Keyword("view/closure-status"): Keyword("historically-closed"),
        Keyword("view/closure-root"): readback_root("closure"),
        Keyword("view/outstanding-roots"): [],
        Keyword("view/exception-roots"): [],
        Keyword("view/remediation-roots"): [],
        Keyword("view/vote-roots"): [readback_root("vote")],
        Keyword("view/eligible-vote-count"): 1,
        Keyword("view/dissent-roots"): [],
        Keyword("view/dissent-count"): 0,
        Keyword("view/applicability-status"): Keyword("current-observed"),
        Keyword("view/applicability-root"): readback_root("applicability"),
        Keyword("view/as-of"): "2026-12-03T00:00:00Z",
        Keyword("view/as-of-epoch-seconds"): 1796256000,
        Keyword("view/observation-observed-at-epoch-seconds"): 1796255990,
        Keyword("view/observation-age-seconds"): 10,
        Keyword("view/limitations"): [],
    }
    view = {
        **view_body,
        Keyword("view/root"): domain_hash("PRF_RESEARCH_RESOLUTION_VIEW_V2", view_body),
    }
    retained_evidence = {Keyword("bundle/root"): readback_root("retained-bundle")}
    trust_root = readback_root("receipt-trust")
    verifier_root = readback_root("receipt-verifier")
    passing = {
        Keyword("structure"): Keyword("pass"),
        Keyword("authority"): Keyword("pass"),
        Keyword("history-completeness"): Keyword("pass"),
        Keyword("disposition-coverage"): Keyword("pass"),
        Keyword("remediation"): Keyword("not-applicable"),
        Keyword("ratification"): Keyword("pass"),
        Keyword("method-provenance"): Keyword("pass"),
        Keyword("historical-closure"): Keyword("pass"),
        Keyword("current-applicability"): Keyword("pass"),
    }
    verifier = {
        "trust-root": trust_root,
        "verifier-root": verifier_root,
        "verify": lambda context: {
            Keyword("result/view-root"): context["view"][Keyword("view/root")],
            Keyword("result/trust-root"): context["trust-root"],
            Keyword("result/verifier-root"): context["verifier-root"],
            Keyword("result/sub-verdicts"): passing
                if context["evidence-bundle"] == retained_evidence else {
                    **passing, Keyword("history-completeness"): Keyword("not-established")
                },
        },
    }
    receipt_body = {
        Keyword("schema/version"): "prf/research-resolution-verification-receipt.v1",
        Keyword("receipt/view-root"): view[Keyword("view/root")],
        Keyword("receipt/trust-root"): trust_root,
        Keyword("receipt/verifier-root"): verifier_root,
        Keyword("receipt/sub-verdicts"): passing,
        Keyword("receipt/status"): Keyword("pass"),
        Keyword("receipt/authority?"): False,
    }
    replayed_receipt = {
        **receipt_body,
        Keyword("receipt/root"): domain_hash(
            "PRF_RESEARCH_RESOLUTION_VERIFICATION_RECEIPT_V1", receipt_body
        ),
    }
    registry = {verifier_root: verifier}
    assert independently_verify_resolution_receipt(
        replayed_receipt, view, retained_evidence, registry, trust_root, verifier_root
    )["valid"] is True
    bad_totals_body = {
        **{key: value for key, value in view.items() if key != Keyword("view/root")},
        Keyword("view/disposition-counts"): {**counts, Keyword("dismissed"): 2},
    }
    bad_totals = {
        **bad_totals_body,
        Keyword("view/root"): domain_hash("PRF_RESEARCH_RESOLUTION_VIEW_V2", bad_totals_body),
    }
    assert "disposition-counts-exceed-challenge-total" in (
        independently_validate_resolution_view(bad_totals)["errors"]
    )
    bad_observation_body = {
        **{key: value for key, value in view.items() if key != Keyword("view/root")},
        Keyword("view/observation-age-seconds"): 9,
    }
    bad_observation = {
        **bad_observation_body,
        Keyword("view/root"):
            domain_hash("PRF_RESEARCH_RESOLUTION_VIEW_V2", bad_observation_body),
    }
    assert "observation-age-mismatch" in (
        independently_validate_resolution_view(bad_observation)["errors"]
    )
    wrong_evidence = independently_verify_resolution_receipt(
        replayed_receipt, view, {Keyword("bundle/root"): readback_root("substituted")},
        registry, trust_root, verifier_root,
    )
    assert wrong_evidence["valid"] is False
    assert "receipt-verdicts-do-not-match-replay" in wrong_evidence["errors"]
    unestablished_self_root = {
        **replayed_receipt, Keyword("receipt/status"): Keyword("not-established"),
    }
    unestablished_body = {
        key: value for key, value in unestablished_self_root.items()
        if key != Keyword("receipt/root")
    }
    unestablished_self_root[Keyword("receipt/root")] = domain_hash(
        "PRF_RESEARCH_RESOLUTION_VERIFICATION_RECEIPT_V1", unestablished_body
    )
    self_rooted_status = independently_verify_resolution_receipt(
        unestablished_self_root, view, retained_evidence, registry, trust_root, verifier_root
    )
    assert self_rooted_status["valid"] is False
    assert "receipt-status-does-not-match-replay" in self_rooted_status["errors"]
    substituted_trust = independently_verify_resolution_receipt(
        replayed_receipt, view, retained_evidence, registry, readback_root("wrong-trust"),
        verifier_root,
    )
    assert substituted_trust["valid"] is False
    assert "trusted-verifier-replay-failed" in substituted_trust["errors"]

    legacy_view = {
        Keyword("schema-version"): "prf/research-resolution-view.v1",
        Keyword("resolution-view/subject-root"): root("subject"),
        Keyword("resolution-view/scope-root"): root("scope"),
        Keyword("resolution-view/method-root"): root("method"),
        Keyword("resolution-view/evidence-root"): root("evidence"),
        Keyword("resolution-view/claim-status"): Keyword("not-established"),
        Keyword("resolution-view/method-status"): Keyword("unverified"),
        Keyword("resolution-view/method-source-status"): Keyword("unverified"),
        Keyword("resolution-view/reproduction-status"): Keyword("absent"),
        Keyword("resolution-view/ratification-status"): Keyword("unverified"),
        Keyword("resolution-view/operational-authority?"): False,
        Keyword("resolution-view/limitations"): ["historical v1 projection"],
        Keyword("resolution-view/root"): root("legacy-view"),
    }
    validate_schema_payload("prf-research-resolution-view.v1.json", legacy_view)


def test_independent_method_artifact_binding_and_trust_failures():
    method_root_fn = lambda value: domain_hash("RLC_METHOD_TEST", Keyword(value))
    evidence = {Keyword("sample"): Keyword("method-evidence")}
    observed_result = {Keyword("method-result"): Keyword("passes")}
    verifier_root = method_root_fn("independent-verifier")
    method_root = method_root_fn("method")
    implementation_root = method_root_fn("independent-implementation")
    fixtures_root = method_root_fn("fixtures")
    verifier = {
        "verifier-root": verifier_root,
        "method-root": method_root,
        "implementation-root": implementation_root,
        "fixtures-root": fixtures_root,
        "verification-class": Keyword("independent-reimplementation"),
    }
    result_root = domain_hash("PRF_RESEARCH_METHOD_RESULT_V1", observed_result)
    artifact = {
        Keyword("schema/version"): "prf/research-method-verification.v1",
        Keyword("method/target-root"): method_root_fn("target"),
        Keyword("method/policy-root"): method_root_fn("policy"),
        Keyword("method/method-root"): method_root,
        Keyword("method/implementation-root"): implementation_root,
        Keyword("method/fixtures-root"): fixtures_root,
        Keyword("method/evidence-root"):
            domain_hash("PRF_RESEARCH_METHOD_EVIDENCE_V1", evidence),
        Keyword("method/expected-result-root"): result_root,
        Keyword("method/observed-result-root"): result_root,
        Keyword("method/verifier-root"): verifier_root,
        Keyword("method/verification-class"): Keyword("independent-reimplementation"),
        Keyword("method/status"): Keyword("verified"),
        Keyword("method/limitations"): ["test implementation"],
    }
    artifact[Keyword("method/root")] = domain_hash(
        "PRF_RESEARCH_METHOD_VERIFICATION_V1", artifact
    )
    assert artifact[Keyword("method/root")] == (
        "sha256:2f2647d61e68d5f8f849d7155d58d600578a47985351b12ea7bfd9df218d2d1a"
    )
    assert independently_validate_method_artifact(
        artifact, evidence, verifier, verifier_root, observed_result
    )
    callback_verifier = {**verifier, "verify": lambda supplied: observed_result
                         if supplied == evidence else None}
    replay = independently_verify_method_artifact(
        artifact, evidence, verifier_root, {verifier_root: callback_verifier}
    )
    assert replay["valid"] is True, replay
    changed_replay = independently_verify_method_artifact(
        artifact, evidence, verifier_root,
        {verifier_root: {**callback_verifier,
                         "verify": lambda _: {Keyword("method-result"): Keyword("fails")}}},
    )
    assert changed_replay["valid"] is False

    assert not independently_validate_method_artifact(
        artifact, {Keyword("sample"): Keyword("substituted")},
        verifier, verifier_root, observed_result,
    )
    assert not independently_validate_method_artifact(
        artifact, evidence, verifier, root("wrong-trusted-verifier"), observed_result,
    )
    assert not independently_validate_method_artifact(
        artifact, evidence,
        {**verifier, "implementation-root": method_root_fn("substituted-implementation")},
        verifier_root, observed_result,
    )
    same_implementation = {**artifact,
                           Keyword("method/verification-class"):
                               Keyword("same-implementation-replay"),
                           Keyword("method/status"): Keyword("not-comparable"),
                           Keyword("method/root"): None}
    same_implementation[Keyword("method/root")] = domain_hash(
        "PRF_RESEARCH_METHOD_VERIFICATION_V1",
        {key: value for key, value in same_implementation.items()
         if key != Keyword("method/root")},
    )
    same_verifier = {**verifier,
                     "verification-class": Keyword("same-implementation-replay")}
    assert not independently_validate_method_artifact(
        same_implementation, evidence, same_verifier, verifier_root, observed_result,
    )


def test_independent_unresolved_disposition_projection_preserves_only_open_cases():
    challenges = {name: root(f"unresolved-projection-{name}") for name in (
        "upheld", "partial", "inconclusive", "dismissed", "exception", "remediated",
    )}
    statuses = {
        "upheld": Keyword("upheld"),
        "partial": Keyword("partially-upheld"),
        "inconclusive": Keyword("inconclusive"),
        "dismissed": Keyword("dismissed"),
        "exception": Keyword("upheld"),
        "remediated": Keyword("inconclusive"),
    }
    dispositions = []
    terminal_roots = {}
    for index, (name, challenge) in enumerate(sorted(challenges.items()), start=1):
        disposition_root = root(f"unresolved-projection-disposition-{name}")
        terminal_roots[challenge] = disposition_root
        dispositions.append({
            Keyword("disposition/root"): disposition_root,
            Keyword("disposition/challenge-root"): challenge,
            Keyword("disposition/status"): statuses[name],
        })
    unresolved = independently_derive_unresolved_dispositions(
        terminal_roots,
        dispositions,
        {challenges["exception"]: root("accepted-exception")},
        {challenges["remediated"]: root("verified-remediation")},
    )
    assert unresolved == [
        {Keyword("challenge/root"): challenges[name],
         Keyword("disposition/status"): statuses[name]}
        for name in ("inconclusive", "partial", "upheld")
    ]


def test_independent_closed_report_reconstructs_all_success_gates():
    signing_key, _ = _load_test_signing_key_pair_named("member-a")
    dissent_signing_key, _ = _load_test_signing_key_pair_named("member-b")
    public_content = Path(
        "framework/test/fixtures/signing-keys/research-policy-approvers/member-a.pub"
    ).read_text()
    dissent_public_content = Path(
        "framework/test/fixtures/signing-keys/research-policy-approvers/member-b.pub"
    ).read_text()
    target_root = root("full-closure-target")
    method_root = root("full-closure-method")
    ratification_authority_root = root("full-closure-ratification-authority")
    ratification_policy_body = {
        Keyword("schema/version"): "prf/research-ratification-policy.v1",
        Keyword("policy/id"): Keyword("research/full-closure-policy"),
        Keyword("policy/authority-root"): ratification_authority_root,
        Keyword("policy/eligible-principals"): [
            Keyword("principal/researcher"), Keyword("principal/researcher-dissent")
        ],
        Keyword("policy/threshold"): 1,
        Keyword("policy/allow-dissent?"): True,
        Keyword("policy/challenges-block?"): True,
    }
    ratification_policy_root = domain_hash(
        "RESEARCH_RATIFICATION_POLICY_V1", ratification_policy_body
    )
    ratification_policy = {
        **ratification_policy_body, Keyword("policy/root"): ratification_policy_root,
    }
    round_root = root("full-closure-round")
    target_body = {
        Keyword("schema/version"): "prf/research-target.v1",
        Keyword("target/domain"): Keyword("prf/research"),
        Keyword("target/subject-root"): root("full-closure-subject"),
        Keyword("target/evidence-root"): root("full-closure-target-evidence"),
        Keyword("target/round-root"): round_root,
        Keyword("target/policy-root"): ratification_policy_root,
        Keyword("target/schema"): "claim.v1",
        Keyword("target/predecessor-root"): None,
    }
    target_root = domain_hash("RESEARCH_RATIFICATION_TARGET_V1", target_body)
    ratification_target = {**target_body, Keyword("target/root"): target_root}
    source_genesis = root("full-closure-source-genesis")
    source = {
        Keyword("source/id"): "closure-register",
        Keyword("source/genesis-root"): source_genesis,
        Keyword("source/cutoff-sequence"): 0,
        Keyword("source/cutoff-root"): source_genesis,
        Keyword("source/scope-rule"): Keyword("exact-target-root"),
        Keyword("source/keys"): [{
            Keyword("key/id"): "source-key",
            Keyword("key/principal-root"): root("full-closure-source-principal"),
            Keyword("key/public-key-content"): public_content,
            Keyword("key/valid-from-sequence"): 0,
            Keyword("key/revoked-from-sequence"): None,
        }],
    }
    reviewer = {
        Keyword("authority/principal-root"): root("full-closure-reviewer"),
        Keyword("authority/key-id"): "reviewer-key",
        Keyword("authority/role"): Keyword("disposition-reviewer"),
        Keyword("authority/allowed-dispositions"): [Keyword("dismissed")],
        Keyword("authority/challenge-roots"): [],
        Keyword("authority/public-key-content"): public_content,
        Keyword("authority/valid-from-sequence"): 0,
        Keyword("authority/revoked-from-sequence"): None,
    }
    authority_body = {
        Keyword("schema/version"): "prf/research-resolution-authority.v1",
        Keyword("authority/disposition-signers"): [reviewer],
    }
    authority_root = domain_hash("PRF_RESEARCH_RESOLUTION_AUTHORITY_V1", authority_body)
    authority = {**authority_body, Keyword("authority/root"): authority_root}
    empty_exception_authority_body = {
        Keyword("schema/version"): "prf/research-exception-authority.v1",
        Keyword("exception-authority/threshold"): 0,
        Keyword("exception-authority/signers"): [],
    }
    exception_authority_root = domain_hash(
        "PRF_RESEARCH_EXCEPTION_AUTHORITY_V1", empty_exception_authority_body
    )
    exception_authority = {
        **empty_exception_authority_body,
        Keyword("exception-authority/root"): exception_authority_root,
    }
    resolution_policy_body = {
        Keyword("schema/version"): "prf/research-resolution-policy.v1",
        Keyword("policy/target-root"): target_root,
        Keyword("policy/method-root"): method_root,
        Keyword("policy/intake-sources"): [source],
        Keyword("policy/disposition-authority-root"): authority_root,
        Keyword("policy/exception-authority-root"): exception_authority_root,
        Keyword("policy/ratification-policy-root"): ratification_policy_root,
    }
    resolution_policy_root = domain_hash(
        "PRF_RESEARCH_RESOLUTION_POLICY_V1", resolution_policy_body
    )
    resolution_policy = {
        **resolution_policy_body, Keyword("policy/root"): resolution_policy_root,
    }
    completeness_result = independently_verify_source_universe(
        resolution_policy, resolution_policy_root, {"closure-register": []}
    )
    assert completeness_result["valid"] is True, completeness_result
    completeness = completeness_result["artifact"]

    manifest_body = {
        Keyword("schema/version"): "prf/research-challenge-disposition-manifest.v1",
        Keyword("manifest/policy-root"): resolution_policy_root,
        Keyword("manifest/authority-root"): authority_root,
        Keyword("manifest/target-root"): target_root,
        Keyword("manifest/completeness-root"): completeness[Keyword("completeness/root")],
        Keyword("manifest/cutoff-label"): "full-closure-empty-cutoff",
        Keyword("manifest/cutoff-sequence"): 0,
        Keyword("manifest/disposition-roots"): [],
        Keyword("manifest/authority-principal-root"): reviewer[Keyword("authority/principal-root")],
        Keyword("manifest/key-id"): "reviewer-key",
    }
    manifest_root = domain_hash("PRF_RESEARCH_CHALLENGE_DISPOSITION_MANIFEST_V1", manifest_body)
    manifest = {
        **manifest_body,
        Keyword("manifest/root"): manifest_root,
        Keyword("manifest/signature"): signing_key.sign(
            manifest_root[7:].encode("ascii")
        ).signature.hex(),
    }

    outcome_root = domain_hash("RESEARCH_CONTRIBUTION_SUBJECT_V1", {
        Keyword("contribution/target-root"): target_root,
        Keyword("contribution/principal-id"): Keyword("principal/researcher"),
        Keyword("contribution/kind"): Keyword("approve"),
        Keyword("contribution/evidence-root"): None,
    })
    decision_body = {
        Keyword("researcher/id"): "researcher-full-closure",
        Keyword("authorisation/id"): target_root,
        Keyword("authorisation/request-root"): target_root,
        Keyword("review-round/hash"): round_root,
        Keyword("outcome/root"): outcome_root,
        Keyword("decision"): Keyword("approve"),
        Keyword("signing-key/id"): "researcher-key",
    }
    decision_hash = domain_hash("RESEARCHER_DECISION_V2", decision_body)
    decision = {
        Keyword("schema-version"): "researcher-decision.v2",
        **decision_body,
        Keyword("decision/hash"): decision_hash,
        Keyword("signature"): {
            Keyword("algorithm"): Keyword("ed25519"),
            Keyword("value"): signing_key.sign(decision_hash[7:].encode("ascii")).signature.hex(),
            Keyword("signed-at"): "2026-01-01T00:00:00Z",
        },
    }
    contribution_body = {
        Keyword("schema/version"): "prf/research-contribution.v1",
        Keyword("contribution/target-root"): target_root,
        Keyword("contribution/principal-id"): Keyword("principal/researcher"),
        Keyword("contribution/kind"): Keyword("approve"),
        Keyword("contribution/decision"): decision,
        Keyword("contribution/evidence-root"): None,
    }
    contribution = {
        **contribution_body,
        Keyword("contribution/root"): domain_hash("RESEARCH_CONTRIBUTION_V1", contribution_body),
    }
    dissent_principal = Keyword("principal/researcher-dissent")
    dissent_outcome_root = domain_hash("RESEARCH_CONTRIBUTION_SUBJECT_V1", {
        Keyword("contribution/target-root"): target_root,
        Keyword("contribution/principal-id"): dissent_principal,
        Keyword("contribution/kind"): Keyword("dissent"),
        Keyword("contribution/evidence-root"): None,
    })
    dissent_decision_body = {
        Keyword("researcher/id"): "researcher-full-closure-dissent",
        Keyword("authorisation/id"): target_root,
        Keyword("authorisation/request-root"): target_root,
        Keyword("review-round/hash"): round_root,
        Keyword("outcome/root"): dissent_outcome_root,
        Keyword("decision"): Keyword("dissent"),
        Keyword("signing-key/id"): "researcher-dissent-key",
        Keyword("dissent/reason"): "Independent review identifies a remaining limitation",
    }
    dissent_decision_hash = domain_hash("RESEARCHER_DECISION_V2", dissent_decision_body)
    dissent_decision = {
        Keyword("schema-version"): "researcher-decision.v2",
        **dissent_decision_body,
        Keyword("decision/hash"): dissent_decision_hash,
        Keyword("signature"): {
            Keyword("algorithm"): Keyword("ed25519"),
            Keyword("value"): dissent_signing_key.sign(
                dissent_decision_hash[7:].encode("ascii")
            ).signature.hex(),
            Keyword("signed-at"): "2026-01-01T00:00:00Z",
        },
    }
    dissent_contribution_body = {
        Keyword("schema/version"): "prf/research-contribution.v1",
        Keyword("contribution/target-root"): target_root,
        Keyword("contribution/principal-id"): dissent_principal,
        Keyword("contribution/kind"): Keyword("dissent"),
        Keyword("contribution/decision"): dissent_decision,
        Keyword("contribution/evidence-root"): None,
    }
    dissent_contribution = {
        **dissent_contribution_body,
        Keyword("contribution/root"): domain_hash(
            "RESEARCH_CONTRIBUTION_V1", dissent_contribution_body
        ),
    }
    ratification_inputs = {
        "target": ratification_target,
        "policy": ratification_policy,
        "contributions": [contribution, dissent_contribution],
        "key-bindings": {"researcher-full-closure": {
            Keyword("researcher/id"): "researcher-full-closure",
            Keyword("principal/id"): Keyword("principal/researcher"),
            Keyword("signing-key/id"): "researcher-key",
            Keyword("public-key-content"): public_content,
        }, "researcher-full-closure-dissent": {
            Keyword("researcher/id"): "researcher-full-closure-dissent",
            Keyword("principal/id"): dissent_principal,
            Keyword("signing-key/id"): "researcher-dissent-key",
            Keyword("public-key-content"): dissent_public_content,
        }},
    }
    method_evidence = {Keyword("fixture"): "full-closure-method"}
    method_result = {Keyword("outcome"): Keyword("passed")}
    verifier_root = root("full-closure-method-verifier")
    implementation_root = root("full-closure-method-implementation")
    fixtures_root = root("full-closure-method-fixtures")
    method_evidence_root = domain_hash("PRF_RESEARCH_METHOD_EVIDENCE_V1", method_evidence)
    method_result_root = domain_hash("PRF_RESEARCH_METHOD_RESULT_V1", method_result)
    method_body = {
        Keyword("schema/version"): "prf/research-method-verification.v1",
        Keyword("method/target-root"): target_root,
        Keyword("method/policy-root"): resolution_policy_root,
        Keyword("method/method-root"): method_root,
        Keyword("method/implementation-root"): implementation_root,
        Keyword("method/fixtures-root"): fixtures_root,
        Keyword("method/evidence-root"): method_evidence_root,
        Keyword("method/expected-result-root"): method_result_root,
        Keyword("method/observed-result-root"): method_result_root,
        Keyword("method/verifier-root"): verifier_root,
        Keyword("method/verification-class"): Keyword("independent-reimplementation"),
        Keyword("method/status"): Keyword("verified"),
        Keyword("method/limitations"): ["deterministic full-closure fixture"],
    }
    method_artifact = {
        **method_body,
        Keyword("method/root"): domain_hash("PRF_RESEARCH_METHOD_VERIFICATION_V1", method_body),
    }
    method_verifier = {
        "verifier-root": verifier_root, "method-root": method_root,
        "implementation-root": implementation_root, "fixtures-root": fixtures_root,
        "verification-class": Keyword("independent-reimplementation"),
        "verify": lambda supplied: method_result if supplied == method_evidence else None,
    }
    inputs = {
        "policy": resolution_policy,
        "trusted-policy-root": resolution_policy_root,
        "source-histories": {"closure-register": []},
        "completeness": completeness,
        "disposition-authority": authority,
        "trusted-disposition-authority-root": authority_root,
        "dispositions": [], "disposition-manifest": manifest,
        "trusted-disposition-manifest-root": manifest_root,
        "ratification-inputs": ratification_inputs,
        "ratification-artifact": independently_reconstruct_ratification(
            ratification_target, ratification_policy, ratification_inputs["contributions"],
            ratification_inputs["key-bindings"],
        )["artifact"],
        "exception-authority": exception_authority,
        "trusted-exception-authority-root": exception_authority_root,
        "accepted-risk-exceptions": [],
        "trusted-exception-cutoff-sequence": 0,
        "remediation-verification-inputs": [],
        "remediation-verifier-registry": {},
        "method-verification-inputs": [{"artifact": method_artifact,
                                        "evidence": method_evidence}],
        "trusted-method-verifier-root": verifier_root,
        "method-verifier-registry": {verifier_root: method_verifier},
    }
    ratification_result = independently_reconstruct_ratification(
        ratification_target, ratification_policy, ratification_inputs["contributions"],
        ratification_inputs["key-bindings"],
    )
    assert ratification_result["valid"] is True, ratification_result
    assert ratification_result["artifact"][Keyword("ratification/status")] == (
        Keyword("ratified-with-dissent")
    )
    assert ratification_result["artifact"][Keyword("ratification/dissent-count")] == 1
    inputs["ratification-artifact"] = ratification_result["artifact"]
    placeholder = {
        Keyword("schema/version"): "prf/research-resolution-closure-report.v1",
        Keyword("closure/status"): Keyword("closed"),
        Keyword("closure/policy-root"): root("placeholder"),
        Keyword("closure/target-root"): root("placeholder"),
        Keyword("closure/completeness-root"): root("placeholder"),
        Keyword("closure/disposition-manifest-root"): root("placeholder"),
        Keyword("closure/ratification-root"): root("placeholder"),
        Keyword("closure/accepted-risk-exception-roots"): [],
        Keyword("closure/accepted-risk-exception-errors"): [],
        Keyword("closure/remediation-verification-roots"): [],
        Keyword("closure/remediation-verification-errors"): [],
        Keyword("closure/method-verification-roots"): [root("placeholder")],
        Keyword("closure/method-verification-errors"): [],
        Keyword("closure/unresolved-dispositions"): [],
        Keyword("closure/blockers"): [],
        Keyword("closure/root"): root("placeholder"),
        Keyword("closure/operational-authority?"): False,
        Keyword("report/root"): root("placeholder"),
    }
    reconstructed = independently_verify_closed_report(placeholder, inputs)
    assert reconstructed["valid"] is False
    assert reconstructed["error"] == "closure-report-reconstruction-mismatch"
    report = reconstructed["artifact"]
    assert report[Keyword("closure/root")] == (
        "sha256:b2311adbe6fb1a37279172e2ff5b03fff15a00fa435698d683a2af5b7b8683b9"
    )
    assert report[Keyword("report/root")] == (
        "sha256:e3efa4fb19eea3237a63edc6c7cee5212ba7e0cc0305421747e26a50e4d51d5b"
    )
    assert report[Keyword("closure/status")] == Keyword("closed")
    assert report[Keyword("closure/ratification-root")] == (
        ratification_result["artifact"][Keyword("ratification/root")]
    )
    assert report[Keyword("closure/method-verification-roots")] == [
        method_artifact[Keyword("method/root")]
    ]
    assert report[Keyword("closure/operational-authority?")] is False
    assert independently_verify_closed_report(report, inputs)["valid"] is True

    # A successful generic case must exercise the full composition: a signed
    # upheld challenge with verified remediation, a separately dismissed
    # challenge, and preserved researcher dissent.
    upheld_challenge = root("full-closure-composite-upheld")
    dismissed_challenge = root("full-closure-composite-dismissed")
    composite_events = []
    previous = source_genesis
    for sequence, challenge_root in ((1, upheld_challenge), (2, dismissed_challenge)):
        event_body = {
            Keyword("schema/version"): "prf/research-challenge-intake-event.v1",
            Keyword("event/source-id"): "closure-register",
            Keyword("event/sequence"): sequence,
            Keyword("event/previous-root"): previous,
            Keyword("event/target-root"): target_root,
            Keyword("event/classification"): Keyword("included"),
            Keyword("event/challenge-root"): challenge_root,
            Keyword("event/supersedes-challenge-root"): None,
            Keyword("event/alias-root"): None,
            Keyword("event/reason-code"): None,
            Keyword("event/key-id"): "source-key",
        }
        event_root = domain_hash("PRF_RESEARCH_CHALLENGE_INTAKE_EVENT_V1", event_body)
        event = {
            **event_body,
            Keyword("event/root"): event_root,
            Keyword("event/signature"): signing_key.sign(
                event_root[7:].encode("ascii")
            ).signature.hex(),
        }
        composite_events.append(event)
        previous = domain_hash("PRF_RESEARCH_CHALLENGE_INTAKE_LINK_V1", {
            Keyword("source/id"): "closure-register",
            Keyword("source/sequence"): sequence,
            Keyword("source/previous-root"): previous,
            Keyword("source/event-root"): event_root,
        })

    composite_source = {
        **source,
        Keyword("source/cutoff-sequence"): 2,
        Keyword("source/cutoff-root"): previous,
    }
    composite_reviewer = {
        **reviewer,
        Keyword("authority/allowed-dispositions"): [Keyword("dismissed"), Keyword("upheld")],
    }
    composite_authority_body = {
        Keyword("schema/version"): "prf/research-resolution-authority.v1",
        Keyword("authority/disposition-signers"): [composite_reviewer],
    }
    composite_authority_root = domain_hash(
        "PRF_RESEARCH_RESOLUTION_AUTHORITY_V1", composite_authority_body
    )
    composite_authority = {
        **composite_authority_body,
        Keyword("authority/root"): composite_authority_root,
    }
    composite_policy_body = {
        **resolution_policy,
        Keyword("policy/intake-sources"): [composite_source],
        Keyword("policy/disposition-authority-root"): composite_authority_root,
    }
    composite_policy_body.pop(Keyword("policy/root"))
    composite_policy_root = domain_hash(
        "PRF_RESEARCH_RESOLUTION_POLICY_V1", composite_policy_body
    )
    composite_policy = {
        **composite_policy_body,
        Keyword("policy/root"): composite_policy_root,
    }
    composite_completeness_result = independently_verify_source_universe(
        composite_policy, composite_policy_root,
        {"closure-register": composite_events},
    )
    assert composite_completeness_result["valid"] is True, composite_completeness_result
    composite_completeness = composite_completeness_result["artifact"]

    composite_dispositions = []
    for sequence, challenge_root, status, reason in (
        (1, upheld_challenge, "upheld", "review/upheld"),
        (2, dismissed_challenge, "dismissed", "review/not-supported"),
    ):
        disposition_body = {
            Keyword("schema/version"): "prf/research-challenge-disposition.v1",
            Keyword("disposition/policy-root"): composite_policy_root,
            Keyword("disposition/authority-root"): composite_authority_root,
            Keyword("disposition/target-root"): target_root,
            Keyword("disposition/completeness-root"):
                composite_completeness[Keyword("completeness/root")],
            Keyword("disposition/challenge-root"): challenge_root,
            Keyword("disposition/status"): Keyword(status),
            Keyword("disposition/sequence"): sequence,
            Keyword("disposition/reason-code"): Keyword(reason),
            Keyword("disposition/explanation-root"):
                root(["full-closure-composite-explanation", Keyword(status)]),
            Keyword("disposition/evidence-roots"):
                [root(["full-closure-composite-evidence", Keyword(status)])],
            Keyword("disposition/accepted-scope-root"): None,
            Keyword("disposition/residual-scope-root"): None,
            Keyword("disposition/authority-role"): Keyword("disposition-reviewer"),
            Keyword("disposition/principal-root"):
                reviewer[Keyword("authority/principal-root")],
            Keyword("disposition/key-id"): "reviewer-key",
            Keyword("disposition/predecessor-root"): None,
            Keyword("disposition/superseded-by-challenge-root"): None,
            Keyword("disposition/duplicate-of-challenge-root"): None,
        }
        disposition_root = domain_hash(
            "PRF_RESEARCH_CHALLENGE_DISPOSITION_V1", disposition_body
        )
        composite_dispositions.append({
            **disposition_body,
            Keyword("disposition/root"): disposition_root,
            Keyword("disposition/signature"): signing_key.sign(
                disposition_root[7:].encode("ascii")
            ).signature.hex(),
        })

    composite_manifest_body = {
        Keyword("schema/version"): "prf/research-challenge-disposition-manifest.v1",
        Keyword("manifest/policy-root"): composite_policy_root,
        Keyword("manifest/authority-root"): composite_authority_root,
        Keyword("manifest/target-root"): target_root,
        Keyword("manifest/completeness-root"):
            composite_completeness[Keyword("completeness/root")],
        Keyword("manifest/cutoff-label"): "full-closure-composite-cutoff",
        Keyword("manifest/cutoff-sequence"): 2,
        Keyword("manifest/disposition-roots"): [
            item[Keyword("disposition/root")] for item in composite_dispositions
        ],
        Keyword("manifest/authority-principal-root"):
            reviewer[Keyword("authority/principal-root")],
        Keyword("manifest/key-id"): "reviewer-key",
    }
    composite_manifest_root = domain_hash(
        "PRF_RESEARCH_CHALLENGE_DISPOSITION_MANIFEST_V1", composite_manifest_body
    )
    composite_manifest = {
        **composite_manifest_body,
        Keyword("manifest/root"): composite_manifest_root,
        Keyword("manifest/signature"): signing_key.sign(
            composite_manifest_root[7:].encode("ascii")
        ).signature.hex(),
    }

    composite_method_body = {
        **method_body,
        Keyword("method/policy-root"): composite_policy_root,
        Keyword("method/limitations"): ["deterministic composite full-closure fixture"],
    }
    composite_method_root = domain_hash(
        "PRF_RESEARCH_METHOD_VERIFICATION_V1", composite_method_body
    )
    composite_method_artifact = {
        **composite_method_body, Keyword("method/root"): composite_method_root,
    }

    remediation_evidence = {
        Keyword("corrected-revision"): "r2",
        Keyword("regression-reproduced?"): False,
    }
    remediation_effect = {
        Keyword("effect/kind"): Keyword("corrective-change"),
        Keyword("revision"): "r2",
        Keyword("regression-reproduced?"): False,
    }
    remediation_verifier_root = root("full-closure-composite-remediation-verifier")
    remediation_artifact_body = {
        Keyword("schema/version"): "prf/research-remediation-verification.v1",
        Keyword("remediation/outcome-kind"): Keyword("corrective-change"),
        Keyword("remediation/target-root"): target_root,
        Keyword("remediation/challenge-root"): upheld_challenge,
        Keyword("remediation/disposition-root"):
            composite_dispositions[0][Keyword("disposition/root")],
        Keyword("remediation/prior-revision-root"):
            root("full-closure-composite-prior-revision"),
        Keyword("remediation/successor-revision-root"):
            root("full-closure-composite-successor-revision"),
        Keyword("remediation/method-root"): method_root,
        Keyword("remediation/evidence-root"): domain_hash(
            "PRF_RESEARCH_REMEDIATION_EVIDENCE_V1", remediation_evidence
        ),
        Keyword("remediation/expected-effect-root"): domain_hash(
            "PRF_RESEARCH_REMEDIATION_EFFECT_V1", remediation_effect
        ),
        Keyword("remediation/observed-effect-root"): domain_hash(
            "PRF_RESEARCH_REMEDIATION_EFFECT_V1", remediation_effect
        ),
        Keyword("remediation/verifier-root"): remediation_verifier_root,
        Keyword("remediation/status"): Keyword("verified"),
        Keyword("remediation/limitations"):
            ["deterministic composite remediation fixture"],
    }
    remediation_artifact = {
        **remediation_artifact_body,
        Keyword("remediation/root"): domain_hash(
            "PRF_RESEARCH_REMEDIATION_VERIFICATION_V1", remediation_artifact_body
        ),
    }
    composite_inputs = {
        **inputs,
        "policy": composite_policy,
        "trusted-policy-root": composite_policy_root,
        "source-histories": {"closure-register": composite_events},
        "completeness": composite_completeness,
        "disposition-authority": composite_authority,
        "trusted-disposition-authority-root": composite_authority_root,
        "dispositions": composite_dispositions,
        "disposition-manifest": composite_manifest,
        "trusted-disposition-manifest-root": composite_manifest_root,
        "method-verification-inputs": [{
            "artifact": composite_method_artifact, "evidence": method_evidence,
        }],
        "remediation-verification-inputs": [{
            "artifact": remediation_artifact, "evidence": remediation_evidence,
        }],
        "remediation-verifier-registry": {remediation_verifier_root: {
            "method-root": method_root,
            "verifier-root": remediation_verifier_root,
            "verify": lambda supplied: remediation_effect
                if supplied == remediation_evidence else None,
        }},
    }
    composite_placeholder = {
        **placeholder,
        Keyword("closure/policy-root"): root("placeholder"),
    }
    composite_attempt = independently_verify_closed_report(
        composite_placeholder, composite_inputs
    )
    assert composite_attempt["valid"] is False
    assert composite_attempt["error"] == "closure-report-reconstruction-mismatch"
    composite_report = composite_attempt["artifact"]
    assert composite_report[Keyword("closure/status")] == Keyword("closed"), composite_report
    assert composite_report[Keyword("closure/root")] == (
        "sha256:01e93438bcd92f9235aabd48f424c49685774410b747ce74c8bcc5a352f516a5"
    )
    assert composite_report[Keyword("report/root")] == (
        "sha256:3b484cc7a2c181863f9a92b4675fd368313eec99da71f1ac7bcdf687f4defdb5"
    )
    assert composite_report[Keyword("closure/unresolved-dispositions")] == []
    assert composite_report[Keyword("closure/operational-authority?")] is False
    assert composite_report[Keyword("closure/ratification-root")] == (
        ratification_result["artifact"][Keyword("ratification/root")]
    )
    assert independently_verify_closed_report(composite_report, composite_inputs)["valid"] is True

    # Removing the remediation evidence must leave the upheld outcome open and
    # prevent a success root while keeping the dismissed outcome and dissent.
    unremediated_inputs = {**composite_inputs, "remediation-verification-inputs": []}
    unremediated_attempt = independently_verify_closed_report(
        composite_report, unremediated_inputs
    )
    assert unremediated_attempt["valid"] is False
    unremediated_report = unremediated_attempt["artifact"]
    assert unremediated_report[Keyword("closure/status")] == Keyword("blocked")
    assert unremediated_report[Keyword("closure/root")] is None
    assert unremediated_report[Keyword("closure/unresolved-dispositions")] == [{
        Keyword("challenge/root"): upheld_challenge,
        Keyword("disposition/status"): Keyword("upheld"),
    }]
    assert independently_verify_closed_report(
        unremediated_report, unremediated_inputs
    )["valid"] is True

    wrong_cutoff_manifest_body = {
        **manifest_body,
        Keyword("manifest/cutoff-label"): "full-closure-wrong-cutoff",
        Keyword("manifest/cutoff-sequence"): 1,
    }
    wrong_cutoff_manifest_root = domain_hash(
        "PRF_RESEARCH_CHALLENGE_DISPOSITION_MANIFEST_V1",
        wrong_cutoff_manifest_body,
    )
    wrong_cutoff_manifest = {
        **wrong_cutoff_manifest_body,
        Keyword("manifest/root"): wrong_cutoff_manifest_root,
        Keyword("manifest/signature"): signing_key.sign(
            wrong_cutoff_manifest_root[7:].encode("ascii")
        ).signature.hex(),
    }
    wrong_cutoff_inputs = {
        **inputs,
        "disposition-manifest": wrong_cutoff_manifest,
        "trusted-disposition-manifest-root": wrong_cutoff_manifest_root,
    }
    wrong_cutoff_attempt = independently_verify_closed_report(report, wrong_cutoff_inputs)
    assert wrong_cutoff_attempt["valid"] is False
    assert wrong_cutoff_attempt["error"] == "closure-report-reconstruction-mismatch"
    wrong_cutoff_report = wrong_cutoff_attempt["artifact"]
    assert wrong_cutoff_report[Keyword("closure/status")] == Keyword("blocked")
    assert wrong_cutoff_report[Keyword("closure/root")] is None
    assert wrong_cutoff_report[Keyword("closure/disposition-manifest-root")] is None
    assert wrong_cutoff_report[Keyword("closure/blockers")] == [
        Keyword("disposition-cutoff-sequence-mismatch")
    ]
    assert wrong_cutoff_report[Keyword("report/root")] == (
        "sha256:4ad6950db4dce82c125c175ed974b72f0def0792fb4ee94d5755fc28b139373a"
    )
    assert independently_verify_closed_report(
        wrong_cutoff_report, wrong_cutoff_inputs
    )["valid"] is True

    extra_disposition_manifest_body = {
        **manifest_body,
        Keyword("manifest/cutoff-label"): "full-closure-extra-disposition-root",
        Keyword("manifest/disposition-roots"): [root("full-closure-extra-disposition")],
    }
    extra_disposition_manifest_root = domain_hash(
        "PRF_RESEARCH_CHALLENGE_DISPOSITION_MANIFEST_V1",
        extra_disposition_manifest_body,
    )
    extra_disposition_manifest = {
        **extra_disposition_manifest_body,
        Keyword("manifest/root"): extra_disposition_manifest_root,
        Keyword("manifest/signature"): signing_key.sign(
            extra_disposition_manifest_root[7:].encode("ascii")
        ).signature.hex(),
    }
    extra_disposition_inputs = {
        **inputs,
        "disposition-manifest": extra_disposition_manifest,
        "trusted-disposition-manifest-root": extra_disposition_manifest_root,
    }
    extra_disposition_attempt = independently_verify_closed_report(
        report, extra_disposition_inputs
    )
    assert extra_disposition_attempt["valid"] is False
    assert extra_disposition_attempt["error"] == "closure-report-reconstruction-mismatch"
    extra_disposition_report = extra_disposition_attempt["artifact"]
    assert extra_disposition_report[Keyword("closure/status")] == Keyword("blocked")
    assert extra_disposition_report[Keyword("closure/root")] is None
    assert extra_disposition_report[Keyword("closure/disposition-manifest-root")] is None
    assert extra_disposition_report[Keyword("closure/blockers")] == [
        Keyword("manifest-disposition-order-mismatch"),
        Keyword("manifest-disposition-set-mismatch"),
    ]
    assert extra_disposition_report[Keyword("report/root")] == (
        "sha256:38c7bb158ce3d320cafdd9016a7e808aac579b7a576a67ce664828fb2279c60e"
    )
    assert independently_verify_closed_report(
        extra_disposition_report, extra_disposition_inputs
    )["valid"] is True

    duplicate_manifest_body = {
        **manifest_body,
        Keyword("manifest/cutoff-label"): "full-closure-duplicate-disposition-root",
        Keyword("manifest/disposition-roots"): [
            root("full-closure-extra-disposition"),
            root("full-closure-extra-disposition"),
        ],
    }
    duplicate_manifest_root = domain_hash(
        "PRF_RESEARCH_CHALLENGE_DISPOSITION_MANIFEST_V1", duplicate_manifest_body
    )
    duplicate_manifest = {
        **duplicate_manifest_body,
        Keyword("manifest/root"): duplicate_manifest_root,
        Keyword("manifest/signature"): signing_key.sign(
            duplicate_manifest_root[7:].encode("ascii")
        ).signature.hex(),
    }
    duplicate_manifest_inputs = {
        **inputs,
        "disposition-manifest": duplicate_manifest,
        "trusted-disposition-manifest-root": duplicate_manifest_root,
    }
    duplicate_manifest_attempt = independently_verify_closed_report(
        report, duplicate_manifest_inputs
    )
    assert duplicate_manifest_attempt["valid"] is False
    assert duplicate_manifest_attempt["error"] == "closure-report-reconstruction-mismatch"
    duplicate_manifest_report = duplicate_manifest_attempt["artifact"]
    assert duplicate_manifest_report[Keyword("closure/status")] == Keyword("blocked")
    assert duplicate_manifest_report[Keyword("closure/root")] is None
    assert duplicate_manifest_report[Keyword("closure/disposition-manifest-root")] is None
    assert duplicate_manifest_report[Keyword("closure/blockers")] == [
        Keyword("invalid-disposition-root-list")
    ]
    assert duplicate_manifest_report[Keyword("report/root")] == (
        "sha256:f1431dc934c802a518473d2f4189cf13e8120ed6bff7787f96b02e5cd2f68ad6"
    )
    direct_duplicate_manifest = independently_verify_disposition_snapshot(
        inputs["policy"], inputs["completeness"],
        inputs["disposition-authority"], inputs["dispositions"],
        duplicate_manifest, inputs["trusted-policy-root"],
        inputs["trusted-disposition-authority-root"],
        inputs["completeness"][Keyword("completeness/root")],
        duplicate_manifest_root,
    )
    assert direct_duplicate_manifest["valid"] is False
    assert direct_duplicate_manifest["error"] == "invalid-manifest-schema"
    assert independently_verify_closed_report(
        duplicate_manifest_report, duplicate_manifest_inputs
    )["valid"] is True

    malformed_root_list_body = {
        **manifest_body,
        Keyword("manifest/cutoff-label"): "full-closure-malformed-disposition-root",
        Keyword("manifest/cutoff-sequence"): 1,
        Keyword("manifest/disposition-roots"): ["not-a-sha256-root"],
    }
    malformed_root_list_root = domain_hash(
        "PRF_RESEARCH_CHALLENGE_DISPOSITION_MANIFEST_V1", malformed_root_list_body
    )
    malformed_root_list_manifest = {
        **malformed_root_list_body,
        Keyword("manifest/root"): malformed_root_list_root,
        Keyword("manifest/signature"): signing_key.sign(
            malformed_root_list_root[7:].encode("ascii")
        ).signature.hex(),
    }
    malformed_root_list_inputs = {
        **inputs,
        "disposition-manifest": malformed_root_list_manifest,
        "trusted-disposition-manifest-root": malformed_root_list_root,
    }
    malformed_root_list_attempt = independently_verify_closed_report(
        report, malformed_root_list_inputs
    )
    assert malformed_root_list_attempt["valid"] is False
    assert malformed_root_list_attempt["error"] == "closure-report-reconstruction-mismatch"
    malformed_root_list_report = malformed_root_list_attempt["artifact"]
    assert malformed_root_list_report[Keyword("closure/blockers")] == [
        Keyword("invalid-disposition-root-list")
    ]
    assert malformed_root_list_report[Keyword("report/root")] == (
        "sha256:f1431dc934c802a518473d2f4189cf13e8120ed6bff7787f96b02e5cd2f68ad6"
    )
    assert independently_verify_closed_report(
        malformed_root_list_report, malformed_root_list_inputs
    )["valid"] is True

    substituted_ratification_inputs = dict(inputs)
    substituted_ratification = dict(inputs["ratification-artifact"])
    substituted_ratification[Keyword("ratification/status")] = Keyword("rejected")
    substituted_ratification_inputs["ratification-artifact"] = substituted_ratification
    substituted_ratification_attempt = independently_verify_closed_report(
        report, substituted_ratification_inputs
    )
    assert substituted_ratification_attempt["valid"] is False
    assert substituted_ratification_attempt["error"] == (
        "closure-report-reconstruction-mismatch"
    )
    substituted_ratification_report = substituted_ratification_attempt["artifact"]
    assert substituted_ratification_report[Keyword("closure/status")] == Keyword("blocked")
    assert substituted_ratification_report[Keyword("closure/ratification-root")] is None
    assert substituted_ratification_report[Keyword("closure/blockers")] == sorted([
        Keyword("ratification-mismatch"), Keyword("ratification-root-mismatch"),
    ], key=lambda value: value.name)
    assert substituted_ratification_report[Keyword("report/root")] == (
        "sha256:93ff69b574bcf422499b81ac02cd66879e464fc519d88844622a2aa997c69560"
    )
    assert independently_verify_closed_report(
        substituted_ratification_report, substituted_ratification_inputs
    )["valid"] is True
    missing_ratification_input = dict(inputs)
    missing_ratification_input.pop("ratification-artifact")
    missing_ratification_attempt = independently_verify_closed_report(
        report, missing_ratification_input
    )
    missing_ratification_report = missing_ratification_attempt["artifact"]
    assert missing_ratification_attempt["error"] == (
        "closure-report-reconstruction-mismatch"
    )
    assert missing_ratification_report[Keyword("closure/ratification-root")] is None
    assert missing_ratification_report[Keyword("closure/blockers")] == [
        Keyword("missing-ratification-inputs")
    ]
    assert missing_ratification_report[Keyword("report/root")] == (
        "sha256:65aedeb3e4e7bf1a8f0d429958ccedad2cb4d686818a81ee66be8d9f903d1d93"
    )
    assert independently_verify_closed_report(
        missing_ratification_report, missing_ratification_input
    )["valid"] is True

    substituted_persisted_completeness_inputs = dict(inputs)
    substituted_persisted_completeness = dict(inputs["completeness"])
    substituted_persisted_completeness[Keyword("completeness/status")] = (
        Keyword("not-established")
    )
    substituted_persisted_completeness_inputs["completeness"] = (
        substituted_persisted_completeness
    )
    substituted_persisted_completeness_attempt = independently_verify_closed_report(
        report, substituted_persisted_completeness_inputs
    )
    assert substituted_persisted_completeness_attempt["valid"] is False
    assert substituted_persisted_completeness_attempt["error"] == (
        "closure-report-reconstruction-mismatch"
    )
    substituted_persisted_completeness_report = (
        substituted_persisted_completeness_attempt["artifact"]
    )
    assert substituted_persisted_completeness_report[Keyword("closure/status")] == (
        Keyword("blocked")
    )
    assert substituted_persisted_completeness_report[Keyword("closure/completeness-root")] is None
    assert substituted_persisted_completeness_report[
        Keyword("closure/disposition-manifest-root")
    ] is None
    assert substituted_persisted_completeness_report[Keyword("closure/blockers")] == [
        Keyword("completeness-artifact-mismatch")
    ]
    assert substituted_persisted_completeness_report[Keyword("report/root")] == (
        "sha256:0d4a405bd73b7f4955e89a3f72e5731b8e5966d0431482d07a709be0f7543071"
    )
    assert independently_verify_closed_report(
        substituted_persisted_completeness_report,
        substituted_persisted_completeness_inputs,
    )["valid"] is True
    missing_persisted_completeness_inputs = dict(inputs)
    missing_persisted_completeness_inputs.pop("completeness")
    missing_persisted_completeness_attempt = independently_verify_closed_report(
        report, missing_persisted_completeness_inputs
    )
    assert missing_persisted_completeness_attempt["artifact"] == (
        substituted_persisted_completeness_report
    )
    assert independently_verify_closed_report(
        missing_persisted_completeness_attempt["artifact"],
        missing_persisted_completeness_inputs,
    )["valid"] is True

    nil_optional_records = dict(inputs)
    nil_optional_records["accepted-risk-exceptions"] = None
    nil_optional_records["remediation-verification-inputs"] = None
    assert independently_verify_closed_report(report, nil_optional_records)["valid"] is True
    malformed_record_vector = dict(inputs)
    malformed_record_vector["accepted-risk-exceptions"] = 1
    assert independently_verify_closed_report(
        report, malformed_record_vector
    ) == {
        "valid": False,
        "error": "malformed-closure-record-vector",
        "field": "accepted-risk-exceptions",
    }
    missing_closure_input = dict(inputs)
    missing_closure_input.pop("trusted-disposition-authority-root")
    assert independently_verify_closed_report(report, missing_closure_input) == {
        "valid": False,
        "error": "missing-closure-input-fields",
        "fields": ["trusted-disposition-authority-root"],
    }
    missing_ratification_input = dict(inputs)
    missing_ratification_input["ratification-inputs"] = {"target": ratification_target}
    incomplete_ratification_replay = independently_verify_closed_report(
        report, missing_ratification_input
    )
    assert incomplete_ratification_replay["valid"] is False
    incomplete_ratification_report = incomplete_ratification_replay["artifact"]
    assert incomplete_ratification_report[Keyword("closure/blockers")] == [
        Keyword(value) for value in (
            "policy-empty-eligible-principals",
            "policy-invalid-challenge-policy",
            "policy-invalid-dissent-policy",
            "policy-invalid-eligible-principals",
            "policy-invalid-policy-authority-root",
            "policy-invalid-policy-id",
            "policy-invalid-threshold",
            "policy-unsupported-policy-schema",
            "target-policy-mismatch",
        )
    ]
    assert incomplete_ratification_report[Keyword("report/root")] == (
        "sha256:1a2e5953ab2fda039b91bf9a71cca9afd215f28ec41d2652939093fad81d6fe0"
    )
    assert independently_verify_closed_report(
        incomplete_ratification_report, missing_ratification_input
    )["valid"] is True
    malformed_policy_input = dict(inputs)
    malformed_policy_input["policy"] = None
    assert independently_verify_closed_report(report, malformed_policy_input) == {
        "valid": False,
        "error": "malformed-closure-policy",
    }

    # A correctly signed disposition and matching signed manifest still cannot
    # smuggle Sew's or a producer's generic `resolved` label into RLC closure.
    resolved_challenge = root("full-closure-resolved-label-challenge")
    resolved_disposition_body = {
        Keyword("schema/version"): "prf/research-challenge-disposition.v1",
        Keyword("disposition/policy-root"): resolution_policy_root,
        Keyword("disposition/authority-root"): authority_root,
        Keyword("disposition/target-root"): target_root,
        Keyword("disposition/completeness-root"):
            completeness[Keyword("completeness/root")],
        Keyword("disposition/challenge-root"): resolved_challenge,
        Keyword("disposition/status"): Keyword("resolved"),
        Keyword("disposition/sequence"): 2,
        Keyword("disposition/reason-code"): Keyword("review/resolved"),
        Keyword("disposition/explanation-root"): root("resolved-label-explanation"),
        Keyword("disposition/evidence-roots"): [root("resolved-label-evidence")],
        Keyword("disposition/accepted-scope-root"): None,
        Keyword("disposition/residual-scope-root"): None,
        Keyword("disposition/authority-role"): Keyword("disposition-reviewer"),
        Keyword("disposition/principal-root"):
            reviewer[Keyword("authority/principal-root")],
        Keyword("disposition/key-id"): "reviewer-key",
        Keyword("disposition/predecessor-root"): None,
        Keyword("disposition/superseded-by-challenge-root"): None,
        Keyword("disposition/duplicate-of-challenge-root"): None,
    }
    dismissed_predecessor_body = {
        **resolved_disposition_body,
        Keyword("disposition/status"): Keyword("dismissed"),
        Keyword("disposition/sequence"): 1,
        Keyword("disposition/reason-code"): Keyword("review/not-supported"),
        Keyword("disposition/explanation-root"): root("resolved-case-dismissed-explanation"),
        Keyword("disposition/evidence-roots"): [root("resolved-case-dismissed-evidence")],
    }
    dismissed_predecessor_root = domain_hash(
        "PRF_RESEARCH_CHALLENGE_DISPOSITION_V1", dismissed_predecessor_body
    )
    dismissed_predecessor = {
        **dismissed_predecessor_body,
        Keyword("disposition/root"): dismissed_predecessor_root,
        Keyword("disposition/signature"): signing_key.sign(
            dismissed_predecessor_root[7:].encode("ascii")
        ).signature.hex(),
    }
    resolved_disposition_body[Keyword("disposition/predecessor-root")] = (
        dismissed_predecessor_root
    )
    resolved_disposition_root = domain_hash(
        "PRF_RESEARCH_CHALLENGE_DISPOSITION_V1", resolved_disposition_body
    )
    resolved_disposition = {
        **resolved_disposition_body,
        Keyword("disposition/root"): resolved_disposition_root,
        Keyword("disposition/signature"): signing_key.sign(
            resolved_disposition_root[7:].encode("ascii")
        ).signature.hex(),
    }
    resolved_manifest_body = {
        **manifest_body,
        Keyword("manifest/cutoff-label"): "full-closure-resolved-label-cutoff",
        Keyword("manifest/cutoff-sequence"): 2,
        Keyword("manifest/disposition-roots"): [dismissed_predecessor_root,
                                                  resolved_disposition_root],
    }
    resolved_manifest_root = domain_hash(
        "PRF_RESEARCH_CHALLENGE_DISPOSITION_MANIFEST_V1", resolved_manifest_body
    )
    resolved_manifest = {
        **resolved_manifest_body,
        Keyword("manifest/root"): resolved_manifest_root,
        Keyword("manifest/signature"): signing_key.sign(
            resolved_manifest_root[7:].encode("ascii")
        ).signature.hex(),
    }
    resolved_inputs = {
        **inputs,
        "dispositions": [dismissed_predecessor, resolved_disposition],
        "disposition-manifest": resolved_manifest,
        "trusted-disposition-manifest-root": resolved_manifest_root,
    }
    resolved_attempt = independently_verify_closed_report(report, resolved_inputs)
    assert resolved_attempt["valid"] is False
    assert resolved_attempt["error"] == "closure-report-reconstruction-mismatch", resolved_attempt
    blocked_resolved_report = resolved_attempt["artifact"]
    assert blocked_resolved_report[Keyword("closure/status")] == Keyword("blocked")
    assert blocked_resolved_report[Keyword("closure/root")] is None
    assert blocked_resolved_report[Keyword("closure/disposition-manifest-root")] is None
    assert blocked_resolved_report[Keyword("closure/blockers")] == sorted([
        Keyword("disposition-not-permitted-for-signer"),
        Keyword("invalid-disposition-status"),
        Keyword("unknown-disposition-challenge"),
    ], key=lambda value: value.name)
    assert independently_verify_closed_report(
        blocked_resolved_report, resolved_inputs
    )["valid"] is True

    missing_method_inputs = dict(inputs)
    missing_method_inputs["method-verification-inputs"] = []
    blocked_reconstruction = independently_verify_closed_report(
        report, missing_method_inputs
    )
    assert blocked_reconstruction["error"] == "closure-report-reconstruction-mismatch"
    blocked_report = blocked_reconstruction["artifact"]
    assert blocked_report[Keyword("closure/status")] == Keyword("blocked")
    assert blocked_report[Keyword("closure/root")] is None
    assert blocked_report[Keyword("closure/method-verification-errors")] == [
        Keyword("method-verification-required")
    ]
    assert blocked_report[Keyword("closure/blockers")] == [
        Keyword("method-provenance-and-independent-verification-not-qualified")
    ]
    assert blocked_report[Keyword("report/root")] == (
        "sha256:67236e632c15378c7083846e4c5ce966d9004d092b01a98bd23852773759d484"
    )
    assert independently_verify_closed_report(
        blocked_report, missing_method_inputs
    )["valid"] is True
    nil_method_inputs = dict(inputs)
    nil_method_inputs["method-verification-inputs"] = None
    assert independently_verify_closed_report(
        blocked_report, nil_method_inputs
    )["valid"] is True

    altered_blocked = dict(blocked_report)
    altered_blocked[Keyword("closure/blockers")] = []
    altered_blocked.pop(Keyword("report/root"))
    altered_blocked[Keyword("report/root")] = domain_hash(
        "PRF_RESEARCH_RESOLUTION_CLOSURE_REPORT_V1", altered_blocked
    )
    assert independently_verify_closed_report(
        altered_blocked, missing_method_inputs
    )["valid"] is False

    # Add a real signed intake challenge and an upheld disposition. All upstream
    # artifacts, including the method artifact, are rebuilt against the new roots.
    challenge = root("full-closure-unresolved-challenge")
    source_genesis = source[Keyword("source/genesis-root")]
    event_body = {
        Keyword("schema/version"): "prf/research-challenge-intake-event.v1",
        Keyword("event/source-id"): "closure-register",
        Keyword("event/sequence"): 1,
        Keyword("event/previous-root"): source_genesis,
        Keyword("event/target-root"): target_root,
        Keyword("event/classification"): Keyword("included"),
        Keyword("event/challenge-root"): challenge,
        Keyword("event/supersedes-challenge-root"): None,
        Keyword("event/alias-root"): None,
        Keyword("event/reason-code"): None,
        Keyword("event/key-id"): "source-key",
    }
    event_root = domain_hash("PRF_RESEARCH_CHALLENGE_INTAKE_EVENT_V1", event_body)
    intake_event = {
        **event_body,
        Keyword("event/root"): event_root,
        Keyword("event/signature"): signing_key.sign(
            event_root[7:].encode("ascii")
        ).signature.hex(),
    }
    cutoff_root = domain_hash("PRF_RESEARCH_CHALLENGE_INTAKE_LINK_V1", {
        Keyword("source/id"): "closure-register",
        Keyword("source/sequence"): 1,
        Keyword("source/previous-root"): source_genesis,
        Keyword("source/event-root"): event_root,
    })
    unresolved_source = {
        **source,
        Keyword("source/cutoff-sequence"): 1,
        Keyword("source/cutoff-root"): cutoff_root,
    }
    unresolved_reviewer = {
        **reviewer,
        Keyword("authority/allowed-dispositions"):
            [Keyword("dismissed"), Keyword("upheld")],
    }
    unresolved_authority_body = {
        Keyword("schema/version"): "prf/research-resolution-authority.v1",
        Keyword("authority/disposition-signers"): [unresolved_reviewer],
    }
    unresolved_authority_root = domain_hash(
        "PRF_RESEARCH_RESOLUTION_AUTHORITY_V1", unresolved_authority_body
    )
    unresolved_authority = {
        **unresolved_authority_body,
        Keyword("authority/root"): unresolved_authority_root,
    }
    unresolved_policy_body = {
        **resolution_policy,
        Keyword("policy/intake-sources"): [unresolved_source],
        Keyword("policy/disposition-authority-root"): unresolved_authority_root,
    }
    unresolved_policy_body.pop(Keyword("policy/root"))
    unresolved_policy_root = domain_hash(
        "PRF_RESEARCH_RESOLUTION_POLICY_V1", unresolved_policy_body
    )
    unresolved_policy = {
        **unresolved_policy_body,
        Keyword("policy/root"): unresolved_policy_root,
    }
    unresolved_completeness_result = independently_verify_source_universe(
        unresolved_policy, unresolved_policy_root,
        {"closure-register": [intake_event]},
    )
    assert unresolved_completeness_result["valid"] is True
    unresolved_completeness = unresolved_completeness_result["artifact"]
    disposition_body = {
        Keyword("schema/version"): "prf/research-challenge-disposition.v1",
        Keyword("disposition/policy-root"): unresolved_policy_root,
        Keyword("disposition/authority-root"): unresolved_authority_root,
        Keyword("disposition/target-root"): target_root,
        Keyword("disposition/completeness-root"):
            unresolved_completeness[Keyword("completeness/root")],
        Keyword("disposition/challenge-root"): challenge,
        Keyword("disposition/status"): Keyword("upheld"),
        Keyword("disposition/sequence"): 1,
        Keyword("disposition/reason-code"): Keyword("review/upheld"),
        Keyword("disposition/explanation-root"): root("full-closure-unresolved-explanation"),
        Keyword("disposition/evidence-roots"):
            [root("full-closure-unresolved-evidence")],
        Keyword("disposition/accepted-scope-root"): None,
        Keyword("disposition/residual-scope-root"): None,
        Keyword("disposition/authority-role"): Keyword("disposition-reviewer"),
        Keyword("disposition/principal-root"): reviewer[Keyword("authority/principal-root")],
        Keyword("disposition/key-id"): "reviewer-key",
        Keyword("disposition/predecessor-root"): None,
        Keyword("disposition/superseded-by-challenge-root"): None,
        Keyword("disposition/duplicate-of-challenge-root"): None,
    }
    disposition_root = domain_hash("PRF_RESEARCH_CHALLENGE_DISPOSITION_V1", disposition_body)
    unresolved_disposition = {
        **disposition_body,
        Keyword("disposition/root"): disposition_root,
        Keyword("disposition/signature"): signing_key.sign(
            disposition_root[7:].encode("ascii")
        ).signature.hex(),
    }
    unresolved_manifest_body = {
        Keyword("schema/version"): "prf/research-challenge-disposition-manifest.v1",
        Keyword("manifest/policy-root"): unresolved_policy_root,
        Keyword("manifest/authority-root"): unresolved_authority_root,
        Keyword("manifest/target-root"): target_root,
        Keyword("manifest/completeness-root"):
            unresolved_completeness[Keyword("completeness/root")],
        Keyword("manifest/cutoff-label"): "full-closure-unresolved-cutoff",
        Keyword("manifest/cutoff-sequence"): 1,
        Keyword("manifest/disposition-roots"): [disposition_root],
        Keyword("manifest/authority-principal-root"):
            reviewer[Keyword("authority/principal-root")],
        Keyword("manifest/key-id"): "reviewer-key",
    }
    unresolved_manifest_root = domain_hash(
        "PRF_RESEARCH_CHALLENGE_DISPOSITION_MANIFEST_V1", unresolved_manifest_body
    )
    unresolved_manifest = {
        **unresolved_manifest_body,
        Keyword("manifest/root"): unresolved_manifest_root,
        Keyword("manifest/signature"): signing_key.sign(
            unresolved_manifest_root[7:].encode("ascii")
        ).signature.hex(),
    }
    unresolved_method_body = {
        **method_artifact,
        Keyword("method/policy-root"): unresolved_policy_root,
    }
    unresolved_method_body.pop(Keyword("method/root"))
    unresolved_method_root = domain_hash(
        "PRF_RESEARCH_METHOD_VERIFICATION_V1", unresolved_method_body
    )
    unresolved_method = {
        **unresolved_method_body, Keyword("method/root"): unresolved_method_root,
    }
    unresolved_inputs = {
        **inputs,
        "policy": unresolved_policy,
        "trusted-policy-root": unresolved_policy_root,
        "source-histories": {"closure-register": [intake_event]},
        "completeness": unresolved_completeness,
        "disposition-authority": unresolved_authority,
        "trusted-disposition-authority-root": unresolved_authority_root,
        "dispositions": [unresolved_disposition],
        "disposition-manifest": unresolved_manifest,
        "trusted-disposition-manifest-root": unresolved_manifest_root,
        "method-verification-inputs": [{"artifact": unresolved_method,
                                        "evidence": method_evidence}],
    }
    unresolved_disposition_check = independently_verify_disposition_snapshot(
        unresolved_policy, unresolved_completeness, unresolved_authority,
        [unresolved_disposition], unresolved_manifest, unresolved_policy_root,
        unresolved_authority_root, unresolved_completeness[Keyword("completeness/root")],
        unresolved_manifest_root,
    )
    assert unresolved_disposition_check["valid"] is True, unresolved_disposition_check
    unresolved_reconstruction = independently_verify_closed_report(report, unresolved_inputs)
    assert unresolved_reconstruction["artifact"] is not None, unresolved_reconstruction
    unresolved_report = unresolved_reconstruction["artifact"]
    assert unresolved_report[Keyword("closure/status")] == Keyword("blocked")
    assert unresolved_report[Keyword("closure/unresolved-dispositions")] == [{
        Keyword("challenge/root"): challenge, Keyword("disposition/status"): Keyword("upheld")
    }]
    assert unresolved_report[Keyword("closure/blockers")] == [
        Keyword("verified-remediation-or-authorized-exception-required")
    ]
    assert unresolved_report[Keyword("closure/root")] is None
    assert unresolved_report[Keyword("report/root")] == (
        "sha256:d4a6dd7f404ec8f986dea5c63dc35b4d1f0334ca868e6b804bafbb736b1ba48e"
    )

    invalid_disposition_signature_inputs = dict(unresolved_inputs)
    invalid_disposition = dict(unresolved_disposition)
    invalid_disposition[Keyword("disposition/signature")] = "0" * 128
    invalid_disposition_signature_inputs["dispositions"] = [invalid_disposition]
    invalid_disposition_signature_attempt = independently_verify_closed_report(
        unresolved_report, invalid_disposition_signature_inputs
    )
    assert invalid_disposition_signature_attempt["valid"] is False
    assert invalid_disposition_signature_attempt["error"] == (
        "closure-report-reconstruction-mismatch"
    )
    invalid_disposition_signature_report = invalid_disposition_signature_attempt["artifact"]
    assert invalid_disposition_signature_report[Keyword("closure/status")] == (
        Keyword("blocked")
    )
    assert invalid_disposition_signature_report[Keyword("closure/completeness-root")] == (
        unresolved_completeness[Keyword("completeness/root")]
    )
    assert invalid_disposition_signature_report[
        Keyword("closure/disposition-manifest-root")
    ] is None
    assert invalid_disposition_signature_report[Keyword("closure/unresolved-dispositions")] == []
    assert invalid_disposition_signature_report[Keyword("closure/blockers")] == [
        Keyword("invalid-disposition-signature")
    ]
    assert invalid_disposition_signature_report[Keyword("report/root")] == (
        "sha256:38108fde5e7cefddd7086103c35e65edb7603f2faac3cc3768ffa4d371167efd"
    )
    assert independently_verify_closed_report(
        invalid_disposition_signature_report,
        invalid_disposition_signature_inputs,
    )["valid"] is True

    invalid_manifest_signature_inputs = dict(unresolved_inputs)
    invalid_disposition_manifest = dict(unresolved_manifest)
    invalid_disposition_manifest[Keyword("manifest/signature")] = "0" * 128
    invalid_manifest_signature_inputs["disposition-manifest"] = (
        invalid_disposition_manifest
    )
    invalid_manifest_signature_attempt = independently_verify_closed_report(
        unresolved_report, invalid_manifest_signature_inputs
    )
    assert invalid_manifest_signature_attempt["valid"] is False
    assert invalid_manifest_signature_attempt["error"] == (
        "closure-report-reconstruction-mismatch"
    )
    invalid_manifest_signature_report = invalid_manifest_signature_attempt["artifact"]
    assert invalid_manifest_signature_report[Keyword("closure/status")] == Keyword("blocked")
    assert invalid_manifest_signature_report[Keyword("closure/completeness-root")] == (
        unresolved_completeness[Keyword("completeness/root")]
    )
    assert invalid_manifest_signature_report[
        Keyword("closure/disposition-manifest-root")
    ] is None
    assert invalid_manifest_signature_report[Keyword("closure/unresolved-dispositions")] == []
    assert invalid_manifest_signature_report[Keyword("closure/blockers")] == [
        Keyword("invalid-disposition-manifest-signature")
    ]
    assert invalid_manifest_signature_report[Keyword("report/root")] == (
        "sha256:cda2931d6169f1f546932bcb46b1f8aea465197581536a3003a43199cc3fa80f"
    )
    assert independently_verify_closed_report(
        invalid_manifest_signature_report, invalid_manifest_signature_inputs
    )["valid"] is True

    # Reconstruct the producer's in-scope two-record :resolved regression
    # independently, while preserving the golden empty-input success fixture.
    resolved_chain_predecessor_body = {
        **disposition_body,
        Keyword("disposition/status"): Keyword("dismissed"),
        Keyword("disposition/reason-code"): Keyword("review/not-supported"),
        Keyword("disposition/explanation-root"):
            root("in-scope-resolved-predecessor-explanation"),
        Keyword("disposition/evidence-roots"):
            [root("in-scope-resolved-predecessor-evidence")],
    }
    resolved_chain_predecessor_root = domain_hash(
        "PRF_RESEARCH_CHALLENGE_DISPOSITION_V1", resolved_chain_predecessor_body
    )
    resolved_chain_predecessor = {
        **resolved_chain_predecessor_body,
        Keyword("disposition/root"): resolved_chain_predecessor_root,
        Keyword("disposition/signature"): signing_key.sign(
            resolved_chain_predecessor_root[7:].encode("ascii")
        ).signature.hex(),
    }
    resolved_chain_body = {
        **resolved_chain_predecessor_body,
        Keyword("disposition/status"): Keyword("resolved"),
        Keyword("disposition/sequence"): 2,
        Keyword("disposition/reason-code"): Keyword("review/resolved"),
        Keyword("disposition/explanation-root"): root("in-scope-resolved-explanation"),
        Keyword("disposition/evidence-roots"): [root("in-scope-resolved-evidence")],
        Keyword("disposition/predecessor-root"): resolved_chain_predecessor_root,
    }
    resolved_chain_root = domain_hash(
        "PRF_RESEARCH_CHALLENGE_DISPOSITION_V1", resolved_chain_body
    )
    resolved_chain = {
        **resolved_chain_body,
        Keyword("disposition/root"): resolved_chain_root,
        Keyword("disposition/signature"): signing_key.sign(
            resolved_chain_root[7:].encode("ascii")
        ).signature.hex(),
    }
    resolved_chain_manifest_body = {
        **unresolved_manifest_body,
        Keyword("manifest/cutoff-label"): "full-closure-in-scope-resolved-cutoff",
        Keyword("manifest/cutoff-sequence"): 2,
        Keyword("manifest/disposition-roots"): [resolved_chain_predecessor_root,
                                                  resolved_chain_root],
    }
    resolved_chain_manifest_root = domain_hash(
        "PRF_RESEARCH_CHALLENGE_DISPOSITION_MANIFEST_V1",
        resolved_chain_manifest_body,
    )
    resolved_chain_manifest = {
        **resolved_chain_manifest_body,
        Keyword("manifest/root"): resolved_chain_manifest_root,
        Keyword("manifest/signature"): signing_key.sign(
            resolved_chain_manifest_root[7:].encode("ascii")
        ).signature.hex(),
    }
    resolved_chain_inputs = {
        **unresolved_inputs,
        "dispositions": [resolved_chain_predecessor, resolved_chain],
        "disposition-manifest": resolved_chain_manifest,
        "trusted-disposition-manifest-root": resolved_chain_manifest_root,
    }
    resolved_chain_check = independently_verify_closed_report(
        unresolved_report, resolved_chain_inputs
    )
    assert resolved_chain_check["valid"] is False
    assert resolved_chain_check["error"] == "closure-report-reconstruction-mismatch"
    in_scope_resolved_report = resolved_chain_check["artifact"]
    assert in_scope_resolved_report[Keyword("closure/status")] == Keyword("blocked")
    assert in_scope_resolved_report[Keyword("closure/blockers")] == sorted([
        Keyword("disposition-not-permitted-for-signer"),
        Keyword("invalid-disposition-status"),
    ], key=lambda value: value.name)
    assert in_scope_resolved_report[Keyword("closure/disposition-manifest-root")] is None
    assert in_scope_resolved_report[Keyword("closure/root")] is None
    assert in_scope_resolved_report[Keyword("report/root")] == (
        "sha256:98ed07d4f5ad9635a1ff15facc371b305a6792591fb0939fde7d769cca4cb5eb"
    )
    assert independently_verify_closed_report(
        in_scope_resolved_report, resolved_chain_inputs
    )["valid"] is True

    malformed_exception_inputs = dict(inputs)
    malformed_exception_inputs["accepted-risk-exceptions"] = [None]
    malformed_exception_reconstruction = independently_verify_closed_report(
        report, malformed_exception_inputs
    )
    malformed_exception_report = malformed_exception_reconstruction["artifact"]
    assert malformed_exception_report[Keyword("closure/status")] == Keyword("blocked")
    assert malformed_exception_report[Keyword("closure/accepted-risk-exception-errors")] == [{
        Keyword("accepted-risk-exception-invalid"): None,
        Keyword("errors"): [Keyword(error) for error in (
            "untrusted-exception-authority-root",
            "invalid-accepted-risk-fields",
            "unsupported-accepted-risk-schema",
            "accepted-risk-policy-mismatch",
            "accepted-risk-target-mismatch",
            "accepted-risk-completeness-mismatch",
            "accepted-risk-unknown-challenge",
            "accepted-risk-not-bound-to-unresolved-disposition",
            "accepted-risk-expired-or-invalid-sequence",
            "invalid-exception-impact-root",
            "invalid-exception-affected-scope-root",
            "invalid-exception-evidence-roots",
            "invalid-exception-limitations-root",
            "invalid-exception-review-condition-root",
            "exception-requires-two-of-three-approvals",
            "accepted-risk-root-mismatch",
        )],
    }]
    assert malformed_exception_report[Keyword("closure/blockers")] == [
        Keyword("accepted-risk-exception-verification-failed")
    ]
    assert malformed_exception_report[Keyword("closure/root")] is None
    assert malformed_exception_report[Keyword("report/root")] == (
        "sha256:97ed81b29aa2e350398777b1a8b7b53c64caf345674ae1dd5d2a55163d6b249d"
    )

    malformed_empty_exception_inputs = dict(inputs)
    malformed_empty_exception_inputs["accepted-risk-exceptions"] = [{}]
    malformed_empty_exception_attempt = independently_verify_closed_report(
        report, malformed_empty_exception_inputs
    )
    assert malformed_empty_exception_attempt["error"] == (
        "closure-report-reconstruction-mismatch"
    )
    malformed_empty_exception_report = malformed_empty_exception_attempt["artifact"]
    assert malformed_empty_exception_report == malformed_exception_report
    assert independently_verify_closed_report(
        malformed_empty_exception_report, malformed_empty_exception_inputs
    )["valid"] is True

    duplicate_malformed_exception_inputs = dict(inputs)
    duplicate_malformed_exception_inputs["accepted-risk-exceptions"] = [None, None]
    duplicate_malformed_exception_report = independently_verify_closed_report(
        report, duplicate_malformed_exception_inputs
    )["artifact"]
    exception_errors = duplicate_malformed_exception_report[
        Keyword("closure/accepted-risk-exception-errors")
    ]
    assert exception_errors[0] == Keyword("duplicate-accepted-risk-exception")
    assert exception_errors[1:] == [{
        Keyword("accepted-risk-exception-invalid"): None,
        Keyword("errors"): [Keyword(error) for error in (
            "untrusted-exception-authority-root",
            "invalid-accepted-risk-fields",
            "unsupported-accepted-risk-schema",
            "accepted-risk-policy-mismatch",
            "accepted-risk-target-mismatch",
            "accepted-risk-completeness-mismatch",
            "accepted-risk-unknown-challenge",
            "accepted-risk-not-bound-to-unresolved-disposition",
            "accepted-risk-expired-or-invalid-sequence",
            "invalid-exception-impact-root",
            "invalid-exception-affected-scope-root",
            "invalid-exception-evidence-roots",
            "invalid-exception-limitations-root",
            "invalid-exception-review-condition-root",
            "exception-requires-two-of-three-approvals",
            "accepted-risk-root-mismatch",
        )],
    }] * 2
    assert duplicate_malformed_exception_report[Keyword("closure/blockers")] == [
        Keyword("accepted-risk-exception-verification-failed")
    ]
    assert duplicate_malformed_exception_report[Keyword("closure/status")] == Keyword("blocked")
    assert duplicate_malformed_exception_report[Keyword("closure/root")] is None
    assert duplicate_malformed_exception_report[Keyword("report/root")] == (
        "sha256:8f29d36b4f07349dcc1c7628d37460baf33db410b17ca25cbbc247f3957da1e5"
    )

    malformed_remediation_inputs = dict(inputs)
    malformed_remediation_inputs["remediation-verification-inputs"] = [None]
    malformed_remediation_reconstruction = independently_verify_closed_report(
        report, malformed_remediation_inputs
    )
    malformed_remediation_report = malformed_remediation_reconstruction["artifact"]
    assert malformed_remediation_report[Keyword("closure/status")] == Keyword("blocked")
    assert malformed_remediation_report[Keyword("closure/remediation-verification-errors")] == [{
        Keyword("remediation-verification-invalid"): None,
        Keyword("errors"): [Keyword(error) for error in (
            "malformed-remediation-replay-input",
            "remediation-case-binding-mismatch",
        )],
    }]
    assert malformed_remediation_report[Keyword("closure/blockers")] == [
        Keyword("remediation-verification-failed")
    ]
    assert malformed_remediation_report[Keyword("closure/root")] is None
    assert malformed_remediation_report[Keyword("report/root")] == (
        "sha256:b6fda5dc155c663d62cd573aff0fb07f0d5c91f34f6aadf121fb2c866340955a"
    )

    duplicate_malformed_remediation_inputs = dict(inputs)
    duplicate_malformed_remediation_inputs["remediation-verification-inputs"] = [None, None]
    duplicate_malformed_remediation_report = independently_verify_closed_report(
        report, duplicate_malformed_remediation_inputs
    )["artifact"]
    assert duplicate_malformed_remediation_report[
        Keyword("closure/remediation-verification-errors")
    ] == [Keyword("duplicate-remediation-verification"), {
        Keyword("remediation-verification-invalid"): None,
        Keyword("errors"): [Keyword("malformed-remediation-replay-input"),
                             Keyword("remediation-case-binding-mismatch")],
    }, {
        Keyword("remediation-verification-invalid"): None,
        Keyword("errors"): [Keyword("malformed-remediation-replay-input"),
                             Keyword("remediation-case-binding-mismatch")],
    }]
    assert duplicate_malformed_remediation_report[Keyword("closure/blockers")] == [
        Keyword("remediation-verification-failed"),
    ]
    assert duplicate_malformed_remediation_report[Keyword("closure/status")] == Keyword("blocked")
    assert duplicate_malformed_remediation_report[Keyword("closure/root")] is None
    assert duplicate_malformed_remediation_report[Keyword("report/root")] == (
        "sha256:7a3db420e77a0332e684cebad0a7127edddf1ee54f5a0d0462c2fe6edc994778"
    )

    duplicate_malformed_method_inputs = dict(inputs)
    duplicate_malformed_method_inputs["method-verification-inputs"] = [None, None]
    duplicate_malformed_method_report = independently_verify_closed_report(
        report, duplicate_malformed_method_inputs
    )["artifact"]
    expected_malformed_method_errors = {
        Keyword("method-verification-invalid"): None,
        Keyword("errors"): [Keyword("malformed-method-replay-input"),
                             Keyword("method-case-policy-binding-mismatch")],
    }
    assert duplicate_malformed_method_report[
        Keyword("closure/method-verification-errors")
    ] == [Keyword("duplicate-method-verification"),
          expected_malformed_method_errors, expected_malformed_method_errors]
    assert duplicate_malformed_method_report[Keyword("closure/blockers")] == [
        Keyword("method-provenance-and-independent-verification-not-qualified")
    ]
    assert duplicate_malformed_method_report[Keyword("closure/status")] == Keyword("blocked")
    assert duplicate_malformed_method_report[Keyword("closure/root")] is None
    assert duplicate_malformed_method_report[Keyword("report/root")] == (
        "sha256:3acc0003034d28db5d5443bfd58b124862a1a6f4f0bc76e8e54bfe841d1d7780"
    )

    malformed_artifact_inputs = dict(inputs)
    malformed_artifact_inputs["remediation-verification-inputs"] = [{
        "artifact": {}, "evidence": {},
    }]
    malformed_artifact_report = independently_verify_closed_report(
        report, malformed_artifact_inputs
    )["artifact"]
    assert malformed_artifact_report[Keyword("closure/remediation-verification-errors")] == [{
        Keyword("remediation-verification-invalid"): None,
        Keyword("errors"): [Keyword(error) for error in (
            "invalid-fields", "unsupported-schema", "invalid-outcome-kind",
            "invalid-root", "invalid-status", "invalid-limitations", "root-mismatch",
            "remediation-case-binding-mismatch",
        )],
    }]
    assert malformed_artifact_report[Keyword("closure/blockers")] == [
        Keyword("remediation-verification-failed")
    ]
    assert malformed_artifact_report[Keyword("closure/root")] is None
    assert malformed_artifact_report[Keyword("report/root")] == (
        "sha256:43f611a11e3fe995ee6c809bc9f9b6516ec69b4f969ea605ec21b9b5be657f82"
    )

    unavailable_replay_body = {
        Keyword("schema/version"): "prf/research-remediation-verification.v1",
        Keyword("remediation/outcome-kind"): Keyword("corrective-change"),
        Keyword("remediation/target-root"): target_root,
        Keyword("remediation/challenge-root"): root("unavailable-replay-challenge"),
        Keyword("remediation/disposition-root"): root("unavailable-replay-disposition"),
        Keyword("remediation/prior-revision-root"): root("unavailable-replay-prior"),
        Keyword("remediation/successor-revision-root"): root("unavailable-replay-successor"),
        Keyword("remediation/method-root"): method_root,
        Keyword("remediation/evidence-root"): domain_hash(
            "PRF_RESEARCH_REMEDIATION_EVIDENCE_V1", {}
        ),
        Keyword("remediation/expected-effect-root"): None,
        Keyword("remediation/observed-effect-root"): None,
        Keyword("remediation/verifier-root"): root("unavailable-replay-verifier"),
        Keyword("remediation/status"): Keyword("not-comparable"),
        Keyword("remediation/limitations"): [],
    }
    unavailable_replay_root = domain_hash(
        "PRF_RESEARCH_REMEDIATION_VERIFICATION_V1", unavailable_replay_body
    )
    unavailable_replay_artifact = {
        **unavailable_replay_body, Keyword("remediation/root"): unavailable_replay_root,
    }
    unavailable_replay_inputs = dict(inputs)
    unavailable_replay_inputs["remediation-verification-inputs"] = [{
        "artifact": unavailable_replay_artifact, "evidence": {},
    }]
    unavailable_replay_report = independently_verify_closed_report(
        report, unavailable_replay_inputs
    )["artifact"]
    assert unavailable_replay_report[Keyword("closure/remediation-verification-errors")] == [{
        Keyword("remediation-verification-invalid"):
            unavailable_replay_body[Keyword("remediation/challenge-root")],
        Keyword("errors"): [Keyword("evidence-or-verifier-binding-invalid"),
                             Keyword("remediation-case-binding-mismatch")],
    }]
    assert unavailable_replay_report[Keyword("closure/blockers")] == [
        Keyword("remediation-verification-failed")
    ]
    assert unavailable_replay_report[Keyword("closure/root")] is None
    assert unavailable_replay_report[Keyword("report/root")] == (
        "sha256:27300b2da513408803cdd99fcdd6ca16e373f345087b7c1010806c21831be0f5"
    )

    malformed_remediation_evidence_inputs = dict(inputs)
    malformed_remediation_evidence_inputs["remediation-verification-inputs"] = [{
        "artifact": unavailable_replay_artifact, "evidence": lambda: None,
    }]
    malformed_remediation_evidence_report = independently_verify_closed_report(
        report, malformed_remediation_evidence_inputs
    )["artifact"]
    assert malformed_remediation_evidence_report[
        Keyword("closure/remediation-verification-errors")
    ] == [{
        Keyword("remediation-verification-invalid"):
            unavailable_replay_body[Keyword("remediation/challenge-root")],
        Keyword("errors"): [Keyword("malformed-remediation-replay-input"),
                             Keyword("remediation-case-binding-mismatch")],
    }]
    assert malformed_remediation_evidence_report[Keyword("report/root")] == (
        "sha256:db85c9b12ef5fc78e47be08438b39d1a0464411001461724161aa40fd489ad52"
    )

    malformed_effect_inputs = dict(inputs)
    malformed_effect_verifier_root = root("malformed-effect-verifier")
    malformed_effect = {Keyword("effect/kind"): Keyword("corrective-change")}
    malformed_effect_root = domain_hash(
        "PRF_RESEARCH_REMEDIATION_EFFECT_V1", malformed_effect
    )
    malformed_effect_body = {
        Keyword("schema/version"): "prf/research-remediation-verification.v1",
        Keyword("remediation/outcome-kind"): Keyword("corrective-change"),
        Keyword("remediation/target-root"): target_root,
        Keyword("remediation/challenge-root"): root("malformed-effect-challenge"),
        Keyword("remediation/disposition-root"): root("malformed-effect-disposition"),
        Keyword("remediation/prior-revision-root"): root("malformed-effect-prior"),
        Keyword("remediation/successor-revision-root"): root("malformed-effect-successor"),
        Keyword("remediation/method-root"): method_root,
        Keyword("remediation/evidence-root"): domain_hash(
            "PRF_RESEARCH_REMEDIATION_EVIDENCE_V1", {}
        ),
        Keyword("remediation/expected-effect-root"): malformed_effect_root,
        Keyword("remediation/observed-effect-root"): malformed_effect_root,
        Keyword("remediation/verifier-root"): malformed_effect_verifier_root,
        Keyword("remediation/status"): Keyword("verified"),
        Keyword("remediation/limitations"): [],
    }
    malformed_effect_artifact = {
        **malformed_effect_body,
        Keyword("remediation/root"): domain_hash(
            "PRF_RESEARCH_REMEDIATION_VERIFICATION_V1", malformed_effect_body
        ),
    }
    malformed_effect_inputs["remediation-verification-inputs"] = [{
        "artifact": malformed_effect_artifact, "evidence": {},
    }]
    malformed_effect_inputs["remediation-verifier-registry"] = {
        malformed_effect_verifier_root: {
            "method-root": method_root,
            "verifier-root": malformed_effect_verifier_root,
            "verify": lambda _: (lambda: None),
        }
    }
    malformed_effect_report = independently_verify_closed_report(
        report, malformed_effect_inputs
    )["artifact"]
    assert malformed_effect_report[Keyword("closure/remediation-verification-errors")] == [{
        Keyword("remediation-verification-invalid"):
            malformed_effect_body[Keyword("remediation/challenge-root")],
        Keyword("errors"): [Keyword("malformed-remediation-replay-input"),
                             Keyword("remediation-case-binding-mismatch")],
    }]
    assert malformed_effect_report[Keyword("report/root")] == (
        "sha256:8c85fbe329d55c0f88f6cdc9ef032fc814fb58ef628d9402da4c01e246393a18"
    )

    altered_report = dict(report)
    altered_report[Keyword("closure/ratification-root")] = root("substituted-ratification")
    altered_report.pop(Keyword("report/root"))
    altered_report[Keyword("report/root")] = domain_hash(
        "PRF_RESEARCH_RESOLUTION_CLOSURE_REPORT_V1", altered_report
    )
    assert independently_verify_closed_report(altered_report, inputs)["valid"] is False

    altered_inputs = dict(inputs)
    altered_inputs["source-histories"] = {"closure-register": [], "omitted": []}
    assert independently_verify_closed_report(report, altered_inputs)["valid"] is False

    substituted_policy_root_inputs = dict(inputs)
    substituted_policy_root_inputs["trusted-policy-root"] = root(
        "substituted-full-closure-policy-root"
    )
    policy_root_attempt = independently_verify_closed_report(
        report, substituted_policy_root_inputs
    )
    assert policy_root_attempt["valid"] is False
    assert policy_root_attempt["error"] == "closure-report-reconstruction-mismatch"
    substituted_policy_report = policy_root_attempt["artifact"]
    assert substituted_policy_report[Keyword("closure/status")] == Keyword("blocked")
    assert substituted_policy_report[Keyword("closure/policy-root")] == (
        resolution_policy_root
    )
    assert substituted_policy_report[Keyword("closure/completeness-root")] == (
        completeness[Keyword("completeness/root")]
    )
    assert substituted_policy_report[Keyword("closure/disposition-manifest-root")] is None
    assert substituted_policy_report[Keyword("closure/blockers")] == [
        Keyword("untrusted-policy-or-authority-root")
    ]
    assert substituted_policy_report[Keyword("closure/method-verification-roots")] == [
        method_artifact[Keyword("method/root")]
    ]
    assert substituted_policy_report[Keyword("report/root")] == (
        "sha256:3dd653194f4e1c8ee5782791c1f5955937c99a8fc2fa3e52cded7368447cdcaa"
    )
    assert independently_verify_closed_report(
        substituted_policy_report, substituted_policy_root_inputs
    )["valid"] is True

    substituted_authority_root_inputs = dict(inputs)
    substituted_authority_root_inputs["trusted-disposition-authority-root"] = root(
        "substituted-full-closure-authority-root"
    )
    substituted_authority_attempt = independently_verify_closed_report(
        report, substituted_authority_root_inputs
    )
    assert substituted_authority_attempt["valid"] is False
    assert substituted_authority_attempt["error"] == (
        "closure-report-reconstruction-mismatch"
    )
    substituted_authority_report = substituted_authority_attempt["artifact"]
    assert substituted_authority_report[Keyword("closure/status")] == Keyword("blocked")
    assert substituted_authority_report[Keyword("closure/policy-root")] == resolution_policy_root
    assert substituted_authority_report[Keyword("closure/completeness-root")] == (
        completeness[Keyword("completeness/root")]
    )
    assert substituted_authority_report[Keyword("closure/disposition-manifest-root")] is None
    assert substituted_authority_report[Keyword("closure/blockers")] == [
        Keyword("untrusted-policy-or-authority-root")
    ]
    assert substituted_authority_report[Keyword("closure/method-verification-roots")] == [
        method_artifact[Keyword("method/root")]
    ]
    assert substituted_authority_report[Keyword("report/root")] == (
        "sha256:3dd653194f4e1c8ee5782791c1f5955937c99a8fc2fa3e52cded7368447cdcaa"
    )
    assert independently_verify_closed_report(
        substituted_authority_report, substituted_authority_root_inputs
    )["valid"] is True

    tampered_policy_inputs = dict(inputs)
    tampered_policy = dict(resolution_policy)
    tampered_policy[Keyword("policy/root")] = root("tampered-policy-root-field")
    tampered_policy_inputs["policy"] = tampered_policy
    tampered_policy_attempt = independently_verify_closed_report(
        report, tampered_policy_inputs
    )
    assert tampered_policy_attempt["valid"] is False
    assert tampered_policy_attempt["error"] == "closure-report-reconstruction-mismatch"
    tampered_policy_report = tampered_policy_attempt["artifact"]
    assert tampered_policy_report[Keyword("closure/status")] == Keyword("blocked")
    assert tampered_policy_report[Keyword("closure/policy-root")] == (
        tampered_policy[Keyword("policy/root")]
    )
    assert tampered_policy_report[Keyword("closure/completeness-root")] is None
    assert tampered_policy_report[Keyword("closure/disposition-manifest-root")] is None
    assert tampered_policy_report[Keyword("closure/blockers")] == sorted([
        Keyword("method-provenance-and-independent-verification-not-qualified"),
        Keyword("policy-root-mismatch"),
        Keyword("untrusted-policy-or-authority-root"),
    ], key=lambda value: value.name)
    assert tampered_policy_report[Keyword("closure/method-verification-roots")] == []
    assert tampered_policy_report[Keyword("closure/method-verification-errors")] == [{
        Keyword("method-verification-invalid"): method_artifact[Keyword("method/root")],
        Keyword("errors"): [Keyword("method-case-policy-binding-mismatch")],
    }]
    assert tampered_policy_report[Keyword("report/root")] == (
        "sha256:49b00ec42fa705cfbc5f0b52b8425bfb2b396c207ca0a724edc111a2248013f5"
    )
    assert independently_verify_closed_report(
        tampered_policy_report, tampered_policy_inputs
    )["valid"] is True

    malformed_policy_inputs = dict(inputs)
    malformed_policy = dict(resolution_policy)
    malformed_policy[Keyword("policy/extra-field")] = "unsupported"
    malformed_policy_body = {
        key: value for key, value in malformed_policy.items()
        if key != Keyword("policy/root")
    }
    malformed_policy[Keyword("policy/root")] = domain_hash(
        "PRF_RESEARCH_RESOLUTION_POLICY_V1", malformed_policy_body
    )
    malformed_policy_inputs["policy"] = malformed_policy
    malformed_policy_inputs["trusted-policy-root"] = malformed_policy[Keyword("policy/root")]
    malformed_policy_inputs["completeness-trusted-policy-root"] = (
        malformed_policy[Keyword("policy/root")]
    )
    malformed_policy_attempt = independently_verify_closed_report(
        report, malformed_policy_inputs
    )
    assert malformed_policy_attempt["valid"] is False
    assert malformed_policy_attempt["error"] == "closure-report-reconstruction-mismatch"
    malformed_policy_report = malformed_policy_attempt["artifact"]
    assert malformed_policy_report[Keyword("closure/status")] == Keyword("blocked")
    assert malformed_policy_report[Keyword("closure/policy-root")] == (
        malformed_policy[Keyword("policy/root")]
    )
    assert malformed_policy_report[Keyword("closure/completeness-root")] is None
    assert malformed_policy_report[Keyword("closure/blockers")] == sorted([
        Keyword("invalid-policy-fields"),
        Keyword("method-provenance-and-independent-verification-not-qualified"),
    ], key=lambda value: value.name)
    assert malformed_policy_report[Keyword("report/root")] == (
        "sha256:2eaab00e71194cb3293588d4419fce471b17ecd98199d3a7990b18a90cd33fab"
    )
    assert independently_verify_closed_report(
        malformed_policy_report, malformed_policy_inputs
    )["valid"] is True

    unsupported_policy_inputs = dict(inputs)
    unsupported_policy = dict(resolution_policy)
    unsupported_policy[Keyword("schema/version")] = "prf/research-resolution-policy.v999"
    unsupported_policy_body = {
        key: value for key, value in unsupported_policy.items()
        if key != Keyword("policy/root")
    }
    unsupported_policy[Keyword("policy/root")] = domain_hash(
        "PRF_RESEARCH_RESOLUTION_POLICY_V1", unsupported_policy_body
    )
    unsupported_policy_inputs["policy"] = unsupported_policy
    unsupported_policy_inputs["trusted-policy-root"] = unsupported_policy[Keyword("policy/root")]
    unsupported_policy_inputs["completeness-trusted-policy-root"] = (
        unsupported_policy[Keyword("policy/root")]
    )
    unsupported_policy_attempt = independently_verify_closed_report(
        report, unsupported_policy_inputs
    )
    assert unsupported_policy_attempt["valid"] is False
    assert unsupported_policy_attempt["error"] == "closure-report-reconstruction-mismatch"
    unsupported_policy_report = unsupported_policy_attempt["artifact"]
    assert unsupported_policy_report[Keyword("closure/status")] == Keyword("blocked")
    assert unsupported_policy_report[Keyword("closure/blockers")] == sorted([
        Keyword("method-provenance-and-independent-verification-not-qualified"),
        Keyword("unsupported-policy-schema"),
    ], key=lambda value: value.name)
    assert unsupported_policy_report[Keyword("closure/completeness-root")] is None
    assert unsupported_policy_report[Keyword("report/root")] == (
        "sha256:0ceb567426802fe431d5b7a0b61715b1c6ed28d31ae05781ec781d475898ec2c"
    )
    assert independently_verify_closed_report(
        unsupported_policy_report, unsupported_policy_inputs
    )["valid"] is True

    invalid_source_policy_inputs = dict(inputs)
    invalid_source_policy = dict(resolution_policy)
    invalid_source = dict(source)
    invalid_source[Keyword("source/cutoff-root")] = root(
        "invalid-zero-cutoff-root"
    )
    invalid_source_policy[Keyword("policy/intake-sources")] = [invalid_source]
    invalid_source_policy_body = {
        key: value for key, value in invalid_source_policy.items()
        if key != Keyword("policy/root")
    }
    invalid_source_policy[Keyword("policy/root")] = domain_hash(
        "PRF_RESEARCH_RESOLUTION_POLICY_V1", invalid_source_policy_body
    )
    invalid_source_policy_inputs["policy"] = invalid_source_policy
    invalid_source_policy_inputs["trusted-policy-root"] = (
        invalid_source_policy[Keyword("policy/root")]
    )
    invalid_source_policy_inputs["completeness-trusted-policy-root"] = (
        invalid_source_policy[Keyword("policy/root")]
    )
    invalid_source_policy_attempt = independently_verify_closed_report(
        report, invalid_source_policy_inputs
    )
    assert invalid_source_policy_attempt["valid"] is False
    assert invalid_source_policy_attempt["error"] == (
        "closure-report-reconstruction-mismatch"
    )
    invalid_source_policy_report = invalid_source_policy_attempt["artifact"]
    assert invalid_source_policy_report[Keyword("closure/status")] == Keyword("blocked")
    assert invalid_source_policy_report[Keyword("closure/blockers")] == sorted([
        Keyword("invalid-source-policy"),
        Keyword("method-provenance-and-independent-verification-not-qualified"),
    ], key=lambda value: value.name)
    assert invalid_source_policy_report[Keyword("closure/completeness-root")] is None
    assert invalid_source_policy_report[Keyword("report/root")] == (
        "sha256:eb031368b821aada4a31d42316030a288635adfd96c1ee59f586141b5a85b8de"
    )
    assert independently_verify_closed_report(
        invalid_source_policy_report, invalid_source_policy_inputs
    )["valid"] is True

    invalid_method_root_inputs = dict(inputs)
    invalid_method_root_policy = dict(resolution_policy)
    invalid_method_root_policy[Keyword("policy/method-root")] = "invalid-method-root"
    invalid_method_root_body = {
        key: value for key, value in invalid_method_root_policy.items()
        if key != Keyword("policy/root")
    }
    invalid_method_root_policy[Keyword("policy/root")] = domain_hash(
        "PRF_RESEARCH_RESOLUTION_POLICY_V1", invalid_method_root_body
    )
    invalid_method_root_inputs["policy"] = invalid_method_root_policy
    invalid_method_root_inputs["trusted-policy-root"] = (
        invalid_method_root_policy[Keyword("policy/root")]
    )
    invalid_method_root_inputs["completeness-trusted-policy-root"] = (
        invalid_method_root_policy[Keyword("policy/root")]
    )
    invalid_method_root_attempt = independently_verify_closed_report(
        report, invalid_method_root_inputs
    )
    assert invalid_method_root_attempt["valid"] is False
    assert invalid_method_root_attempt["error"] == "closure-report-reconstruction-mismatch"
    invalid_method_root_report = invalid_method_root_attempt["artifact"]
    assert invalid_method_root_report[Keyword("closure/blockers")] == sorted([
        Keyword("invalid-policy-method-root"),
        Keyword("method-provenance-and-independent-verification-not-qualified"),
    ], key=lambda value: value.name)
    assert invalid_method_root_report[Keyword("report/root")] == (
        "sha256:62e5a46c90518e91db9704f563fed4ee310a6712f21a2c8063b26d7f0a0fb651"
    )
    assert independently_verify_closed_report(
        invalid_method_root_report, invalid_method_root_inputs
    )["valid"] is True

    empty_source_universe_inputs = dict(inputs)
    empty_source_universe_policy = dict(resolution_policy)
    empty_source_universe_policy[Keyword("policy/intake-sources")] = []
    empty_source_universe_body = {
        key: value for key, value in empty_source_universe_policy.items()
        if key != Keyword("policy/root")
    }
    empty_source_universe_policy[Keyword("policy/root")] = domain_hash(
        "PRF_RESEARCH_RESOLUTION_POLICY_V1", empty_source_universe_body
    )
    empty_source_universe_inputs["policy"] = empty_source_universe_policy
    empty_source_universe_inputs["trusted-policy-root"] = (
        empty_source_universe_policy[Keyword("policy/root")]
    )
    empty_source_universe_inputs["completeness-trusted-policy-root"] = (
        empty_source_universe_policy[Keyword("policy/root")]
    )
    empty_source_universe_attempt = independently_verify_closed_report(
        report, empty_source_universe_inputs
    )
    assert empty_source_universe_attempt["valid"] is False
    assert empty_source_universe_attempt["error"] == (
        "closure-report-reconstruction-mismatch"
    )
    empty_source_universe_report = empty_source_universe_attempt["artifact"]
    assert empty_source_universe_report[Keyword("closure/blockers")] == sorted([
        Keyword("empty-or-invalid-required-source-universe"),
        Keyword("method-provenance-and-independent-verification-not-qualified"),
        Keyword("undeclared-source-history"),
    ], key=lambda value: value.name)
    assert empty_source_universe_report[Keyword("report/root")] == (
        "sha256:7fd01a227f7d1eced389d32daae806440915be0b0d134fb7f882434fc1d896b3"
    )
    assert independently_verify_closed_report(
        empty_source_universe_report, empty_source_universe_inputs
    )["valid"] is True

    multi_source_failure_inputs = dict(inputs)
    source_a = dict(source)
    source_a[Keyword("source/cutoff-sequence")] = 1
    source_a[Keyword("source/cutoff-root")] = root("closure-multi-error-cutoff-a")
    source_b_genesis = root("closure-multi-error-genesis-b")
    source_b = {
        **source,
        Keyword("source/id"): "closure-register-b",
        Keyword("source/genesis-root"): source_b_genesis,
        Keyword("source/cutoff-sequence"): 1,
        Keyword("source/cutoff-root"): root("closure-multi-error-cutoff-b"),
        Keyword("source/keys"): [{
            **source[Keyword("source/keys")][0],
            Keyword("key/id"): "source-key-b",
            Keyword("key/principal-root"): root("closure-source-principal-b"),
        }],
    }
    multi_source_policy = dict(resolution_policy)
    multi_source_policy[Keyword("policy/intake-sources")] = [source_a, source_b]
    multi_source_policy_body = {
        key: value for key, value in multi_source_policy.items()
        if key != Keyword("policy/root")
    }
    multi_source_policy[Keyword("policy/root")] = domain_hash(
        "PRF_RESEARCH_RESOLUTION_POLICY_V1", multi_source_policy_body
    )
    multi_source_failure_inputs["policy"] = multi_source_policy
    multi_source_failure_inputs["trusted-policy-root"] = (
        multi_source_policy[Keyword("policy/root")]
    )
    multi_source_failure_inputs["completeness-trusted-policy-root"] = (
        multi_source_policy[Keyword("policy/root")]
    )
    multi_source_failure_inputs["source-histories"] = {
        "closure-register": None, "closure-register-b": None,
    }
    multi_source_failure_attempt = independently_verify_closed_report(
        report, multi_source_failure_inputs
    )
    assert multi_source_failure_attempt["valid"] is False
    assert multi_source_failure_attempt["error"] == (
        "closure-report-reconstruction-mismatch"
    )
    multi_source_failure_report = multi_source_failure_attempt["artifact"]
    assert multi_source_failure_report[Keyword("closure/status")] == Keyword("blocked")
    assert multi_source_failure_report[Keyword("closure/blockers")] == sorted([
        Keyword("closure-register-cutoff-count-mismatch"),
        Keyword("closure-register-missing-required-source-history"),
        Keyword("closure-register-b-cutoff-count-mismatch"),
        Keyword("closure-register-b-missing-required-source-history"),
        Keyword("method-provenance-and-independent-verification-not-qualified"),
    ], key=lambda value: value.name)
    assert multi_source_failure_report[Keyword("closure/completeness-root")] is None
    assert multi_source_failure_report[Keyword("closure/method-verification-errors")] == [{
        Keyword("method-verification-invalid"): method_artifact[Keyword("method/root")],
        Keyword("errors"): [Keyword("method-case-policy-binding-mismatch")],
    }]
    assert multi_source_failure_report[Keyword("report/root")] == (
        "sha256:a27514dd87aa40f2c7156209a7a5e3e3b55ade41f66240eb61bf4b37ecbcb0eb"
    )
    assert independently_verify_closed_report(
        multi_source_failure_report, multi_source_failure_inputs
    )["valid"] is True

    noncanonical_multi_source_inputs = dict(multi_source_failure_inputs)
    noncanonical_multi_source_policy = dict(multi_source_policy)
    noncanonical_multi_source_policy[Keyword("policy/intake-sources")] = [
        source_b, source_a,
    ]
    noncanonical_multi_source_body = {
        key: value for key, value in noncanonical_multi_source_policy.items()
        if key != Keyword("policy/root")
    }
    noncanonical_multi_source_policy[Keyword("policy/root")] = domain_hash(
        "PRF_RESEARCH_RESOLUTION_POLICY_V1", noncanonical_multi_source_body
    )
    noncanonical_multi_source_inputs["policy"] = noncanonical_multi_source_policy
    noncanonical_multi_source_inputs["trusted-policy-root"] = (
        noncanonical_multi_source_policy[Keyword("policy/root")]
    )
    noncanonical_multi_source_inputs["completeness-trusted-policy-root"] = (
        noncanonical_multi_source_policy[Keyword("policy/root")]
    )
    noncanonical_multi_source_attempt = independently_verify_closed_report(
        report, noncanonical_multi_source_inputs
    )
    assert noncanonical_multi_source_attempt["valid"] is False
    assert noncanonical_multi_source_attempt["error"] == (
        "closure-report-reconstruction-mismatch"
    )
    noncanonical_multi_source_report = noncanonical_multi_source_attempt["artifact"]
    assert noncanonical_multi_source_report[Keyword("closure/blockers")] == sorted([
        Keyword("noncanonical-source-order"),
        Keyword("method-provenance-and-independent-verification-not-qualified"),
    ], key=lambda value: value.name)
    assert noncanonical_multi_source_report[Keyword("report/root")] == (
        "sha256:44caf3d1e5cec1d7642cf3b50af29e6ad9b7ac46070cf08ca84194972c47e8b5"
    )
    assert independently_verify_closed_report(
        noncanonical_multi_source_report, noncanonical_multi_source_inputs
    )["valid"] is True

    duplicate_multi_source_inputs = dict(multi_source_failure_inputs)
    duplicate_multi_source_policy = dict(multi_source_policy)
    duplicate_multi_source_policy[Keyword("policy/intake-sources")] = [
        source_a, {**source_b, Keyword("source/id"): "closure-register"},
    ]
    duplicate_multi_source_body = {
        key: value for key, value in duplicate_multi_source_policy.items()
        if key != Keyword("policy/root")
    }
    duplicate_multi_source_policy[Keyword("policy/root")] = domain_hash(
        "PRF_RESEARCH_RESOLUTION_POLICY_V1", duplicate_multi_source_body
    )
    duplicate_multi_source_inputs["policy"] = duplicate_multi_source_policy
    duplicate_multi_source_inputs["trusted-policy-root"] = (
        duplicate_multi_source_policy[Keyword("policy/root")]
    )
    duplicate_multi_source_inputs["completeness-trusted-policy-root"] = (
        duplicate_multi_source_policy[Keyword("policy/root")]
    )
    duplicate_multi_source_inputs["source-histories"] = {
        "closure-register": None,
    }
    duplicate_multi_source_attempt = independently_verify_closed_report(
        report, duplicate_multi_source_inputs
    )
    assert duplicate_multi_source_attempt["valid"] is False
    assert duplicate_multi_source_attempt["error"] == (
        "closure-report-reconstruction-mismatch"
    )
    duplicate_multi_source_report = duplicate_multi_source_attempt["artifact"]
    assert duplicate_multi_source_report[Keyword("closure/blockers")] == sorted([
        Keyword("duplicate-source-id"),
        Keyword("method-provenance-and-independent-verification-not-qualified"),
    ], key=lambda value: value.name)
    assert duplicate_multi_source_report[Keyword("report/root")] == (
        "sha256:c143cd08f005e17fee9099bb70b208fb4a5196f46212ac7efb7092094a2b5a87"
    )
    assert independently_verify_closed_report(
        duplicate_multi_source_report, duplicate_multi_source_inputs
    )["valid"] is True

    combined_invalid_policy_inputs = dict(multi_source_failure_inputs)
    combined_invalid_policy = dict(multi_source_policy)
    invalid_source_b = dict(source_b)
    invalid_source_b[Keyword("source/scope-rule")] = Keyword("unsupported-scope")
    combined_invalid_policy[Keyword("policy/intake-sources")] = [
        invalid_source_b, source_a,
    ]
    combined_invalid_policy_body = {
        key: value for key, value in combined_invalid_policy.items()
        if key != Keyword("policy/root")
    }
    combined_invalid_policy[Keyword("policy/root")] = domain_hash(
        "PRF_RESEARCH_RESOLUTION_POLICY_V1", combined_invalid_policy_body
    )
    combined_invalid_policy_inputs["policy"] = combined_invalid_policy
    combined_invalid_policy_inputs["trusted-policy-root"] = (
        combined_invalid_policy[Keyword("policy/root")]
    )
    combined_invalid_policy_inputs["completeness-trusted-policy-root"] = (
        combined_invalid_policy[Keyword("policy/root")]
    )
    combined_invalid_policy_attempt = independently_verify_closed_report(
        report, combined_invalid_policy_inputs
    )
    assert combined_invalid_policy_attempt["valid"] is False
    assert combined_invalid_policy_attempt["error"] == (
        "closure-report-reconstruction-mismatch"
    )
    combined_invalid_policy_report = combined_invalid_policy_attempt["artifact"]
    assert combined_invalid_policy_report[Keyword("closure/blockers")] == sorted([
        Keyword("invalid-source-policy"),
        Keyword("method-provenance-and-independent-verification-not-qualified"),
        Keyword("noncanonical-source-order"),
    ], key=lambda value: value.name)
    assert combined_invalid_policy_report[Keyword("report/root")] == (
        "sha256:c14fbe35a05876fb66a224d20cbe03bdce4f2d628d8585f46418fab8a58bacd7"
    )
    assert independently_verify_closed_report(
        combined_invalid_policy_report, combined_invalid_policy_inputs
    )["valid"] is True

    multi_source_malformed_map_inputs = dict(multi_source_failure_inputs)
    multi_source_malformed_map_inputs["source-histories"] = ["not-a-source-map"]
    multi_source_malformed_map_attempt = independently_verify_closed_report(
        report, multi_source_malformed_map_inputs
    )
    assert multi_source_malformed_map_attempt["valid"] is False
    assert multi_source_malformed_map_attempt["error"] == (
        "closure-report-reconstruction-mismatch"
    )
    multi_source_malformed_map_report = multi_source_malformed_map_attempt["artifact"]
    assert multi_source_malformed_map_report[Keyword("closure/blockers")] == sorted([
        Keyword("invalid-source-history-map"),
        Keyword("closure-register-cutoff-count-mismatch"),
        Keyword("closure-register-missing-required-source-history"),
        Keyword("closure-register-b-cutoff-count-mismatch"),
        Keyword("closure-register-b-missing-required-source-history"),
        Keyword("method-provenance-and-independent-verification-not-qualified"),
    ], key=lambda value: value.name)
    assert multi_source_malformed_map_report[Keyword("closure/completeness-root")] is None
    assert multi_source_malformed_map_report[Keyword("report/root")] == (
        "sha256:a92c7f4c85a0381720f70137fb5875506c4b2d4c8d3a00764bce8a996f9dacf0"
    )
    assert independently_verify_closed_report(
        multi_source_malformed_map_report, multi_source_malformed_map_inputs
    )["valid"] is True
    malformed_map_with_remediation_inputs = dict(multi_source_malformed_map_inputs)
    malformed_map_with_remediation_inputs["remediation-verification-inputs"] = [
        {"artifact": {Keyword("remediation/challenge-root"): []}, "evidence": {}}
    ]
    malformed_map_with_remediation_attempt = independently_verify_closed_report(
        report, malformed_map_with_remediation_inputs
    )
    assert malformed_map_with_remediation_attempt["valid"] is False
    assert malformed_map_with_remediation_attempt["error"] == (
        "closure-report-reconstruction-mismatch"
    )
    malformed_map_with_remediation_report = malformed_map_with_remediation_attempt["artifact"]
    assert malformed_map_with_remediation_report[Keyword("report/root")] == (
        "sha256:e6c2f5031deddd006a9685cbe1d3cef712e284d57771e7f0f1420471c2b08e06"
    )
    assert malformed_map_with_remediation_report[Keyword("closure/status")] == Keyword("blocked")
    assert malformed_map_with_remediation_report[Keyword("closure/completeness-root")] is None
    assert malformed_map_with_remediation_report[
        Keyword("closure/remediation-verification-errors")
    ][0][Keyword("remediation-verification-invalid")] is None
    assert independently_verify_closed_report(
        malformed_map_with_remediation_report,
        malformed_map_with_remediation_inputs,
    )["valid"] is True

    multi_source_replaced_history_inputs = dict(multi_source_failure_inputs)
    multi_source_replaced_history_inputs["source-histories"] = {
        "undeclared-register": [],
    }
    multi_source_replaced_history_attempt = independently_verify_closed_report(
        report, multi_source_replaced_history_inputs
    )
    assert multi_source_replaced_history_attempt["valid"] is False
    assert multi_source_replaced_history_attempt["error"] == (
        "closure-report-reconstruction-mismatch"
    )
    multi_source_replaced_history_report = multi_source_replaced_history_attempt["artifact"]
    assert multi_source_replaced_history_report[Keyword("closure/blockers")] == sorted([
        Keyword("undeclared-source-history"),
        Keyword("closure-register-cutoff-count-mismatch"),
        Keyword("closure-register-missing-required-source-history"),
        Keyword("closure-register-b-cutoff-count-mismatch"),
        Keyword("closure-register-b-missing-required-source-history"),
        Keyword("method-provenance-and-independent-verification-not-qualified"),
    ], key=lambda value: value.name)
    assert multi_source_replaced_history_report[Keyword("closure/completeness-root")] is None
    assert multi_source_replaced_history_report[Keyword("report/root")] == (
        "sha256:4fff36d321d4b584b68a89d8c48e19f0c05cbe19e31919ed23bb13ee00abf12b"
    )

    malformed_history_map_inputs = dict(inputs)
    malformed_history_map_inputs["source-histories"] = ["not-a-source-map"]
    malformed_history_map_attempt = independently_verify_closed_report(
        report, malformed_history_map_inputs
    )
    assert malformed_history_map_attempt["valid"] is False
    assert malformed_history_map_attempt["error"] == (
        "closure-report-reconstruction-mismatch"
    )
    malformed_history_map_report = malformed_history_map_attempt["artifact"]
    assert malformed_history_map_report[Keyword("closure/status")] == Keyword("blocked")
    assert malformed_history_map_report[Keyword("closure/completeness-root")] is None
    assert malformed_history_map_report[Keyword("closure/blockers")] == sorted([
        Keyword("closure-register-missing-required-source-history"),
        Keyword("invalid-source-history-map"),
    ], key=lambda value: value.name)
    assert malformed_history_map_report[Keyword("report/root")] == (
        "sha256:ea713fbafb99df0c6125cc1ba97286ec01a3f803f9158c1f8febc42e56f2b38a"
    )
    assert independently_verify_closed_report(
        malformed_history_map_report, malformed_history_map_inputs
    )["valid"] is True

    omitted_history_map_inputs = dict(inputs)
    omitted_history_map_inputs.pop("source-histories")
    omitted_history_map_attempt = independently_verify_closed_report(
        report, omitted_history_map_inputs
    )
    assert omitted_history_map_attempt["valid"] is False
    assert omitted_history_map_attempt["error"] == (
        "closure-report-reconstruction-mismatch"
    )
    omitted_history_map_report = omitted_history_map_attempt["artifact"]
    assert omitted_history_map_report[Keyword("report/root")] == (
        "sha256:ea713fbafb99df0c6125cc1ba97286ec01a3f803f9158c1f8febc42e56f2b38a"
    )
    assert independently_verify_closed_report(
        omitted_history_map_report, omitted_history_map_inputs
    )["valid"] is True

    tampered_intake_inputs = dict(unresolved_inputs)
    tampered_intake_event = dict(
        unresolved_inputs["source-histories"]["closure-register"][0]
    )
    tampered_intake_event[Keyword("event/signature")] = "0" * 128
    tampered_intake_inputs["source-histories"] = {
        "closure-register": [tampered_intake_event],
    }
    intake_attempt = independently_verify_closed_report(
        unresolved_report, tampered_intake_inputs
    )
    assert intake_attempt["valid"] is False
    assert intake_attempt["error"] == "closure-report-reconstruction-mismatch"
    tampered_intake_report = intake_attempt["artifact"]
    assert tampered_intake_report[Keyword("closure/status")] == Keyword("blocked")
    assert tampered_intake_report[Keyword("closure/completeness-root")] is None
    assert tampered_intake_report[Keyword("closure/disposition-manifest-root")] is None
    assert tampered_intake_report[Keyword("closure/unresolved-dispositions")] == []
    assert tampered_intake_report[Keyword("closure/blockers")] == sorted([
        Keyword("closure-register-cutoff-root-mismatch"),
        Keyword("closure-register-unauthorized-or-invalid-signature"),
    ], key=lambda value: value.name)
    assert tampered_intake_report[Keyword("report/root")] == (
        "sha256:49db98ca39514bd8decdf0a8806844f9a449ee8eb4c86e68d08175cb31d1aebf"
    )
    assert independently_verify_closed_report(
        tampered_intake_report, tampered_intake_inputs
    )["valid"] is True

    missing_intake_inputs = dict(unresolved_inputs)
    missing_intake_inputs["source-histories"] = {"closure-register": []}
    missing_intake_attempt = independently_verify_closed_report(
        unresolved_report, missing_intake_inputs
    )
    assert missing_intake_attempt["valid"] is False
    assert missing_intake_attempt["error"] == "closure-report-reconstruction-mismatch"
    missing_intake_report = missing_intake_attempt["artifact"]
    assert missing_intake_report[Keyword("closure/status")] == Keyword("blocked")
    assert missing_intake_report[Keyword("closure/blockers")] == sorted([
        Keyword("closure-register-cutoff-count-mismatch"),
        Keyword("closure-register-cutoff-root-mismatch"),
    ], key=lambda value: value.name)
    assert missing_intake_report[Keyword("report/root")] == (
        "sha256:3522a38b1afc55d25b87132af23de3775fb0a5c3fcec0a96130d5781cbc122b3"
    )
    assert independently_verify_closed_report(
        missing_intake_report, missing_intake_inputs
    )["valid"] is True

    omitted_history_inputs = dict(unresolved_inputs)
    omitted_history_inputs["source-histories"] = {}
    omitted_history_attempt = independently_verify_closed_report(
        unresolved_report, omitted_history_inputs
    )
    assert omitted_history_attempt["valid"] is False
    assert omitted_history_attempt["error"] == "closure-report-reconstruction-mismatch"
    omitted_history_report = omitted_history_attempt["artifact"]
    assert omitted_history_report[Keyword("closure/status")] == Keyword("blocked")
    assert omitted_history_report[Keyword("closure/blockers")] == [
        Keyword("closure-register-cutoff-count-mismatch"),
        Keyword("closure-register-missing-required-source-history"),
    ]
    assert omitted_history_report[Keyword("report/root")] == (
        "sha256:c18acf210a2981ad44cb8ef3c3a14dc21ae8d7dd98ef685bac571d46b4c6ae76"
    )
    assert independently_verify_closed_report(
        omitted_history_report, omitted_history_inputs
    )["valid"] is True

    malformed_history_inputs = dict(unresolved_inputs)
    malformed_history_inputs["source-histories"] = {"closure-register": None}
    malformed_history_attempt = independently_verify_closed_report(
        unresolved_report, malformed_history_inputs
    )
    assert malformed_history_attempt["error"] == "closure-report-reconstruction-mismatch"
    malformed_history_report = malformed_history_attempt["artifact"]
    assert malformed_history_report[Keyword("closure/blockers")] == [
        Keyword("closure-register-cutoff-count-mismatch"),
        Keyword("closure-register-missing-required-source-history"),
    ]
    assert malformed_history_report[Keyword("report/root")] == (
        "sha256:c18acf210a2981ad44cb8ef3c3a14dc21ae8d7dd98ef685bac571d46b4c6ae76"
    )
    assert independently_verify_closed_report(
        malformed_history_report, malformed_history_inputs
    )["valid"] is True

    orphan_alias_body = {
        key: value for key, value in unresolved_inputs["source-histories"]
        ["closure-register"][0].items()
        if key not in {Keyword("event/root"), Keyword("event/signature")}
    }
    orphan_alias_body[Keyword("event/classification")] = Keyword("duplicate")
    orphan_alias_body[Keyword("event/alias-root")] = root("orphan-duplicate-alias")
    orphan_alias_body[Keyword("event/reason-code")] = None
    orphan_alias_root = domain_hash(
        "PRF_RESEARCH_CHALLENGE_INTAKE_EVENT_V1", orphan_alias_body
    )
    orphan_alias_event = {
        **orphan_alias_body,
        Keyword("event/root"): orphan_alias_root,
        Keyword("event/signature"): signing_key.sign(
            orphan_alias_root[7:].encode("ascii")
        ).signature.hex(),
    }
    orphan_alias_source_id = "closure-register"
    orphan_alias_source = dict(
        unresolved_inputs["policy"][Keyword("policy/intake-sources")][0]
    )
    orphan_alias_cutoff = domain_hash("PRF_RESEARCH_CHALLENGE_INTAKE_LINK_V1", {
        Keyword("source/id"): orphan_alias_source_id,
        Keyword("source/sequence"): 1,
        Keyword("source/previous-root"):
            orphan_alias_source[Keyword("source/genesis-root")],
        Keyword("source/event-root"): orphan_alias_root,
    })
    orphan_alias_source[Keyword("source/cutoff-root")] = orphan_alias_cutoff
    orphan_alias_policy_body = {
        key: value for key, value in unresolved_inputs["policy"].items()
        if key != Keyword("policy/root")
    }
    orphan_alias_policy_body[Keyword("policy/intake-sources")] = [orphan_alias_source]
    orphan_alias_policy_root = domain_hash(
        "PRF_RESEARCH_RESOLUTION_POLICY_V1", orphan_alias_policy_body
    )
    orphan_alias_inputs = {
        **unresolved_inputs,
        "policy": {**orphan_alias_policy_body,
                   Keyword("policy/root"): orphan_alias_policy_root},
        "trusted-policy-root": orphan_alias_policy_root,
        "source-histories": {orphan_alias_source_id: [orphan_alias_event]},
    }
    orphan_alias_attempt = independently_verify_closed_report(
        unresolved_report, orphan_alias_inputs
    )
    assert orphan_alias_attempt["error"] == "closure-report-reconstruction-mismatch"
    orphan_alias_report = orphan_alias_attempt["artifact"]
    assert orphan_alias_report[Keyword("closure/blockers")] == sorted([
        Keyword("duplicate-alias-not-included"),
        Keyword("method-provenance-and-independent-verification-not-qualified"),
    ], key=lambda value: value.name)
    assert orphan_alias_report[Keyword("closure/method-verification-errors")] == [{
        Keyword("method-verification-invalid"):
            orphan_alias_inputs["method-verification-inputs"][0]["artifact"]
            [Keyword("method/root")],
        Keyword("errors"): [Keyword("method-case-policy-binding-mismatch")],
    }]
    assert orphan_alias_report[Keyword("report/root")] == (
        "sha256:24e6ae2f2f2e4e8501079920f93f12938eb9b0d0747c02943fa0cbdd9b279265"
    )
    assert independently_verify_closed_report(
        orphan_alias_report, orphan_alias_inputs
    )["valid"] is True

    absent_predecessor_body = {
        key: value for key, value in unresolved_inputs["source-histories"]
        ["closure-register"][0].items()
        if key not in {Keyword("event/root"), Keyword("event/signature")}
    }
    absent_predecessor_body[Keyword("event/supersedes-challenge-root")] = root(
        "missing-supersession-predecessor"
    )
    absent_predecessor_root = domain_hash(
        "PRF_RESEARCH_CHALLENGE_INTAKE_EVENT_V1", absent_predecessor_body
    )
    absent_predecessor_event = {
        **absent_predecessor_body,
        Keyword("event/root"): absent_predecessor_root,
        Keyword("event/signature"): signing_key.sign(
            absent_predecessor_root[7:].encode("ascii")
        ).signature.hex(),
    }
    absent_predecessor_source = dict(orphan_alias_source)
    absent_predecessor_cutoff = domain_hash("PRF_RESEARCH_CHALLENGE_INTAKE_LINK_V1", {
        Keyword("source/id"): orphan_alias_source_id,
        Keyword("source/sequence"): 1,
        Keyword("source/previous-root"):
            absent_predecessor_source[Keyword("source/genesis-root")],
        Keyword("source/event-root"): absent_predecessor_root,
    })
    absent_predecessor_source[Keyword("source/cutoff-root")] = absent_predecessor_cutoff
    absent_predecessor_policy_body = {
        key: value for key, value in unresolved_inputs["policy"].items()
        if key != Keyword("policy/root")
    }
    absent_predecessor_policy_body[Keyword("policy/intake-sources")] = [
        absent_predecessor_source
    ]
    absent_predecessor_policy_root = domain_hash(
        "PRF_RESEARCH_RESOLUTION_POLICY_V1", absent_predecessor_policy_body
    )
    absent_predecessor_inputs = {
        **unresolved_inputs,
        "policy": {**absent_predecessor_policy_body,
                   Keyword("policy/root"): absent_predecessor_policy_root},
        "trusted-policy-root": absent_predecessor_policy_root,
        "source-histories": {orphan_alias_source_id: [absent_predecessor_event]},
    }
    absent_predecessor_attempt = independently_verify_closed_report(
        unresolved_report, absent_predecessor_inputs
    )
    assert absent_predecessor_attempt["error"] == (
        "closure-report-reconstruction-mismatch"
    )
    absent_predecessor_report = absent_predecessor_attempt["artifact"]
    assert absent_predecessor_report[Keyword("report/root")] == (
        "sha256:50c28935401e1bd70bef837aa53aead7380aa33ddbcfb9f31e2572bd0c6c205e"
    )
    assert absent_predecessor_report[Keyword("closure/blockers")] == sorted([
        Keyword("supersession-predecessor-not-included"),
        Keyword("method-provenance-and-independent-verification-not-qualified"),
    ], key=lambda value: value.name)
    assert independently_verify_closed_report(
        absent_predecessor_report, absent_predecessor_inputs
    )["valid"] is True

    future_predecessor_root = root("future-supersession-predecessor")
    future_successor_root = root("future-supersession-successor")
    future_successor_body = {
        key: value for key, value in unresolved_inputs["source-histories"]
        ["closure-register"][0].items()
        if key not in {Keyword("event/root"), Keyword("event/signature")}
    }
    future_successor_body[Keyword("event/challenge-root")] = future_successor_root
    future_successor_body[Keyword("event/supersedes-challenge-root")] = future_predecessor_root
    future_successor_event_root = domain_hash(
        "PRF_RESEARCH_CHALLENGE_INTAKE_EVENT_V1", future_successor_body
    )
    future_successor_event = {
        **future_successor_body,
        Keyword("event/root"): future_successor_event_root,
        Keyword("event/signature"): signing_key.sign(
            future_successor_event_root[7:].encode("ascii")
        ).signature.hex(),
    }
    future_link_1 = domain_hash("PRF_RESEARCH_CHALLENGE_INTAKE_LINK_V1", {
        Keyword("source/id"): orphan_alias_source_id,
        Keyword("source/sequence"): 1,
        Keyword("source/previous-root"):
            orphan_alias_source[Keyword("source/genesis-root")],
        Keyword("source/event-root"): future_successor_event_root,
    })
    future_predecessor_body = {
        **future_successor_body,
        Keyword("event/sequence"): 2,
        Keyword("event/previous-root"): future_link_1,
        Keyword("event/challenge-root"): future_predecessor_root,
        Keyword("event/supersedes-challenge-root"): None,
    }
    future_predecessor_event_root = domain_hash(
        "PRF_RESEARCH_CHALLENGE_INTAKE_EVENT_V1", future_predecessor_body
    )
    future_predecessor_event = {
        **future_predecessor_body,
        Keyword("event/root"): future_predecessor_event_root,
        Keyword("event/signature"): signing_key.sign(
            future_predecessor_event_root[7:].encode("ascii")
        ).signature.hex(),
    }
    future_cutoff = domain_hash("PRF_RESEARCH_CHALLENGE_INTAKE_LINK_V1", {
        Keyword("source/id"): orphan_alias_source_id,
        Keyword("source/sequence"): 2,
        Keyword("source/previous-root"): future_link_1,
        Keyword("source/event-root"): future_predecessor_event_root,
    })
    future_source = {
        **orphan_alias_source,
        Keyword("source/cutoff-sequence"): 2,
        Keyword("source/cutoff-root"): future_cutoff,
    }
    future_policy_body = {
        key: value for key, value in unresolved_inputs["policy"].items()
        if key != Keyword("policy/root")
    }
    future_policy_body[Keyword("policy/intake-sources")] = [future_source]
    future_policy_root = domain_hash("PRF_RESEARCH_RESOLUTION_POLICY_V1", future_policy_body)
    future_inputs = {
        **unresolved_inputs,
        "policy": {**future_policy_body, Keyword("policy/root"): future_policy_root},
        "trusted-policy-root": future_policy_root,
        "source-histories": {orphan_alias_source_id:
                              [future_successor_event, future_predecessor_event]},
    }
    future_attempt = independently_verify_closed_report(unresolved_report, future_inputs)
    assert future_attempt["error"] == "closure-report-reconstruction-mismatch"
    future_report = future_attempt["artifact"]
    assert future_report[Keyword("report/root")] == (
        "sha256:3d049620677bce25dc0cc2f62cc66c086f699ab8c0bdbf59f658b10fd347408d"
    )
    assert future_report[Keyword("closure/blockers")] == sorted([
        Keyword("supersession-predecessor-not-prior"),
        Keyword("method-provenance-and-independent-verification-not-qualified"),
    ], key=lambda value: value.name)
    assert independently_verify_closed_report(future_report, future_inputs)["valid"] is True

    cycle_challenge_a = root("supersession-cycle-a")
    cycle_challenge_b = root("supersession-cycle-b")
    cycle_event_a_body = {
        key: value for key, value in unresolved_inputs["source-histories"]
        ["closure-register"][0].items()
        if key not in {Keyword("event/root"), Keyword("event/signature")}
    }
    cycle_event_a_body[Keyword("event/challenge-root")] = cycle_challenge_a
    cycle_event_a_body[Keyword("event/supersedes-challenge-root")] = cycle_challenge_b
    cycle_event_a_root = domain_hash(
        "PRF_RESEARCH_CHALLENGE_INTAKE_EVENT_V1", cycle_event_a_body
    )
    cycle_event_a = {
        **cycle_event_a_body,
        Keyword("event/root"): cycle_event_a_root,
        Keyword("event/signature"): signing_key.sign(
            cycle_event_a_root[7:].encode("ascii")
        ).signature.hex(),
    }
    cycle_link_1 = domain_hash("PRF_RESEARCH_CHALLENGE_INTAKE_LINK_V1", {
        Keyword("source/id"): orphan_alias_source_id,
        Keyword("source/sequence"): 1,
        Keyword("source/previous-root"):
            orphan_alias_source[Keyword("source/genesis-root")],
        Keyword("source/event-root"): cycle_event_a_root,
    })
    cycle_event_b_body = {
        **cycle_event_a_body,
        Keyword("event/sequence"): 2,
        Keyword("event/previous-root"): cycle_link_1,
        Keyword("event/challenge-root"): cycle_challenge_b,
        Keyword("event/supersedes-challenge-root"): cycle_challenge_a,
    }
    cycle_event_b_root = domain_hash(
        "PRF_RESEARCH_CHALLENGE_INTAKE_EVENT_V1", cycle_event_b_body
    )
    cycle_event_b = {
        **cycle_event_b_body,
        Keyword("event/root"): cycle_event_b_root,
        Keyword("event/signature"): signing_key.sign(
            cycle_event_b_root[7:].encode("ascii")
        ).signature.hex(),
    }
    cycle_cutoff = domain_hash("PRF_RESEARCH_CHALLENGE_INTAKE_LINK_V1", {
        Keyword("source/id"): orphan_alias_source_id,
        Keyword("source/sequence"): 2,
        Keyword("source/previous-root"): cycle_link_1,
        Keyword("source/event-root"): cycle_event_b_root,
    })
    cycle_source = {
        **orphan_alias_source,
        Keyword("source/cutoff-sequence"): 2,
        Keyword("source/cutoff-root"): cycle_cutoff,
    }
    cycle_policy_body = {
        key: value for key, value in unresolved_inputs["policy"].items()
        if key != Keyword("policy/root")
    }
    cycle_policy_body[Keyword("policy/intake-sources")] = [cycle_source]
    cycle_policy_root = domain_hash("PRF_RESEARCH_RESOLUTION_POLICY_V1", cycle_policy_body)
    cycle_inputs = {
        **unresolved_inputs,
        "policy": {**cycle_policy_body, Keyword("policy/root"): cycle_policy_root},
        "trusted-policy-root": cycle_policy_root,
        "source-histories": {orphan_alias_source_id: [cycle_event_a, cycle_event_b]},
    }
    cycle_attempt = independently_verify_closed_report(unresolved_report, cycle_inputs)
    assert cycle_attempt["error"] == "closure-report-reconstruction-mismatch"
    cycle_report = cycle_attempt["artifact"]
    assert cycle_report[Keyword("report/root")] == (
        "sha256:30e1cfd63a475ed978bc4e1e290e5edbae0de84ab6ab39914068caa8c4d1f423"
    )
    assert cycle_report[Keyword("closure/blockers")] == sorted([
        Keyword("method-provenance-and-independent-verification-not-qualified"),
        Keyword("supersession-cycle"),
        Keyword("supersession-predecessor-not-prior"),
    ], key=lambda value: value.name)
    assert independently_verify_closed_report(cycle_report, cycle_inputs)["valid"] is True

    merge_a, merge_b, merge_successor = (
        root("supersession-merge-a"), root("supersession-merge-b"),
        root("supersession-merge-successor"),
    )
    merge_specs = [
        (merge_a, None), (merge_b, None),
        (merge_successor, merge_a), (merge_successor, merge_b),
    ]
    merge_events = []
    merge_head = unresolved_inputs["policy"][Keyword("policy/intake-sources")][0][
        Keyword("source/genesis-root")
    ]
    for sequence, (challenge_root, predecessor_root) in enumerate(merge_specs, 1):
        merge_body = {
            Keyword("schema/version"): "prf/research-challenge-intake-event.v1",
            Keyword("event/source-id"): orphan_alias_source_id,
            Keyword("event/sequence"): sequence,
            Keyword("event/previous-root"): merge_head,
            Keyword("event/target-root"): target_root,
            Keyword("event/classification"): Keyword("included"),
            Keyword("event/challenge-root"): challenge_root,
            Keyword("event/supersedes-challenge-root"): predecessor_root,
            Keyword("event/alias-root"): None,
            Keyword("event/reason-code"): None,
            Keyword("event/key-id"): "source-key",
        }
        merge_event_root = domain_hash(
            "PRF_RESEARCH_CHALLENGE_INTAKE_EVENT_V1", merge_body
        )
        merge_event = {
            **merge_body,
            Keyword("event/root"): merge_event_root,
            Keyword("event/signature"): signing_key.sign(
                merge_event_root[7:].encode("ascii")
            ).signature.hex(),
        }
        merge_events.append(merge_event)
        merge_head = domain_hash("PRF_RESEARCH_CHALLENGE_INTAKE_LINK_V1", {
            Keyword("source/id"): orphan_alias_source_id,
            Keyword("source/sequence"): sequence,
            Keyword("source/previous-root"): merge_body[Keyword("event/previous-root")],
            Keyword("source/event-root"): merge_event_root,
        })
    merge_source = {
        **orphan_alias_source,
        Keyword("source/cutoff-sequence"): len(merge_events),
        Keyword("source/cutoff-root"): merge_head,
    }
    merge_policy_body = {
        key: value for key, value in unresolved_inputs["policy"].items()
        if key != Keyword("policy/root")
    }
    merge_policy_body[Keyword("policy/intake-sources")] = [merge_source]
    merge_policy_root = domain_hash("PRF_RESEARCH_RESOLUTION_POLICY_V1", merge_policy_body)
    merge_inputs = {
        **unresolved_inputs,
        "policy": {**merge_policy_body, Keyword("policy/root"): merge_policy_root},
        "trusted-policy-root": merge_policy_root,
        "source-histories": {orphan_alias_source_id: merge_events},
    }
    merge_attempt = independently_verify_closed_report(unresolved_report, merge_inputs)
    assert merge_attempt["error"] == "closure-report-reconstruction-mismatch"
    merge_report = merge_attempt["artifact"]
    assert merge_report[Keyword("closure/blockers")] == sorted([
        Keyword("duplicate-included-challenge"),
        Keyword("method-provenance-and-independent-verification-not-qualified"),
        Keyword("supersession-merge"),
    ], key=lambda value: value.name)
    assert merge_report[Keyword("report/root")] == (
        "sha256:dd3bdeff705c1cf436c172715caa19e70ef2b2b2c2ad95eb8c09c8e11dc977eb"
    )
    assert independently_verify_closed_report(merge_report, merge_inputs)["valid"] is True

    extra_history_inputs = dict(unresolved_inputs)
    extra_history_inputs["source-histories"] = {
        "closure-register": unresolved_inputs["source-histories"]["closure-register"],
        "undeclared-register": [],
    }
    extra_history_attempt = independently_verify_closed_report(
        unresolved_report, extra_history_inputs
    )
    assert extra_history_attempt["valid"] is False
    assert extra_history_attempt["error"] == "closure-report-reconstruction-mismatch"
    extra_history_report = extra_history_attempt["artifact"]
    assert extra_history_report[Keyword("closure/status")] == Keyword("blocked")
    assert extra_history_report[Keyword("closure/blockers")] == [
        Keyword("undeclared-source-history"),
    ]
    assert extra_history_report[Keyword("report/root")] == (
        "sha256:897c6336a15019f8afb1c222dfad49718b2cf22d11c7bf600cc76c57e364aa55"
    )
    assert independently_verify_closed_report(
        extra_history_report, extra_history_inputs
    )["valid"] is True

    replaced_history_inputs = dict(unresolved_inputs)
    replaced_history_inputs["source-histories"] = {"undeclared-register": []}
    replaced_history_attempt = independently_verify_closed_report(
        unresolved_report, replaced_history_inputs
    )
    assert replaced_history_attempt["valid"] is False
    assert replaced_history_attempt["error"] == "closure-report-reconstruction-mismatch"
    replaced_history_report = replaced_history_attempt["artifact"]
    assert replaced_history_report[Keyword("closure/blockers")] == sorted([
        Keyword("undeclared-source-history"),
        Keyword("closure-register-cutoff-count-mismatch"),
        Keyword("closure-register-missing-required-source-history"),
    ], key=lambda value: value.name)
    assert replaced_history_report[Keyword("report/root")] == (
        "sha256:238bc2a2b0cce03611ddea1e535286fec27afa58c2c4b959ec406f02895cff10"
    )
    assert independently_verify_closed_report(
        replaced_history_report, replaced_history_inputs
    )["valid"] is True

    malformed_event_inputs = dict(unresolved_inputs)
    malformed_event = dict(unresolved_inputs["source-histories"]["closure-register"][0])
    malformed_event[Keyword("event/unexpected-field")] = True
    malformed_event_inputs["source-histories"] = {
        "closure-register": [malformed_event],
    }
    malformed_event_attempt = independently_verify_closed_report(
        unresolved_report, malformed_event_inputs
    )
    assert malformed_event_attempt["valid"] is False
    assert malformed_event_attempt["error"] == "closure-report-reconstruction-mismatch"
    malformed_event_report = malformed_event_attempt["artifact"]
    assert malformed_event_report[Keyword("closure/status")] == Keyword("blocked")
    assert malformed_event_report[Keyword("closure/blockers")] == sorted([
        Keyword("closure-register-cutoff-root-mismatch"),
        Keyword("closure-register-event-root-mismatch"),
        Keyword("closure-register-invalid-event-fields"),
    ], key=lambda value: value.name)
    assert malformed_event_report[Keyword("report/root")] == (
        "sha256:e9088cda4c1502edb095de10c982a21394c25e34945a89e863422a771d34de9f"
    )
    assert independently_verify_closed_report(
        malformed_event_report, malformed_event_inputs
    )["valid"] is True

    wrong_event_root_inputs = dict(unresolved_inputs)
    wrong_event_root = dict(unresolved_inputs["source-histories"]["closure-register"][0])
    wrong_event_root[Keyword("event/root")] = root("substituted-intake-event-root")
    wrong_event_root_inputs["source-histories"] = {
        "closure-register": [wrong_event_root],
    }
    wrong_event_root_attempt = independently_verify_closed_report(
        unresolved_report, wrong_event_root_inputs
    )
    assert wrong_event_root_attempt["valid"] is False
    assert wrong_event_root_attempt["error"] == "closure-report-reconstruction-mismatch"
    wrong_event_root_report = wrong_event_root_attempt["artifact"]
    assert wrong_event_root_report[Keyword("closure/blockers")] == sorted([
        Keyword("closure-register-cutoff-root-mismatch"),
        Keyword("closure-register-event-root-mismatch"),
    ], key=lambda value: value.name)
    assert wrong_event_root_report[Keyword("report/root")] == (
        "sha256:e0a6ae4cd86b410923bd971b51be2fec97d47dfe3f3752011e23107272c727b7"
    )
    assert independently_verify_closed_report(
        wrong_event_root_report, wrong_event_root_inputs
    )["valid"] is True

    invalid_classification_inputs = dict(unresolved_inputs)
    invalid_classification_event = dict(
        unresolved_inputs["source-histories"]["closure-register"][0]
    )
    invalid_classification_event[Keyword("event/classification")] = Keyword("uncertain")
    invalid_classification_inputs["source-histories"] = {
        "closure-register": [invalid_classification_event],
    }
    invalid_classification_attempt = independently_verify_closed_report(
        unresolved_report, invalid_classification_inputs
    )
    assert invalid_classification_attempt["error"] == (
        "closure-report-reconstruction-mismatch"
    )
    invalid_classification_report = invalid_classification_attempt["artifact"]
    assert invalid_classification_report[Keyword("closure/blockers")] == sorted([
        Keyword("closure-register-cutoff-root-mismatch"),
        Keyword("closure-register-event-root-mismatch"),
        Keyword("closure-register-invalid-classification"),
    ], key=lambda value: value.name)
    assert invalid_classification_report[Keyword("report/root")] == (
        "sha256:bbd9d4e2dddc04b48157400da5451ce30166dd9bf518680b96e00483fd896f57"
    )
    assert independently_verify_closed_report(
        invalid_classification_report, invalid_classification_inputs
    )["valid"] is True

    predecessor_mismatch_inputs = dict(unresolved_inputs)
    predecessor_mismatch = dict(
        unresolved_inputs["source-histories"]["closure-register"][0]
    )
    predecessor_mismatch[Keyword("event/previous-root")] = root(
        "substituted-intake-predecessor"
    )
    predecessor_mismatch_inputs["source-histories"] = {
        "closure-register": [predecessor_mismatch],
    }
    predecessor_attempt = independently_verify_closed_report(
        unresolved_report, predecessor_mismatch_inputs
    )
    assert predecessor_attempt["error"] == "closure-report-reconstruction-mismatch"
    predecessor_report = predecessor_attempt["artifact"]
    assert predecessor_report[Keyword("closure/blockers")] == sorted([
        Keyword("closure-register-cutoff-root-mismatch"),
        Keyword("closure-register-event-root-mismatch"),
        Keyword("closure-register-predecessor-mismatch"),
    ], key=lambda value: value.name)
    assert predecessor_report[Keyword("report/root")] == (
        "sha256:35ee00538412c98bcf481b94de74529bbd5ff63572c5ccdc24b0ce8d05a95262"
    )
    assert independently_verify_closed_report(
        predecessor_report, predecessor_mismatch_inputs
    )["valid"] is True

    out_of_scope_inputs = dict(unresolved_inputs)
    out_of_scope_event = dict(
        unresolved_inputs["source-histories"]["closure-register"][0]
    )
    out_of_scope_event[Keyword("event/target-root")] = root(
        "substituted-intake-target"
    )
    out_of_scope_inputs["source-histories"] = {
        "closure-register": [out_of_scope_event],
    }
    out_of_scope_attempt = independently_verify_closed_report(
        unresolved_report, out_of_scope_inputs
    )
    assert out_of_scope_attempt["error"] == "closure-report-reconstruction-mismatch"
    out_of_scope_report = out_of_scope_attempt["artifact"]
    assert out_of_scope_report[Keyword("closure/blockers")] == sorted([
        Keyword("closure-register-cutoff-root-mismatch"),
        Keyword("closure-register-event-root-mismatch"),
        Keyword("closure-register-out-of-scope-entry-not-excluded"),
    ], key=lambda value: value.name)
    assert out_of_scope_report[Keyword("report/root")] == (
        "sha256:9128fe0269253f3085444c15bd56d76686e3ee68b61c3ad696b479b7be49c95c"
    )
    assert independently_verify_closed_report(
        out_of_scope_report, out_of_scope_inputs
    )["valid"] is True

    unsupported_schema_inputs = dict(unresolved_inputs)
    unsupported_schema_event = dict(
        unresolved_inputs["source-histories"]["closure-register"][0]
    )
    unsupported_schema_event[Keyword("schema/version")] = (
        "prf/research-challenge-intake-event.v0"
    )
    unsupported_schema_inputs["source-histories"] = {
        "closure-register": [unsupported_schema_event],
    }
    unsupported_schema_attempt = independently_verify_closed_report(
        unresolved_report, unsupported_schema_inputs
    )
    assert unsupported_schema_attempt["error"] == (
        "closure-report-reconstruction-mismatch"
    )
    unsupported_schema_report = unsupported_schema_attempt["artifact"]
    assert unsupported_schema_report[Keyword("closure/blockers")] == sorted([
        Keyword("closure-register-cutoff-root-mismatch"),
        Keyword("closure-register-event-root-mismatch"),
        Keyword("closure-register-unsupported-event-schema"),
    ], key=lambda value: value.name)
    assert unsupported_schema_report[Keyword("report/root")] == (
        "sha256:28044e72ac67bea434edae5f95e475ba282495cb9a050e08171160529a32e31e"
    )
    assert independently_verify_closed_report(
        unsupported_schema_report, unsupported_schema_inputs
    )["valid"] is True

    foreign_source_inputs = dict(unresolved_inputs)
    foreign_source_event = dict(
        unresolved_inputs["source-histories"]["closure-register"][0]
    )
    foreign_source_event[Keyword("event/source-id")] = "substituted-register"
    foreign_source_inputs["source-histories"] = {
        "closure-register": [foreign_source_event],
    }
    foreign_source_attempt = independently_verify_closed_report(
        unresolved_report, foreign_source_inputs
    )
    assert foreign_source_attempt["error"] == "closure-report-reconstruction-mismatch"
    foreign_source_report = foreign_source_attempt["artifact"]
    assert foreign_source_report[Keyword("closure/blockers")] == sorted([
        Keyword("closure-register-cutoff-root-mismatch"),
        Keyword("closure-register-event-root-mismatch"),
        Keyword("closure-register-foreign-source"),
    ], key=lambda value: value.name)
    assert foreign_source_report[Keyword("report/root")] == (
        "sha256:a72a0e8090199d49ef24ee5cc9d57c8564b9080e7de564a205e89d5059c872b3"
    )
    assert independently_verify_closed_report(
        foreign_source_report, foreign_source_inputs
    )["valid"] is True

    invalid_key_id_inputs = dict(unresolved_inputs)
    invalid_key_id_event = dict(
        unresolved_inputs["source-histories"]["closure-register"][0]
    )
    invalid_key_id_event[Keyword("event/key-id")] = 7
    invalid_key_id_inputs["source-histories"] = {
        "closure-register": [invalid_key_id_event],
    }
    invalid_key_id_attempt = independently_verify_closed_report(
        unresolved_report, invalid_key_id_inputs
    )
    assert invalid_key_id_attempt["error"] == "closure-report-reconstruction-mismatch"
    invalid_key_id_report = invalid_key_id_attempt["artifact"]
    assert invalid_key_id_report[Keyword("closure/blockers")] == sorted([
        Keyword("closure-register-cutoff-root-mismatch"),
        Keyword("closure-register-event-root-mismatch"),
        Keyword("closure-register-invalid-key-id"),
    ], key=lambda value: value.name)
    assert invalid_key_id_report[Keyword("report/root")] == (
        "sha256:d7aaaa56185240af8b8ffba52c7849ad3b2a47b915cdf44f165511015c120a3d"
    )
    assert independently_verify_closed_report(
        invalid_key_id_report, invalid_key_id_inputs
    )["valid"] is True

    missing_signature_inputs = dict(unresolved_inputs)
    missing_signature_event = dict(
        unresolved_inputs["source-histories"]["closure-register"][0]
    )
    missing_signature_event[Keyword("event/signature")] = None
    missing_signature_inputs["source-histories"] = {
        "closure-register": [missing_signature_event],
    }
    missing_signature_attempt = independently_verify_closed_report(
        unresolved_report, missing_signature_inputs
    )
    assert missing_signature_attempt["error"] == "closure-report-reconstruction-mismatch"
    missing_signature_report = missing_signature_attempt["artifact"]
    assert missing_signature_report[Keyword("closure/blockers")] == sorted([
        Keyword("closure-register-cutoff-root-mismatch"),
        Keyword("closure-register-missing-signature"),
    ], key=lambda value: value.name)
    assert missing_signature_report[Keyword("report/root")] == (
        "sha256:e1c9d1ad20f73578663752b8841f52ffd58535477de68ce49e76717eb8c4db14"
    )
    assert independently_verify_closed_report(
        missing_signature_report, missing_signature_inputs
    )["valid"] is True

    malformed_shape_inputs = dict(unresolved_inputs)
    malformed_shape_inputs["source-histories"] = {
        "closure-register": ["not-an-event-map"],
    }
    malformed_shape_attempt = independently_verify_closed_report(
        unresolved_report, malformed_shape_inputs
    )
    assert malformed_shape_attempt["error"] == "closure-report-reconstruction-mismatch"
    malformed_shape_report = malformed_shape_attempt["artifact"]
    assert malformed_shape_report[Keyword("closure/blockers")] == sorted([
        Keyword("closure-register-cutoff-root-mismatch"),
        Keyword("closure-register-event-root-mismatch"),
        Keyword("closure-register-foreign-source"),
        Keyword("closure-register-invalid-classification"),
        Keyword("closure-register-invalid-event-fields"),
        Keyword("closure-register-invalid-key-id"),
        Keyword("closure-register-invalid-target-root"),
        Keyword("closure-register-missing-signature"),
        Keyword("closure-register-predecessor-mismatch"),
        Keyword("closure-register-sequence-gap-or-reordering"),
        Keyword("closure-register-unsupported-event-schema"),
    ], key=lambda value: value.name)
    assert malformed_shape_report[Keyword("report/root")] == (
        "sha256:9a96f83e2702b2d614f0abf34eaf6eb6031d2a64e700ddf81b5c09fb8b4f992c"
    )
    assert independently_verify_closed_report(
        malformed_shape_report, malformed_shape_inputs
    )["valid"] is True

    missing_challenge_root_inputs = dict(unresolved_inputs)
    missing_challenge_root_event = dict(
        unresolved_inputs["source-histories"]["closure-register"][0]
    )
    missing_challenge_root_event.pop(Keyword("event/challenge-root"))
    missing_challenge_root_inputs["source-histories"] = {
        "closure-register": [missing_challenge_root_event],
    }
    missing_challenge_root_attempt = independently_verify_closed_report(
        unresolved_report, missing_challenge_root_inputs
    )
    assert missing_challenge_root_attempt["error"] == (
        "closure-report-reconstruction-mismatch"
    )
    missing_challenge_root_report = missing_challenge_root_attempt["artifact"]
    assert missing_challenge_root_report[Keyword("closure/blockers")] == sorted([
        Keyword("closure-register-cutoff-root-mismatch"),
        Keyword("closure-register-event-root-mismatch"),
        Keyword("closure-register-invalid-event-fields"),
        Keyword("closure-register-missing-challenge-root"),
    ], key=lambda value: value.name)
    assert missing_challenge_root_report[Keyword("report/root")] == (
        "sha256:8a44054c83f066b84e188834adf3b8efa7f49381abe15df7d41d1bf537fb2f80"
    )
    assert independently_verify_closed_report(
        missing_challenge_root_report, missing_challenge_root_inputs
    )["valid"] is True

    substituted_manifest_root_inputs = dict(unresolved_inputs)
    substituted_manifest_root_inputs["trusted-disposition-manifest-root"] = root(
        "substituted-full-closure-manifest-root"
    )
    manifest_attempt = independently_verify_closed_report(
        unresolved_report, substituted_manifest_root_inputs
    )
    assert manifest_attempt["error"] == "independent-disposition-replay-failed"

    substituted_method_verifier_inputs = dict(unresolved_inputs)
    substituted_method_verifier_inputs["trusted-method-verifier-root"] = root(
        "substituted-full-closure-method-verifier"
    )
    method_attempt = independently_verify_closed_report(
        unresolved_report, substituted_method_verifier_inputs
    )
    assert method_attempt["valid"] is False
    assert method_attempt["error"] == "closure-report-reconstruction-mismatch"
    substituted_method_report = method_attempt["artifact"]
    assert substituted_method_report[Keyword("closure/status")] == Keyword("blocked")
    assert substituted_method_report[Keyword("closure/method-verification-errors")] == [{
        Keyword("method-verification-invalid"): unresolved_method[Keyword("method/root")],
        Keyword("errors"): [Keyword("evidence-or-verifier-binding-invalid")],
    }]
    assert substituted_method_report[Keyword("closure/blockers")] == [
        Keyword("method-provenance-and-independent-verification-not-qualified"),
        Keyword("verified-remediation-or-authorized-exception-required"),
    ]
    assert substituted_method_report[Keyword("closure/root")] is None
    assert independently_verify_closed_report(
        substituted_method_report, substituted_method_verifier_inputs
    )["valid"] is True

    malformed_method_inputs = dict(unresolved_inputs)
    malformed_method_inputs["method-verification-inputs"] = [{
        "artifact": {}, "evidence": {},
    }]
    malformed_method_attempt = independently_verify_closed_report(
        unresolved_report, malformed_method_inputs
    )
    assert malformed_method_attempt["valid"] is False
    assert malformed_method_attempt["error"] == "closure-report-reconstruction-mismatch"
    malformed_method_report = malformed_method_attempt["artifact"]
    assert malformed_method_report[Keyword("closure/status")] == Keyword("blocked")
    assert malformed_method_report[Keyword("closure/method-verification-errors")] == [{
        Keyword("method-verification-invalid"): None,
        Keyword("errors"): [Keyword(error) for error in (
            "invalid-fields", "unsupported-schema", "invalid-root",
            "invalid-verification-class", "invalid-status", "invalid-limitations",
            "root-mismatch", "method-case-policy-binding-mismatch",
        )],
    }]
    assert malformed_method_report[Keyword("closure/blockers")] == [
        Keyword("method-provenance-and-independent-verification-not-qualified"),
        Keyword("verified-remediation-or-authorized-exception-required"),
    ]
    assert malformed_method_report[Keyword("closure/root")] is None
    assert malformed_method_report[Keyword("report/root")] == (
        "sha256:a8f8012635b0cea40b7fc8c95ac990c04ec4577ae08d9f1dcb14ae0be1c5641b"
    )
    assert independently_verify_closed_report(
        malformed_method_report, malformed_method_inputs
    )["valid"] is True

    mismatched_method_inputs = dict(unresolved_inputs)
    mismatched_method_inputs["method-verifier-registry"] = {
        verifier_root: {**method_verifier,
                        "verify": lambda _: {Keyword("outcome"): Keyword("failed")}}
    }
    mismatched_method_attempt = independently_verify_closed_report(
        unresolved_report, mismatched_method_inputs
    )
    assert mismatched_method_attempt["valid"] is False
    assert mismatched_method_attempt["error"] == "closure-report-reconstruction-mismatch"
    mismatched_method_report = mismatched_method_attempt["artifact"]
    assert mismatched_method_report[Keyword("closure/status")] == Keyword("blocked")
    assert mismatched_method_report[Keyword("closure/method-verification-errors")] == [{
        Keyword("method-verification-invalid"): unresolved_method[Keyword("method/root")],
        Keyword("errors"): [Keyword("observed-result-root-mismatch"),
                             Keyword("persisted-status-mismatch")],
    }]
    assert mismatched_method_report[Keyword("closure/blockers")] == [
        Keyword("method-provenance-and-independent-verification-not-qualified"),
        Keyword("verified-remediation-or-authorized-exception-required"),
    ]
    assert mismatched_method_report[Keyword("closure/root")] is None
    assert mismatched_method_report[Keyword("report/root")] == (
        "sha256:700d4baf423a86f4d8e1ab945e96741627cfe5690c09ceb7ce4c86c9db43e107"
    )
    assert independently_verify_closed_report(
        mismatched_method_report, mismatched_method_inputs
    )["valid"] is True

    tampered_ratification_inputs = dict(unresolved_inputs)
    altered_ratification_inputs = dict(unresolved_inputs["ratification-inputs"])
    altered_contribution = dict(altered_ratification_inputs["contributions"][0])
    altered_decision = dict(altered_contribution[Keyword("contribution/decision")])
    altered_signature = dict(altered_decision[Keyword("signature")])
    altered_signature[Keyword("value")] = "0" * 128
    altered_decision[Keyword("signature")] = altered_signature
    altered_contribution[Keyword("contribution/decision")] = altered_decision
    altered_ratification_inputs["contributions"] = [altered_contribution]
    tampered_ratification_inputs["ratification-inputs"] = altered_ratification_inputs
    ratification_attempt = independently_verify_closed_report(
        unresolved_report, tampered_ratification_inputs
    )
    assert ratification_attempt["error"] == "independent-ratification-replay-failed"

    blocked = dict(report)
    blocked[Keyword("closure/status")] = Keyword("blocked")
    blocked[Keyword("closure/root")] = None
    blocked[Keyword("closure/blockers")] = [Keyword("external-blocker")]
    blocked.pop(Keyword("report/root"))
    blocked[Keyword("report/root")] = domain_hash(
        "PRF_RESEARCH_RESOLUTION_CLOSURE_REPORT_V1", blocked
    )
    assert independently_verify_closed_report(blocked, inputs)["error"] == (
        "closure-report-reconstruction-mismatch"
    )


def test_independent_signed_intake_prefix_replay():
    key_dir = Path("framework/test/fixtures/signing-keys/research-policy-approvers")
    public_content = (key_dir / "member-a.pub").read_text()
    private_lines = (key_dir / "member-a.key").read_text().splitlines()
    private_der = base64.b64decode(
        "".join(line for line in private_lines if not line.startswith("-----"))
    )
    signer = SigningKey(private_der[-32:])
    target = root("independent-intake-target")
    genesis = root("independent-intake-genesis")
    challenge = root("independent-intake-challenge")
    event_body = {
        Keyword("schema/version"): "prf/research-challenge-intake-event.v1",
        Keyword("event/source-id"): "independent-register",
        Keyword("event/sequence"): 1,
        Keyword("event/previous-root"): genesis,
        Keyword("event/target-root"): target,
        Keyword("event/classification"): Keyword("included"),
        Keyword("event/challenge-root"): challenge,
        Keyword("event/supersedes-challenge-root"): None,
        Keyword("event/alias-root"): None,
        Keyword("event/reason-code"): None,
        Keyword("event/key-id"): "researcher-key-a",
    }
    event_root = domain_hash("PRF_RESEARCH_CHALLENGE_INTAKE_EVENT_V1", event_body)
    assert event_root == (
        "sha256:65098c3598866b36e9c47424288fd720645996fa780b9f4c4ec78d76f57196dd"
    )
    signature = signer.sign(event_root[7:].encode("ascii")).signature.hex()
    assert signature == (
        "0cf469d2b6ddabd4595b58d62ae70d5ee369bf45f1a036b4fd52ba8b47539ba"
        "66ceabe4cae9252f5dcb483d964c86e1422f30b53c3756b83725e5d4b34bf0701"
    )
    event = {**event_body, Keyword("event/root"): event_root,
             Keyword("event/signature"): signature}
    cutoff = domain_hash(
        "PRF_RESEARCH_CHALLENGE_INTAKE_LINK_V1",
        {Keyword("source/id"): "independent-register",
         Keyword("source/sequence"): 1, Keyword("source/previous-root"): genesis,
         Keyword("source/event-root"): event_root},
    )
    policy_body = {
        Keyword("schema/version"): "prf/research-resolution-policy.v1",
        Keyword("policy/target-root"): target,
        Keyword("policy/method-root"): root("independent-method"),
        Keyword("policy/intake-sources"): [{
            Keyword("source/id"): "independent-register",
            Keyword("source/genesis-root"): genesis,
            Keyword("source/cutoff-sequence"): 1,
            Keyword("source/cutoff-root"): cutoff,
            Keyword("source/scope-rule"): Keyword("exact-target-root"),
            Keyword("source/keys"): [{
                Keyword("key/id"): "researcher-key-a",
                Keyword("key/principal-root"): root("researcher-principal-a"),
                Keyword("key/public-key-content"): public_content,
                Keyword("key/valid-from-sequence"): 0,
                Keyword("key/revoked-from-sequence"): None,
            }],
        }],
        Keyword("policy/disposition-authority-root"): root("disposition-authority"),
        Keyword("policy/exception-authority-root"): root("exception-authority"),
        Keyword("policy/ratification-policy-root"): root("ratification-policy"),
    }
    policy_root = domain_hash("PRF_RESEARCH_RESOLUTION_POLICY_V1", policy_body)
    assert cutoff == (
        "sha256:82ac791fe8c406db48306f2ffb908b9bb05aeab7eb25634480733df356dfdb88"
    )
    assert policy_root == (
        "sha256:51eec5ef64ae005ae1dca2ac35357ac8f5139c919b0b9dd30fe35668652e06af"
    )
    policy = {**policy_body, Keyword("policy/root"): policy_root}
    verified = independently_verify_source_prefix(policy, policy_root, [event])
    assert verified == {
        "valid": True, "head": cutoff, "challenge-roots": [challenge],
        "rejected-challenge-roots": [], "quarantined-challenge-roots": [],
        "duplicate-challenge-roots": [], "supersession-links": [],
    }
    tampered_event = {**event, Keyword("event/challenge-root"): root("substituted-challenge")}
    assert independently_verify_source_prefix(policy, policy_root, [tampered_event])["valid"] is False
    bad_signature = {**event, Keyword("event/signature"): "0" * 128}
    assert independently_verify_source_prefix(policy, policy_root, [bad_signature])["valid"] is False
    assert independently_verify_source_prefix(policy, policy_root, [])["error"] == "cutoff-count-mismatch"
    altered_policy = {**policy, Keyword("policy/method-root"): root("substituted-method")}
    assert independently_verify_source_prefix(altered_policy, policy_root, [event])["valid"] is False

    # Supplying two signed records for the same sequence is a conflicting
    # branch, not a two-event prefix. It must fail before a completeness root.
    competing_body = {
        **event_body,
        Keyword("event/challenge-root"): root("independent-intake-competing-branch"),
    }
    competing_root = domain_hash(
        "PRF_RESEARCH_CHALLENGE_INTAKE_EVENT_V1", competing_body
    )
    competing_event = {
        **competing_body,
        Keyword("event/root"): competing_root,
        Keyword("event/signature"): signer.sign(
            competing_root[7:].encode("ascii")
        ).signature.hex(),
    }
    branch_policy_body = dict(policy_body)
    branch_source = dict(policy_body[Keyword("policy/intake-sources")][0])
    branch_source[Keyword("source/cutoff-sequence")] = 2
    branch_source[Keyword("source/cutoff-root")] = root(
        "independent-intake-competing-branch-cutoff"
    )
    branch_policy_body[Keyword("policy/intake-sources")] = [branch_source]
    branch_policy_root = domain_hash(
        "PRF_RESEARCH_RESOLUTION_POLICY_V1", branch_policy_body
    )
    branch_result = independently_verify_source_prefix(
        {**branch_policy_body, Keyword("policy/root"): branch_policy_root},
        branch_policy_root, [event, competing_event],
    )
    assert branch_result == {
        "valid": False, "error": "event-lineage-or-scope-mismatch",
        "source/id": "independent-register",
        "producer-errors": ["sequence-gap-or-reordering", "predecessor-mismatch",
                            "cutoff-root-mismatch"],
    }


    classified_events = [event]
    current_head = cutoff
    for sequence, classification, other_challenge, alias, reason in (
        (2, Keyword("excluded"), root("independent-rejected"), None, Keyword("intake/rejected")),
        (3, Keyword("quarantined"), root("independent-quarantined"), None, Keyword("intake/quarantined")),
        (4, Keyword("duplicate"), challenge, challenge, Keyword("intake/duplicate")),
    ):
        body = {
            Keyword("schema/version"): "prf/research-challenge-intake-event.v1",
            Keyword("event/source-id"): "independent-register",
            Keyword("event/sequence"): sequence,
            Keyword("event/previous-root"): current_head,
            Keyword("event/target-root"): target,
            Keyword("event/classification"): classification,
            Keyword("event/challenge-root"): other_challenge,
            Keyword("event/supersedes-challenge-root"): None,
            Keyword("event/alias-root"): alias,
            Keyword("event/reason-code"): reason,
            Keyword("event/key-id"): "researcher-key-a",
        }
        body_root = domain_hash("PRF_RESEARCH_CHALLENGE_INTAKE_EVENT_V1", body)
        classified = {**body, Keyword("event/root"): body_root,
                      Keyword("event/signature"):
                          signer.sign(body_root[7:].encode("ascii")).signature.hex()}
        classified_events.append(classified)
        current_head = domain_hash(
            "PRF_RESEARCH_CHALLENGE_INTAKE_LINK_V1",
            {Keyword("source/id"): "independent-register",
             Keyword("source/sequence"): sequence,
             Keyword("source/previous-root"): current_head,
             Keyword("source/event-root"): body_root},
        )
    classified_policy_body = {
        **policy_body,
        Keyword("policy/intake-sources"): [{
            **policy_body[Keyword("policy/intake-sources")][0],
            Keyword("source/cutoff-sequence"): 4,
            Keyword("source/cutoff-root"): current_head,
        }],
    }
    classified_policy_root = domain_hash(
        "PRF_RESEARCH_RESOLUTION_POLICY_V1", classified_policy_body
    )
    classified_result = independently_verify_source_prefix(
        {**classified_policy_body, Keyword("policy/root"): classified_policy_root},
        classified_policy_root, classified_events,
    )
    assert classified_result == {
        "valid": True, "head": current_head,
        "challenge-roots": [challenge],
        "rejected-challenge-roots": [root("independent-rejected")],
        "quarantined-challenge-roots": [root("independent-quarantined")],
        "duplicate-challenge-roots": [challenge], "supersession-links": [],
    }
    classified_universe_body = dict(policy_body)
    classified_source = dict(policy_body[Keyword("policy/intake-sources")][0])
    classified_source[Keyword("source/cutoff-sequence")] = 4
    classified_source[Keyword("source/cutoff-root")] = current_head
    classified_universe_body[Keyword("policy/intake-sources")] = [classified_source]
    classified_universe_root = domain_hash(
        "PRF_RESEARCH_RESOLUTION_POLICY_V1", classified_universe_body
    )
    classified_universe = independently_verify_source_universe(
        {**classified_universe_body, Keyword("policy/root"): classified_universe_root},
        classified_universe_root,
        {"independent-register": classified_events},
    )
    assert classified_universe["valid"] is True, classified_universe
    classified_completeness = classified_universe["artifact"]
    assert classified_completeness[Keyword("completeness/root")] == (
        "sha256:68c4c7211031ad670cbdc7dfe40a08a21b0dcb0eecf33e24173ebf35a1e7100a"
    )
    assert classified_completeness[Keyword("completeness/challenge-roots")] == [challenge]
    assert classified_completeness[Keyword("completeness/rejected-challenge-roots")] == [
        root("independent-rejected")
    ]
    assert classified_completeness[Keyword("completeness/quarantined-challenge-roots")] == [
        root("independent-quarantined")
    ]
    assert classified_completeness[Keyword("completeness/duplicate-challenge-roots")] == [
        challenge
    ]
    assert classified_completeness[Keyword("completeness/included-event-roots")] == [
        event_root
    ]
    assert classified_completeness[Keyword("completeness/excluded")] == [{
        Keyword("event/root"): classified_events[1][Keyword("event/root")],
        Keyword("event/challenge-root"): root("independent-rejected"),
        Keyword("event/reason-code"): Keyword("intake/rejected"),
    }]
    assert classified_completeness[Keyword("completeness/quarantined")] == [{
        Keyword("event/root"): classified_events[2][Keyword("event/root")],
        Keyword("event/challenge-root"): root("independent-quarantined"),
        Keyword("event/reason-code"): Keyword("intake/quarantined"),
    }]
    assert classified_completeness[Keyword("completeness/duplicates")] == [{
        Keyword("event/root"): classified_events[3][Keyword("event/root")],
        Keyword("event/alias-root"): challenge,
    }]

    successor = root("independent-successor")
    successor_body = {
        Keyword("schema/version"): "prf/research-challenge-intake-event.v1",
        Keyword("event/source-id"): "independent-register",
        Keyword("event/sequence"): 2,
        Keyword("event/previous-root"): cutoff,
        Keyword("event/target-root"): target,
        Keyword("event/classification"): Keyword("included"),
        Keyword("event/challenge-root"): successor,
        Keyword("event/supersedes-challenge-root"): challenge,
        Keyword("event/alias-root"): None,
        Keyword("event/reason-code"): None,
        Keyword("event/key-id"): "researcher-key-a",
    }
    successor_event_root = domain_hash(
        "PRF_RESEARCH_CHALLENGE_INTAKE_EVENT_V1", successor_body
    )
    successor_event = {
        **successor_body,
        Keyword("event/root"): successor_event_root,
        Keyword("event/signature"):
            signer.sign(successor_event_root[7:].encode("ascii")).signature.hex(),
    }
    successor_cutoff = domain_hash(
        "PRF_RESEARCH_CHALLENGE_INTAKE_LINK_V1",
        {Keyword("source/id"): "independent-register", Keyword("source/sequence"): 2,
         Keyword("source/previous-root"): cutoff,
         Keyword("source/event-root"): successor_event_root},
    )
    successor_policy_body = {
        **policy_body,
        Keyword("policy/intake-sources"): [{
            **policy_body[Keyword("policy/intake-sources")][0],
            Keyword("source/cutoff-sequence"): 2,
            Keyword("source/cutoff-root"): successor_cutoff,
        }],
    }
    successor_policy_root = domain_hash(
        "PRF_RESEARCH_RESOLUTION_POLICY_V1", successor_policy_body
    )
    successor_result = independently_verify_source_prefix(
        {**successor_policy_body, Keyword("policy/root"): successor_policy_root},
        successor_policy_root, [event, successor_event],
    )
    assert successor_result["valid"] is True
    assert successor_result["challenge-roots"] == sorted([challenge, successor])
    assert successor_result["supersession-links"] == [{
        Keyword("challenge/root"): successor,
        Keyword("supersedes/challenge-root"): challenge,
        Keyword("event/root"): successor_event_root,
    }]

    rejected_predecessor = {**classified_events[1]}
    rejected_predecessor[Keyword("event/sequence")] = 1
    rejected_predecessor[Keyword("event/previous-root")] = genesis
    rejected_predecessor[Keyword("event/challenge-root")] = challenge
    rejected_predecessor_body = {
        key: value for key, value in rejected_predecessor.items()
        if key not in {Keyword("event/root"), Keyword("event/signature")}
    }
    rejected_predecessor_root = domain_hash(
        "PRF_RESEARCH_CHALLENGE_INTAKE_EVENT_V1", rejected_predecessor_body
    )
    rejected_predecessor[Keyword("event/root")] = rejected_predecessor_root
    rejected_predecessor[Keyword("event/signature")] = signer.sign(
        rejected_predecessor_root[7:].encode("ascii")
    ).signature.hex()
    nonincluded_link = domain_hash(
        "PRF_RESEARCH_CHALLENGE_INTAKE_LINK_V1",
        {Keyword("source/id"): "independent-register", Keyword("source/sequence"): 1,
         Keyword("source/previous-root"): genesis,
         Keyword("source/event-root"): rejected_predecessor_root},
    )
    successor_after_nonincluded_body = {
        **successor_body,
        Keyword("event/sequence"): 2,
        Keyword("event/previous-root"): nonincluded_link,
        Keyword("event/supersedes-challenge-root"): challenge,
    }
    successor_after_nonincluded_root = domain_hash(
        "PRF_RESEARCH_CHALLENGE_INTAKE_EVENT_V1", successor_after_nonincluded_body
    )
    successor_after_nonincluded = {
        **successor_after_nonincluded_body,
        Keyword("event/root"): successor_after_nonincluded_root,
        Keyword("event/signature"):
            signer.sign(successor_after_nonincluded_root[7:].encode("ascii")).signature.hex(),
    }
    nonincluded_cutoff = domain_hash(
        "PRF_RESEARCH_CHALLENGE_INTAKE_LINK_V1",
        {Keyword("source/id"): "independent-register", Keyword("source/sequence"): 2,
         Keyword("source/previous-root"): nonincluded_link,
         Keyword("source/event-root"): successor_after_nonincluded_root},
    )
    nonincluded_policy_body = {
        **policy_body,
        Keyword("policy/intake-sources"): [{
            **policy_body[Keyword("policy/intake-sources")][0],
            Keyword("source/cutoff-sequence"): 2,
            Keyword("source/cutoff-root"): nonincluded_cutoff,
        }],
    }
    nonincluded_policy_root = domain_hash(
        "PRF_RESEARCH_RESOLUTION_POLICY_V1", nonincluded_policy_body
    )
    nonincluded_result = independently_verify_source_prefix(
        {**nonincluded_policy_body, Keyword("policy/root"): nonincluded_policy_root},
        nonincluded_policy_root, [rejected_predecessor, successor_after_nonincluded],
    )
    assert nonincluded_result["valid"] is True
    nonincluded_universe = independently_verify_source_universe(
        {**nonincluded_policy_body, Keyword("policy/root"): nonincluded_policy_root},
        nonincluded_policy_root,
        {"independent-register": [rejected_predecessor, successor_after_nonincluded]},
    )
    assert nonincluded_universe == {
        "valid": False, "error": "supersession-predecessor-not-included",
        "producer-errors": ["supersession-predecessor-not-included"],
    }

def test_independent_multi_source_universe_reconstructs_completeness_root():
    key_dir = Path("framework/test/fixtures/signing-keys/research-policy-approvers")
    public_content = (key_dir / "member-a.pub").read_text()
    private_der = base64.b64decode("".join(
        line for line in (key_dir / "member-a.key").read_text().splitlines()
        if not line.startswith("-----")
    ))
    signer = SigningKey(private_der[-32:])
    target = root("multi-source-target")
    source_ids = ["register-a", "register-b"]
    challenges = [root("multi-source-included"), root("multi-source-rejected")]
    histories, sources = {}, []
    expected_classes = [Keyword("included"), Keyword("excluded")]
    for source_id, challenge, classification in zip(
            source_ids, challenges, expected_classes):
        genesis = root(f"multi-source-genesis-{source_id}")
        event_body = {
            Keyword("schema/version"): "prf/research-challenge-intake-event.v1",
            Keyword("event/source-id"): source_id,
            Keyword("event/sequence"): 1,
            Keyword("event/previous-root"): genesis,
            Keyword("event/target-root"): target,
            Keyword("event/classification"): classification,
            Keyword("event/challenge-root"): challenge,
            Keyword("event/supersedes-challenge-root"): None,
            Keyword("event/alias-root"): None,
            Keyword("event/reason-code"):
                None if classification == Keyword("included") else Keyword("review/out-of-scope"),
            Keyword("event/key-id"): f"key-{source_id}",
        }
        event_root = domain_hash("PRF_RESEARCH_CHALLENGE_INTAKE_EVENT_V1", event_body)
        event = {
            **event_body,
            Keyword("event/root"): event_root,
            Keyword("event/signature"):
                signer.sign(event_root[7:].encode("ascii")).signature.hex(),
        }
        cutoff = domain_hash("PRF_RESEARCH_CHALLENGE_INTAKE_LINK_V1", {
            Keyword("source/id"): source_id,
            Keyword("source/sequence"): 1,
            Keyword("source/previous-root"): genesis,
            Keyword("source/event-root"): event_root,
        })
        sources.append({
            Keyword("source/id"): source_id,
            Keyword("source/genesis-root"): genesis,
            Keyword("source/cutoff-sequence"): 1,
            Keyword("source/cutoff-root"): cutoff,
            Keyword("source/scope-rule"): Keyword("exact-target-root"),
            Keyword("source/keys"): [{
                Keyword("key/id"): f"key-{source_id}",
                Keyword("key/principal-root"): root(f"principal-{source_id}"),
                Keyword("key/public-key-content"): public_content,
                Keyword("key/valid-from-sequence"): 1,
                Keyword("key/revoked-from-sequence"): None,
            }],
        })
        histories[source_id] = [event]
    body = {
        Keyword("schema/version"): "prf/research-resolution-policy.v1",
        Keyword("policy/target-root"): target,
        Keyword("policy/method-root"): root("multi-source-method"),
        Keyword("policy/intake-sources"): sources,
        Keyword("policy/disposition-authority-root"): root("multi-source-disposition-authority"),
        Keyword("policy/exception-authority-root"): root("multi-source-exception-authority"),
        Keyword("policy/ratification-policy-root"): root("multi-source-ratification-policy"),
    }
    policy_root = domain_hash("PRF_RESEARCH_RESOLUTION_POLICY_V1", body)
    policy = {**body, Keyword("policy/root"): policy_root}
    result = independently_verify_source_universe(policy, policy_root, histories)
    assert result["valid"] is True, result
    completeness = result["artifact"]
    assert completeness[Keyword("completeness/challenge-roots")] == [challenges[0]]
    assert completeness[Keyword("completeness/rejected-challenge-roots")] == [challenges[1]]
    validate_schema_payload("prf-research-resolution-policy.v1.json", policy)
    validate_schema_payload("prf-research-challenge-completeness.v1.json", completeness)
    assert completeness[Keyword("completeness/root")] == (
        "sha256:46db7feb1803e1014403a7bebd79c3c4ece591d4c86ef4eaea2bf3de398e696d"
    )

    multi_failure = independently_verify_source_universe(
        policy, policy_root, {"register-a": None, "register-b": None}
    )
    assert multi_failure["valid"] is False
    assert multi_failure["source-errors"] == [
        {"source/id": "register-a", "producer-errors": [
            "cutoff-count-mismatch", "missing-required-source-history",
        ]},
        {"source/id": "register-b", "producer-errors": [
            "cutoff-count-mismatch", "missing-required-source-history",
        ]},
    ]
    assert multi_failure["producer-errors"] == [
        "cutoff-count-mismatch", "missing-required-source-history",
    ]

    missing_source = independently_verify_source_universe(
        policy, policy_root, {"register-a": histories["register-a"]}
    )
    assert missing_source["error"] == "source-history-universe-mismatch"
    extra_source = independently_verify_source_universe(
        policy, policy_root, {**histories, "undeclared-register": []}
    )
    assert extra_source["error"] == "source-history-universe-mismatch"

    reversed_policy_body = dict(body)
    reversed_policy_body[Keyword("policy/intake-sources")] = list(reversed(sources))
    reversed_policy_root = domain_hash(
        "PRF_RESEARCH_RESOLUTION_POLICY_V1", reversed_policy_body
    )
    assert independently_verify_source_universe(
        {**reversed_policy_body, Keyword("policy/root"): reversed_policy_root},
        reversed_policy_root, histories,
    )["error"] == "noncanonical-source-order"

    invalid_empty_cutoff_body = dict(body)
    invalid_empty_cutoff_body[Keyword("policy/intake-sources")] = [{
        **sources[0], Keyword("source/cutoff-sequence"): 0,
    }, sources[1]]
    invalid_empty_cutoff_root = domain_hash(
        "PRF_RESEARCH_RESOLUTION_POLICY_V1", invalid_empty_cutoff_body
    )
    assert independently_verify_source_universe(
        {**invalid_empty_cutoff_body, Keyword("policy/root"): invalid_empty_cutoff_root},
        invalid_empty_cutoff_root, histories,
    )["error"] == "invalid-source-policy"

    cross_source_duplicate_body = {
        key: value for key, value in histories["register-b"][0].items()
        if key not in {Keyword("event/root"), Keyword("event/signature")}
    }
    cross_source_duplicate_body[Keyword("event/classification")] = Keyword("duplicate")
    cross_source_duplicate_body[Keyword("event/alias-root")] = challenges[0]
    cross_source_duplicate_body[Keyword("event/reason-code")] = None
    cross_source_duplicate_root = domain_hash(
        "PRF_RESEARCH_CHALLENGE_INTAKE_EVENT_V1", cross_source_duplicate_body
    )
    cross_source_duplicate = {
        **cross_source_duplicate_body,
        Keyword("event/root"): cross_source_duplicate_root,
        Keyword("event/signature"): signer.sign(
            cross_source_duplicate_root[7:].encode("ascii")
        ).signature.hex(),
    }
    cross_source_duplicate_cutoff = domain_hash(
        "PRF_RESEARCH_CHALLENGE_INTAKE_LINK_V1", {
            Keyword("source/id"): "register-b",
            Keyword("source/sequence"): 1,
            Keyword("source/previous-root"): sources[1][Keyword("source/genesis-root")],
            Keyword("source/event-root"): cross_source_duplicate_root,
        }
    )
    cross_source_policy_body = dict(body)
    cross_source_policy_body[Keyword("policy/intake-sources")] = [
        sources[0],
        {**sources[1], Keyword("source/cutoff-root"): cross_source_duplicate_cutoff},
    ]
    cross_source_policy_root = domain_hash(
        "PRF_RESEARCH_RESOLUTION_POLICY_V1", cross_source_policy_body
    )
    cross_source_result = independently_verify_source_universe(
        {**cross_source_policy_body, Keyword("policy/root"): cross_source_policy_root},
        cross_source_policy_root,
        {"register-a": histories["register-a"],
         "register-b": [cross_source_duplicate]},
    )
    assert cross_source_result["valid"] is True, cross_source_result
    assert cross_source_result["artifact"][
        Keyword("completeness/duplicate-challenge-roots")
    ] == [challenges[1]]
    assert cross_source_result["artifact"][Keyword("completeness/root")] == (
        "sha256:33e5f53e9008a67857b48abcd96eaa216b4eacff851567230fc74af4785bcea7"
    )

    duplicate_body = {
        key: value for key, value in histories["register-b"][0].items()
        if key not in {Keyword("event/root"), Keyword("event/signature")}
    }
    duplicate_body[Keyword("event/classification")] = Keyword("included")
    duplicate_body[Keyword("event/challenge-root")] = challenges[0]
    duplicate_body[Keyword("event/reason-code")] = None
    duplicate_root = domain_hash("PRF_RESEARCH_CHALLENGE_INTAKE_EVENT_V1", duplicate_body)
    duplicate_event = {
        **duplicate_body,
        Keyword("event/root"): duplicate_root,
        Keyword("event/signature"):
            signer.sign(duplicate_root[7:].encode("ascii")).signature.hex(),
    }
    duplicate_cutoff = domain_hash("PRF_RESEARCH_CHALLENGE_INTAKE_LINK_V1", {
        Keyword("source/id"): "register-b",
        Keyword("source/sequence"): 1,
        Keyword("source/previous-root"): sources[1][Keyword("source/genesis-root")],
        Keyword("source/event-root"): duplicate_root,
    })
    duplicate_policy_body = dict(body)
    duplicate_policy_body[Keyword("policy/intake-sources")] = [
        sources[0],
        {**sources[1], Keyword("source/cutoff-root"): duplicate_cutoff},
    ]
    duplicate_policy_root = domain_hash(
        "PRF_RESEARCH_RESOLUTION_POLICY_V1", duplicate_policy_body
    )
    duplicate_universe = independently_verify_source_universe(
        {**duplicate_policy_body, Keyword("policy/root"): duplicate_policy_root},
        duplicate_policy_root,
        {"register-a": histories["register-a"], "register-b": [duplicate_event]},
    )
    assert duplicate_universe["error"] == "duplicate-included-challenge"
    assert duplicate_universe["producer-errors"] == ["duplicate-included-challenge"]

    source_a_events = list(histories["register-a"])
    fork_head = sources[0][Keyword("source/cutoff-root")]
    for sequence, successor in (
        (2, root("multi-source-fork-successor-a")),
        (3, root("multi-source-fork-successor-b")),
    ):
        fork_body = {
            Keyword("schema/version"): "prf/research-challenge-intake-event.v1",
            Keyword("event/source-id"): "register-a",
            Keyword("event/sequence"): sequence,
            Keyword("event/previous-root"): fork_head,
            Keyword("event/target-root"): target,
            Keyword("event/classification"): Keyword("included"),
            Keyword("event/challenge-root"): successor,
            Keyword("event/supersedes-challenge-root"): challenges[0],
            Keyword("event/alias-root"): None,
            Keyword("event/reason-code"): None,
            Keyword("event/key-id"): "key-register-a",
        }
        fork_event_root = domain_hash("PRF_RESEARCH_CHALLENGE_INTAKE_EVENT_V1", fork_body)
        fork_event = {
            **fork_body,
            Keyword("event/root"): fork_event_root,
            Keyword("event/signature"): signer.sign(
                fork_event_root[7:].encode("ascii")
            ).signature.hex(),
        }
        source_a_events.append(fork_event)
        fork_head = domain_hash("PRF_RESEARCH_CHALLENGE_INTAKE_LINK_V1", {
            Keyword("source/id"): "register-a",
            Keyword("source/sequence"): sequence,
            Keyword("source/previous-root"): fork_body[Keyword("event/previous-root")],
            Keyword("source/event-root"): fork_event_root,
        })
    fork_policy_body = dict(body)
    fork_policy_body[Keyword("policy/intake-sources")] = [
        {**sources[0], Keyword("source/cutoff-sequence"): 3,
         Keyword("source/cutoff-root"): fork_head},
        sources[1],
    ]
    fork_policy_root = domain_hash("PRF_RESEARCH_RESOLUTION_POLICY_V1", fork_policy_body)
    fork_universe = independently_verify_source_universe(
        {**fork_policy_body, Keyword("policy/root"): fork_policy_root},
        fork_policy_root,
        {"register-a": source_a_events, "register-b": histories["register-b"]},
    )
    assert fork_universe["error"] == "supersession-fork"
    assert fork_universe["producer-errors"] == ["supersession-fork"]


def test_resolution_acceptance_context_schema_has_blocked_and_satisfied_forms():
    schema_path = Path(
        "framework/schemas/prf-research-resolution-acceptance-context.v1.json"
    )
    schema = json.loads(schema_path.read_text())
    blocked = {
        "schema/version": "prf/research-resolution-acceptance-context.v1",
        "profile/status": "blocked",
        "profile/closure-report-root": None,
        "profile/closure-root": None,
        "profile/manifest-root": None,
        "profile/manifest-verifier-root": None,
        "profile/acceptance-policy-root": None,
        "profile/independence-policy-root": None,
        "profile/assessment-root": None,
        "profile/assessment-verifier-root": None,
        "profile/operational-authority?": False,
        "profile/errors": ["historical-closure-not-verified"],
        "profile/root": None,
    }
    Draft202012Validator(schema).validate(blocked)
    with pytest.raises(ValidationError):
        Draft202012Validator(schema).validate({**blocked, "profile/errors": []})
    satisfied = {
        **blocked,
        "profile/status": "satisfied",
        "profile/closure-report-root": root("closure-report"),
        "profile/closure-root": root("closure"),
        "profile/manifest-root": root("manifest"),
        "profile/manifest-verifier-root": root("manifest-verifier"),
        "profile/acceptance-policy-root": root("acceptance-policy"),
        "profile/independence-policy-root": root("independence-policy"),
        "profile/assessment-root": root("assessment"),
        "profile/assessment-verifier-root": root("assessment-verifier"),
        "profile/errors": [],
        "profile/root": root("profile"),
    }
    Draft202012Validator(schema).validate(satisfied)
    with pytest.raises(ValidationError):
        Draft202012Validator(schema).validate(
            {**satisfied, "profile/operational-authority?": True}
        )

