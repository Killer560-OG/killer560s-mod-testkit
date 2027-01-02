#!/usr/bin/env python3
"""Every case row must be startable by its own name: a run filter selects a name when the name CONTAINS a part, so a
row is started by its exact name only if some gate (Scenario.skip/named, UiCase.run/run20/selected, Session test) is
asked a string that contains it. A row reported inside a class gated by another name reads MISSING.

  python -I tools/case-names.py [--list]   exit 1 and one line a name that no gate selects
  python -I tools/case-names.py selftest

Read from source: literals and String constants that reach a row report or a gate, through methods that pass a
parameter on. A name built at run time counts by its literal start."""
import pathlib
import re
import sys

NOTCODE = re.compile(r'/\*.*?\*/|//[^\n]*|("(?:\\.|[^"\\\n])*"|\'(?:\\.|[^\'\\\n])*\')', re.S)
NAME = re.compile(r"\d{1,4}[a-z]?-[A-Za-z0-9][A-Za-z0-9_.-]*")
CONST = re.compile(r"\bString\s+(\w+)\s*=\s*([^;{]+);")
METHOD = re.compile(r"(?m)^\s*(?:(?:public|private|protected|static|final|synchronized)\s+)*[\w<>\[\], .]+?\s+(\w+)\s*"
                    r"\(([^()]*)\)\s*(?:throws [\w, .]+)?\{")
CALL = re.compile(r"(?<![\w$])((?:\w+\.)*)(\w+)\s*\(")
ROWS = {("Report", "caseStarted"): 0, ("Report", "caseFinished"): 0}
GATES = {("Scenario", "skip"): 0, ("Scenario", "named"): 0, ("UiCase", "selected"): 0, ("UiCase", "run"): 1,
         ("UiCase", "run20"): 1, (".", "test"): 0, (".", "testExpectingFlags"): 0, (".", "shelved"): 0}


def strip(text):
    return NOTCODE.sub(lambda m: m[1] or " ", text)


def split_args(text, i):
    """The arguments of the call whose '(' is at i."""
    depth, out, start, j = 0, [], i + 1, i
    while j < len(text):
        c = text[j]
        if c in "\"'":
            j += 1
            while j < len(text) and text[j] != c:
                j += 2 if text[j] == "\\" else 1
        elif c in "([{":
            depth += 1
        elif c in ")]}":
            depth -= 1
            if not depth:
                out.append(text[start:j].strip())
                return out
        elif c == "," and depth == 1:
            out.append(text[start:j].strip())
            start = j + 1
        j += 1
    return out


def body_end(text, i):
    depth = 0
    for m in re.finditer(r'"(?:\\.|[^"\\\n])*"|\'(?:\\.|[^\'\\\n])*\'|[{}]', text[i:]):
        if m[0] == "{":
            depth += 1
        elif m[0] == "}":
            depth -= 1
            if not depth:
                return i + m.end()
    return len(text)


class File:
    def __init__(self, cls, text):
        self.cls, self.text = cls, strip(text)
        self.consts = {}
        for n, v in CONST.findall(self.text):
            self.consts.setdefault(n, v.strip())
        self.methods = []   # (name, params, start, end)
        for m in METHOD.finditer(self.text):
            if m[1] in ("if", "for", "while", "switch", "catch"):
                continue
            params = [p.split()[-1] for p in m[2].split(",") if p.strip()]
            self.methods.append((m[1], params, m.end() - 1, body_end(self.text, m.end() - 1)))

    def value(self, expr, files, depth=0):
        """(literal start, whole) of a string expression, or None when its start is unknown."""
        expr = expr.strip()
        if depth > 6:
            return None
        call = re.fullmatch(r"(\w+)\(\)", expr)   # a no-argument method that only returns a name
        if call:
            got = re.search(rf"\b{call[1]}\s*\(\)\s*\{{\s*return\s+([^;]+);\s*\}}", self.text)
            return self.value(got[1], files, depth + 1) if got else None
        m = re.match(r'"((?:\\.|[^"\\])*)"', expr)
        if m:
            rest = expr[m.end():].strip()
            return (m[1], not rest) if not rest or rest.startswith("+") else None
        m = re.match(r"(?:(\w+)\.)?(\w+)\b", expr)
        if not m or expr[m.end():].strip()[:1] not in ("", "+"):
            return None
        src = files.get(m[1]) if m[1] else self
        if not src or m[2] not in src.consts:
            return None
        v = src.value(src.consts[m[2]], files, depth + 1)
        return v and (v[0], v[1] and not expr[m.end():].strip())


