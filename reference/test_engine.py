import unittest, math, copy
import indicators_ref as R, engine_ref as E
from engine_ref import NONE, EARLY, POSSIBLE, CONFIRMING, CONFIRMED
from escenarios import escenario

def C(t, o, h, l, c, v=100.0): return (t, o, h, l, c, v)
def triple(a): return a, E.aggregate(a, 4), E.aggregate(a, 16)
def correr(tipo, seed, cfg=E.DEFAULT_CFG):
    a, b, c = triple(escenario(tipo, seed)); r = E.analyze(a, b, c, cfg); s, why = E.classify(r["score"], r["level"], r["risk"], r["adx4h"], cfg); return r, s, why

class TestPrimitivas(unittest.TestCase):
    def test_lin_clamp(self):
        self.assertEqual(E.lin(5, 0, 10), 0.5); self.assertEqual(E.lin(-3, 0, 10), 0.0); self.assertEqual(E.lin(99, 0, 10), 1.0)
    def test_donchian_excluye_la_vela_actual(self):
        x = [C(i, 10, 11, 9, 10) for i in range(50)]; self.assertEqual(E.donchian_dir(x, 48), 0)
        x[-1] = C(49, 10, 13, 9, 12); self.assertEqual(E.donchian_dir(x, 48), 1)            # cierra sobre el máximo de las 48 anteriores
        x[-1] = C(49, 10, 13, 9, 10.5); self.assertEqual(E.donchian_dir(x, 48), 0)          # sólo mecha: no cuenta
        x[-1] = C(49, 10, 11, 7, 8); self.assertEqual(E.donchian_dir(x, 48), -1)
    def test_vwap_ponderado_por_volumen(self):
        x = [C(0, 100, 100, 100, 100, 1.0), C(1, 110, 110, 110, 110, 3.0)]; self.assertAlmostEqual(E.vwap(x, 2), 107.5)
        self.assertEqual(E.vwap([C(0, 5, 5, 5, 5, 0.0)], 1), 5)                             # sin volumen: último cierre
    def test_pivotes(self):
        h = [1, 2, 3, 2, 1, 2, 5, 2, 1, 2, 3]; x = [C(i, v, v, v - 0.5, v) for i, v in enumerate(h)]
        highs, lows = E.pivots(x, 2); self.assertEqual([i for i, _ in highs], [2, 6]); self.assertTrue(all(i in (4, 8) for i, _ in lows))
    def test_soporte_resistencia_y_toques(self):
        x = []
        for i in range(120):
            ph = i % 12; base = 100 + (10 if ph < 6 else 0)                                   # onda cuadrada 100 <-> 110
            x.append(C(i, base, base + 1.0, base - 1.0, base))
        sr = E.support_resistance(x, 96, 3, 1.0)
        self.assertTrue(sr["valid"]); self.assertAlmostEqual(sr["resistance"], 111.0, delta=0.6); self.assertAlmostEqual(sr["support"], 99.0, delta=0.6)
    def test_rango_invalido_si_todo_igual(self):
        x = [C(i, 100, 100, 100, 100) for i in range(120)]; self.assertFalse(E.support_resistance(x, 96, 3, 0.0)["valid"])
    def test_oscilaciones(self):
        S, Rr = 100.0, 110.0; z = [101, 101, 105, 109, 109, 101, 109, 101]                    # L,U,L,U,L = 4 viajes
        x = [C(i, v, v, v, v) for i, v in enumerate(z)]; self.assertEqual(E.oscillations(x, 50, S, Rr), 4)
    def test_cierres_fuera_ignoran_mechas(self):
        S, Rr, tol = 100.0, 110.0, 0.5
        dentro = [C(i, 105, 105, 105, 105) for i in range(10)]
        mecha = dentro[:-1] + [C(9, 105, 120, 105, 106)]; self.assertEqual(E.consecutive_outside(mecha, S, Rr, tol), (0, 0))   # mecha sobre la resistencia, cierre dentro
        cierres = dentro + [C(10 + i, 111, 112, 110.5, 111.5) for i in range(3)]; self.assertEqual(E.consecutive_outside(cierres, S, Rr, tol), (3, 1))
        abajo = dentro + [C(10, 99, 99, 98, 98.0)]; self.assertEqual(E.consecutive_outside(abajo, S, Rr, tol), (1, -1))
    def test_estructura(self):
        self.assertEqual(E.structure([(1, 10), (5, 11)], [(2, 5), (6, 6)]), 1); self.assertEqual(E.structure([(1, 10), (5, 9)], [(2, 5), (6, 4)]), -1)
        self.assertEqual(E.structure([(1, 10), (5, 11)], [(2, 5), (6, 4)]), 0); self.assertEqual(E.structure([(1, 10)], [(2, 5), (6, 4)]), 0)

