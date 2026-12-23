"""Five synthetic PRF V1 decision examples. Run with Python 3.9+.
Fixture JSON identities and in-memory receipts have no production authority.
"""
import hashlib
import json
from concurrent.futures import ThreadPoolExecutor
from threading import Lock


def check(condition):
    if not condition:
        raise AssertionError("unexpected example result")


def register(store, value, declared=None):
    body = json.dumps(value, sort_keys=True, separators=(",", ":")).encode()
    root = hashlib.sha256(b"fixture-v1\0" + body).hexdigest()
    if declared is not None and root != declared:
        raise ValueError("root mismatch")
    check(store.setdefault(root, body) == body)
    return root


class Fund:
    """One synthetic programme with prefunded one-off slots."""
    def __init__(self, slots):
        self.slots = slots
        self.receipts = {}
        self.lock = Lock()

    def recognise(self, slot, researcher, contribution, qualified):
        key = ("example", 1, slot, 0)
        with self.lock:
            if not qualified or slot not in self.slots:
                return None
            receipt = (key, researcher, contribution, self.slots[slot])
            existing = self.receipts.setdefault(key, receipt)
            return existing if existing == receipt else None


def missing_piece():
    provider = {}
    dep = register(provider, [50, 30, 20])
    result = register(provider, {"input": dep, "output": [35, 21, 14]})
    reader = {}

    def coverage():
        for root in (result, dep):
            if root not in reader:
                return 5
            register({}, json.loads(reader[root]), root)
        record = json.loads(reader[result])
        expected = [x * 70 // 100 for x in json.loads(reader[dep])]
        return 5 + int(record == {"input": dep, "output": expected})

    fund = Fund({"reproduce": 50})
    reader[result] = provider[result]
    before = coverage()
    check(before == 5 and fund.recognise("reproduce", "Bob", result, False) is None)
    reader[dep] = provider[dep]
    after = coverage()
    check(after == 6)
    with ThreadPoolExecutor(2) as pool:
        receipts = list(pool.map(lambda name: fund.recognise(
            "reproduce", name, result, before < after == 6), ["Bob", "Dana"]))
    winners = [r for r in receipts if r]
    check(len(winners) == len(fund.receipts) == 1)
    check(fund.recognise("reproduce", winners[0][1], result, True) == winners[0])
    print("01 PASS  5/6 -> 6/6, one 50-credit obligation after race and retry")


def allocate(weights):
    total = sum(weights)
    shares = [63*w // total for w in weights]
    order = sorted(range(len(weights)), key=lambda i: (-(63*weights[i] % total), i))
    for i in order[:63-sum(shares)]:
        shares[i] += 1
    return shares


def counterexample():
    fund = Fund({"test-splitting": 10})
    base = allocate([50, 30, 20])
    split = [25, 25, 30, 20]
    raw = allocate(split)
    merged = [sum(raw[:2]), *raw[2:]]
    protected = allocate([sum(split[:2]), *split[2:]])
    check(base == protected == [31, 19, 13] and merged == [32, 19, 12])
    complete = sum(base) == sum(merged) == 63 and protected == base
    refuted = merged[0] > base[0]
    check(refuted and fund.recognise("test-splitting", "Alice", (base, merged), complete))
    print("02 PASS  31/19/13 -> 32/19/12, hypothesis refuted, investigation complete")


def identical():
    store = {}
    a = register(store, {"A": 35, "B": 21, "C": 14})
    b = register(store, dict(zip("CBA", [14, 21, 35])))
    sources = {("Alice", a, "run1"), ("Bob", b, "run2"), ("Carol", a, "run1")}
    combined = sources | {s for s in sources if s[0] != "Bob"}
    # Independence of these two runs is an admitted fixture premise.
    admitted = {"run1", "run2"}
    check(len(store) == 1 and len(combined) == 3)
    check({s[2] for s in combined} == admitted)
    try:
        register(store, {"A": 36}, declared=a)
    except ValueError:
        pass
    else:
        raise AssertionError("accepted altered payload")
    print("03 PASS  one payload, three suppliers, two admitted origins")


def appeal():
    # One required route. Each record binds observation day and admission day.
    events = [(2, 2, "challenger", True), (5, 5, "author", True),
              (5, 8, "challenger", False), (9, 9, "challenger", True)]

    def assess(days, cutoff):
        outcomes = [{ok for t, k, who, ok in events
                     if t == day and k <= cutoff and who == "challenger"} for day in days]
        if any(len(row) > 1 for row in outcomes):
            return "conflict"
        if {False} in outcomes:
            return "unmet"
        return "unknown" if not outcomes or set() in outcomes else "satisfied"

    history = [assess([2, 5], cutoff) for cutoff in (7, 8, 9)]
    check(history == ["unknown", "unmet", "unmet"])
    check(assess([9], 9) == "satisfied")
    bond = "review" if history[-1] != "satisfied" else "resume"
    check(bond == "review")
    print("04 PASS  unknown -> unmet, current access restored, bond held for review")


def selection():
    losses = {"A": (30, "%"), "B": (25, "%"), "C": (20, "%")}

    def compare(c_pass, unit="%"):
        checks = {"A": True, "B": True, "C": c_pass}
        eligible = {}
        status = {}
        for name, (value, measured_unit) in losses.items():
            if measured_unit != unit:
                raise ValueError("incompatible measure")
            status[name] = {True: "eligible", False: "excluded", None: "pending"}[checks[name]]
            if checks[name] is True:
                eligible[name] = value
        return status["C"], min(eligible, key=eligible.get)

    check(compare(None) == ("pending", "B"))
    check(compare(False) == ("excluded", "B"))
    check(compare(True) == ("eligible", "C"))
    try:
        compare(True, "basis points")
    except ValueError:
        pass
    else:
        raise AssertionError("incompatible measure accepted")
    print("05 PASS  pending C -> B, failed C -> B, passing C -> C")


if __name__ == "__main__":
    for example in (missing_piece, counterexample, identical, appeal, selection):
        example()
