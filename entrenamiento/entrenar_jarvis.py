#!/usr/bin/env python3
"""
Entrena un detector de palabra clave «Jarvis» compatible con openWakeWord.

Etapas (cada una guarda su resultado en la carpeta de trabajo y se puede repetir por separado):
  descargar        voces de Piper, modelos base de openWakeWord, ruidos ESC-50 y características negativas
  generar          muestras sintéticas con Piper (positivas, palabras parecidas y frases de fondo)
  caracteristicas  mezcla con ruido y eco, y calcula las características de openWakeWord
  entrenar         entrena la red pequeña, la evalúa y exporta jarvis_es.onnx

El modelo resultante tiene la misma entrada que los modelos de openWakeWord: [1, 16, 96].
Las grabaciones propias (opcional) van en <trabajo>/propias/*.wav y nunca se suben al repositorio.
"""
import argparse
import io
import json
import math
import os
import random
import sys
import time
import urllib.request
import wave
import zipfile
from multiprocessing import Pool
from pathlib import Path

import numpy as np

sys.path.insert(0, str(Path(__file__).parent))
import textos  # noqa: E402

SR = 16000
LIENZO = int(2.4 * SR)  # duración de cada mezcla
HF_VOCES = "https://huggingface.co/rhasspy/piper-voices/resolve/main/"
HF_FEATS = "https://huggingface.co/datasets/davidscripka/openwakeword_features/resolve/main/"
OWW = "https://github.com/dscripka/openWakeWord/releases/download/v0.5.1/"

# voz: (idioma, muestras por hablante: positivos, adversarios, frases de fondo, palabras sueltas, frases al azar)
VOCES = {
    "es_AR-daniela-high": ("es", 300, 160, 50, 700, 120),
    "es_ES-davefx-medium": ("es", 220, 120, 50, 500, 100),
    "es_ES-sharvard-medium": ("es", 220, 120, 50, 400, 80),
    "es_ES-carlfm-x_low": ("es", 180, 100, 40, 400, 80),
    "es_ES-mls_10246-low": ("es", 180, 100, 40, 400, 80),
    "es_ES-mls_9972-low": ("es", 180, 100, 40, 400, 80),
    "es_MX-ald-medium": ("es", 220, 120, 50, 500, 100),
    "es_MX-claude-high": ("es", 220, 120, 50, 500, 100),
    "en_US-libritts_r-medium": ("en", 2, 1, 0.2, 2, 0.3),
    "en_US-l2arctic-medium": ("en", 25, 10, 2, 30, 4),
    "en_GB-vctk-medium": ("en", 6, 3, 1, 8, 1),
    "en_GB-aru-medium": ("en", 12, 6, 2, 15, 2),
    "en_GB-alan-medium": ("en", 40, 20, 5, 60, 8),
    "en_GB-northern_english_male-medium": ("en", 40, 20, 5, 60, 8),
    "en_US-ryan-high": ("en", 40, 20, 5, 60, 8),
}


def log(*a):
    print(time.strftime("%H:%M:%S"), *a, flush=True)


def ruta_voz(clave):
    idioma, resto = clave.split("-", 1)
    nombre, calidad = resto.rsplit("-", 1)
    fam = idioma.split("_")[0]
    return f"{fam}/{idioma}/{nombre}/{calidad}/{clave}"


def bajar(url, destino, intentos=4):
    destino = Path(destino)
    if destino.exists() and destino.stat().st_size > 0:
        return destino
    destino.parent.mkdir(parents=True, exist_ok=True)
    for i in range(intentos):
        try:
            tmp = destino.with_suffix(destino.suffix + ".part")
            with urllib.request.urlopen(url, timeout=120) as r, open(tmp, "wb") as f:
                while True:
                    b = r.read(1 << 20)
                    if not b:
                        break
                    f.write(b)
            tmp.rename(destino)
            return destino
        except Exception as e:  # noqa: BLE001
            log("reintento", url, e)
            time.sleep(5 * (i + 1))
    raise RuntimeError(f"no se pudo descargar {url}")


def rango(url, ini, fin):
    req = urllib.request.Request(url, headers={"Range": f"bytes={ini}-{fin - 1}"})
    for i in range(5):
        try:
            with urllib.request.urlopen(req, timeout=300) as r:
                datos = r.read()
            if len(datos) != fin - ini:
                raise RuntimeError(f"rango incompleto {len(datos)} de {fin - ini}")
            return datos
        except Exception as e:  # noqa: BLE001
            log("reintento rango", e)
            time.sleep(5 * (i + 1))
    raise RuntimeError("rango fallido")


