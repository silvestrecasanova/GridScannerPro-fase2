"""Verificación de la referencia Python: (1) valores publicados, (2) implementación independiente con pandas, (3) propiedades conocidas."""
import unittest, math, random
import indicators_ref as R

def serie(tipo, n=300, seed=7):
    rng = random.Random(seed); x = 0.0; out = []
    for i in range(n):
        if tipo == "lateral": x += 0.15 * (0 - x) + 0.004 * rng.gauss(0, 1)
        elif tipo == "tendencia": x += 0.003 + 0.004 * rng.gauss(0, 1)
        else: x += 0.004 * rng.gauss(0, 1)
        o = 100 * math.exp(x - 0.001); c = 100 * math.exp(x)
        h = max(o, c) * (1 + abs(rng.gauss(0, 0.0015))); l = min(o, c) * (1 - abs(rng.gauss(0, 0.0015)))
        out.append((i * 3600000, round(o, 4), round(h, 4), round(l, 4), round(c, 4), round(1000 * math.exp(rng.gauss(0, 0.3)), 2)))
    return out

class TestRSIPublicado(unittest.TestCase):
    def test_stockcharts(self):
        # Ejemplo clásico de StockCharts (ChartSchool, "Relative Strength Index"): 20 cierres, RSI(14)
        closes = [44.3389, 44.0902, 44.1497, 43.6124, 44.3278, 44.8264, 45.0955, 45.4245, 45.8433, 46.0826, 45.8931, 46.0328, 45.6140, 46.2820, 46.2820, 46.0028, 46.0328, 46.4116, 46.2222, 45.6439]
        esperado = [70.53, 66.32, 66.55, 69.41, 66.36, 57.97]
        obtenido = [R.rsi(closes[:k], 14) for k in range(15, 21)]
        for o, e in zip(obtenido, esperado): self.assertAlmostEqual(o, e, delta=0.006)

class TestContraPandas(unittest.TestCase):
    """Implementación independiente (pandas, ewm con alpha=1/n = suavizado de Wilder). Con 300 velas la diferencia de semilla se disipa."""
    def setUp(self):
        try:
            import pandas as pd; self.pd = pd
        except ImportError: self.skipTest("pandas no instalado")
    def df(self, x):
        return self.pd.DataFrame(x, columns=["t", "o", "h", "l", "c", "v"])
    def test_atr_rsi_adx(self):
        pd = self.pd
        for tipo in ("lateral", "tendencia", "aleatorio"):
            x = serie(tipo); d = self.df(x); n = 14; pc = d.c.shift(1)
            tr = pd.concat([d.h - d.l, (d.h - pc).abs(), (d.l - pc).abs()], axis=1).max(axis=1)
            atr_pd = tr.ewm(alpha=1 / n, adjust=False).mean().iloc[-1]
            self.assertAlmostEqual(R.atr(x, n), atr_pd, delta=atr_pd * 1e-3, msg=tipo)
            diff = d.c.diff(); g = diff.clip(lower=0); l = (-diff).clip(lower=0)
            ag = g.ewm(alpha=1 / n, adjust=False).mean(); al = l.ewm(alpha=1 / n, adjust=False).mean()
            rsi_pd = (100 - 100 / (1 + ag / al)).iloc[-1]
            self.assertAlmostEqual(R.rsi([k[4] for k in x], n), rsi_pd, delta=0.05, msg=tipo)
            up = d.h.diff(); dn = -d.l.diff()
            pdm = up.where((up > dn) & (up > 0), 0.0); mdm = dn.where((dn > up) & (dn > 0), 0.0)
            atr_s = tr.ewm(alpha=1 / n, adjust=False).mean()
            pdi = 100 * pdm.ewm(alpha=1 / n, adjust=False).mean() / atr_s; mdi = 100 * mdm.ewm(alpha=1 / n, adjust=False).mean() / atr_s
            dx = 100 * (pdi - mdi).abs() / (pdi + mdi); adx_pd = dx.ewm(alpha=1 / n, adjust=False).mean().iloc[-1]
            self.assertAlmostEqual(R.adx(x, n), adx_pd, delta=1.0, msg=tipo)   # la semilla de pandas es distinta: tolerancia de 1 punto

class TestPropiedades(unittest.TestCase):
    def test_adx_distingue_regimenes(self):
        l = R.adx(serie("lateral"), 14); t = R.adx(serie("tendencia"), 14)
        self.assertLess(l, 22); self.assertGreater(t, 40); self.assertGreater(t, l + 20)
    def test_adx_acotado(self):
        for tipo in ("lateral", "tendencia", "aleatorio"):
            for seed in range(20):
                v = R.adx(serie(tipo, 200, seed), 14); self.assertTrue(0 <= v <= 100, v)
    def test_serie_plana(self):
        plana = [(i, 100.0, 100.0, 100.0, 100.0, 10.0) for i in range(60)]
        self.assertEqual(R.rsi([k[4] for k in plana], 14), 50.0); self.assertEqual(R.atr(plana, 14), 0.0); self.assertEqual(R.adx(plana, 14), 0.0)
    def test_datos_insuficientes(self):
        corta = serie("lateral", 20)
        self.assertTrue(math.isnan(R.adx(corta, 14))); self.assertTrue(math.isnan(R.rsi([k[4] for k in corta[:10]], 14)))
    def test_bandwidth_usa_ventanas_recientes(self):
        # primeras 100 velas muy volátiles, últimas 100 tranquilas: la mediana RECIENTE debe ser pequeña
        rng = random.Random(1); x = []; p = 100.0
        for i in range(200):
            p *= 1 + (rng.gauss(0, 0.03) if i < 100 else rng.gauss(0, 0.001)); x.append((i, p, p * 1.001, p * 0.999, p, 10.0))
        self.assertLess(R.bandwidth_median(x, 20, 40), 2.0)
    def test_chop_rango_vs_tendencia(self):
        self.assertGreater(R.choppiness(serie("lateral"), 14), R.choppiness(serie("tendencia"), 14) + 5)

if __name__ == "__main__": unittest.main(verbosity=2)
