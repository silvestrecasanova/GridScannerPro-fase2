"""
Motor de puntuación y detector de rupturas de Grid Scanner Pro (referencia en Python).
Kotlin lo replica en Levels.kt / Scoring.kt; las pruebas de Kotlin se generan desde este archivo.
Velas: tuplas (t, o, h, l, c, v), SOLO velas cerradas.
"""
import indicators_ref as R

NONE, EARLY, POSSIBLE, CONFIRMING, CONFIRMED = 0, 1, 2, 3, 4

DEFAULT_CFG = {
    # Pesos de la puntuación (se normalizan a 100: se pueden cambiar sin que la suma tenga que ser 100)
    "weights": {"trend": 20, "chop": 15, "bollinger": 10, "volatility": 8, "emaSlope": 8, "equilibrium": 5,
                "volume": 6, "supportResistance": 12, "oscillations": 10, "breakoutRisk": 6},
    # Umbrales de los 5 estados
    "optimalMin": 80, "goodMin": 65, "regularMin": 45, "dangerRisk": 55, "htfAdxVeto": 28.0,
    # Detector de rupturas
    "earlyRisk": 30, "possibleRisk": 55, "closesPossible": 1, "closesConfirm": 4,
    "confirmMs": 30 * 60 * 1000, "recoverMs": 3 * 3600 * 1000,
    # Rango
    "rangeLookback": 96, "pivotK": 3, "donchianN": 48,
}
RISK_WEIGHTS = {"adxRising": 15, "bbExpansion": 15, "atrIncrease": 10, "donchianBreak": 20, "volumeSpike": 10,
                "outsideCloses": 15, "emaSlope": 5, "structure": 5, "edge": 5}

def clamp(x, lo=0.0, hi=1.0): return max(lo, min(hi, x))
def lin(x, x0, x1): return clamp((x - x0) / (x1 - x0))

# ---------- niveles ----------
def donchian_dir(x, n):
    """Cierre de la última vela vs. canal Donchian de las n velas ANTERIORES (sin incluirla): 1 rompe arriba, -1 abajo, 0 dentro."""
    prev = x[-(n + 1):-1]; up = max(k[2] for k in prev); lo = min(k[3] for k in prev); c = x[-1][4]
    return 1 if c > up else (-1 if c < lo else 0)

def vwap(x, n):
    w = x[-n:]; sv = sum(k[5] for k in w)
    if sv <= 0: return w[-1][4]
    return sum(((k[2] + k[3] + k[4]) / 3.0) * k[5] for k in w) / sv

def pivots(x, k):
    """Pivotes confirmados: máximo (mínimo) estrictamente mayor (menor) que las k velas previas y >= (<=) que las k siguientes."""
    highs = []; lows = []
    for i in range(k, len(x) - k):
        if x[i][2] > max(x[j][2] for j in range(i - k, i)) and x[i][2] >= max(x[j][2] for j in range(i + 1, i + k + 1)): highs.append((i, x[i][2]))
        if x[i][3] < min(x[j][3] for j in range(i - k, i)) and x[i][3] <= min(x[j][3] for j in range(i + 1, i + k + 1)): lows.append((i, x[i][3]))
    return highs, lows

def support_resistance(x, lookback, k, atr_value):
    """Límites del rango: resistencia = grupo de pivotes altos más alto; soporte = grupo de pivotes bajos más bajo.
    Un grupo = pivotes a menos de `tol` del extremo. 'Toques' = cuántos pivotes hay en el grupo."""
    w = x[-lookback:]; last = w[-1][4]; tol = max(0.5 * atr_value, 0.0015 * last); highs, lows = pivots(w, k)
    if highs:
        r0 = max(p for _, p in highs); cl = [p for _, p in highs if abs(p - r0) <= tol]; resistance = sum(cl) / len(cl); rt = len(cl)
    else: resistance = max(c[2] for c in w); rt = 0
    if lows:
        s0 = min(p for _, p in lows); cl = [p for _, p in lows if abs(p - s0) <= tol]; support = sum(cl) / len(cl); st = len(cl)
    else: support = min(c[3] for c in w); st = 0
    valid = resistance > support
    width = (resistance - support) / ((resistance + support) / 2.0) * 100.0 if valid else 0.0
    return dict(support=support, resistance=resistance, sTouches=st, rTouches=rt, tol=tol, widthPct=width, valid=valid, highs=highs, lows=lows)

def oscillations(x, lookback, support, resistance):
    """Viajes completos entre el cuarto inferior y el cuarto superior del rango."""
    if resistance <= support: return 0
    lo_z = support + 0.25 * (resistance - support); up_z = support + 0.75 * (resistance - support); state = None; count = 0
    for k in x[-lookback:]:
        c = k[4]
        if c <= lo_z: z = 1
        elif c >= up_z: z = 2
        else: continue
        if state is not None and z != state: count += 1
        state = z
    return count

