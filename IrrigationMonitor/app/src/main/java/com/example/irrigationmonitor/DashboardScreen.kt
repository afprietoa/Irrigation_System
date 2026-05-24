package com.example.irrigationmonitor

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Air
import androidx.compose.material.icons.filled.Agriculture
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Thermostat
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.toColorInt
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.irrigationmonitor.ui.theme.ColorAir
import com.example.irrigationmonitor.ui.theme.ColorCritical
import com.example.irrigationmonitor.ui.theme.ColorGood
import com.example.irrigationmonitor.ui.theme.ColorLight
import com.example.irrigationmonitor.ui.theme.ColorOffline
import com.example.irrigationmonitor.ui.theme.ColorOnline
import com.example.irrigationmonitor.ui.theme.ColorSoil
import com.example.irrigationmonitor.ui.theme.ColorTemp
import com.example.irrigationmonitor.ui.theme.ColorWarn
import com.example.irrigationmonitor.ui.theme.IotBackground
import com.example.irrigationmonitor.ui.theme.TextSecondary
import com.github.mikephil.charting.charts.LineChart
import com.github.mikephil.charting.components.XAxis
import com.github.mikephil.charting.data.Entry
import com.github.mikephil.charting.data.LineData
import com.github.mikephil.charting.data.LineDataSet
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

// ─────────────────────────── HELPERS ────────────────────────────

private fun soilColor(v: Float) = when {
    v < 30f -> ColorCritical
    v < 50f -> ColorWarn
    else     -> ColorGood
}

private fun tempColor(v: Float) = when {
    v > 35f -> ColorCritical
    v < 10f -> ColorAir
    else     -> ColorGood
}

private fun airColor(v: Float) = when {
    v < 30f -> ColorWarn
    v > 85f -> ColorAir
    else     -> ColorGood
}

private fun formatTime(ms: Long): String {
    if (ms == 0L) return "–"
    return SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(ms))
}

private fun safeVal(v: Float) = if (v.isNaN() || v.isInfinite()) 0f else v

// ──────────────────────── MAIN SCREEN ────────────────────────────

@Composable
fun IrrigationDashboard(viewModel: MqttViewModel) {
    val data       by viewModel.sensorData.collectAsStateWithLifecycle()
    val online     by viewModel.esp32Online.collectAsStateWithLifecycle()
    val connected  by viewModel.mqttConnected.collectAsStateWithLifecycle()
    val lastUpdate by viewModel.lastUpdate.collectAsStateWithLifecycle()
    val tempHist   by viewModel.tempHistory.collectAsStateWithLifecycle()
    val humHist    by viewModel.humHistory.collectAsStateWithLifecycle()
    val pumpOn     by viewModel.pumpOnTicks.collectAsStateWithLifecycle()
    val pumpOff    by viewModel.pumpOffTicks.collectAsStateWithLifecycle()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(IotBackground)
            .windowInsetsPadding(androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0)),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 48.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item { StatusHeader(online, connected, lastUpdate) }

        item { SensorGrid(data, humHist, tempHist) }

        item { PumpStatusCard(data) }

        item { HistoryChartCard(tempHist, humHist) }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                PumpDonutCard(pumpOn, pumpOff, Modifier.weight(1f))
                TrendsCard(humHist, Modifier.weight(1f))
            }
        }

        item {
            ControlCard(
                currentData  = data,
                esp32Online  = online,
                onSetModo    = viewModel::setModo,
                onSetBomba   = viewModel::setBomba,
                onSetUmbral  = viewModel::setUmbral
            )
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}

// ────────────────────────── HEADER ───────────────────────────────