# ---------------------------------------------------------------- descargar
def etapa_descargar(t: Path, a):
    for clave in VOCES:
        base = HF_VOCES + ruta_voz(clave)
        bajar(base + ".onnx", t / "voces" / f"{clave}.onnx")
        bajar(base + ".onnx.json", t / "voces" / f"{clave}.onnx.json")
    for f in ("melspectrogram.onnx", "embedding_model.onnx"):
        bajar(OWW + f, t / "oww" / f)

    # Ruidos ambientales (ESC-50, CC BY-NC 3.0), pasados a 16 kHz.
    ruidos = t / "ruidos.npy"
    if not ruidos.exists():
        from scipy.signal import resample_poly
        z = bajar("https://github.com/karolpiczak/ESC-50/archive/refs/heads/master.zip", t / "esc50.zip")
        lista = []
        with zipfile.ZipFile(z) as zf:
            for n in zf.namelist():
                if n.endswith(".wav") and "/audio/" in n:
                    with wave.open(io.BytesIO(zf.read(n))) as w:
                        x = np.frombuffer(w.readframes(w.getnframes()), dtype=np.int16).astype(np.float32)
                        if w.getnchannels() > 1:
                            x = x.reshape(-1, w.getnchannels()).mean(1)
                        x = resample_poly(x, 160, w.getframerate() // 100)
                    lista.append(x.astype(np.int16))
        np.save(ruidos, np.stack([np.resize(x, 5 * SR) for x in lista]))
        z.unlink()
        log("ruidos ESC-50:", len(lista))

    # Validación de falsas alarmas (~11 h) y una parte de las 2000 h de negativos ACAV100M.
    bajar(HF_FEATS + "validation_set_features.npy", t / "validacion_fp.npy")
    url = HF_FEATS + "openwakeword_features_ACAV100M_2000_hrs_16bit.npy"
    for parte in range(a.acav_archivos):
        acav = t / ("acav.npy" if parte == 0 else f"acav_{parte}.npy")
        if acav.exists():
            continue
        cab = rango(url, 0, 4096)
        bio = io.BytesIO(cab)
        ver = np.lib.format.read_magic(bio)
        forma, fortran, dtype = (np.lib.format.read_array_header_1_0 if ver == (1, 0)
                                 else np.lib.format.read_array_header_2_0)(bio)
        off = bio.tell()
        n = forma[0]
        fila = int(np.prod(forma[1:])) * dtype.itemsize
        trozos, por_trozo = a.acav_trozos, a.acav_filas
        log("ACAV", parte, forma, dtype, f"{trozos}x{por_trozo} filas")
        partes = []
        hueco = (n - por_trozo) / max(1, trozos - 1)
        for k in range(trozos):
            # El archivo 0 toma trozos repartidos por todo el conjunto; los siguientes, trozos desplazados.
            ini_f = int(min(n - por_trozo, hueco * k + parte * hueco / a.acav_archivos))
            datos = rango(url, off + ini_f * fila, off + (ini_f + por_trozo) * fila)
            partes.append(np.frombuffer(datos, dtype=dtype).reshape((por_trozo,) + tuple(forma[1:])))
            log("ACAV trozo", k + 1, "de", trozos)
        np.save(acav, np.concatenate(partes).astype(np.float16))


# ---------------------------------------------------------------- generar
def _cargar_piper():
    try:
        from piper_tts import PiperVoice, SynthesisConfig
    except ImportError:
        from piper import PiperVoice, SynthesisConfig
    return PiperVoice, SynthesisConfig


def recortar(x, umbral=0.02):
    """Quita el silencio inicial y final (para saber dónde termina la palabra)."""
    if len(x) == 0:
        return x
    env = np.convolve(np.abs(x), np.ones(160) / 160, mode="same")
    m = env.max()
    if m <= 0:
        return x[:0]
    idx = np.where(env > m * umbral)[0]
    return x[max(0, idx[0] - 160): idx[-1] + 160]


def _trabajo_voz(args):
    clave, hablantes, t, semilla = args
    from scipy.signal import resample_poly
    PiperVoice, SynthesisConfig = _cargar_piper()
    voz = PiperVoice.load(str(t / "voces" / f"{clave}.onnx"))
    sr = voz.config.sample_rate
    idioma, n_pos, n_adv, n_fra, n_pal, n_azar = VOCES[clave]
    rng = random.Random(semilla)
    pos_txt = textos.POSITIVOS_ES if idioma == "es" else textos.POSITIVOS_EN
    adv_txt = textos.ADVERSARIOS_ES if idioma == "es" else textos.ADVERSARIOS_EN
    fra_txt = textos.FRASES_ES if idioma == "es" else textos.FRASES_EN
    salida = {"pos": [], "adv": [], "fra": [], "pal": []}
    pal_txt = textos.palabras(idioma)

    def sintetizar(texto, hablante):
        cfg = SynthesisConfig(speaker_id=hablante, length_scale=rng.uniform(0.75, 1.35),
                              noise_scale=rng.uniform(0.4, 0.9), noise_w_scale=rng.uniform(0.5, 1.0),
                              normalize_audio=True)
        partes = [c.audio_float_array for c in voz.synthesize(texto, syn_config=cfg)]
        if not partes:
            return None
        x = np.concatenate(partes)
        if sr != SR:
            g = math.gcd(SR, sr)
            x = resample_poly(x, SR // g, sr // g)
        x = recortar(x)
        if len(x) < 0.12 * SR or len(x) > 2.0 * SR and " " not in texto:
            return None
        return (np.clip(x, -1, 1) * 32767).astype(np.int16)

    def cantidad(n):
        if n >= 1:
            return int(n)
        return 1 if rng.random() < n else 0

    for h in hablantes:
        etiqueta = f"{clave}#{h if h is not None else 0}"
        for tipo, n, lista in (("pos", n_pos, pos_txt), ("adv", n_adv, adv_txt), ("fra", n_fra, fra_txt),
                               ("pal", n_pal, pal_txt)):
            for _ in range(cantidad(n)):
                if not lista:
                    break
                x = sintetizar(rng.choice(lista), h)
                if x is not None:
                    salida[tipo].append((etiqueta, x))
        for _ in range(cantidad(n_azar)):  # frases sin sentido con palabras frecuentes
            if not pal_txt:
                break
            x = sintetizar(" ".join(rng.choice(pal_txt) for _ in range(rng.randint(3, 8))), h)
            if x is not None:
                salida["fra"].append((etiqueta, x))
    return salida


def etapa_generar(t: Path, a):
    trabajos = []
    for clave in VOCES:
        cfg = json.loads((t / "voces" / f"{clave}.onnx.json").read_text())
        n = cfg.get("num_speakers", 1)
        hablantes = list(range(n)) if n > 1 else [None]
        paso = max(1, math.ceil(len(hablantes) / 8))
        for i in range(0, len(hablantes), paso):
            trabajos.append((clave, hablantes[i:i + paso], t, hash((clave, i)) & 0xFFFF))
    todo = {"pos": [], "adv": [], "fra": [], "pal": []}
    with Pool(a.procesos) as p:
        for k, r in enumerate(p.imap_unordered(_trabajo_voz, trabajos)):
            for tipo in todo:
                todo[tipo].extend(r[tipo])
            log(f"voces {k + 1}/{len(trabajos)}", {x: len(v) for x, v in todo.items()})
    for tipo, lista in todo.items():
        np.save(t / f"tts_{tipo}.npy", np.array([x for _, x in lista], dtype=object), allow_pickle=True)
        (t / f"tts_{tipo}.json").write_text(json.dumps([e for e, _ in lista]))


# ---------------------------------------------------------------- características
class Extractor:
    def __init__(self, t: Path, hilos):
        import onnxruntime as ort
        so = ort.SessionOptions()
        so.intra_op_num_threads = hilos
        so.inter_op_num_threads = 1
        self.mel = ort.InferenceSession(str(t / "oww" / "melspectrogram.onnx"), so, providers=["CPUExecutionProvider"])
        self.emb = ort.InferenceSession(str(t / "oww" / "embedding_model.onnx"), so, providers=["CPUExecutionProvider"])
        self.mi = self.mel.get_inputs()[0].name
        self.ei = self.emb.get_inputs()[0].name

    def embeddings(self, lote):
        """lote: int16 [B, N] -> float32 [B, W, 96]; la ventana j termina en la muestra fin_muestra(j)."""
        x = lote.astype(np.float32)
        mels = self.mel.run(None, {self.mi: x})[0][:, 0] / 10.0 + 2.0  # [B, F, 32]
        b, f, _ = mels.shape
        w = (f - 76) // 8 + 1
        ventanas = np.stack([mels[:, j * 8: j * 8 + 76] for j in range(w)], axis=1)  # [B, W, 76, 32]
        ventanas = ventanas.reshape(b * w, 76, 32, 1).astype(np.float32)
        salida = []
        for i in range(0, len(ventanas), 512):
            salida.append(self.emb.run(None, {self.ei: ventanas[i:i + 512]})[0].reshape(-1, 96))
        return np.concatenate(salida).reshape(b, w, 96)


def fin_muestra(j):
    """Última muestra de audio que ve el embedding j (marcos de 10 ms, ventana de 25 ms)."""
    return (j * 8 + 75) * 160 + 400


def rir_sintetica(rng):
    rt60 = rng.uniform(0.15, 0.7)
    n = int(rt60 * SR)
    t = np.arange(n) / SR
    h = rng.standard_normal(n) * np.exp(-6.9 * t / rt60)
    h[0] = 1.0
    return h / np.sqrt((h ** 2).sum())


def ruido_color(rng, n):
    blanco = rng.standard_normal(n)
    exp = rng.choice([0.0, 1.0, 2.0])
    if exp == 0:
        return blanco
    esp = np.fft.rfft(blanco)
    f = np.arange(len(esp)) + 1.0
    return np.fft.irfft(esp / f ** (exp / 2), n)


def ruido_vehiculo(rng, n):
    """Ruido de colectivo/auto sintético: motor (zumbido grave con armónicos que varía), rodadura y traqueteos."""
    from scipy.ndimage import uniform_filter1d
    t = np.arange(n) / SR
    f0 = rng.uniform(22, 65) * (1 + 0.08 * np.sin(2 * np.pi * rng.uniform(0.05, 0.4) * t + rng.uniform(0, 6.3)))
    fase = 2 * np.pi * np.cumsum(f0) / SR
    motor = sum(rng.uniform(0.2, 1.0) / k * np.sin(k * fase + rng.uniform(0, 6.3)) for k in range(1, 9))
    marron = np.cumsum(rng.standard_normal(n)); marron -= uniform_filter1d(marron, 801)
    rosa = ruido_color(rng, n)
    from scipy.signal import butter, lfilter
    b, a_ = butter(2, rng.uniform(300, 1500), btype="low", fs=SR)
    rodadura = lfilter(b, a_, rosa)
    x = motor / (np.abs(motor).max() + 1e-9) * rng.uniform(0.3, 1.0) + marron / (np.abs(marron).max() + 1e-9) * rng.uniform(0.3, 1.0) \
        + rodadura / (np.abs(rodadura).max() + 1e-9) * rng.uniform(0.2, 0.8)
    for _ in range(int(rng.integers(0, 6))):  # traqueteos y golpes
        i = int(rng.integers(0, n)); m = int(rng.integers(200, 3000))
        x[i:i + m] += rng.standard_normal(min(m, n - i)) * np.exp(-np.arange(min(m, n - i)) / (m / 4)) * rng.uniform(0.3, 1.5)
    return x.astype(np.float32)


def canal_telefono(rng, x):
    """Micrófono de auricular Bluetooth (SCO): banda de teléfono a 8 kHz (o 16 kHz en mSBC) y compresión."""
    from scipy.signal import butter, lfilter, resample_poly
    if rng.random() < 0.6:
        x = resample_poly(resample_poly(x, 1, 2), 2, 1)[: len(x)]
        b, a_ = butter(4, [rng.uniform(200, 400), rng.uniform(3200, 3600)], btype="band", fs=SR)
    else:
        b, a_ = butter(4, [rng.uniform(80, 250), rng.uniform(6000, 7500)], btype="band", fs=SR)
    x = lfilter(b, a_, x)
    if rng.random() < 0.5:  # reducción de ruido/compresión del auricular
        k = rng.uniform(2, 6)
        x = np.tanh(k * x / (np.abs(x).max() + 1e-9)) / np.tanh(k)
    return x.astype(np.float32)


class Mezclador:
    def __init__(self, t: Path, rng):
        self.rng = rng
        self.ruidos = np.load(t / "ruidos.npy").astype(np.float32) / 32768
        fra = t / "tts_fra.npy"
        self.charla = [x.astype(np.float32) / 32768 for x in np.load(fra, allow_pickle=True)] if fra.exists() else []

    def fondo(self, n):
        r = self.rng
        tipo = r.random()
        if r.random() < 0.25:  # colectivo, auto, calle
            x = ruido_vehiculo(r, n)
            if self.charla and r.random() < 0.4:  # gente hablando en el colectivo
                c = self.charla[r.integers(len(self.charla))]
                pos = int(r.integers(0, max(1, n - len(c))))
                y = np.zeros(n, np.float32); y[pos:pos + len(c)] = c[: n - pos]
                x = x / (np.abs(x).max() + 1e-9) + y / (np.abs(y).max() + 1e-9) * r.uniform(0.1, 0.5)
        elif tipo < 0.45:
            x = self.ruidos[r.integers(len(self.ruidos))]
            ini = r.integers(0, max(1, len(x) - n))
            x = np.resize(x[ini:ini + n], n)
        elif tipo < 0.75 and self.charla:  # habla de fondo, como una TV
            x = np.zeros(n, np.float32)
            pos = int(r.integers(-SR, SR // 2))
            while pos < n:
                c = self.charla[r.integers(len(self.charla))]
                a, b = max(0, pos), min(n, pos + len(c))
                if b > a:
                    x[a:b] += c[a - pos: b - pos]
                pos += len(c) + int(r.integers(0, SR // 2))
        else:
            x = ruido_color(r, n).astype(np.float32)
        return x

    def mezclar(self, voz, fin):
        """Coloca `voz` (int16) para que termine en la muestra `fin` de un lienzo y añade ruido y eco."""
        r = self.rng
        v = voz.astype(np.float32) / 32768
        if r.random() < 0.5:
            h = rir_sintetica(r)
            v = np.convolve(v, h)[: len(v) + len(h) // 3]
        if r.random() < 0.3:  # micrófono de teléfono: recorta graves y agudos
            from scipy.signal import butter, lfilter
            b, a_ = butter(2, [r.uniform(80, 300), r.uniform(3500, 7500)], btype="band", fs=SR)
            v = lfilter(b, a_, v)
        lienzo = np.zeros(LIENZO, np.float32)
        ini = fin - len(v)
        a0, b0 = max(0, ini), min(LIENZO, fin)
        lienzo[a0:b0] = v[a0 - ini: b0 - ini]
        return self._final(lienzo, voz_rms=np.sqrt((v ** 2).mean() + 1e-12))

    def solo_fondo(self):
        return self._final(np.zeros(LIENZO, np.float32), voz_rms=None)

    def _final(self, lienzo, voz_rms):
        r = self.rng
        if voz_rms is None or r.random() < 0.85:
            f = self.fondo(LIENZO)
            f_rms = np.sqrt((f ** 2).mean() + 1e-12)
            if voz_rms is None:
                lienzo = lienzo + f / f_rms * 0.05
            else:
                snr = r.uniform(-5, 25) if r.random() < 0.3 else r.uniform(-2, 25)
                lienzo = lienzo + f / f_rms * voz_rms / (10 ** (snr / 20))
        if r.random() < 0.3:  # todo pasa por el micrófono del auricular Bluetooth
            lienzo = canal_telefono(r, lienzo)
        pico = np.abs(lienzo).max() + 1e-9
        nivel = 10 ** (r.uniform(-35, -2) / 20)
        return (np.clip(lienzo / pico * nivel, -1, 1) * 32767).astype(np.int16)


def ventanas_fin(fin, w, desplazamientos):
    j0 = next((j for j in range(w) if fin_muestra(j) >= fin + int(0.03 * SR)), w - 1)
    return [j0 + d for d in desplazamientos if 15 <= j0 + d < w]


def etapa_caracteristicas(t: Path, a):
    rng = np.random.default_rng(1234)
    ext = Extractor(t, a.procesos)
    mez = Mezclador(t, rng)

    def es_validacion(etiqueta):
        clave, h = etiqueta.split("#")
        return clave in ("es_MX-claude-high",) or (clave == "es_ES-sharvard-medium" and h == "1") or \
            (clave.startswith("en_") and int(h) % 10 == 3)

    grupos = {}

    def agregar(nombre, feats):
        grupos.setdefault(nombre, []).append(feats.astype(np.float16))

    def procesar(clips, etiquetas, rondas, tipo):
        lote, info = [], []

        def vaciar():
            if not lote:
                return
            emb = ext.embeddings(np.stack(lote))
            w = emb.shape[1]
            for e, (fin, val) in zip(emb, info):
                destino = f"{tipo}_{'val' if val else 'tr'}"
                if fin is None:  # solo fondo: dos ventanas al azar
                    for j in rng.integers(15, w, 2):
                        agregar(destino, e[j - 15: j + 1][None])
                else:
                    js = ventanas_fin(fin, w, (0, 1, 2) if tipo != "neg" else (-3, 0, 2, 5))
                    if tipo == "neg":
                        js = js + [int(j) for j in rng.integers(15, w, 2)]
                    for j in js:
                        agregar(destino, e[j - 15: j + 1][None])
            lote.clear(); info.clear()

        for x, et in zip(clips, etiquetas):
            val = es_validacion(et) if "#" in et else rng.random() < 0.2
            for _ in range(rondas):
                if x is None:
                    lote.append(mez.solo_fondo()); info.append((None, val))
                else:
                    fin = int(rng.uniform(LIENZO - 0.6 * SR, LIENZO - 0.3 * SR))
                    lote.append(mez.mezclar(x, fin)); info.append((fin, val))
                if len(lote) >= 64:
                    vaciar()
        vaciar()

    pos = np.load(t / "tts_pos.npy", allow_pickle=True)
    pos_et = json.loads((t / "tts_pos.json").read_text())
    log("positivos TTS:", len(pos))
    procesar(pos, pos_et, a.rondas, "pos")

    propias = sorted((t / "propias").glob("*.wav")) if (t / "propias").exists() else []
    if propias:
        clips, ets = [], []
        for p in propias:
            with wave.open(str(p)) as w:
                assert w.getframerate() == SR and w.getnchannels() == 1, f"{p}: hace falta 16 kHz mono"
                x = np.frombuffer(w.readframes(w.getnframes()), dtype=np.int16).astype(np.float32) / 32768
            x = recortar(x)
            clips.append((x * 32767).astype(np.int16)); ets.append("propia")
        log("grabaciones propias:", len(clips))
        procesar(clips, ets, a.rondas * 10, "pos")

    adv = np.load(t / "tts_adv.npy", allow_pickle=True)
    adv_et = json.loads((t / "tts_adv.json").read_text())
    log("adversarios TTS:", len(adv))
    procesar(adv, adv_et, 2, "neg")
    fra = np.load(t / "tts_fra.npy", allow_pickle=True)
    fra_et = json.loads((t / "tts_fra.json").read_text())
    procesar(fra, fra_et, 2, "neg")
    if (t / "tts_pal.npy").exists():
        pal = np.load(t / "tts_pal.npy", allow_pickle=True)
        pal_et = json.loads((t / "tts_pal.json").read_text())
        log("palabras sueltas TTS:", len(pal))
        procesar(pal, pal_et, 1, "neg")
    procesar([None] * a.fondos, ["fondo"] * a.fondos, 1, "neg")

    for nombre, lista in grupos.items():
        arr = np.concatenate(lista)
        np.save(t / f"feat_{nombre}.npy", arr)
        log("características", nombre, arr.shape)


def recortar_voz(x):
    """Recorte para grabaciones reales con ruido de fondo: compara la energía con el piso de ruido."""
    n = len(x) // 160
    db = 20 * np.log10(np.sqrt((x[: n * 160].reshape(n, 160) ** 2).mean(1)) + 1e-9)
    piso, pico = np.percentile(db, 20), db.max()
    voz = np.where(db > max(piso + 12, pico - 30))[0]
    if len(voz) == 0 or voz[-1] >= n - 3 or (voz[-1] - voz[0]) < 15:
        return None  # sin voz, cortada al final o demasiado corta
    return x[max(0, voz[0] * 160 - 800): min(len(x), voz[-1] * 160 + 160 + 800)]


def etapa_propias(t: Path, a):
    """Solo las grabaciones del usuario (<trabajo>/propias/*.wav): se procesan aquí y nunca se publican."""
    rng = np.random.default_rng(99)
    ext = Extractor(t, a.procesos)
    mez = Mezclador(t, rng)
    rutas = sorted((t / "propias").glob("*.wav"))
    assert rutas, "no hay grabaciones en propias/"
    orden = rng.permutation(len(rutas))
    val = set(orden[: max(1, len(rutas) // 5)].tolist())
    salida = {"tr": [], "val": []}
    for i, p in enumerate(rutas):
        with wave.open(str(p)) as w:
            assert w.getframerate() == SR and w.getnchannels() == 1, f"{p}: hace falta 16 kHz mono"
            x = np.frombuffer(w.readframes(w.getnframes()), dtype=np.int16).astype(np.float32) / 32768
        x = recortar_voz(x)
        if x is None:
            log("grabación descartada:", p.name)
            continue
        voz = (x * 32767).astype(np.int16)
        lote, fines = [], []
        for _ in range(a.rondas_propias):
            fin = int(rng.uniform(LIENZO - 0.6 * SR, LIENZO - 0.3 * SR))
            lote.append(mez.mezclar(voz, fin)); fines.append(fin)
        emb = ext.embeddings(np.stack(lote))
        w_ = emb.shape[1]
        for e, fin in zip(emb, fines):
            for j in ventanas_fin(fin, w_, (0, 1, 2)):
                salida["val" if i in val else "tr"].append(e[j - 15: j + 1].astype(np.float16))
    for k, v in salida.items():
        np.save(t / f"feat_propia_{k}.npy", np.stack(v))
        log("propias", k, len(v) // 3, "mezclas")


# ---------------------------------------------------------------- entrenar
def falsas_por_hora(puntuaciones, umbral, refractario=25):
    idx = np.where(puntuaciones >= umbral)[0]
    n, ultimo = 0, -10 ** 9
    for i in idx:
        if i - ultimo > refractario:
            n += 1
            ultimo = i
    horas = len(puntuaciones) * 0.08 / 3600
    return n / horas


class Varios:
    """Varios .npy abiertos sin cargarlos en memoria, vistos como un solo arreglo."""

    def __init__(self, rutas):
        self.partes = [np.load(r, mmap_mode="r") for r in rutas]
        self.lim = np.cumsum([0] + [len(x) for x in self.partes])
        self.shape = (int(self.lim[-1]),) + self.partes[0].shape[1:]

    def __len__(self):
        return self.shape[0]

    def __getitem__(self, idx):
        idx = np.asarray(idx)
        orden = np.argsort(idx, kind="stable")
        salida = np.empty((len(idx),) + self.shape[1:], dtype=self.partes[0].dtype)
        cual = np.searchsorted(self.lim, idx[orden], side="right") - 1
        for k, parte in enumerate(self.partes):
            sel = orden[cual == k]
            if len(sel):
                salida[sel] = parte[idx[sel] - self.lim[k]]
        return salida


UMBRALES = sorted(set([round(float(x), 3) for x in np.arange(0.1, 0.95, 0.1)] +
                      [float(1 / (1 + np.exp(-z))) for z in np.linspace(2.5, 16, 55)]))
TABLA = [0.3, 0.5, 0.7, 0.9]


def etapa_entrenar(t: Path, a):
    import torch
    from torch import nn
    torch.set_num_threads(a.procesos)
    torch.manual_seed(0)
    rng = np.random.default_rng(0)

    def cargar(n):
        p = t / f"feat_{n}.npy"
        return np.load(p) if p.exists() else np.zeros((0, 16, 96), np.float16)

    pos_tr, pos_val = cargar("pos_tr"), cargar("pos_val")
    prop_tr, prop_val = cargar("propia_tr"), cargar("propia_val")
    neg_tr, neg_val = cargar("neg_tr"), cargar("neg_val")
    acav = Varios(sorted(t.glob("acav*.npy")))
    val_fp = np.load(t / "validacion_fp.npy").astype(np.float32)
    if val_fp.ndim == 2:  # secuencia continua de embeddings -> ventanas de 16
        from numpy.lib.stride_tricks import sliding_window_view
        val_fp = sliding_window_view(val_fp, (16, 96))[:, 0]  # vista, sin copiar
    log("datos:", "pos", pos_tr.shape, pos_val.shape, "neg", neg_tr.shape, neg_val.shape,
        "acav", acav.shape, "fp", val_fp.shape)

    modelo = nn.Sequential(
        nn.Flatten(),
        nn.Linear(16 * 96, a.ancho), nn.LayerNorm(a.ancho), nn.ReLU(),
        nn.Linear(a.ancho, a.ancho), nn.LayerNorm(a.ancho), nn.ReLU(),
        nn.Linear(a.ancho, 1), nn.Sigmoid(),
    )
    opt = torch.optim.Adam(modelo.parameters(), lr=a.lr)
    sched = torch.optim.lr_scheduler.OneCycleLR(opt, max_lr=a.lr, total_steps=a.pasos, pct_start=0.1)

    def puntuar(x):
        modelo.eval()
        out = []
        with torch.no_grad():
            for i in range(0, len(x), 8192):
                out.append(modelo(torch.from_numpy(np.asarray(x[i:i + 8192], dtype=np.float32))).numpy().ravel())
        modelo.train()
        return np.concatenate(out) if out else np.zeros(0)

    def evaluar():
        sp, sn, sf = puntuar(pos_val), puntuar(neg_val), puntuar(val_fp)
        # Cada grabación positiva aporta 3 ventanas seguidas; en el teléfono basta con que una pase el umbral.
        spc = sp[: len(sp) // 3 * 3].reshape(-1, 3).max(1) if len(sp) >= 3 else sp
        spp = puntuar(prop_val)
        sppc = spp[: len(spp) // 3 * 3].reshape(-1, 3).max(1) if len(spp) >= 3 else spp
        r = {}
        for u in UMBRALES:
            r[u] = dict(acierto=float((spc >= u).mean()) if len(spc) else 0.0,
                        acierto_propias=float((sppc >= u).mean()) if len(sppc) else None,
                        adversarios=float((sn >= u).mean()) if len(sn) else 0.0,
                        fp_hora=falsas_por_hora(sf, u))
        # Punto de trabajo: el umbral más bajo con a lo sumo `fp_objetivo` falsas alarmas por hora.
        ok = [u for u in UMBRALES if r[u]["fp_hora"] <= a.fp_objetivo]
        op = ok[0] if ok else UMBRALES[-1]
        return r, op

    bce = nn.BCELoss(reduction="none")
    mejor, mejor_estado, historial = -1e9, None, []
    nb_pos, nb_neg, nb_acav = a.lote // 4, a.lote // 4, a.lote // 2
    dificiles = None  # negativos ACAV que el modelo puntúa alto (minería de ejemplos difíciles)
    for paso in range(1, a.pasos + 1):
        if a.mineria and paso % 1000 == 0:
            muestra = np.sort(rng.choice(len(acav), min(len(acav), 80000), replace=False))
            sc = puntuar(acav[muestra])
            dificiles = muestra[np.argsort(sc)[-4000:]]
        ip = rng.integers(0, len(pos_tr), nb_pos)
        ineg = rng.integers(0, len(neg_tr), nb_neg)
        if len(prop_tr):  # un tercio de los positivos, con la voz del usuario
            n_p = nb_pos // 3
            xp = np.concatenate([pos_tr[ip[n_p:]], prop_tr[rng.integers(0, len(prop_tr), n_p)]])
        else:
            xp = pos_tr[ip]
        if dificiles is not None:
            ia = np.sort(np.concatenate([rng.integers(0, len(acav), nb_acav // 2),
                                         rng.choice(dificiles, nb_acav - nb_acav // 2)]))
        else:
            ia = np.sort(rng.integers(0, len(acav), nb_acav))
        x = np.concatenate([xp, neg_tr[ineg], acav[ia]]).astype(np.float32)
        y = np.concatenate([np.ones(nb_pos), np.zeros(nb_neg + nb_acav)]).astype(np.float32)
        x += rng.normal(0, 0.02, x.shape).astype(np.float32) * (rng.random() < 0.5)
        peso_neg = 1 + (a.peso_neg - 1) * min(1.0, paso / (0.6 * a.pasos))
        w = np.where(y > 0, 1.0, peso_neg).astype(np.float32)
        pred = modelo(torch.from_numpy(x)).squeeze(1)
        perdida = (bce(pred, torch.from_numpy(y)) * torch.from_numpy(w)).mean()
        opt.zero_grad()
        perdida.backward()
        opt.step()
        sched.step()
        if paso % a.cada == 0 or paso == a.pasos:
            r, op = evaluar()
            v = r[op]
            puntaje = v["acierto"] - v["adversarios"] + (v["acierto_propias"] or 0.0)
            historial.append(dict(paso=paso, perdida=float(perdida), peso_neg=peso_neg, umbral=op, en_umbral=v))
            log(f"paso {paso} pérdida {float(perdida):.4f} | umbral {op} -> acierto {v['acierto']:.3f} "
                f"propias {v['acierto_propias']} advers {v['adversarios']:.3f} fp/h {v['fp_hora']:.2f} | u=0.5: acierto {r[0.5]['acierto']:.3f} "
                f"fp/h {r[0.5]['fp_hora']:.2f}")
            if puntaje > mejor and paso >= a.pasos * 0.3:
                mejor = puntaje
                mejor_estado = {k: v.clone() for k, v in modelo.state_dict().items()}
    if mejor_estado is not None:
        modelo.load_state_dict(mejor_estado)
    final, op = evaluar()
    modelo.eval()

    salida = t / "salida"
    salida.mkdir(exist_ok=True)
    onnx_path = salida / "jarvis_es.onnx"
    # El umbral elegido se integra en el modelo: una puntuación igual a `op` sale como 0,5 (el umbral de la app).
    desplazamiento = math.log(op / (1 - op))

    class ConUmbral(nn.Module):
        def __init__(self, m):
            super().__init__()
            self.m = m

        def forward(self, x):
            return torch.sigmoid(self.m[:-1](x) - desplazamiento)

    exportable = ConUmbral(modelo).eval()
    torch.onnx.export(exportable, torch.zeros(1, 16, 96), str(onnx_path), input_names=["x"], output_names=["y"],
                      dynamic_axes={"x": {0: "lote"}, "y": {0: "lote"}}, opset_version=13, dynamo=False)
    import onnxruntime as ort
    s = ort.InferenceSession(str(onnx_path), providers=["CPUExecutionProvider"])
    prueba = np.asarray(pos_val[:32] if len(pos_val) else pos_tr[:32], dtype=np.float32)
    with torch.no_grad():
        ref = exportable(torch.from_numpy(prueba)).numpy().ravel()
    dif = np.abs(s.run(None, {"x": prueba})[0].ravel() - ref).max()
    log("comprobación ONNX vs torch, diferencia máx:", dif)
    assert dif < 1e-4

    metricas = dict(umbral_integrado=op, final={f"{k:.6g}": v for k, v in final.items()}, historial=historial,
                    datos=dict(pos_tr=len(pos_tr), pos_val=len(pos_val), neg_tr=len(neg_tr), neg_val=len(neg_val),
                               acav=int(acav.shape[0]), horas_fp=len(val_fp) * 0.08 / 3600),
                    parametros=vars(a) | {"trabajo": str(t)})
    (salida / "metricas.json").write_text(json.dumps(metricas, indent=1, ensure_ascii=False))
    lineas = [f"Umbral integrado en el modelo: {op} (en la app equivale a 0,5)",
              "umbral | acierto (voces no vistas) | adversarios activados | falsas alarmas/hora"]
    for u, v in final.items():
        if u not in TABLA and u != op:
            continue
        marca = "  <== elegido" if u == op else ""
        prop = "" if v.get("acierto_propias") is None else f" | tu voz (no vista) {v['acierto_propias'] * 100:.1f} %"
        lineas.append(f"{u:.6g} | {v['acierto'] * 100:.1f} % | {v['adversarios'] * 100:.1f} % | {v['fp_hora']:.2f}{prop}{marca}")
    (salida / "resumen.txt").write_text("\n".join(lineas) + "\n")
    print("\n".join(lineas))


def main():
    p = argparse.ArgumentParser()
    p.add_argument("etapas", nargs="+", choices=["descargar", "generar", "caracteristicas", "propias", "entrenar"])
    p.add_argument("--trabajo", default="trabajo")
    p.add_argument("--procesos", type=int, default=os.cpu_count() or 2)
    p.add_argument("--acav-trozos", type=int, default=6)
    p.add_argument("--acav-filas", type=int, default=80000)
    p.add_argument("--acav-archivos", type=int, default=3)
    p.add_argument("--rondas", type=int, default=2)
    p.add_argument("--rondas-propias", type=int, default=40)
    p.add_argument("--fondos", type=int, default=3000)
    p.add_argument("--pasos", type=int, default=40000)
    p.add_argument("--lote", type=int, default=512)
    p.add_argument("--lr", type=float, default=1e-3)
    p.add_argument("--ancho", type=int, default=96)
    p.add_argument("--peso-neg", type=float, default=1000.0)
    p.add_argument("--cada", type=int, default=2500)
    p.add_argument("--mineria", type=int, default=1)
    p.add_argument("--fp-objetivo", type=float, default=1.0)
    a = p.parse_args()
    t = Path(a.trabajo)
    t.mkdir(parents=True, exist_ok=True)
    for e in a.etapas:
        log("== etapa", e)
        globals()[f"etapa_{e}"](t, a)
    log("listo")


if __name__ == "__main__":
    main()