def consecutive_outside(c15, support, resistance, tol):
    """Cierres de 15 min consecutivos (desde el último) fuera del rango, siempre del mismo lado. Las mechas NO cuentan: sólo cierres."""
    def d(c): return 1 if c > resistance + tol else (-1 if c < support - tol else 0)
    last = d(c15[-1][4])
    if last == 0: return 0, 0
    n = 0
    for k in reversed(c15):
        if d(k[4]) == last: n += 1
        else: break
    return n, last

def structure(highs, lows):
    """1 = máximos y mínimos crecientes, -1 = decrecientes, 0 = sin estructura clara."""
    if len(highs) < 2 or len(lows) < 2: return 0
    if highs[-1][1] > highs[-2][1] and lows[-1][1] > lows[-2][1]: return 1
    if highs[-1][1] < highs[-2][1] and lows[-1][1] < lows[-2][1]: return -1
    return 0

def atr_ratio(x):
    """Rango verdadero reciente (10 velas) / rango verdadero histórico (velas -100 a -20)."""
    tr = [R.true_range(x[i], x[i + 1]) for i in range(len(x) - 1)]
    now = sum(tr[-10:]) / 10.0; base_list = tr[-100:][:-20]; base = sum(base_list) / len(base_list)
    return 1.0 if base <= 0 else now / base

def ema_slope(closes, n, bars, offset=0):
    e = R.ema(closes, n); i = len(e) - 1 - offset
    return (e[i] - e[i - bars]) / e[i] * 100.0

# ---------- análisis ----------
def analyze(c15, c1h, c4h, cfg=DEFAULT_CFG):
    b = c1h; closes = [k[4] for k in b]; last = b[-1][4]
    adx1 = R.adx(b, 14); adx_rise = adx1 - R.adx(b[:-5], 14); adx15 = R.adx(c15, 14); adx4 = R.adx(c4h, 14)
    chop = R.choppiness(b, 14); atr_v = R.atr(b, 14); atr_pct = atr_v / last * 100.0
    bw = R.bollinger_bandwidth(b, 20); bwm = R.bandwidth_median(b, 20, 40); exp1 = bw / bwm if bwm > 0 else 1.0
    bw15 = R.bollinger_bandwidth(c15, 20); bwm15 = R.bandwidth_median(c15, 20, 40); exp15 = bw15 / bwm15 if bwm15 > 0 else 1.0
    slope = ema_slope(closes, 50, 5); slope_prev = ema_slope(closes, 50, 5, 5)
    rsi = R.rsi(closes, 14); vw = vwap(b, 48); vwap_dev = (last - vw) / vw * 100.0 if vw != 0 else 0.0
    vol = R.volume_ratio(b, 20); sr = support_resistance(b, cfg["rangeLookback"], cfg["pivotK"], atr_v); S, Rr, valid = sr["support"], sr["resistance"], sr["valid"]
    osc = oscillations(b, cfg["rangeLookback"], S, Rr) if valid else 0; don = donchian_dir(b, cfg["donchianN"])
    outside, outdir = consecutive_outside(c15, S, Rr, sr["tol"]) if valid else (0, 0)
    struct = structure(sr["highs"], sr["lows"]); pos = (last - S) / (Rr - S) if valid else 0.5; edge = valid and (pos >= 0.85 or pos <= 0.15); atr_r = atr_ratio(b)
    pts = {"adxRising": 15 * lin(adx_rise, 2, 8) if adx1 >= 15 else 0.0, "bbExpansion": 15 * lin(max(exp1, exp15), 1.2, 1.8),
           "atrIncrease": 10 * lin(atr_r, 1.2, 2.0), "donchianBreak": 20.0 if don != 0 else 0.0, "volumeSpike": 10 * lin(vol, 1.5, 3.0),
           "outsideCloses": 15 * min(outside / 4.0, 1.0), "emaSlope": 5 * lin(abs(slope), 0.2, 0.6) if abs(slope) > abs(slope_prev) else 0.0,
           "structure": 5.0 if struct != 0 else 0.0, "edge": 5.0 if edge else 0.0}
    risk = min(100.0, sum(pts.values())); active = sum(1 for k, v in pts.items() if v >= 0.5 * RISK_WEIGHTS[k])
    if valid and outside >= cfg["closesConfirm"]: level = CONFIRMING
    elif (valid and outside >= cfg["closesPossible"]) or risk >= cfg["possibleRisk"] or (not valid and don != 0): level = POSSIBLE
    elif risk >= cfg["earlyRisk"] or active >= 2: level = EARLY
    else: level = NONE
    touches = min(sr["sTouches"], sr["rTouches"])
    sub = {"trend": max(0.0, (1 - lin(adx1, 16, 28)) - 0.5 * lin(adx_rise, 2, 10)), "chop": lin(chop, 45, 61.8), "bollinger": 1 - lin(exp1, 1.15, 1.6),
           "volatility": min(lin(atr_pct, 0.12, 0.25), 1 - lin(atr_pct, 2.0, 3.5)), "emaSlope": 1 - lin(abs(slope), 0.15, 0.6),
           "equilibrium": 0.5 * (1 - lin(abs(rsi - 50), 8, 25)) + 0.5 * ((1 - lin(abs(vwap_dev) / atr_pct, 0.5, 2.5)) if atr_pct > 0 else 0.5),
           "volume": 1 - lin(vol, 1.5, 3.0), "supportResistance": 0.0 if not valid else (0.0 if touches == 0 else 0.3 if touches == 1 else 0.6 if touches == 2 else 1.0),
           "oscillations": min(osc / 4.0, 1.0), "breakoutRisk": 1 - risk / 100.0}
    raw = {"trend": adx1, "chop": chop, "bollinger": exp1, "volatility": atr_pct, "emaSlope": abs(slope), "equilibrium": rsi, "volume": vol,
           "supportResistance": float(touches), "oscillations": float(osc), "breakoutRisk": risk}
    w = cfg["weights"]; total_w = sum(w.values()); score = 100.0 * sum(w[k] * sub[k] for k in w) / total_w
    breakdown = [(k, raw[k], sub[k], w[k], 100.0 * w[k] * sub[k] / total_w) for k in w]
    return dict(score=score, risk=risk, level=level, breakdown=breakdown, pts=pts, active=active, support=S, resistance=Rr, valid=valid, widthPct=sr["widthPct"],
                sTouches=sr["sTouches"], rTouches=sr["rTouches"], oscillations=osc, outside=outside, outdir=outdir, don=don, adx=adx1, adx15=adx15, adx4h=adx4,
                chop=chop, atrPct=atr_pct, struct=struct, vwapDev=vwap_dev, rsi=rsi)

