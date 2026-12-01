"""MoCam Download-Statistik: liest die Download-Zähler aller GitHub-Releases, summiert sie dauerhaft
(auch wenn ein Build die APK ersetzt und der Zähler wieder bei 0 beginnt) und schreibt
CSV, JSON, ein SVG-Diagramm und eine README in das Verzeichnis <out> (Zweig „stats“).
Aufruf: python3 tools/download_stats.py <out-verzeichnis> [anlass]
"""
import csv, datetime, json, os, sys, urllib.request

out = sys.argv[1]
reason = sys.argv[2] if len(sys.argv) > 2 else "zeitplan"
repo = os.environ["GITHUB_REPOSITORY"]
token = os.environ.get("GITHUB_TOKEN") or os.environ.get("GH_TOKEN", "")
os.makedirs(out, exist_ok=True)


def api(path):
    req = urllib.request.Request(f"https://api.github.com/repos/{repo}{path}", headers={
        "Authorization": f"Bearer {token}", "Accept": "application/vnd.github+json", "User-Agent": "mocam-stats"})
    with urllib.request.urlopen(req, timeout=30) as r:
        return json.load(r)


now = datetime.datetime.now(datetime.timezone.utc).replace(microsecond=0)
stamp = now.isoformat().replace("+00:00", "Z")

releases, page = [], 1
while True:
    batch = api(f"/releases?per_page=100&page={page}")
    releases += batch
    if len(batch) < 100:
        break
    page += 1

apath = os.path.join(out, "assets.json")
assets = json.load(open(apath)) if os.path.exists(apath) else {}
for r in releases:
    for a in r.get("assets", []):
        if not a["name"].endswith(".apk"):
            continue
        rec = assets.setdefault(str(a["id"]), {"created": a["created_at"]})
        rec.update(name=a["name"], release=r.get("name") or r["tag_name"], tag=r["tag_name"], seen=stamp,
                   count=max(rec.get("count", 0), a["download_count"]))
json.dump(assets, open(apath, "w"), indent=1, ensure_ascii=False)

total = sum(v["count"] for v in assets.values())
try:
    latest = api("/releases/latest")
    cur_name = latest.get("name") or latest["tag_name"]
    cur_count = sum(a["download_count"] for a in latest.get("assets", []) if a["name"].endswith(".apk"))
except Exception:
    cur_name, cur_count = "-", 0

cpath = os.path.join(out, "downloads.csv")
new = not os.path.exists(cpath)
with open(cpath, "a", newline="") as f:
    w = csv.writer(f)
    if new:
        w.writerow(["zeit_utc", "gesamt", "aktuelle_version", "downloads_aktuelle_version", "anlass"])
    w.writerow([stamp, total, cur_name, cur_count, reason])

rows = list(csv.DictReader(open(cpath)))
# Tageswerte: letzter Stand je Tag, Zuwachs gegenüber dem Vortag
days = {}
for r in rows:
    days[r["zeit_utc"][:10]] = int(r["gesamt"])
dlist = sorted(days.items())
daily = []
prev = None
for d, v in dlist:
    daily.append((d, v, v - prev if prev is not None else v))
    prev = v

# ---- SVG-Diagramm: Gesamt-Downloads über die Zeit + neue Downloads je Tag (letzte 60 Tage) ----
W, H, PL, PB, PT = 860, 320, 56, 40, 30
pts = [(datetime.datetime.fromisoformat(r["zeit_utc"].replace("Z", "+00:00")), int(r["gesamt"])) for r in rows]
t0 = pts[0][0]; t1 = max(pts[-1][0], t0 + datetime.timedelta(days=1))
ymax = max(1, max(v for _, v in pts))
def X(t): return PL + (W - PL - 20) * (t - t0).total_seconds() / (t1 - t0).total_seconds()
def Y(v, m): return H - PB - (H - PB - PT) * v / m
svg = [f'<svg xmlns="http://www.w3.org/2000/svg" width="{W}" height="{H}" font-family="sans-serif" font-size="12">',
       f'<rect width="{W}" height="{H}" fill="#ffffff"/>',
       f'<text x="{PL}" y="18" font-size="14" font-weight="bold" fill="#222">MoCam – Downloads gesamt</text>']
