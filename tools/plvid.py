import os, json, subprocess, urllib.request, concurrent.futures as cf
import cv2, numpy as np
CH = "UC8butISFwT-Wl7EV0hUK0BQ"
os.makedirs("thumbs", exist_ok=True); os.makedirs("out", exist_ok=True)
def ytj(url):
    r = subprocess.run(["yt-dlp", "--flat-playlist", "-J", url], capture_output=True, text=True)
    if r.returncode and not r.stdout: print("ERR", url, r.stderr[-300:], flush=True); return None
    return json.loads(r.stdout)
d = ytj(f"https://www.youtube.com/channel/{CH}/playlists")
pls = []
def walk(e):
    for x in e.get("entries") or []:
        if x.get("_type") == "playlist" and x.get("entries") is not None and not x.get("id", "").startswith("PL"): walk(x)
        else: pls.append(x)
walk(d)
pls = [x for x in pls if (x.get("id") or "").startswith("PL")]
print("playlists", len(pls), flush=True)
def members(x):
    j = ytj("https://www.youtube.com/playlist?list=" + x["id"])
    vs = []
    if j:
        for e in j.get("entries") or []:
            if e and e.get("id"): vs.append({"id": e["id"], "title": e.get("title")})
    return {"id": x["id"], "title": x.get("title"), "videos": vs}
with cf.ThreadPoolExecutor(4) as ex: mem = list(ex.map(members, pls))
up = ytj("https://www.youtube.com/playlist?list=UU" + CH[2:])
mem.append({"id": "UPLOADS", "title": "ALL UPLOADS", "videos": [{"id": e["id"], "title": e.get("title")} for e in ((up or {}).get("entries") or []) if e and e.get("id")]})
json.dump(mem, open("out/members.json", "w"), ensure_ascii=False, indent=0)
for m in mem: print("PL", m["title"], len(m["videos"]), flush=True)
verd = {}
for l in open("app/src/main/assets/fcc_verdicts.txt"):
    p = l.split()
    if len(p) >= 2: verd[p[1]] = p[0]
allv = {}
for m in mem:
    for v in m["videos"]: allv.setdefault(v["id"], v["title"])
print("unique videos in playlists", len(allv), "A", sum(1 for i in allv if verd.get(i) == "A"), "B", sum(1 for i in allv if verd.get(i) == "B"), "unknown", sum(1 for i in allv if i not in verd), flush=True)
def dl(i):
    p = f"thumbs/{i}.jpg"
    if os.path.exists(p): return True
    for u in (f"https://i.ytimg.com/vi/{i}/maxresdefault.jpg", f"https://i.ytimg.com/vi/{i}/hqdefault.jpg"):
        try:
            req = urllib.request.Request(u, headers={"User-Agent": "Mozilla/5.0"})
            with urllib.request.urlopen(req, timeout=30) as f: open(p, "wb").write(f.read())
            return True
        except Exception: pass
    return False
pl_ids = set(v["id"] for m in mem if m["id"] != "UPLOADS" for v in m["videos"])
need = [i for i in allv if i not in verd or i in pl_ids]
with cf.ThreadPoolExecutor(8) as ex: ok = dict(zip(need, ex.map(dl, need)))
print("thumbs", sum(ok.values()), flush=True)
mp = "yunet.onnx"
try:
    urllib.request.urlretrieve("https://github.com/opencv/opencv_zoo/raw/main/models/face_detection_yunet/face_detection_yunet_2023mar.onnx", mp)
    det = cv2.FaceDetectorYN.create(mp, "", (320, 320), 0.5, 0.3, 5000); yn = True
except Exception as e:
    print("yunet failed", e, flush=True); yn = False
    hc = cv2.CascadeClassifier(cv2.data.haarcascades + "haarcascade_frontalface_default.xml")
def faces(im):
    h, w = im.shape[:2]
    if yn:
        s = 960 / w if w > 960 else 1.0
        sm = cv2.resize(im, (int(w * s), int(h * s))) if s != 1 else im
        det.setInputSize((sm.shape[1], sm.shape[0]))
        _, f = det.detect(sm)
        return 0 if f is None else len(f)
    g = cv2.cvtColor(im, cv2.COLOR_BGR2GRAY)
    return len(hc.detectMultiScale(g, 1.1, 3, minSize=(24, 24)))
def trim(im):
    h, w = im.shape[:2]
    return im[int(h * 0.125):int(h * 0.875), :] if abs(w / h - 4 / 3) < 0.05 else im
info = {}
for i in need:
    if not ok.get(i): continue
    im = cv2.imread(f"thumbs/{i}.jpg")
    if im is None: continue
    im = trim(im); info[i] = faces(im)
json.dump({"verdict": {i: verd.get(i, "?") for i in allv}, "faces": info, "title": allv}, open("out/info.json", "w"), ensure_ascii=False)
print("with faces", sum(1 for v in info.values() if v > 0), "of", len(info), flush=True)
def sheets(ids, prefix, cols, rws, tw, th):
    keys = {}
    for s in range(0, len(ids), cols * rws):
        chunk = ids[s:s + cols * rws]
        canvas = np.zeros((rws * th, cols * tw, 3), np.uint8)
        for k, i in enumerate(chunk):
            t = cv2.resize(trim(cv2.imread(f"thumbs/{i}.jpg")), (tw, th))
            cv2.rectangle(t, (0, 0), (34, 22), (0, 0, 0), -1)
            cv2.putText(t, str(k + 1), (3, 17), cv2.FONT_HERSHEY_SIMPLEX, 0.6, (0, 255, 255), 1, cv2.LINE_AA)
            r, c = divmod(k, cols); canvas[r * th:(r + 1) * th, c * tw:(c + 1) * tw] = t
        name = f"{prefix}_{s // (cols * rws) + 1:03d}"
        cv2.imwrite(f"out/{name}.jpg", canvas, [cv2.IMWRITE_JPEG_QUALITY, 85]); keys[name] = chunk
    return keys
okids = [i for i in need if i in info]
uf = sorted(i for i in okids if i not in verd and info[i] > 0)
un = sorted(i for i in okids if i not in verd and info[i] == 0)
af = sorted(i for i in okids if verd.get(i) == "A" and info[i] > 0 and i in pl_ids)
print("unknown with faces", len(uf), "unknown no face", len(un), "A in playlists with faces", len(af), "missing thumbs", [i for i in need if i not in info][:20], flush=True)
keys = {}
keys.update(sheets(uf, "u", 3, 3, 420, 236)); keys.update(sheets(un, "n", 4, 4, 315, 177)); keys.update(sheets(af, "a", 3, 3, 420, 236))
json.dump(keys, open("out/keys.json", "w")); print("sheets", len(keys), flush=True)
