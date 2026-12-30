"""The -PseedConfig of the full-floor sim cases (1016-sim-fullclear, 1020-sim-300), taken from killer560's own 26.3 settings.

  python -I tools/fullclear-seed.py make     writes the seed anew
  python -I tools/fullclear-seed.py check    exit 1 and one line per file when the seed is behind his settings

Only the files listed in KEEP are read: settings and routes. Accounts, proxy, phone link, friends, chat and run records are
never copied, and `make` writes nothing when a copied file holds a player name, a UUID, a webhook, a token or a secret of his."""
import argparse
import glob
import json
import os
import re
import shutil
import sys

HOME = os.path.join(os.environ.get("APPDATA", ""), "PrismLauncher", "instances", "26.3", "minecraft", "config", "killer560")
SEED = os.path.join(os.path.expanduser("~"), "killer560s-mod-logs", "fullclear-seed")

KEEP = [f"dungeons/{d}/*.json" for d in ("autoclear", "autoroutes", "autosecret", "autotrap", "blink", "bosses",
                                        "breakeraura", "etherwarp", "etherwarpoverlay", "map", "puzzles", "secrets",
                                        "terminals", "zpew")]
KEEP += ["dungeons/breakeraura/killer560smod-breakeraura/*.json", "dungeons/ap3/killer560smod-ap3-settings.json",
         "dungeons/runs/killer560smod-bloodrush.json", "dungeons/runs/killer560smod-scorecalc.json",
         "dungeons/sim/killer560smod-sim-menu.json", "dungeons/sim/killer560smod-sim-loadout.json",
         "dungeons/sim/killer560smod-sim-speed.txt"]
KEEP += [f"skyblock/{d}/*.json" for d in ("abilities", "autoclosechest", "autosell", "cheatutils", "invwalk", "maskinvincibility")]

# What a test needs that differs from his play: floors of rooms he has routes for, and no start before the case says so.
FORCED = {"dungeons/autosecret/killer560smod-autosecret.json": {"autoEnable": False},
          "dungeons/sim/killer560smod-sim-picker-filters.json":
              {"sizes": [], "kinds": [], "puzzles": [], "rare": "ANY", "secrets": "ANY", "crypts": "ANY", "routes": "HAS"}}
# Learned while he plays, so it changes every run: copied, never a reason to call the seed old.
LEARNED = {"dungeons/autosecret/insta-clear.json"}

LEAKS = re.compile(r"[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}|api/webhooks/"
                   r'|"[^"]*(token|api_?key|password|session_?id|webhook|proxy)[^"]*"\s*:\s*"[^"]+"', re.I)


def load(path):
    try:
        with open(path, encoding="utf-8") as f:
            return json.load(f)
    except (OSError, ValueError):
        return None


def strings(node):
    if isinstance(node, dict):
        for key, value in node.items():
            yield key
            yield from strings(value)
    elif isinstance(node, list):
        for value in node:
            yield from strings(value)
    elif isinstance(node, str):
        yield node


def private(home):
    """Player names and account secrets his config holds, none of which may reach the seed."""
    names, secrets = set(), set()
    leap = load(os.path.join(home, "dungeons/runs/killer560smod-leapmenu.json")) or {}
    names.update(leap.get("lastLeapOrder", []) + leap.get("lastRunParty", []))
    finder = load(os.path.join(home, "dungeons/runs/killer560smod-partyfinder-stats-cache.json")) or {}
    names.update(finder.get("players", {}))
    for path in glob.glob(os.path.join(home, "social/friends/**/*.json"), recursive=True):
        names.update(s for s in strings(load(path)) if re.fullmatch(r"\w{3,16}", s) and not s.islower())
    for part in ("accounts", "proxy", "phonelink", "discordrpc", "spotify", "sharesite"):
        for path in glob.glob(os.path.join(home, "system", part, "**/*"), recursive=True):
            secrets.update(s for s in strings(load(path)) if len(s) >= 12)
    return {n for n in names if len(n) >= 3}, secrets


def build(home):
    """{relative path: text} of the seed as his settings stand now."""
    files = {}
    for pattern in KEEP:
        for path in glob.glob(os.path.join(home, pattern)):
            with open(path, encoding="utf-8", errors="replace") as f:
                files[os.path.relpath(path, home).replace(os.sep, "/")] = f.read()
    for rel, values in FORCED.items():
        data = json.loads(files[rel]) if rel in files else {}
        data.update(values)
        files[rel] = json.dumps(data, indent=2)
    return files


def leaks(home, files):
    names, secrets = private(home)
    name = re.compile(r"(?<![\w])(" + "|".join(map(re.escape, names)) + r"|killer560(?!s?mod))(?![\w])" if names
                      else r"(?<![\w])killer560(?!s?mod)(?![\w])")
    found = []
    for rel, text in files.items():
        if LEAKS.search(text) or name.search(text) or any(s in text for s in secrets):
            found.append(rel)
    return found


def same(rel, a, b):
    if not rel.endswith(".json"):
        return a == b
    try:
        return json.loads(a) == json.loads(b)
    except ValueError:
        return a == b


def behind(files, seed):
    out = []
    for rel, text in sorted(files.items()):
        try:
            with open(os.path.join(seed, "killer560", rel), encoding="utf-8") as f:
                old = f.read()
        except OSError:
            out.append(f"{rel}: not in the seed")
            continue
        if rel not in LEARNED and not same(rel, text, old):
            out.append(f"{rel}: changed")
    have = os.path.join(seed, "killer560")
    for path in glob.glob(os.path.join(have, "**/*"), recursive=True):
        rel = os.path.relpath(path, have).replace(os.sep, "/")
        if os.path.isfile(path) and rel not in files:
            out.append(f"{rel}: no longer in his settings")
    return out


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("what", choices=["make", "check"])
    ap.add_argument("--seed", default=SEED)
    ap.add_argument("--home", default=HOME)
    a = ap.parse_args()
    if not os.path.isdir(a.home):
        print(f"seed: no settings at {a.home}")
        return 0
    files = build(a.home)
    if a.what == "check":
        stale = behind(files, a.seed)
        for line in stale:
            print(f"SEED BEHIND HIS SETTINGS: {line}")
        print(f"seed: {len(stale)} file(s) behind - run: python -I tools/fullclear-seed.py make" if stale
              else f"seed: matches his settings ({len(files)} files)")
        return 1 if stale else 0
    bad = leaks(a.home, files)
    if bad:
        print("seed NOT written, a name or secret in: " + ", ".join(bad))
        return 2
    # Only a folder this tool wrote is replaced.
    if os.path.isdir(a.seed) and os.listdir(a.seed) not in ([], ["killer560"]):
        print(f"seed NOT written: {a.seed} holds something else")
        return 2
    shutil.rmtree(a.seed, ignore_errors=True)
    for rel, text in files.items():
        path = os.path.join(a.seed, "killer560", rel)
        os.makedirs(os.path.dirname(path), exist_ok=True)
        with open(path, "w", encoding="utf-8", newline="") as f:
            f.write(text)
    print(f"seed: {len(files)} files written to {a.seed}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
