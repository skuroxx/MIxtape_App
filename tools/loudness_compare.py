#!/usr/bin/env python3
"""Loudness comparison of captures of the SAME track played by different players (BS.1770-4 / EBU R128).

  python3 tools/loudness_compare.py mixtape.wav lastwave.wav simpmusic.wav [--ref mixtape.wav] [--align]

Per capture: integrated loudness (LUFS, gated), loudness range (LU), short-term max (LUFS), sample peak and true
peak (dBFS, 4x oversampled), crest (peak-to-loudness, PLR). Then, level-matched to the reference's integrated loudness
by a plain gain, what each player would have peaked at, so loudness and headroom differences are separated:
  * a player that is "louder" but has the same loudness after matching only has a different gain;
  * a player whose matched true peak is lower / crest is smaller is compressing or limiting harder.
--align cross-correlates each capture to the reference first and trims both to the common span, so every file
measures the same audio (start offsets and different lengths otherwise skew integrated loudness).

HOW TO CAPTURE (so the comparison is fair): same track file/stream, same device and output route, system volume fixed,
all EQ / bass / effects off in every player, same normalisation setting (ReplayGain / loudness normalisation either off
everywhere, or on everywhere), and capture digitally (USB audio loopback, Android internal-audio recorder or a device
with a loopback) rather than with a microphone. Record the whole track. 16/24-bit or float WAV.
"""
import argparse, sys, wave
import numpy as np
from scipy import signal


def read_wav(path):
    try:
        import soundfile as sf  # optional: float / 24-bit / flac
        x, sr = sf.read(path, always_2d=True, dtype="float64")
        return x, sr
    except ImportError:
        pass
    with wave.open(path, "rb") as w:
        ch, sw, sr, n = w.getnchannels(), w.getsampwidth(), w.getframerate(), w.getnframes()
        raw = w.readframes(n)
    if sw == 2:
        x = np.frombuffer(raw, "<i2").astype(np.float64) / 32768.0
    elif sw == 3:
        b = np.frombuffer(raw, np.uint8).reshape(-1, 3).astype(np.int32)
        v = b[:, 0] | (b[:, 1] << 8) | (b[:, 2] << 16)
        v = np.where(v & 0x800000, v - 0x1000000, v)
        x = v.astype(np.float64) / 8388608.0
    elif sw == 4:
        x = np.frombuffer(raw, "<i4").astype(np.float64) / 2147483648.0
    else:
        raise SystemExit(f"{path}: unsupported sample width {sw} (install soundfile for float WAV)")
    return x.reshape(-1, ch), sr


def k_weight(x, sr):
    """BS.1770-4 K-weighting (shelving + RLB high-pass), coefficients derived for any sample rate."""
    f0, G, Q = 1681.974450955533, 3.999843853973347, 0.7071752369554196
    K = np.tan(np.pi * f0 / sr); Vh = 10 ** (G / 20); Vb = Vh ** 0.4996667741545416
    a0 = 1 + K / Q + K * K
    shelf_b = [(Vh + Vb * K / Q + K * K) / a0, 2 * (K * K - Vh) / a0, (Vh - Vb * K / Q + K * K) / a0]
    shelf_a = [1, 2 * (K * K - 1) / a0, (1 - K / Q + K * K) / a0]
    f0, Q = 38.13547087602444, 0.5003270373238773
    K = np.tan(np.pi * f0 / sr); a0 = 1 + K / Q + K * K
    hp_b, hp_a = [1, -2, 1], [1, 2 * (K * K - 1) / a0, (1 - K / Q + K * K) / a0]
    return signal.lfilter(hp_b, hp_a, signal.lfilter(shelf_b, shelf_a, x, axis=0), axis=0)


CH_WEIGHT = np.array([1.0, 1.0, 1.0, 0.0, 1.41, 1.41])  # L R C LFE Ls Rs; other layouts: 1.0


def block_loudness(y, sr, win_s, hop_s):
    n, ch = y.shape
    w = CH_WEIGHT[:ch] if ch <= 6 else np.ones(ch)
    if ch == 2: w = np.ones(2)
    win, hop = int(round(win_s * sr)), int(round(hop_s * sr))
    if n < win: return np.array([])
    p = (y * y) @ w
    c = np.concatenate([[0], np.cumsum(p)])
    starts = np.arange(0, n - win + 1, hop)
    ms = (c[starts + win] - c[starts]) / win
    return -0.691 + 10 * np.log10(np.maximum(ms, 1e-20))


