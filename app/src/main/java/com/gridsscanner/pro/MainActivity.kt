package com.gridsscanner.pro

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

private val bg = Color(0xFF0B1220)
private val panel = Color(0xFF172235)
private val green = Color(0xFF22C55E)

class MainActivity : ComponentActivity() {
    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        App.instance = applicationContext
        Alerts.createChannel(this)
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        val req = PeriodicWorkRequestBuilder<ScanWorker>(15, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
        WorkManager.getInstance(this).enqueueUniquePeriodicWork("grid-scanner-background", ExistingPeriodicWorkPolicy.UPDATE, req)
        setContent { MaterialTheme(colorScheme = darkColorScheme(primary = green, background = bg, surface = panel)) { ScannerScreen() } }
    }
}

@Composable
fun ScannerScreen() {
    var rows by remember { mutableStateOf<List<MarketResult>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("Listo para analizar Binance Spot") }
    var last by remember { mutableStateOf("") }
    var watchSymbol by remember { mutableStateOf("") }
    var watchLower by remember { mutableStateOf("") }
    var watchUpper by remember { mutableStateOf("") }
    var watchMessage by remember { mutableStateOf("Sin rango vigilado") }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        GridWatch.read(App.instance)?.let { (s, lo, hi) ->
            watchSymbol = s; watchLower = lo.toString(); watchUpper = hi.toString(); watchMessage = "Vigilando $s · $lo a $hi"
        }
    }
    suspend fun runScan() {
        if (busy) return
        busy = true; message = "Conectando con Binance..."
        try {
            val breakoutStates = BreakoutStore.load(App.instance)
            rows = MarketScanner.scan({ message = it }, breakoutStates)
            BreakoutStore.save(App.instance, breakoutStates)
            last = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date())
            message = "Análisis completado: ${rows.size} mercados evaluados"
            rows.filter { it.status == "PELIGRO DE RUPTURA" || it.status == "NO ACTIVAR / SALIR" }.take(4).forEachIndexed { i, r ->
                Alerts.notify(App.instance, "${r.symbol}: ${r.status}", r.detail, 300 + i)
            }
        } catch (e: Exception) { message = "Error: ${e.message ?: "No se pudo consultar Binance"}" }
        busy = false
    }
    LaunchedEffect(Unit) {
        while (true) { delay(300_000); if (!busy) runScan() }
    }
    Column(Modifier.fillMaxSize().background(bg).padding(16.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Column { Text("GRID SCANNER PRO", color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold); Text("BINANCE SPOT · USDT", color = Color.LightGray, fontSize = 12.sp) }
            Text("● LIVE", color = green, fontWeight = FontWeight.Bold, fontSize = 12.sp)
        }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatBox("UNIVERSO", "100 pares", Modifier.weight(1f))
            StatBox("TOP GRID", "${rows.count { it.status == Status.OPTIMAL.label || it.status == Status.GOOD.label }}", Modifier.weight(1f))
            StatBox("ÚLTIMO", if (last.isBlank()) "--:--" else last, Modifier.weight(1f))
        }
        Spacer(Modifier.height(12.dp))
        Button(onClick = { scope.launch { runScan() } }, enabled = !busy, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = green, contentColor = Color.Black)) {
            Text(if (busy) "ANALIZANDO..." else "ACTUALIZAR AHORA", fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(10.dp))
        Text("VIGILANCIA DE TU GRID", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(value = watchSymbol, onValueChange = { watchSymbol = it.uppercase() }, label = { Text("Par") }, singleLine = true, modifier = Modifier.weight(1.0f))
            OutlinedTextField(value = watchLower, onValueChange = { watchLower = it }, label = { Text("Límite inferior") }, singleLine = true, modifier = Modifier.weight(1.2f))
            OutlinedTextField(value = watchUpper, onValueChange = { watchUpper = it }, label = { Text("Superior") }, singleLine = true, modifier = Modifier.weight(1.2f))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = {
                val lo = watchLower.toDoubleOrNull(); val hi = watchUpper.toDoubleOrNull()
                if (watchSymbol.endsWith("USDT") && lo != null && hi != null && lo > 0 && hi > lo) {
                    GridWatch.save(App.instance, watchSymbol, lo, hi); watchMessage = "Vigilando ${watchSymbol.trim()} · $lo a $hi"
                } else watchMessage = "Verifica el par USDT y los límites (superior mayor que inferior)."
            }, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF334155))) { Text("GUARDAR RANGO") }
            Spacer(Modifier.width(8.dp)); Text(watchMessage, color = Color(0xFFCBD5E1), fontSize = 10.sp)
        }
        Spacer(Modifier.height(8.dp))
        Text(message, color = Color(0xFFCBD5E1), fontSize = 12.sp)
        Spacer(Modifier.height(12.dp))
        val best = rows.take(4)
        LazyColumn(verticalArrangement = Arrangement.spacedBy(9.dp), modifier = Modifier.weight(1f)) {
            item {
                CapitalPlanner(rows) { sym, lo, hi ->
                    val loV = fmtPrice(lo).toDouble(); val hiV = fmtPrice(hi).toDouble()
                    watchSymbol = sym; watchLower = fmtPrice(lo); watchUpper = fmtPrice(hi)
                    GridWatch.save(App.instance, sym, loV, hiV)
                    watchMessage = "Vigilando $sym · $loV a $hiV"
                }
            }
            item { Text("MEJORES MERCADOS PARA GRID", color = Color.White, fontWeight = FontWeight.Bold) }
            if (best.isEmpty()) {
                item { Text("Pulsa ACTUALIZAR AHORA para escanear los 100 pares USDT de mayor volumen.", color = Color.LightGray) }
            } else {
                items(best) { MarketCard(it) }
                item { Spacer(Modifier.height(4.dp)); Text("RANKING COMPLETO", color = Color.White, fontWeight = FontWeight.Bold) }
                items(rows.drop(4)) { MarketCard(it) }
            }
        }
        Text("Solo análisis. No ejecuta órdenes. Binance API pública.", color = Color(0xFF94A3B8), fontSize = 10.sp)
    }
}