@Composable
private fun StatusHeader(online: Boolean, connected: Boolean, lastUpdate: Long) {
    val bgColor by animateColorAsState(
        targetValue = when {
            !connected -> Color(0xFF455A64)
            online     -> Color(0xFF1B5E20)
            else       -> Color(0xFF7F0000)
        },
        animationSpec = tween(600),
        label = "header_bg"
    )
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = bgColor),
        elevation = CardDefaults.cardElevation(8.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PulsingLed(active = online && connected, color = ColorOnline)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(
                        text = when {
                            !connected -> "MQTT desconectado"
                            online     -> "ESP32  ●  ONLINE"
                            else       -> "ESP32  ○  OFFLINE"
                        },
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp
                    )
                    Text(
                        "Sistema de Riego MQTT",
                        color = Color.White.copy(alpha = 0.65f),
                        fontSize = 12.sp
                    )
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Icon(
                    imageVector = if (connected) Icons.Default.Wifi else Icons.Default.WifiOff,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.85f),
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    formatTime(lastUpdate),
                    color = Color.White.copy(alpha = 0.6f),
                    fontSize = 11.sp
                )
            }
        }
    }
}

@Composable
private fun PulsingLed(active: Boolean, color: Color) {
    val inf = rememberInfiniteTransition(label = "led")
    val scale by inf.animateFloat(
        initialValue = 0.8f,
        targetValue = 1.25f,
        animationSpec = infiniteRepeatable(
            tween(900, easing = FastOutSlowInEasing),
            RepeatMode.Reverse
        ),
        label = "led_scale"
    )
    Box(
        modifier = Modifier
            .size(12.dp)
            .scale(if (active) scale else 1f)
            .background(if (active) color else Color.Gray, CircleShape)
    )
}

// ─────────────────────── SENSOR GRID ─────────────────────────────

@Composable
private fun SensorGrid(data: SensorData?, humHist: List<Float>, tempHist: List<Float>) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SensorGaugeCard(
                label    = "Humedad Suelo",
                value    = safeVal(data?.humedadSuelo ?: 0f),
                maxValue = 100f,
                unit     = "%",
                icon     = Icons.Default.WaterDrop,
                color    = soilColor(data?.humedadSuelo ?: 0f),
                sparkData = humHist,
                modifier  = Modifier.weight(1f)
            )
            SensorGaugeCard(
                label    = "Temperatura",
                value    = safeVal(data?.temperatura ?: 0f),
                maxValue = 50f,
                unit     = "°C",
                icon     = Icons.Default.Thermostat,
                color    = tempColor(data?.temperatura ?: 0f),
                sparkData = tempHist,
                modifier  = Modifier.weight(1f)
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SensorGaugeCard(
                label    = "Humedad Aire",
                value    = safeVal(data?.humedadAire ?: 0f),
                maxValue = 100f,
                unit     = "%",
                icon     = Icons.Default.Air,
                color    = airColor(data?.humedadAire ?: 0f),
                sparkData = emptyList(),
                modifier  = Modifier.weight(1f)
            )
            SensorGaugeCard(
                label    = "Nivel de Luz",
                value    = safeVal(data?.nivelLuz ?: 0f),
                maxValue = 100f,
                unit     = "%",
                icon     = Icons.Default.WbSunny,
                color    = ColorLight,
                sparkData = emptyList(),
                modifier  = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun SensorGaugeCard(
    label: String,
    value: Float,
    maxValue: Float,
    unit: String,
    icon: ImageVector,
    color: Color,
    sparkData: List<Float>,
    modifier: Modifier = Modifier
) {
    val animatedValue by animateFloatAsState(
        targetValue = value,
        animationSpec = spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium),
        label = "gauge_$label"
    )
    val animatedColor by animateColorAsState(
        targetValue = color,
        animationSpec = tween(400),
        label = "gauge_color_$label"
    )

    Card(
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 6.dp)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    label,
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                    fontWeight = FontWeight.W500
                )
                Icon(icon, null, tint = animatedColor, modifier = Modifier.size(18.dp))
            }

            Spacer(Modifier.height(10.dp))

            Box(contentAlignment = Alignment.Center, modifier = Modifier.size(110.dp)) {
                GaugeArc(
                    progress = (animatedValue / maxValue).coerceIn(0f, 1f),
                    color = animatedColor,
                    modifier = Modifier.size(110.dp)
                )
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        "${animatedValue.toInt()}",
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF1A237E)
                    )
                    Text(unit, fontSize = 12.sp, color = animatedColor, fontWeight = FontWeight.W600)
                }
            }

            if (sparkData.size >= 3) {
                Spacer(Modifier.height(8.dp))
                MiniSparkline(
                    data = sparkData,
                    color = animatedColor,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(28.dp)
                )
            }

            Spacer(Modifier.height(6.dp))
            StatusBadge(value, maxValue, color)
        }
    }
}