def integrated(y, sr):
    ml = block_loudness(y, sr, 0.4, 0.1)
    if ml.size == 0: return -np.inf
    ml = ml[ml > -70]
    if ml.size == 0: return -np.inf
    rel = -0.691 + 10 * np.log10(np.mean(10 ** ((ml + 0.691) / 10))) - 10
    g = ml[ml > rel]
    return -0.691 + 10 * np.log10(np.mean(10 ** ((g + 0.691) / 10))) if g.size else -np.inf


def lra(y, sr):
    st = block_loudness(y, sr, 3.0, 1.0)
    st = st[st > -70]
    if st.size < 2: return 0.0
    rel = -0.691 + 10 * np.log10(np.mean(10 ** ((st + 0.691) / 10))) - 20
    st = st[st > rel]
    return float(np.percentile(st, 95) - np.percentile(st, 10)) if st.size > 1 else 0.0


def true_peak_db(x):
    up = signal.resample_poly(x, 4, 1, axis=0)
    return 20 * np.log10(max(np.max(np.abs(up)), 1e-12))


def measure(x, sr):
    y = k_weight(x, sr)
    st = block_loudness(y, sr, 3.0, 1.0)
    return dict(lufs=integrated(y, sr), lra=lra(y, sr), st_max=float(st.max()) if st.size else -np.inf,
                sample_peak=20 * np.log10(max(np.max(np.abs(x)), 1e-12)), true_peak=true_peak_db(x))


def align(ref, x, sr):
    """Shift [x] so it lines up with [ref] (mono mix, FFT cross-correlation); returns both trimmed to the common span."""
    a, b = ref.mean(1), x.mean(1)
    m = min(len(a), len(b), 60 * sr)  # the first minute is plenty
    cc = signal.fftconvolve(a[:m], b[:m][::-1], mode="full")
    lag = int(np.argmax(cc)) - (m - 1)  # >0: x starts later than ref
    r0, x0 = (lag, 0) if lag > 0 else (0, -lag)
    n = min(len(ref) - r0, len(x) - x0)
    return ref[r0:r0 + n], x[x0:x0 + n], lag


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("files", nargs="+"); ap.add_argument("--ref", help="reference capture (default: first file)")
    ap.add_argument("--align", action="store_true")
    a = ap.parse_args()
    ref_path = a.ref or a.files[0]
    ref, sr = read_wav(ref_path)
    rows = []
    for p in a.files:
        x, s = read_wav(p)
        if s != sr: raise SystemExit(f"{p}: {s} Hz, reference is {sr} Hz; capture all at one rate")
        r = ref
        if a.align and p != ref_path:
            r, x, lag = align(ref, x, sr)
            print(f"[{p}] aligned: offset {lag / sr * 1000:+.1f} ms, compared span {len(x) / sr:.1f} s")
        m = measure(x, sr); m["name"] = p; m["x"] = x
        if p == ref_path: m["ref_x"] = x
        rows.append(m)
    ref_l = next(r["lufs"] for r in rows if r["name"] == ref_path)
    print(f"\n{'capture':28s} {'LUFS':>7s} {'LRA':>5s} {'ST max':>7s} {'smp pk':>7s} {'true pk':>8s} {'PLR':>5s} | {'match gain':>10s} {'TP after':>8s}")
    for r in rows:
        g = ref_l - r["lufs"]
        print(f"{r['name'][:28]:28s} {r['lufs']:7.2f} {r['lra']:5.1f} {r['st_max']:7.2f} {r['sample_peak']:7.2f} "
              f"{r['true_peak']:8.2f} {r['true_peak'] - r['lufs']:5.1f} | {g:+9.2f}  {r['true_peak'] + g:8.2f}")
    print("\nmatch gain = what the capture needs to reach the reference's loudness; 'TP after' = its true peak at that level.")
    print("Same loudness after matching but different PLR = different dynamics processing, not just a different gain.")


if __name__ == "__main__":
    main()
