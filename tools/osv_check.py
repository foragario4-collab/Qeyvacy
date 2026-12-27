"""Prüft die aufgelösten Gradle-Abhängigkeiten gegen die OSV-Datenbank (osv.dev)."""
import json, re, sys, urllib.request

deps = set()
for line in open(sys.argv[1], encoding="utf-8"):
    m = re.search(r"--- ([\w.\-]+):([\w.\-]+)(?::([\w.\-]+))?(?: -> ([\w.\-]+))?", line)
    if m and (m[4] or m[3]):
        deps.add((f"{m[1]}:{m[2]}", m[4] or m[3]))
deps = sorted(deps)
if len(deps) < 30:
    sys.exit(f"Nur {len(deps)} Abhängigkeiten gefunden – Ausgabe von Gradle prüfen")

def post(path, body):
    req = urllib.request.Request("https://api.osv.dev/v1/" + path, json.dumps(body).encode(), {"Content-Type": "application/json"})
    return json.load(urllib.request.urlopen(req, timeout=60))

res = post("querybatch", {"queries": [{"package": {"ecosystem": "Maven", "name": n}, "version": v} for n, v in deps]})["results"]
assert len(res) == len(deps)
hits = [(n, v, x["id"]) for (n, v), r in zip(deps, res) for x in r.get("vulns", [])]
print(f"{len(deps)} Abhängigkeiten geprüft, {len(hits)} bekannte Lücken")
for h in hits:
    print("::error::" + " ".join(h))
sys.exit(1 if hits else 0)