@Composable
private fun StatusBadge(value: Float, maxValue: Float, color: Color) {
    val pct = (value / maxValue * 100).toInt()
    val label = when (color) {
        ColorGood     -> "Normal"
        ColorWarn     -> "Atención"
        ColorCritical -> "Crítico"
        ColorAir      -> "Frío / Húmedo"
        ColorLight    -> "$pct%"
        else          -> "$pct%"
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .background(color, CircleShape)
        )
        Spacer(Modifier.width(5.dp))
        Text(label, fontSize = 10.sp, color = color, fontWeight = FontWeight.W600)
    }
}

// ─────────────────────── GAUGE ARC ───────────────────────────────

@Composable
private fun GaugeArc(progress: Float, color: Color, modifier: Modifier = Modifier) {
    androidx.compose.foundation.Canvas(modifier = modifier) {
        val stroke = 13.dp.toPx()
        val inset  = stroke / 2f
        val arcSz  = Size(size.width - inset * 2, size.height - inset * 2)
        val origin = Offset(inset, inset)

        // Track
        drawArc(
            color      = Color(0xFFECEFF1),
            startAngle = 135f,
            sweepAngle = 270f,
            useCenter  = false,
            topLeft    = origin,
            size       = arcSz,
            style      = Stroke(stroke, cap = StrokeCap.Round)
        )
        // Progress
        if (progress > 0.01f) {
            drawArc(
                brush = Brush.sweepGradient(
                    0f   to color.copy(alpha = 0.5f),
                    0.8f to color,
                    1f   to color,
                    center = center
                ),
                startAngle = 135f,
                sweepAngle = 270f * progress,
                useCenter  = false,
                topLeft    = origin,
                size       = arcSz,
                style      = Stroke(stroke, cap = StrokeCap.Round)
            )
            // Glowing tip dot
            val angle    = Math.toRadians((135.0 + progress * 270.0))
            val radius   = (size.width - stroke) / 2f
            val tipX     = center.x + radius * cos(angle).toFloat()
            val tipY     = center.y + radius * sin(angle).toFloat()
            drawCircle(color = color.copy(alpha = 0.25f), radius = stroke * 0.85f, center = Offset(tipX, tipY))
            drawCircle(color = color,                     radius = stroke * 0.35f, center = Offset(tipX, tipY))
        }
    }
}

// ───────────────────────── SPARKLINE ─────────────────────────────

