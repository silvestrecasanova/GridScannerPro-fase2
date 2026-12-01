"""
Referencia en Python de los indicadores de Grid Scanner Pro.
Las mismas definiciones están implementadas en Kotlin (app/src/main/java/com/gridsscanner/pro/Indicators.kt);
los vectores de prueba de Kotlin se GENERAN desde este archivo (generate_kotlin_tests.py), así ambas versiones se verifican entre sí.
Una vela es una tupla (t, o, h, l, c, v).
"""
import math

def true_range(p, c):
    return max(c[2] - c[3], max(abs(c[2] - p[4]), abs(c[3] - p[4])))

def ema(x, n):
    """EMA con semilla = primer valor (igual que la versión original del proyecto)."""
    if not x: return []
    k = 2.0 / (n + 1); e = x[0]; out = []
    for v in x:
        e = v * k + e * (1 - k); out.append(e)
    return out

def rsi(x, n):
    """RSI de Wilder: primeras medias simples, luego suavizado (prev*(n-1)+actual)/n."""
    if len(x) < n + 1: return float("nan")
    gain = loss = 0.0
    for i in range(1, n + 1):
        d = x[i] - x[i - 1]
        if d > 0: gain += d
        else: loss -= d
    ag, al = gain / n, loss / n
    for i in range(n + 1, len(x)):
        d = x[i] - x[i - 1]
        ag = (ag * (n - 1) + (d if d > 0 else 0.0)) / n
        al = (al * (n - 1) + (-d if d < 0 else 0.0)) / n
    if al == 0.0: return 50.0 if ag == 0.0 else 100.0
    return 100.0 - 100.0 / (1.0 + ag / al)

def atr(x, n):
    """ATR de Wilder."""
    if len(x) < n + 1: return float("nan")
    tr = [true_range(x[i], x[i + 1]) for i in range(len(x) - 1)]
    a = sum(tr[:n]) / n
    for v in tr[n:]: a = (a * (n - 1) + v) / n
    return a

def _dx(sp, sm, st):
    if st == 0.0: return 0.0
    pdi = 100.0 * sp / st; mdi = 100.0 * sm / st; s = pdi + mdi
    return 0.0 if s == 0.0 else 100.0 * abs(pdi - mdi) / s

def adx(x, n):
    """ADX de Wilder (+DM, -DM y TR suavizados; DX; ADX suavizado). Requiere al menos 2n velas."""
    if len(x) < 2 * n: return float("nan")
    m = len(x) - 1; pdm = []; mdm = []; tr = []
    for i in range(m):
        p, c = x[i], x[i + 1]; up = c[2] - p[2]; dn = p[3] - c[3]
        pdm.append(up if (up > dn and up > 0) else 0.0); mdm.append(dn if (dn > up and dn > 0) else 0.0); tr.append(true_range(p, c))
    sp, sm, st = sum(pdm[:n]), sum(mdm[:n]), sum(tr[:n]); dx = [_dx(sp, sm, st)]
    for i in range(n, m):
        sp = sp - sp / n + pdm[i]; sm = sm - sm / n + mdm[i]; st = st - st / n + tr[i]; dx.append(_dx(sp, sm, st))
    a = sum(dx[:n]) / n
    for v in dx[n:]: a = (a * (n - 1) + v) / n
    return a

def choppiness(x, n):
    if len(x) < n + 1: return float("nan")
    w = x[-(n + 1):]; tr = sum(true_range(w[i], w[i + 1]) for i in range(len(w) - 1))
    hi = max(k[2] for k in w); lo = min(k[3] for k in w)
    if hi <= lo or tr <= 0.0: return 50.0
    return 100.0 * math.log(tr / (hi - lo)) / math.log(n)

def bollinger_bandwidth(x, n):
    """(banda superior - inferior)/media con k=2 y desviación poblacional = 4*sd/media*100."""
    if len(x) < n: return float("nan")
    c = [k[4] for k in x[-n:]]; m = sum(c) / n
    if m == 0.0: return 0.0
    return 4.0 * math.sqrt(sum((v - m) ** 2 for v in c) / n) / m * 100.0

def bandwidth_median(x, n, count):
    """Mediana del bandwidth en las ÚLTIMAS `count` ventanas (la versión original usaba las más antiguas)."""
    k = min(count, len(x) - n + 1)
    if k <= 0: return float("nan")
    vals = sorted(bollinger_bandwidth(x[len(x) - j - n: len(x) - j], n) for j in range(k))
    return vals[len(vals) // 2]

def range_pct(x, n):
    w = x[-min(n, len(x)):]; p = w[-1][4]
    return 0.0 if p == 0.0 else (max(k[2] for k in w) - min(k[3] for k in w)) / p * 100.0

def efficiency(x, n):
    w = x[-(n + 1):]; net = abs(w[-1][4] - w[0][4]); path = sum(abs(w[i + 1][4] - w[i][4]) for i in range(len(w) - 1))
    return 0.0 if path == 0.0 else net / path

def edge_proximity(x, n):
    w = x[-min(n, len(x)):]; hi = max(k[2] for k in w); lo = min(k[3] for k in w); p = w[-1][4]
    if hi <= lo: return 0.0
    pos = (p - lo) / (hi - lo); return min(1.0, max(0.0, max(pos, 1 - pos)))

def volume_ratio(x, n):
    v = [k[5] for k in x[-n:]]; avg = sum(v[:-1]) / (len(v) - 1)
    return 1.0 if avg <= 0 else v[-1] / avg

def directional_trend(x):
    c = [k[4] for k in x]; e20 = ema(c, 20)[-1]; e50 = ema(c, 50)[-1]
    return 1 if e20 > e50 * 1.002 else (-1 if e20 < e50 * 0.998 else 0)
