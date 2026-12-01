# Grid Scanner Pro

## Obtener el APK sin instalar nada (GitHub Actions)

1. Crea una cuenta gratuita en github.com y un repositorio nuevo (puede ser privado).
2. En el repositorio: **Add file → Upload files** y arrastra el **contenido** de esta carpeta (`app/`, `reference/`, `.github/`, los `.kts`, etc. - no la carpeta contenedora). Pulsa **Commit changes**.
   - Si la carpeta oculta `.github` no se subió, crea el archivo a mano: **Add file → Create new file**, nombre `.github/workflows/android.yml`, y pega el contenido de `android.yml`.
3. Abre la pestaña **Actions**. Si GitHub lo pide, pulsa **I understand my workflows, go ahead and enable them**.
4. Entra en **Build APK → Run workflow** (o simplemente espera: se ejecuta solo al subir archivos). Tarda unos 10-15 minutos la primera vez.
5. Al terminar (check verde), baja a **Artifacts** y descarga **GridScannerPro-debug-apk**. Descomprime el ZIP: dentro está `app-debug.apk`.
6. Pasa el APK al teléfono y ábrelo. Android pedirá permitir "instalar apps de origen desconocido" para ese navegador/gestor de archivos, y Play Protect puede avisar porque la app no viene de la tienda: es normal en APK propios.
7. También descarga **informe-de-pruebas**: ahí está el resultado real de las pruebas unitarias.

**Si el flujo falla (X roja):** abre el paso que falló, copia las últimas ~40 líneas del registro y envíaselas a quien te ayuda con el proyecto; con eso se corrige directamente.

## Estado del proyecto (Fase 2)

Hecho:
- **Fase 1**: ADX/RSI/ATR de Wilder, motor separado y probado, filtro de pares corregido, flujo de GitHub.
- **Fase 2**:
  - Puntuación **transparente y configurable** (`Scoring.kt`): 10 componentes con pesos editables (`ScoreConfig`), desglose completo por mercado (valor medido, subnota, peso, puntos).
  - **Soportes y resistencias** por pivotes agrupados con conteo de toques, oscilaciones dentro del rango, **Donchian** y **VWAP** (`Levels.kt`).
  - **Detector de rupturas en 4 niveles + ninguno**: advertencia temprana, posible ruptura, ruptura en confirmación, ruptura confirmada. Usa 9 señales y sólo cuenta **cierres de 15 min fuera del rango** (una mecha no cuenta). La confirmación exige que la señal se mantenga 30 min (configurable) y, una vez confirmada, no se levanta hasta 3 h de calma. El estado se guarda en el teléfono entre escaneos (`BreakoutStore.kt`).
  - Los 5 estados siguen tu especificación: **naranja = ruptura en confirmación**, **rojo = confirmada o rango no apto**; una tendencia fuerte en 4h impide "óptimo".
  - 36 pruebas de la referencia en Python y pruebas equivalentes en Kotlin generadas desde ella (4 escenarios completos de 1.600 velas).

- **Planificador por capital** (`GridPlanner.kt`, `GridPlanUi.kt`): introduces tu capital en USDT y, para los mejores mercados, la app recomienda rango, número de grids (niveles geométricos), capital por orden, ganancia neta por ciclo tras comisiones, ganancia estimada por día en 3 escenarios y la pérdida latente si el precio cae al límite inferior. Botón **USAR EN VIGILANCIA** para copiar el rango. Las estimaciones son heurísticas sin calibrar (se validarán en el backtesting).

Pendiente: economía del grid (comisiones, spread con profundidad de mercado, beneficio neto) y selección de los 4 mejores con motivos de descarte; control de límites de Binance; las 8 pantallas, alertas con enfriamiento y servicio en primer plano; backtesting con datos reales.

**Importante:** los umbrales por defecto NO están calibrados con datos históricos reales (se ajustarán en la fase de backtesting). La puntuación no es una probabilidad de éxito.

---

# Grid Scanner Pro — proyecto Android

Aplicación Android nativa (Kotlin + Jetpack Compose) para analizar mercados de Binance Spot y clasificar condiciones de lateralización para Grid Spot. **No envía órdenes ni necesita API keys.**

## Funciones incluidas
- Consulta `exchangeInfo` y `ticker/24hr` de Binance Spot.
- Universo dinámico: hasta 100 pares `USDT` con mayor volumen cotizado en 24 h, excluyendo stablecoins, tokens apalancados, pares no negociables y pares con menos de 2.000.000 USDT de volumen cotizado en 24 h.
- Descarga velas cerradas de 15m, 1h y 4h.
- Clasificación por score 0–100 con ADX aproximado, Choppiness Index, ATR%, Bollinger Bandwidth relativo, eficiencia direccional, pendiente EMA, RSI, volumen y cercanía al borde del rango.
- Ranking de los cuatro candidatos mejor puntuados y ranking completo.
- Vigilancia manual de un rango de Grid (par USDT, límite inferior y superior).
- Alertas locales de peligro de ruptura y de proximidad/salida de los límites.
- Escaneo automático cada 5 minutos mientras la app permanece abierta; tarea de fondo con WorkManager cada 15 minutos (restricción mínima de Android para trabajo periódico).

## Importante sobre el análisis
La puntuación es un filtro cuantitativo heurístico, no una probabilidad estadística calibrada ni una garantía de rentabilidad. ADX se calcula como aproximación a partir de movimientos direccionales recientes. Antes de usar dinero real, conviene validar los umbrales con backtests y observar el comportamiento en paper trading. Las señales se calculan sobre velas cerradas para evitar cambios intravela.

La vigilancia del grid compara el precio del último escaneo con los límites guardados. En segundo plano depende de WorkManager, conectividad, restricciones de batería y permisos de notificación de Android; no es una vigilancia tick-a-tick ni garantiza entrega instantánea. El escaneo de fondo puede tardar y reintentarse si Binance limita o falla una petición.

## Compilar APK en Android Studio
1. Instala Android Studio reciente y el Android SDK Platform 35.
2. Abre la carpeta `GridScannerPro` como proyecto existente.
3. Acepta la sincronización de Gradle y espera a que descargue dependencias.
4. Selecciona **Build > Build Bundle(s) / APK(s) > Build APK(s)**.
5. El APK debug normalmente queda en `app/build/outputs/apk/debug/app-debug.apk`.

Requisitos: JDK 17 o superior, Android Gradle Plugin 8.7.3, Kotlin 2.0.21.

## Parámetros iniciales
- Universo: top 100 por `quoteVolume` de 24 horas.
- Liquidez mínima: 2 millones USDT de volumen cotizado en 24 horas.
- Temporalidades: 15m, 1h y 4h.
- Escaneo en primer plano: 5 minutos.
- Escaneo periódico de fondo: 15 minutos.

## Limitaciones conocidas de esta primera versión
- No incluye gráfico de velas interactivo todavía.
- No calcula comisiones personalizadas ni rentabilidad neta por grid; el análisis clasifica la calidad del rango, no recomienda una configuración de grids.
- El aviso de rango utiliza precio de mercado del escaneo y no sustituye una supervisión continua del exchange.
- Algunos símbolos pueden omitirse si una petición falla; el estado de la pantalla muestra cuántos mercados se analizaron.