@Composable
private fun MiniSparkline(data: List<Float>, color: Color, modifier: Modifier = Modifier) {
    if (data.size < 2) return
    androidx.compose.foundation.Canvas(modifier = modifier) {
        val min = data.min()
        val max = data.max()
        val range = if (max == min) 1f else max - min
        val stepX = size.width / (data.size - 1).toFloat()

        val path = Path()
        data.forEachIndexed { i, v ->
            val x = i * stepX
            val y = size.height - ((v - min) / range) * size.height * 0.85f - size.height * 0.075f
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }

        val fillPath = Path().apply {
            addPath(path)
            lineTo(size.width, size.height)
            lineTo(0f, size.height)
            close()
        }
        drawPath(
            fillPath,
            brush = Brush.verticalGradient(listOf(color.copy(alpha = 0.25f), Color.Transparent))
        )
        drawPath(path, color = color, style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

// ─────────────────────── PUMP STATUS ─────────────────────────────

@Composable
private fun PumpStatusCard(data: SensorData?) {
    val bombaOn  = data?.bomba ?: false
    val cardBg by animateColorAsState(
        targetValue = if (bombaOn) Color(0xFFF1F8E9) else Color.White,
        animationSpec = tween(500),
        label = "pump_card_bg"
    )
    val inf = rememberInfiniteTransition(label = "pump_pulse")
    val pulseScale by inf.animateFloat(
        initialValue = 0.9f,
        targetValue = 1.1f,
        animationSpec = infiniteRepeatable(tween(800), RepeatMode.Reverse),
        label = "pump_scale"
    )

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = cardBg),
        elevation = CardDefaults.cardElevation(6.dp)
    ) {
        Row(
            modifier = Modifier.padding(18.dp).fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(52.dp)
                        .scale(if (bombaOn) pulseScale else 1f)
                        .background(
                            color = if (bombaOn) ColorGood.copy(alpha = 0.15f) else Color(0xFFECEFF1),
                            shape = CircleShape
                        )
                ) {
                    Icon(
                        Icons.Default.PowerSettingsNew,
                        contentDescription = null,
                        tint = if (bombaOn) ColorGood else TextSecondary,
                        modifier = Modifier.size(28.dp)
                    )
                }
                Spacer(Modifier.width(14.dp))
                Column {
                    Text(
                        if (bombaOn) "BOMBA ACTIVA" else "BOMBA INACTIVA",
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        color = if (bombaOn) ColorGood else Color(0xFF455A64)
                    )
                    Text(
                        "Modo: ${data?.modo?.replaceFirstChar { it.uppercase() } ?: "–"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    "Umbral",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary
                )
                Text(
                    "${data?.umbral ?: "–"} %",
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp,
                    color = Color(0xFF1E88E5)
                )
            }
        }
    }
}

// ─────────────────────── LINE CHART ──────────────────────────────

@Composable
private fun HistoryChartCard(tempData: List<Float>, humData: List<Float>) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(6.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Historial",
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    color = Color(0xFF1A237E)
                )
                Text(
                    "últimas ${maxOf(tempData.size, humData.size)} lecturas",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary
                )
            }
            Spacer(Modifier.height(8.dp))
            MpLineChart(
                tempData = tempData,
                humData  = humData,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(190.dp)
            )
        }
    }
}

@Composable
private fun MpLineChart(tempData: List<Float>, humData: List<Float>, modifier: Modifier = Modifier) {
    AndroidView(
        factory = { ctx ->
            LineChart(ctx).apply {
                description.isEnabled  = false
                setTouchEnabled(false)
                setDrawGridBackground(false)
                isAutoScaleMinMaxEnabled = true
                axisRight.isEnabled    = false
                legend.apply {
                    isEnabled  = true
                    textColor  = TextSecondary.toArgb()
                    textSize   = 11f
                }
                xAxis.apply {
                    position      = XAxis.XAxisPosition.BOTTOM
                    setDrawGridLines(false)
                    setDrawLabels(false)
                    setDrawAxisLine(false)
                }
                axisLeft.apply {
                    setDrawGridLines(true)
                    gridColor  = Color(0x18000000).toArgb()
                    textColor  = TextSecondary.toArgb()
                    textSize   = 10f
                    setDrawAxisLine(false)
                }
                setNoDataText("Esperando datos…")
                setNoDataTextColor(TextSecondary.toArgb())
                animateX(300)
            }
        },
        update = { chart ->
            if (tempData.isEmpty() && humData.isEmpty()) {
                chart.clear()
                return@AndroidView
            }
            val tempEntries = tempData.mapIndexed { i, v -> Entry(i.toFloat(), v) }
            val humEntries  = humData.mapIndexed  { i, v -> Entry(i.toFloat(), v) }

            val tempSet = LineDataSet(tempEntries, "Temperatura (°C)").apply {
                color = ColorTemp.toArgb()
                setCircleColor(ColorTemp.toArgb())
                circleRadius   = 2.5f
                lineWidth      = 2f
                setDrawValues(false)
                mode           = LineDataSet.Mode.CUBIC_BEZIER
                setDrawFilled(true)
                fillColor      = ColorTemp.toArgb()
                fillAlpha      = 25
            }
            val humSet = LineDataSet(humEntries, "Humedad Suelo (%)").apply {
                color = ColorSoil.toArgb()
                setCircleColor(ColorSoil.toArgb())
                circleRadius   = 2.5f
                lineWidth      = 2f
                setDrawValues(false)
                mode           = LineDataSet.Mode.CUBIC_BEZIER
                setDrawFilled(true)
                fillColor      = ColorSoil.toArgb()
                fillAlpha      = 25
            }
            chart.data = LineData(tempSet, humSet)
            chart.invalidate()
        },
        modifier = modifier
    )
}