for i in range(5):
    v = ymax * i / 4; y = Y(v, ymax)
    svg.append(f'<line x1="{PL}" x2="{W-20}" y1="{y:.1f}" y2="{y:.1f}" stroke="#e6e6e6"/>')
    svg.append(f'<text x="{PL-8}" y="{y+4:.1f}" text-anchor="end" fill="#777">{v:.0f}</text>')
last60 = daily[-60:]
if last60:
    dmax = max(1, max(n for _, _, n in last60))
    bw = (W - PL - 20) / max(len(last60), 1)
    for i, (d, _, n) in enumerate(last60):
        h = (H - PB - PT) * 0.35 * n / dmax
        svg.append(f'<rect x="{PL + i*bw + 1:.1f}" y="{H-PB-h:.1f}" width="{max(bw-2,1):.1f}" height="{h:.1f}" fill="#f5c033" opacity="0.7"><title>{d}: +{n}</title></rect>')
line = " ".join(f"{X(t):.1f},{Y(v, ymax):.1f}" for t, v in pts)
svg.append(f'<polyline points="{line}" fill="none" stroke="#1c4a96" stroke-width="2.5"/>')
svg.append(f'<text x="{PL}" y="{H-12}" fill="#777">{t0:%d.%m.%Y}</text><text x="{W-20}" y="{H-12}" text-anchor="end" fill="#777">{t1:%d.%m.%Y}</text>')
svg.append(f'<text x="{W-20}" y="18" text-anchor="end" fill="#1c4a96">— gesamt</text><text x="{W-110}" y="18" text-anchor="end" fill="#c9971c">▮ neu je Tag</text>')
svg.append("</svg>")
open(os.path.join(out, "downloads.svg"), "w").write("\n".join(svg))

# ---- README ----
per_rel = {}
for v in assets.values():
    k = v["release"]
    e = per_rel.setdefault(k, [0, v["created"]])
    e[0] += v["count"]; e[1] = min(e[1], v["created"])
rel_rows = sorted(per_rel.items(), key=lambda kv: kv[1][1], reverse=True)[:40]
last7 = sum(n for _, _, n in daily[-7:]) if len(daily) > 1 else 0
md = [f"# MoCam – Download-Statistik", "",
      f"Stand: {now:%d.%m.%Y %H:%M} UTC · automatisch alle 6 Stunden und vor jeder neuen Version", "",
      f"| Kennzahl | Wert |", "| --- | --- |",
      f"| Downloads gesamt (alle Versionen) | **{total}** |",
      f"| Aktuelle Version | {cur_name} |",
      f"| Downloads der aktuellen Version | {cur_count} |",
      f"| Neue Downloads in den letzten 7 Tagen | {last7} |", "",
      "![Downloads](downloads.svg)", "",
      "## Neue Downloads je Tag (letzte 30 Tage)", "", "| Tag | Neu | Gesamt |", "| --- | ---: | ---: |"]
md += [f"| {d} | {n} | {v} |" for d, v, n in reversed(daily[-30:])]
md += ["", "## Downloads je Version", "", "| Version | Downloads | veröffentlicht |", "| --- | ---: | --- |"]
md += [f"| {k} | {c} | {cr[:10]} |" for k, (c, cr) in rel_rows]
md += ["", "Rohdaten: [downloads.csv](downloads.csv) · [assets.json](assets.json)",
       "", "Hinweis: Gezählt werden Downloads der APK über GitHub (inkl. QR-Code-Link). "
       "Seitenaufrufe und Downloads aus anderen Quellen sind nicht enthalten."]
open(os.path.join(out, "README.md"), "w").write("\n".join(md) + "\n")
print(f"gesamt={total} aktuell={cur_name}:{cur_count}")
