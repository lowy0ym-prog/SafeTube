import os, json, subprocess, urllib.request, concurrent.futures as cf
import cv2, numpy as np
CH = "UC8butISFwT-Wl7EV0hUK0BQ"
os.makedirs("thumbs", exist_ok=True); os.makedirs("out", exist_ok=True)
raw = subprocess.run(["yt-dlp", "--flat-playlist", "-J", f"https://www.youtube.com/channel/{CH}/playlists"],
                     capture_output=True, text=True)
print(raw.stderr[-500:], flush=True)
d = json.loads(raw.stdout)
pls = []
def walk(e):
    for x in e.get("entries") or []:
        if x.get("_type") == "playlist" and x.get("entries") is not None and not x.get("id", "").startswith("PL"):
            walk(x)
        else:
            pls.append(x)
walk(d)
rows = []
for x in pls:
    pid = x.get("id")
    if not pid or not pid.startswith("PL"): continue
    th = x.get("thumbnails") or []
    url = th[-1]["url"] if th else None
    rows.append({"id": pid, "title": x.get("title"), "count": x.get("playlist_count"), "url": url})
json.dump(rows, open("out/playlists.json", "w"), ensure_ascii=False, indent=0)
print("playlists", len(rows), "with url", sum(1 for r in rows if r["url"]), flush=True)
def dl(r):
    p = f"thumbs/{r['id']}.jpg"
    if os.path.exists(p) or not r["url"]: return os.path.exists(p)
    try:
        req = urllib.request.Request(r["url"], headers={"User-Agent": "Mozilla/5.0"})
        with urllib.request.urlopen(req, timeout=30) as f: open(p, "wb").write(f.read())
        return True
    except Exception as e:
        return False
with cf.ThreadPoolExecutor(6) as ex: ok = list(ex.map(dl, rows))
got = [r["id"] for r, g in zip(rows, ok) if g]
print("covers downloaded", len(got), flush=True)
cols, rws, tw, th = 5, 4, 330, 186
keys = {}
for s in range(0, len(got), cols * rws):
    chunk = got[s:s + cols * rws]
    canvas = np.zeros((rws * th, cols * tw, 3), np.uint8)
    for k, i in enumerate(chunk):
        im = cv2.imread(f"thumbs/{i}.jpg")
        if im is None: continue
        h, w = im.shape[:2]
        im = im[int(h * 0.125):int(h * 0.875), :] if abs(w / h - 4 / 3) < 0.05 else im
        t = cv2.resize(im, (tw, th))
        cv2.rectangle(t, (0, 0), (34, 20), (0, 0, 0), -1)
        cv2.putText(t, str(k + 1), (3, 15), cv2.FONT_HERSHEY_SIMPLEX, 0.55, (0, 255, 255), 1, cv2.LINE_AA)
        r, c = divmod(k, cols)
        canvas[r * th:(r + 1) * th, c * tw:(c + 1) * tw] = t
    name = f"pl_{s // (cols * rws) + 1:03d}"
    cv2.imwrite(f"out/{name}.jpg", canvas, [cv2.IMWRITE_JPEG_QUALITY, 82])
    keys[name] = chunk
json.dump(keys, open("out/keys.json", "w"))
print("sheets", len(keys))