// ─────────────────────── DONUT CHART ─────────────────────────────

@Composable
private fun PumpDonutCard(pumpOn: Int, pumpOff: Int, modifier: Modifier = Modifier) {
    val total     = pumpOn + pumpOff
    val onFrac by animateFloatAsState(
        targetValue = if (total > 0) pumpOn.toFloat() / total else 0f,
        animationSpec = tween(500, easing = FastOutSlowInEasing),
        label = "donut_on"
    )
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(6.dp)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                "Uso Bomba",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
                fontWeight = FontWeight.W500
            )
            Spacer(Modifier.height(10.dp))
            Box(contentAlignment = Alignment.Center, modifier = Modifier.size(96.dp)) {
                DonutCanvas(onFrac = onFrac, modifier = Modifier.size(96.dp))
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        "${(onFrac * 100).toInt()}%",
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp,
                        color = if (onFrac > 0.5f) ColorGood else TextSecondary
                    )
                    Text("ON", fontSize = 10.sp, color = TextSecondary)
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                DonutLegend(ColorGood,             "ON  $pumpOn")
                DonutLegend(Color(0xFFB0BEC5), "OFF $pumpOff")
            }
        }
    }
}

@Composable
private fun DonutCanvas(onFrac: Float, modifier: Modifier = Modifier) {
    androidx.compose.foundation.Canvas(modifier = modifier) {
        val stroke = 16.dp.toPx()
        val inset  = stroke / 2f
        val arcSz  = Size(size.width - inset * 2, size.height - inset * 2)
        val origin = Offset(inset, inset)
        // OFF arc
        drawArc(
            color      = Color(0xFFB0BEC5),
            startAngle = -90f + 360f * onFrac,
            sweepAngle = 360f * (1f - onFrac),
            useCenter  = false,
            topLeft    = origin,
            size       = arcSz,
            style      = Stroke(stroke, cap = StrokeCap.Round)
        )
        // ON arc
        if (onFrac > 0.01f) {
            drawArc(
                color      = ColorGood,
                startAngle = -90f,
                sweepAngle = 360f * onFrac,
                useCenter  = false,
                topLeft    = origin,
                size       = arcSz,
                style      = Stroke(stroke, cap = StrokeCap.Round)
            )
        }
    }
}

@Composable
private fun DonutLegend(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).background(color, CircleShape))
        Spacer(Modifier.width(4.dp))
        Text(label, fontSize = 10.sp, color = TextSecondary)
    }
}

// ─────────────────────── TRENDS CARD ─────────────────────────────

@Composable
private fun TrendsCard(humHist: List<Float>, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(6.dp)
    ) {
        Column(
            modifier = Modifier.padding(14.dp).fillMaxWidth(),
            horizontalAlignment = Alignment.Start
        ) {
            Text(
                "Tendencia Suelo",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
                fontWeight = FontWeight.W500
            )
            Spacer(Modifier.height(8.dp))
            if (humHist.size >= 2) {
                val last  = humHist.last()
                val first = humHist.first()
                val delta = last - first
                Text(
                    "${if (delta >= 0) "+" else ""}${"%.1f".format(delta)} %",
                    fontWeight = FontWeight.Bold,
                    fontSize = 22.sp,
                    color = if (delta >= 0) ColorGood else ColorCritical
                )
                Text(
                    "en ${humHist.size} lecturas",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary
                )
                Spacer(Modifier.height(12.dp))
                MiniSparkline(
                    data = humHist,
                    color = soilColor(humHist.last()),
                    modifier = Modifier.fillMaxWidth().height(56.dp)
                )
            } else {
                Text(
                    "Sin datos",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    modifier = Modifier.padding(top = 16.dp)
                )
            }
        }
    }
}