def collect(files, seeds, variable=None):
    """{(value, whole): {class}} reaching the seed calls, following methods that pass a parameter on."""
    wrap, found = {}, {}   # wrap: (cls, method) -> {arg index}
    while True:
        grew = False
        for f in files.values():
            for m in CALL.finditer(f.text):
                qual, name = m[1].rstrip(".").split(".")[-1], m[2]
                dotted = m[1] != "" or f.text[:m.start()].rstrip().endswith(".")
                at = [seeds[(qual, name)]] if (qual, name) in seeds else []
                if dotted and (".", name) in seeds:
                    at.append(seeds[(".", name)])
                if not at:
                    cls = qual if dotted else f.cls
                    at = list(wrap.get((cls, name), ()))
                    if not dotted and not at and (f.cls, name) in seeds:
                        at = [seeds[(f.cls, name)]]
                if not at:
                    continue
                args = split_args(f.text, m.end() - 1)
                inside = [x for x in f.methods if x[2] < m.start() < x[3]]
                if (qual, name) == ("Scenario", "skip"):   # skip(name, rows...): every argument is asked
                    at = range(len(args))
                for i in at:
                    if i >= len(args):
                        continue
                    either = re.fullmatch(r"[^?\"]+\?\s*([\w.]+)\s*:\s*([\w.]+)", args[i])   # skip(x ? A : B)
                    got = [f.value(a, files) for a in (either.groups() if either else (args[i],))]
                    if variable is not None and not all(got):
                        variable.add(f.cls)
                    if all(got):
                        for v in got:
                            found.setdefault(v, set()).add(f.cls)
                    elif inside:
                        meth, params = inside[-1][0], inside[-1][1]
                        first = re.match(r"\w+", args[i])
                        if first and first[0] in params:
                            k = params.index(first[0])
                            if k not in wrap.setdefault((f.cls, meth), set()):
                                wrap[(f.cls, meth)].add(k)
                                grew = True
        if not grew:
            return found


def listed(files, variable):
    """Names a gate can be asked through a variable: what the arrays, lists and streams of such a file hold, and of a
    file that hands its names to such a file (Other.CASES)."""
    out = set()
    used = {m for c in variable for m in re.findall(r"\b([A-Z]\w*)\.[A-Za-z_]\w*", files[c].text)}
    for f in files.values():
        if f.cls not in variable and f.cls not in used and "Scenario::" not in f.text:
            continue
        for m in re.finditer(r"(?:(?:List|Set|Map|Stream)\.of(?:Entries)?\s*\(|String\[\](?:\[\])?\s*(?:\w+\s*=\s*)?\{)", f.text):
            for x in split_args(f.text, m.end() - 1):
                v = f.value(x, files)
                if v and NAME.fullmatch(v[0]):
                    out.add(v[0])
    return out


def check(sources):
    files = {cls: File(cls, t) for cls, t in sources.items()}
    variable = set()
    rows, gates = collect(files, ROWS), collect(files, GATES, variable)
    exact = [g for g, whole in gates] + sorted(listed(files, variable))
    built = [g for g, whole in gates if not whole and NAME.fullmatch(g)]
    bad = []
    for (name, whole), where in sorted(rows.items()):
        if not NAME.fullmatch(name) or name.endswith("-session"):
            continue
        if any(name in g for g in exact) or any(name.startswith(b) for b in built):
            continue
        bad.append((name, sorted(where)))
    return bad, rows, gates


def selftest():
    a = '''class A { static final String NAME = "1-door-sim"; static final String FALL = "1-door-falling";
      void run() { if (Scenario.skip(NAME)) { return; } row(FALL, true); row("1-door-sim", true); }
      private void row(String n, boolean ok) { Report.caseStarted(n); } }'''
    b = '''class B { void run() { one("2-wrap-a"); s.test("3-hx-b", c -> {}); Report.caseStarted("3-hx-b");
      for (String n : List.of("4-arr")) { if (UiCase.selected(n)) { } } Report.caseStarted("4-arr"); }
      void one(String name) { if (!Scenario.skip(name)) { Report.caseFinished(name, "PASS"); } } }'''
    bad = check({"A": a, "B": b})[0]
    assert [n for n, _ in bad] == ["1-door-falling"], bad
    for fixed in ("Scenario.skip(NAME) && !Scenario.named(FALL)", "Scenario.skip(NAME, FALL)"):
        assert not check({"A": a.replace("Scenario.skip(NAME)", fixed)})[0], fixed
    print("case-names selftest OK")


def main(argv):
    if argv[:1] == ["selftest"]:
        return selftest()
    src = pathlib.Path(__file__).resolve().parent.parent / "src"
    sources = {p.stem: p.read_text(encoding="utf-8", errors="replace") for p in src.rglob("*.java")}
    bad, rows, gates = check(sources)
    for name, where in bad:
        print(f"UNSTARTABLE {name}  ({', '.join(where)})")
    print(f"{len(rows)} row names, {len(gates)} gate names read, {len(bad)} that no filter of their own name starts")
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
