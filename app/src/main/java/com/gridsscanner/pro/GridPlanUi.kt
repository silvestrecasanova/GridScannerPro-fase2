package com.gridsscanner.pro

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

private val panelColor = Color(0xFF172235)
private val accent = Color(0xFF22C55E)
private val soft = Color(0xFFCBD5E1)

object CapitalStore {
    fun save(c: Context, capital: String, bnb: Boolean) {
        c.getSharedPreferences("grid_capital", Context.MODE_PRIVATE).edit().putString("capital", capital).putBoolean("bnb", bnb).apply()
    }
    fun readCapital(c: Context): String = c.getSharedPreferences("grid_capital", Context.MODE_PRIVATE).getString("capital", "") ?: ""
    fun readBnb(c: Context): Boolean = c.getSharedPreferences("grid_capital", Context.MODE_PRIVATE).getBoolean("bnb", false)
}

fun fmtPrice(v: Double): String = when {
    v >= 100 -> String.format(Locale.US, "%.2f", v)
    v >= 1 -> String.format(Locale.US, "%.4f", v)
    v >= 0.01 -> String.format(Locale.US, "%.6f", v)
    else -> String.format(Locale.US, "%.8f", v)
}
private fun usdt(v: Double) = String.format(Locale.US, "%.2f", v)

/** Cuadro de capital + plan recomendado para los mejores mercados. */
@Composable
fun CapitalPlanner(rows: List<MarketResult>, onApply: (String, Double, Double) -> Unit) {
    var capitalText by remember { mutableStateOf(CapitalStore.readCapital(App.instance)) }
    var bnb by remember { mutableStateOf(CapitalStore.readBnb(App.instance)) }
    val capital = capitalText.replace(',', '.').toDoubleOrNull()

    Column(Modifier.fillMaxWidth().background(panelColor, RoundedCornerShape(13.dp)).padding(13.dp)) {
        Text("CAPITAL Y CONFIGURACIÓN DE GRID", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = capitalText,
            onValueChange = { capitalText = it; CapitalStore.save(App.instance, it, bnb) },
            label = { Text("Capital disponible (USDT)") }, singleLine = true, modifier = Modifier.fillMaxWidth()
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(checked = bnb, onCheckedChange = { bnb = it; CapitalStore.save(App.instance, capitalText, it) })
            Spacer(Modifier.width(8.dp))
            Text("Comisión con BNB (0.075%)", color = soft, fontSize = 11.sp)
        }
        if (capital == null || capital <= 0) {
            Text("Escribe tu capital para calcular la configuración recomendada.", color = soft, fontSize = 11.sp)
        } else if (rows.isEmpty()) {
            Text("Pulsa ACTUALIZAR AHORA para escanear y luego verás el plan para cada mercado.", color = soft, fontSize = 11.sp)
        } else {
            val candidates = rows.filter { it.status != Status.EXIT.label }.take(4)
            if (candidates.isEmpty()) Text("Ningún mercado es apto ahora mismo. Mejor esperar.", color = Color(0xFFF97316), fontSize = 11.sp)
            candidates.forEach { r ->
                val plan = GridPlanner.plan(
                    PlanInput(r.symbol, capital, r.price, r.support, r.resistance, r.atrPct, r.breakoutRisk, if (bnb) 0.075 else 0.10)
                )
                Spacer(Modifier.height(8.dp))
                PlanCard(r, plan, capital, onApply)
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "Estimaciones heurísticas sin calibrar con datos reales; no son una promesa de ganancia. " +
                    "Orden mínimo asumido: ${GridPlanner.MIN_ORDER_USDT.toInt()} USDT (verifícalo en Binance). Niveles geométricos.",
                color = Color(0xFF94A3B8), fontSize = 10.sp
            )
        }
    }
}

@Composable
private fun PlanCard(r: MarketResult, p: GridPlan, capital: Double, onApply: (String, Double, Double) -> Unit) {
    Column(Modifier.fillMaxWidth().background(Color(0xFF0F1A2B), RoundedCornerShape(10.dp)).padding(11.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(p.symbol, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Text("${r.score}/100 · ${r.status}", color = soft, fontSize = 10.sp)
        }
        if (p.viable) {
            Spacer(Modifier.height(4.dp))
            Text("Rango: ${fmtPrice(p.lower)} – ${fmtPrice(p.upper)}${if (p.rangeFromScanner) "" else " (estimado)"}", color = Color.White, fontSize = 12.sp)
            Text("${p.grids} grids · separación ${String.format(Locale.US, "%.2f", p.spacingPct)}% · ${usdt(p.perOrderUsdt)} USDT por orden", color = soft, fontSize = 11.sp)
            Text("Ganancia neta por ciclo: ${String.format(Locale.US, "%.2f", p.netPerCyclePct)}% (ya descontadas comisiones)", color = soft, fontSize = 11.sp)
            Spacer(Modifier.height(4.dp))
            p.scenarios.forEach {
                val pct = it.profitPerDay / capital * 100.0
                Text(
                    "${it.name}: ~${usdt(it.profitPerDay)} USDT/día (${String.format(Locale.US, "%.3f", pct)}%) · ${String.format(Locale.US, "%.1f", it.cyclesPerDay)} ciclos",
                    color = if (it.name == "Base") accent else soft, fontSize = 11.sp,
                    fontWeight = if (it.name == "Base") FontWeight.Bold else FontWeight.Normal
                )
            }
            p.base?.let { Text("≈ ${usdt(it.profitPerDay * 30)} USDT/mes en escenario base", color = soft, fontSize = 10.sp) }
            Text("Si el precio cae al límite inferior: pérdida latente ≈ ${usdt(p.lossIfBreakdownUsdt)} USDT", color = Color(0xFFFACC15), fontSize = 10.sp)
        }
        p.warnings.forEach { Text("⚠ $it", color = Color(0xFFF97316), fontSize = 10.sp) }
        if (p.viable) {
            Spacer(Modifier.height(4.dp))
            Button(
                onClick = { onApply(p.symbol, p.lower, p.upper) },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF334155)),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp)
            ) { Text("USAR EN VIGILANCIA", fontSize = 11.sp) }
        }
    }
}
