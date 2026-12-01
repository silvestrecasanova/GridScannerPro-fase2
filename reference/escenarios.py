"""Escenarios sintéticos de 15 min con comportamiento conocido (para pruebas; NO son datos de mercado)."""
import math, random

def escenario(tipo, seed, n=1600):
    rng = random.Random(seed); x = 0.0; prev_c = 100.0; out = []
    for i in range(n):
        if tipo == "tendencia": x += 0.0006 + 0.0015 * rng.gauss(0, 1)
        else: x += -0.04 * x + 0.0015 * rng.gauss(0, 1)                    # rango: reversión a la media
        if tipo == "ruptura" and i >= n - 12: x += 0.004                  # últimas 3 h: salida sostenida del rango
        c = 100 * math.exp(x); o = prev_c
        h = max(o, c) * (1 + abs(rng.gauss(0, 0.0006))); l = min(o, c) * (1 - abs(rng.gauss(0, 0.0006)))
        if tipo == "mecha" and i == n - 1: h = max(o, c) * 1.03             # una mecha enorme, pero el cierre sigue dentro
        v = 1000 * math.exp(rng.gauss(0, 0.3)) * (2.5 if (tipo == "ruptura" and i >= n - 12) else 1.0)
        out.append((i * 900000, round(o, 4), round(h, 4), round(l, 4), round(c, 4), round(v, 2))); prev_c = round(c, 4)
    return out