@Composable private fun StatBox(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier.background(panel, RoundedCornerShape(12.dp)).padding(10.dp)) {
        Text(label, color = Color.LightGray, fontSize = 10.sp); Text(value, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
    }
}

@Composable private fun MarketCard(r: MarketResult) {
    val color = when {
        r.status == "ÓPTIMO PARA ACTIVAR" -> Color(0xFF22C55E)
        r.status == "BUENO PARA ACTIVAR" -> Color(0xFF86EFAC)
        r.status == "REGULAR" -> Color(0xFFFACC15)
        r.status == "PELIGRO DE RUPTURA" -> Color(0xFFF97316)
        else -> Color(0xFFEF4444)
    }
    Column(Modifier.fillMaxWidth().background(panel, RoundedCornerShape(13.dp)).padding(13.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(r.symbol, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp)
            Text("${r.score}/100", color = Color.White, fontWeight = FontWeight.Bold)
        }
        Text(r.status, color = color, fontWeight = FontWeight.Bold, fontSize = 12.sp)
        Spacer(Modifier.height(5.dp))
        Text(r.detail, color = Color(0xFFCBD5E1), fontSize = 11.sp)
        Spacer(Modifier.height(5.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Vol. 24h: ${compact(r.volumeUsdt)} USDT", color = Color.LightGray, fontSize = 10.sp)
            Text("Riesgo ruptura: ${r.breakoutRisk}%", color = if (r.breakoutRisk >= 52) Color(0xFFF97316) else Color.LightGray, fontSize = 10.sp)
        }
    }
}
private fun compact(v: Double): String = when { v >= 1e9 -> "%.2fB".format(v/1e9); v >= 1e6 -> "%.1fM".format(v/1e6); else -> "%.0fK".format(v/1e3) }

object App { lateinit var instance: android.content.Context }