// ─────────────────────── CONTROL CARD ────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ControlCard(
    currentData: SensorData?,
    esp32Online: Boolean,
    onSetModo: (Boolean) -> Unit,
    onSetBomba: (Boolean) -> Unit,
    onSetUmbral: (Int) -> Unit,
) {
    val isAuto   = currentData?.modo?.equals("auto", ignoreCase = true) ?: true
    val bombaOn  = currentData?.bomba ?: false
    var sliderUmbral by remember { mutableFloatStateOf(40f) }

    LaunchedEffect(currentData?.umbral) {
        currentData?.umbral?.let { sliderUmbral = it.toFloat() }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(6.dp)
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Tune, null, tint = TextSecondary, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    "CONTROL",
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    color = TextSecondary,
                    letterSpacing = 1.5.sp
                )
            }

            Spacer(Modifier.height(16.dp))

            // Mode
            Text("Modo de operación", fontWeight = FontWeight.W600, fontSize = 14.sp)
            Spacer(Modifier.height(8.dp))
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = isAuto,
                    onClick  = { if (esp32Online) onSetModo(true) },
                    shape    = SegmentedButtonDefaults.itemShape(0, 2),
                    label    = { Text("Automático") }
                )
                SegmentedButton(
                    selected = !isAuto,
                    onClick  = { if (esp32Online) onSetModo(false) },
                    shape    = SegmentedButtonDefaults.itemShape(1, 2),
                    label    = { Text("Manual") }
                )
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 16.dp), color = Color(0xFFF0F4F8))

            // Pump switch
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("Bomba de agua", fontWeight = FontWeight.W600, fontSize = 14.sp)
                    Text(
                        if (isAuto) "Controlada automáticamente"
                        else if (bombaOn) "Activa manualmente"
                        else "Inactiva manualmente",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (bombaOn) ColorGood else TextSecondary
                    )
                }
                Switch(
                    checked       = bombaOn,
                    onCheckedChange = { if (!isAuto && esp32Online) onSetBomba(it) },
                    enabled       = !isAuto && esp32Online,
                    colors        = SwitchDefaults.colors(
                        checkedThumbColor   = Color.White,
                        checkedTrackColor   = ColorGood,
                        uncheckedThumbColor = Color.White,
                        uncheckedTrackColor = Color(0xFFB0BEC5)
                    )
                )
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 16.dp), color = Color(0xFFF0F4F8))

            // Threshold slider
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("Umbral de humedad", fontWeight = FontWeight.W600, fontSize = 14.sp)
                    Text(
                        "La bomba activa en modo auto si humedad < umbral",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
                Text(
                    "${sliderUmbral.toInt()} %",
                    fontWeight = FontWeight.Bold,
                    fontSize = 20.sp,
                    color = Color(0xFF1E88E5)
                )
            }
            Spacer(Modifier.height(4.dp))
            Slider(
                value             = sliderUmbral,
                onValueChange     = { sliderUmbral = it },
                onValueChangeFinished = { if (esp32Online) onSetUmbral(sliderUmbral.toInt()) },
                valueRange        = 10f..90f,
                modifier          = Modifier.fillMaxWidth(),
                colors            = SliderDefaults.colors(
                    thumbColor            = Color(0xFF1E88E5),
                    activeTrackColor      = Color(0xFF1E88E5),
                    inactiveTrackColor    = Color(0xFFBBDEFB)
                )
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("10 %", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                Text("90 %", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
            }
        }
    }
}
