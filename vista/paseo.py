#!/usr/bin/env python3
"""Prepara los videos de un paseo para verlos en la vista previa como si fueran la cámara en vivo.
    python3 vista/paseo.py <carpeta files del USB> "1 Nombre"=<carpeta del tramo> …
Deja en vista/datos/videos (no se sube) un .mp4 con las cuatro cámaras apiladas, como las entrega la radio, y un .json con lo que decía el carro en cada momento."""
import glob, json, os, re, subprocess, sys
AQUI = os.path.join(os.path.dirname(os.path.abspath(__file__)), "datos/videos"); os.makedirs(AQUI, exist_ok=True)
base = sys.argv[1]; RELOJ = .3   # el reloj del registro va 0,3 s detrás del video
M = {0: "D", 1: "S", 8: "N", 16: "R", 32: "P"}; ev = []
for l in open(os.path.join(base, "obd.txt"), errors="replace"):
    m = re.match(r"(\d+):(\d+):([\d.]+)  (\w{3}) ([0-9A-F]+)$", l.strip())
    if not m: continue
    t = int(m[1]) * 3600 + int(m[2]) * 60 + float(m[3]); b = bytes.fromhex(m[5]) if len(m[5]) % 2 == 0 else b""
    if m[4] == "0B4" and len(b) > 6: ev.append((t, "velocidad", round((b[5] << 8 | b[6]) / 100)))
    elif m[4] == "3BC" and len(b) > 1 and b[1] in M: ev.append((t, "marcha", M[b[1]]))
    elif m[4] == "614" and len(b) > 3: ev.append((t, "direccional", {1: "Izquierda", 2: "Derecha"}.get(b[3] >> 4 & 3, "Apagada")))
    elif m[4] == "224" and b: ev.append((t, "freno", bool(b[0] >> 5 & 1)))
for a in sys.argv[2:]:
    n, tr = a.split("="); d = glob.glob(os.path.join(base, "video/*", tr))[0]; h = list(map(int, tr[:8].split("-"))); t0 = h[0] * 3600 + h[1] * 60 + h[2] + RELOJ
    antes = {"velocidad": 0, "marcha": "D", "direccional": "Apagada", "freno": False}
    for t, k, v in ev:
        if t <= t0: antes[k] = v
    json.dump([[0, antes]] + [[round(t - t0, 2), {k: v}] for t, k, v in ev if t0 < t < t0 + 200], open(os.path.join(AQUI, n + ".json"), "w"))
    f = os.path.join(AQUI, n + ".mp4")
    if not os.path.exists(f):
        e = [x for c in ("atras", "izquierda", "derecha", "adelante") for x in ("-i", os.path.join(d, c + ".ts"))]
        subprocess.run(["ffmpeg", "-v", "error", "-y", *e, "-filter_complex", "[0:v][1:v][2:v][3:v]vstack=4,format=yuv420p", "-fps_mode", "vfr", "-an", "-c:v", "libx264", "-preset", "veryfast", "-profile:v", "baseline", "-crf", "20", "-g", "12", "-movflags", "+faststart", f], stderr=subprocess.DEVNULL, check=True)
    print(n)
