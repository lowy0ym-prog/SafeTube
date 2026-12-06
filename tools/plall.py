import os, json, urllib.request, concurrent.futures as cf
import cv2, numpy as np
os.makedirs("thumbs", exist_ok=True); os.makedirs("out", exist_ok=True)
old = json.load(open("keys_old.json"))
done = {i for ids in old.values() for i in ids}
A = [l.split()[1] for l in open("app/src/main/assets/fcc_verdicts.txt") if l.startswith("A ")]
todo = [i for i in A if i not in done]
print("allowed total", len(A), "already double-checked", len(A) - len(todo), "to re-check", len(todo), flush=True)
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
with cf.ThreadPoolExecutor(8) as ex: ok = dict(zip(todo, ex.map(dl, todo)))
print("thumbs", sum(ok.values()), "missing", [i for i in todo if not ok[i]], flush=True)
urllib.request.urlretrieve("https://github.com/opencv/opencv_zoo/raw/main/models/face_detection_yunet/face_detection_yunet_2023mar.onnx", "yunet.onnx")
det = cv2.FaceDetectorYN.create("yunet.onnx", "", (320, 320), 0.35, 0.3, 5000)
def trim(im):
    h, w = im.shape[:2]
    return im[int(h * 0.125):int(h * 0.875), :] if abs(w / h - 4 / 3) < 0.05 else im
def faces(im):
    h, w = im.shape[:2]; s = 960 / w if w > 960 else 1.0
    sm = cv2.resize(im, (int(w * s), int(h * s))) if s != 1 else im
    det.setInputSize((sm.shape[1], sm.shape[0])); _, f = det.detect(sm)
    return 0 if f is None else len(f)
fc = {}
for i in todo:
    if ok[i]:
        im = cv2.imread(f"thumbs/{i}.jpg")
        if im is not None: fc[i] = faces(trim(im))
def sheets(ids, prefix, cols, rws, tw, th):
    keys = {}
    for s in range(0, len(ids), cols * rws):
        chunk = ids[s:s + cols * rws]
        canvas = np.zeros((rws * th, cols * tw, 3), np.uint8)
        for k, i in enumerate(chunk):
            t = cv2.resize(trim(cv2.imread(f"thumbs/{i}.jpg")), (tw, th))
            cv2.rectangle(t, (0, 0), (30, 20), (0, 0, 0), -1)
            cv2.putText(t, str(k + 1), (3, 15), cv2.FONT_HERSHEY_SIMPLEX, 0.55, (0, 255, 255), 1, cv2.LINE_AA)
            r, c = divmod(k, cols); canvas[r * th:(r + 1) * th, c * tw:(c + 1) * tw] = t
        name = f"{prefix}_{s // (cols * rws) + 1:03d}"
        cv2.imwrite(f"out/{name}.jpg", canvas, [cv2.IMWRITE_JPEG_QUALITY, 85]); keys[name] = chunk
    return keys
f1 = sorted(i for i in fc if fc[i] > 0); f0 = sorted(i for i in fc if fc[i] == 0)
print("with faces", len(f1), "no faces", len(f0), flush=True)
keys = {}; keys.update(sheets(f1, "f", 3, 3, 420, 236)); keys.update(sheets(f0, "z", 5, 4, 252, 142))
json.dump(keys, open("out/keys.json", "w")); json.dump({i: fc.get(i) for i in todo}, open("out/faces.json", "w"))
print("sheets", len(keys), flush=True)