class TestTracker(unittest.TestCase):
    MIN = 60 * 1000
    def test_confirmacion_requiere_persistencia(self):
        s = E.tracker_update(None, CONFIRMING, 0); self.assertEqual(s["level"], CONFIRMING)
        s = E.tracker_update(s, CONFIRMING, 29 * self.MIN); self.assertEqual(s["level"], CONFIRMING)
        s = E.tracker_update(s, CONFIRMING, 30 * self.MIN); self.assertEqual(s["level"], CONFIRMED)
    def test_falsa_ruptura_baja_de_inmediato(self):
        s = E.tracker_update(None, CONFIRMING, 0); s = E.tracker_update(s, CONFIRMING, 15 * self.MIN)
        s = E.tracker_update(s, NONE, 30 * self.MIN); self.assertEqual(s["level"], NONE)                 # la mecha/vuelta al rango cancela
        s = E.tracker_update(s, CONFIRMING, 45 * self.MIN); self.assertEqual(s["level"], CONFIRMING); self.assertEqual(s["since"], 45 * self.MIN)   # el reloj reinicia
    def test_confirmada_no_parpadea(self):
        s = dict(level=CONFIRMED, since=0, calmSince=None); H = 60 * self.MIN
        s = E.tracker_update(s, EARLY, 1 * H); self.assertEqual(s["level"], CONFIRMED)                   # la calma empieza a contar aquí (t = 1 h)
        s = E.tracker_update(s, NONE, 2 * H); self.assertEqual(s["level"], CONFIRMED)
        s = E.tracker_update(s, NONE, 3 * H); self.assertEqual(s["level"], CONFIRMED)                    # 2 h de calma (< 3 h)
        s = E.tracker_update(s, NONE, 4 * H); self.assertEqual(s["level"], NONE)                         # 3 h de calma: se libera
    def test_recaida_reinicia_la_calma(self):
        s = dict(level=CONFIRMED, since=0, calmSince=None); H = 60 * self.MIN
        s = E.tracker_update(s, NONE, 1 * H); s = E.tracker_update(s, CONFIRMING, 2 * H); self.assertEqual(s["level"], CONFIRMED); self.assertIsNone(s["calmSince"])
    def test_primer_escaneo_sin_ruptura_no_falla(self):
        s = E.tracker_update(None, NONE, 1000); self.assertEqual((s["level"], s["since"], s["calmSince"]), (NONE, 1000, None))
    def test_niveles_bajos_siguen_a_la_senal(self):
        s = E.tracker_update(None, EARLY, 0); self.assertEqual(s["level"], EARLY)
        s = E.tracker_update(s, POSSIBLE, 15 * self.MIN); self.assertEqual(s["level"], POSSIBLE); s = E.tracker_update(s, NONE, 30 * self.MIN); self.assertEqual(s["level"], NONE)