def classify(score, level, risk, adx4h, cfg=DEFAULT_CFG):
    """Devuelve (estado, motivos). Estados: OPTIMAL, GOOD, REGULAR, DANGER, EXIT."""
    if level == CONFIRMED: return "EXIT", ["ruptura confirmada"]
    if level in (CONFIRMING, POSSIBLE): return "DANGER", ["ruptura en confirmación" if level == CONFIRMING else "posible ruptura"]   # el nivel de ruptura manda sobre la puntuación
    if score < cfg["regularMin"]: return "EXIT", ["puntuación %.0f menor que %d: rango no apto" % (score, cfg["regularMin"])]
    if risk >= cfg["dangerRisk"]: return "DANGER", ["riesgo de ruptura %.0f" % risk]
    reasons = []
    st = "OPTIMAL" if (score >= cfg["optimalMin"] and level == NONE) else ("GOOD" if score >= cfg["goodMin"] else "REGULAR")
    if level == EARLY: reasons.append("advertencia temprana")
    if adx4h >= cfg["htfAdxVeto"] and st in ("OPTIMAL", "GOOD"): st = "REGULAR"; reasons.append("4h con tendencia fuerte (ADX %.0f)" % adx4h)
    return st, reasons

def tracker_update(prev, instant, now_ms, cfg=DEFAULT_CFG):
    """Persistencia de la ruptura. prev = None o dict(level, since, calmSince). Devuelve el nuevo dict.
    - CONFIRMADA sólo si la condición 'en confirmación' se mantiene confirmMs sin interrupción.
    - Una vez confirmada, no se levanta hasta que el precio lleve recoverMs de vuelta dentro (evita parpadeos).
    - Por debajo de 'en confirmación' no hay inercia: una falsa ruptura (mecha) baja de inmediato."""
    lvl = prev["level"] if prev else NONE; prev_since = prev["since"] if prev else now_ms
    if instant == CONFIRMING:
        if lvl == CONFIRMED: return dict(level=CONFIRMED, since=prev_since, calmSince=None)
        if lvl == CONFIRMING:
            if now_ms - prev_since >= cfg["confirmMs"]: return dict(level=CONFIRMED, since=now_ms, calmSince=None)
            return dict(level=CONFIRMING, since=prev_since, calmSince=None)
        return dict(level=CONFIRMING, since=now_ms, calmSince=None)
    if lvl == CONFIRMED:
        calm = prev["calmSince"] if prev["calmSince"] is not None else now_ms
        if now_ms - calm >= cfg["recoverMs"]: return dict(level=instant, since=now_ms, calmSince=None)
        return dict(level=CONFIRMED, since=prev_since, calmSince=calm)
    if instant == lvl: return dict(level=lvl, since=prev_since, calmSince=None)
    return dict(level=instant, since=now_ms, calmSince=None)

def aggregate(x, per):
    """Agrupa velas consecutivas (alineadas desde el inicio); descarta el grupo incompleto final."""
    out = []
    for i in range(0, len(x) - per + 1, per):
        g = x[i:i + per]; out.append((g[0][0], g[0][1], max(k[2] for k in g), min(k[3] for k in g), g[-1][4], sum(k[5] for k in g)))
    return out
