import os, json, subprocess, urllib.request
import cv2, numpy as np
CH = {"UCkefXKtInZ9PLsoGRtml2FQ": "Professor Messer", "UC8butISFwT-Wl7EV0hUK0BQ": "freeCodeCamp.org",
      "UC4SVo0Ue36XCfOyb5Lh1viQ": "Bro Code", "UCCezIgC97PvUuR4_gbFUs5g": "Corey Schafer"}
os.makedirs("out", exist_ok=True)
for cid, name in CH.items():
    r = subprocess.run(["yt-dlp", "--skip-download", "--dump-single-json", "--playlist-items", "0",
                        f"https://www.youtube.com/channel/{cid}"], capture_output=True, text=True)
    try: d = json.loads(r.stdout)
    except Exception: print(name, "no json", r.stderr[-300:]); continue
    th = d.get("thumbnails") or []
    av = [t for t in th if t.get("id") == "avatar_uncropped"] or [t for t in th if (t.get("width") or 0) == (t.get("height") or 1) and t.get("url")]
    print(name, "avatar candidates", len(av), [t.get("id") for t in th][:6], flush=True)
    if not av: continue
    url = av[-1]["url"]
    try:
        req = urllib.request.Request(url, headers={"User-Agent": "Mozilla/5.0"})
        data = urllib.request.urlopen(req, timeout=30).read()
        im = cv2.imdecode(np.frombuffer(data, np.uint8), 1)
        im = cv2.resize(im, (192, 192), interpolation=cv2.INTER_AREA)
        cv2.imwrite(f"out/{cid}.jpg", im, [cv2.IMWRITE_JPEG_QUALITY, 88])
        print(" saved", cid, im.shape, flush=True)
    except Exception as e:
        print(" failed", name, e, flush=True)