class TestClasificacion(unittest.TestCase):
    def test_nivel_de_ruptura_manda_sobre_la_puntuacion(self):
        self.assertEqual(E.classify(20, CONFIRMING, 80, 10)[0], "DANGER"); self.assertEqual(E.classify(20, CONFIRMED, 80, 10)[0], "EXIT")
        self.assertEqual(E.classify(90, POSSIBLE, 10, 10)[0], "DANGER")
    def test_puntuacion_baja_sin_ruptura_es_rojo(self): self.assertEqual(E.classify(30, NONE, 10, 10)[0], "EXIT")
    def test_umbrales(self):
        self.assertEqual(E.classify(85, NONE, 10, 10)[0], "OPTIMAL"); self.assertEqual(E.classify(70, NONE, 10, 10)[0], "GOOD"); self.assertEqual(E.classify(50, NONE, 10, 10)[0], "REGULAR")
        self.assertEqual(E.classify(85, EARLY, 10, 10)[0], "GOOD")                                       # advertencia temprana: nunca óptimo
    def test_veto_de_4h(self):
        st, why = E.classify(90, NONE, 10, 35); self.assertEqual(st, "REGULAR"); self.assertTrue(any("4h" in w for w in why))
    def test_umbrales_configurables(self):
        cfg = dict(E.DEFAULT_CFG, optimalMin=101); self.assertEqual(E.classify(99, NONE, 10, 10, cfg)[0], "GOOD")

class TestEscenarios(unittest.TestCase):
    SEEDS = range(20)
    def test_lateral_es_apto_y_sin_ruptura(self):
        res = [correr("lateral", s) for s in self.SEEDS]; aptos = sum(1 for r, st, _ in res if st in ("OPTIMAL", "GOOD"))
        self.assertGreaterEqual(aptos, 14); self.assertTrue(all(r["level"] <= EARLY for r, _, _ in res)); self.assertTrue(all(st not in ("DANGER", "EXIT") for _, st, _ in res))
    def test_ruptura_sostenida_se_detecta(self):
        for s in self.SEEDS:
            r, st, _ = correr("ruptura", s); self.assertEqual(r["level"], CONFIRMING, s); self.assertGreaterEqual(r["outside"], 4); self.assertEqual(st, "DANGER")
    def test_ruptura_se_confirma_con_persistencia_y_pasa_a_rojo(self):
        r, _, _ = correr("ruptura", 3); s = E.tracker_update(None, r["level"], 0); s = E.tracker_update(s, r["level"], 30 * 60 * 1000)
        self.assertEqual(s["level"], CONFIRMED); self.assertEqual(E.classify(r["score"], s["level"], r["risk"], r["adx4h"])[0], "EXIT")
    def test_mecha_sin_cierre_fuera_no_dispara_peligro(self):
        for s in self.SEEDS:
            r, st, _ = correr("mecha", s); self.assertEqual(r["outside"], 0); self.assertLess(r["level"], POSSIBLE); self.assertIn(st, ("OPTIMAL", "GOOD", "REGULAR"))
    def test_tendencia_nunca_es_apta(self):
        for s in self.SEEDS:
            r, st, _ = correr("tendencia", s); self.assertNotIn(st, ("OPTIMAL", "GOOD", "REGULAR"), s)
    def test_todo_finito_y_en_rango(self):
        for tipo in ("lateral", "ruptura", "mecha", "tendencia"):
            r, _, _ = correr(tipo, 1); self.assertTrue(0 <= r["score"] <= 100); self.assertTrue(0 <= r["risk"] <= 100)
            for k, raw, sub, w, pts in r["breakdown"]: self.assertTrue(math.isfinite(raw) and 0 <= sub <= 1, k)
    def test_desglose_suma_la_puntuacion(self):
        r, _, _ = correr("lateral", 2); self.assertAlmostEqual(sum(p for *_, p in r["breakdown"]), r["score"], places=9)
    def test_pesos_se_normalizan(self):
        a, b, c = triple(escenario("lateral", 4)); base = E.analyze(a, b, c)["score"]
        cfg = copy.deepcopy(E.DEFAULT_CFG); cfg["weights"] = {k: v * 3 for k, v in cfg["weights"].items()}; self.assertAlmostEqual(E.analyze(a, b, c, cfg)["score"], base, places=9)
        cfg["weights"] = dict(E.DEFAULT_CFG["weights"], trend=0); self.assertNotAlmostEqual(E.analyze(a, b, c, cfg)["score"], base, places=3)

if __name__ == "__main__": unittest.main(verbosity=2)
