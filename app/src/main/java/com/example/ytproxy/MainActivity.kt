package com.example.ytproxy

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.net.Socket
import java.net.InetAddress
import com.example.ytproxy.MieruBridge
import com.example.ytproxy.VlessBridge
import com.example.ytproxy.AwgBridge
import com.example.ytproxy.LogStore

class MainActivity : ComponentActivity() {
    private var vpnConnected by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            Screen(
                connected = vpnConnected,
                onToggle = {
                    if (!vpnConnected) {
                        val intent = VpnService.prepare(this)
                        if (intent != null) startActivityForResult(intent, 1)
                        else startVpn()
                    } else {
                        stopVpn()
                    }
                },
                onSelectTransport = { t ->
                    getSharedPreferences("ytproxy", MODE_PRIVATE)
                        .edit().putString("transport", t).apply()
                    if (vpnConnected) restartVpn()
                },
                onExit = { stopVpn(); finish() }
            )
        }
    }

    private fun restartVpn() {
        stopVpn()
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ startVpn() }, 600)
    }

    private fun startVpn() {
        val i = Intent(this, ProxyVpnService::class.java).apply { action = "START" }
        startService(i)
        vpnConnected = true
    }

    private fun stopVpn() {
        val i = Intent(this, ProxyVpnService::class.java).apply { action = "STOP" }
        startService(i)
        vpnConnected = false
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 1 && resultCode == RESULT_OK) startVpn()
    }
}

@Composable
fun Screen(connected: Boolean, onToggle: () -> Unit, onSelectTransport: (String) -> Unit, onExit: () -> Unit) {
    val ctx = LocalContext.current
    var logs by remember { mutableStateOf(LogStore.snapshot()) }
    val prefs = ctx.getSharedPreferences("ytproxy", Context.MODE_PRIVATE)
    var token by remember { mutableStateOf(prefs.getString("proxy_token", "") ?: "") }
    var showAppSelector by remember { mutableStateOf(false) }
    var screen by remember { mutableStateOf("main") }
    var proxyHost by remember { mutableStateOf(prefs.getString("proxy_host", "non.sheremetev.fun") ?: "non.sheremetev.fun") }
    var proxyPort by remember { mutableStateOf(prefs.getString("proxy_port", "443") ?: "443") }
    var transport by remember { mutableStateOf(prefs.getString("transport", "tls") ?: "tls") }
    var mieruCfg by remember { mutableStateOf(prefs.getString("mieru_config", "") ?: "") }
    var naiveCfg by remember { mutableStateOf(prefs.getString("naive_config", "") ?: "") }
    var vlessCfg by remember { mutableStateOf(prefs.getString("vless_config", "") ?: "") }
    var awgCfg by remember { mutableStateOf(prefs.getString("awg_config", "") ?: "") }
    var byedpiCfg by remember { mutableStateOf(prefs.getString("byedpi_config", "") ?: "") }
    var hysCfg by remember { mutableStateOf(prefs.getString("hys_config", "") ?: "") }
    val mieruHost = remember(mieruCfg) {
        val t = mieruCfg.trim()
        val at = t.lastIndexOf('@')
        if (t.startsWith("mierus://") && at > 0)
            t.substring(at + 1).substringBefore(':').substringBefore('?').substringBefore('/')
        else ""
    }
    val naiveHost = remember(naiveCfg) {
        val t = naiveCfg.trim().removePrefix("naive+")
        val at = t.lastIndexOf('@')
        if (t.startsWith("https://") && at > 0)
            t.substring(at + 1).substringBefore(':').substringBefore('?').substringBefore('/')
        else ""
    }
    val vlessHost = remember(vlessCfg) {
        val t = vlessCfg.trim().removePrefix("vless://").substringBefore('#')
        val at = t.lastIndexOf('@')
        if (at > 0) t.substring(at + 1).substringBefore(':').substringBefore('?').substringBefore('/')
        else ""
    }
    val awgHost = remember(awgCfg) {
        val m = Regex("(?im)^\\s*Endpoint\\s*=\\s*([^:\\s]+)").find(awgCfg)
        m?.groupValues?.get(1) ?: ""
    }
    val byedpiHost = remember(byedpiCfg) { if (byedpiCfg.isNotBlank()) "локально" else "" }
    val hysHost = remember(hysCfg) {
        val t = hysCfg.trim().removePrefix("hysteria2://").removePrefix("hy2://").substringBefore('#')
        val at = t.lastIndexOf('@')
        if (at > 0) t.substring(at + 1).substringBefore(':').substringBefore('?').substringBefore('/')
        else ""
    }
    val pm = ctx.packageManager
    var selectedApps by remember { mutableStateOf(prefs.getStringSet("allowed_apps", emptySet()) ?: emptySet()) }
    // При запуске показываем файл last.log, если он есть
    LaunchedEffect(Unit) {
        val f = java.io.File(ctx.filesDir, "last.log")
        if (f.exists()) {
            LogStore.clear()
            f.readLines().forEach { line ->
                val m = Regex("\\[(.+?)\\] (.+)").find(line)
                if (m != null) LogStore.add(m.groupValues[1], m.groupValues[2])
                else LogStore.add("Log", line)
            }
        }
    }

    LaunchedEffect(Unit) {
        while (true) {
            logs = LogStore.snapshot()
            delay(500)
        }
    }

    AnimatedContent(
        targetState = screen,
        transitionSpec = {
            (slideInHorizontally(tween(250, easing = FastOutSlowInEasing)) { it } togetherWith
                slideOutHorizontally(tween(250, easing = FastOutSlowInEasing)) { it }).apply { targetContentZIndex = 1f }
        },
        label = "screens"
    ) { sc ->
    if (sc == "token") {
        TokenScreen(
            token = token,
            onTokenChange = { token = it },
            onSave = { prefs.edit().putString("proxy_token", token.trim()).apply() },
            onClear = { token = ""; prefs.edit().remove("proxy_token").apply() },
            onBack = { screen = "main" },
            mieruCfg = mieruCfg,
            onMieruChange = { mieruCfg = it },
            onSaveMieru = { prefs.edit().putString("mieru_config", mieruCfg.trim()).apply() },
            onClearMieru = { mieruCfg = ""; prefs.edit().remove("mieru_config").apply() },
            naiveCfg = naiveCfg,
            onNaiveChange = { naiveCfg = it },
            onSaveNaive = { prefs.edit().putString("naive_config", naiveCfg.trim()).apply() },
            onClearNaive = { naiveCfg = ""; prefs.edit().remove("naive_config").apply() },
            vlessCfg = vlessCfg,
            onVlessChange = { vlessCfg = it },
            onSaveVless = {
                prefs.edit().putString("vless_config", vlessCfg.trim()).apply()
                LogStore.add("Main", "saved vless_config len=" + vlessCfg.trim().length + " head=" + vlessCfg.trim().take(50))
            },
            onClearVless = { vlessCfg = ""; prefs.edit().remove("vless_config").apply() },
            awgCfg = awgCfg,
            onAwgChange = { awgCfg = it },
            onSaveAwg = { prefs.edit().putString("awg_config", awgCfg.trim()).apply() },
            onClearAwg = { awgCfg = ""; prefs.edit().remove("awg_config").apply() },
            byedpiCfg = byedpiCfg,
            onByedpiChange = { byedpiCfg = it },
            onSaveByedpi = { prefs.edit().putString("byedpi_config", byedpiCfg.trim()).apply() },
            onClearByedpi = { byedpiCfg = ""; prefs.edit().remove("byedpi_config").apply() },
            hysCfg = hysCfg,
            onHysChange = { hysCfg = it },
            onSaveHys = { prefs.edit().putString("hys_config", hysCfg.trim()).apply() },
            onClearHys = { hysCfg = ""; prefs.edit().remove("hys_config").apply() }
        )
    } else if (sc == "proxy") {
        ProxyScreen(
            host = proxyHost,
            port = proxyPort,
            onHostChange = { proxyHost = it },
            onPortChange = { proxyPort = it },
            onSave = {
                prefs.edit().putString("proxy_host", proxyHost.trim())
                    .putString("proxy_port", proxyPort.trim()).apply()
            },
            onClear = {
                proxyHost = ""; proxyPort = ""
                prefs.edit().remove("proxy_host").remove("proxy_port").apply()
            },
            onBack = { screen = "main" },
            onApps = { showAppSelector = true },
        )
    } else if (sc == "journal") {
        JournalScreen(
            logs = logs,
            onBack = { screen = "main" },
            onCopy = {
                val text = LogStore.snapshot().joinToString("\n")
                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("logs", text))
            },
            onClear = { LogStore.clear(); logs = emptyList() }
        )
    } else {
        MainScreen(
            connected = connected,
            onToggle = onToggle,
            onJournal = { screen = "journal" },
            onProxy = { screen = "proxy" },
            onToken = { screen = "token" },
            transport = transport,
            mieruHost = mieruHost,
            naiveHost = naiveHost,
            vlessHost = vlessHost,
            awgHost = awgHost,
            byedpiHost = byedpiHost,
            hysHost = hysHost,
            onSelectTransport = { transport = it; onSelectTransport(it) },
            onExit = onExit,
            onDeleteTransport = { t ->
                when (t) {
                    "mieru" -> { mieruCfg = ""; prefs.edit().remove("mieru_config").apply() }
                    "naive" -> { naiveCfg = ""; prefs.edit().remove("naive_config").apply() }
                    "vless" -> { vlessCfg = ""; prefs.edit().remove("vless_config").apply() }
                    "awg" -> { awgCfg = ""; prefs.edit().remove("awg_config").apply() }
                    "byedpi" -> { byedpiCfg = ""; prefs.edit().remove("byedpi_config").apply() }
                }
                if (t != "tls" && transport == t) { transport = "tls"; onSelectTransport("tls") }
            }
        )
    }
    
    // Диалог выбора приложений
    }

    if (showAppSelector) {
        AlertDialog(
            onDismissRequest = { showAppSelector = false },
            title = { Text("Select Apps to Proxy") },
            text = {
                val apps = pm.getInstalledApplications(0)
                    .filter { it.packageName != ctx.packageName }
                    .sortedBy { pm.getApplicationLabel(it).toString().lowercase() }
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    apps.forEach { app ->
                        val label = pm.getApplicationLabel(app).toString()
                        val pkg = app.packageName
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    val newSet = selectedApps.toMutableSet()
                                    if (pkg in newSet) newSet.remove(pkg) else newSet.add(pkg)
                                    selectedApps = newSet
                                    prefs.edit().putStringSet("allowed_apps", newSet).apply()
                                }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = pkg in selectedApps,
                                onCheckedChange = null
                            )
                            Column(modifier = Modifier.padding(start = 8.dp)) {
                                Text(label, color = Color.White)
                                Text(pkg, color = Color.Gray, fontSize = 10.sp)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        val newSet = selectedApps.toMutableSet()
                        newSet.add("com.google.android.youtube")
                        newSet.add("com.google.android.gms")
                        newSet.add("com.google.android.gsf")
                        selectedApps = newSet
                        prefs.edit().putStringSet("allowed_apps", newSet).apply()
                    }) { Text("YT+GMS") }
                    Button(onClick = { showAppSelector = false }) {
                        Text("OK (${selectedApps.size})")
                    }
                }
            }
        )
    }
}

// ===== ЖУРНАЛ: шапка (назад/копировать/очистить) + логи #060608 =====
@Composable
fun JournalScreen(
    logs: List<String>,
    onBack: () -> Unit,
    onCopy: () -> Unit,
    onClear: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, end = 4.dp, top = 16.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.Default.ArrowBack, contentDescription = "Назад", tint = Color(0xFFCFCFD6))
            }
            Spacer(Modifier.width(10.dp))
            Text(
                text = "Журнал",
                color = Color(0xFFE6E6EB),
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onCopy) {
                Icon(Icons.Default.ContentCopy, contentDescription = "Скопировать",
                    tint = Color(0xFFCFCFD6), modifier = Modifier.size(20.dp))
            }
            IconButton(onClick = onClear) {
                Icon(Icons.Default.Delete, contentDescription = "Очистить",
                    tint = Color(0xFFCFCFD6), modifier = Modifier.size(20.dp))
            }
        }
        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(Color(0xFF141418)))
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF060608))
                .padding(14.dp)
                .verticalScroll(rememberScrollState())
        ) {
            logs.forEach { line ->
                Text(
                    text = line,
                    color = Color(0xFF9A9AA3),
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    lineHeight = 17.sp
                )
            }
        }
    }
}

// ===== ТОКЕН: sub-header + form-body (field/actions) по дизайну =====
@Composable
fun TokenScreen(
    token: String,
    onTokenChange: (String) -> Unit,
    onSave: () -> Unit,
    onClear: () -> Unit,
    onBack: () -> Unit,
    mieruCfg: String,
    onMieruChange: (String) -> Unit,
    onSaveMieru: () -> Unit,
    onClearMieru: () -> Unit,
    naiveCfg: String,
    onNaiveChange: (String) -> Unit,
    onSaveNaive: () -> Unit,
    onClearNaive: () -> Unit,
    vlessCfg: String,
    onVlessChange: (String) -> Unit,
    onSaveVless: () -> Unit,
    onClearVless: () -> Unit,
    awgCfg: String,
    onAwgChange: (String) -> Unit,
    onSaveAwg: () -> Unit,
    onClearAwg: () -> Unit,
    byedpiCfg: String,
    onByedpiChange: (String) -> Unit,
    onSaveByedpi: () -> Unit,
    onClearByedpi: () -> Unit,
    hysCfg: String,
    onHysChange: (String) -> Unit,
    onSaveHys: () -> Unit,
    onClearHys: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, end = 4.dp, top = 16.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.Default.ArrowBack, contentDescription = "Назад", tint = Color(0xFFCFCFD6))
            }
            Spacer(Modifier.width(10.dp))
            Text(
                text = "Токен",
                color = Color(0xFFE6E6EB),
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
        }
        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(Color(0xFF141418)))
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 18.dp, end = 18.dp, top = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(text = "Proxy Token", color = Color(0xFF8B8B93), fontSize = 11.sp)
                BasicTextField(
                    value = token,
                    onValueChange = onTokenChange,
                    singleLine = true,
                    textStyle = androidx.compose.ui.text.TextStyle(
                        color = Color.White,
                        fontSize = 13.sp,
                        fontFamily = FontFamily.Monospace
                    ),
                    cursorBrush = SolidColor(Color(0xFF6D5DFC)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF111114))
                        .border(1.dp, Color(0xFF26262C), RoundedCornerShape(12.dp))
                        .padding(13.dp)
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF6D5DFC))
                        .clickable { onSave() }
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Сохранить", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF1D1D23))
                        .clickable { onClear() }
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Очистить", color = Color(0xFFCFCFD6), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(text = "Mieru ссылка / конфиг", color = Color(0xFF8B8B93), fontSize = 11.sp)
                BasicTextField(
                    value = mieruCfg,
                    onValueChange = onMieruChange,
                    textStyle = androidx.compose.ui.text.TextStyle(
                        color = Color.White,
                        fontSize = 13.sp,
                        fontFamily = FontFamily.Monospace
                    ),
                    cursorBrush = SolidColor(Color(0xFF6D5DFC)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 96.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF111114))
                        .border(1.dp, Color(0xFF26262C), RoundedCornerShape(12.dp))
                        .padding(13.dp)
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF6D5DFC))
                        .clickable { onSaveMieru() }
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Сохранить", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF1D1D23))
                        .clickable { onClearMieru() }
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Очистить", color = Color(0xFFCFCFD6), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(text = "Naive ссылка / конфиг", color = Color(0xFF8B8B93), fontSize = 11.sp)
                BasicTextField(
                    value = naiveCfg,
                    onValueChange = onNaiveChange,
                    textStyle = androidx.compose.ui.text.TextStyle(
                        color = Color.White,
                        fontSize = 13.sp,
                        fontFamily = FontFamily.Monospace
                    ),
                    cursorBrush = SolidColor(Color(0xFF6D5DFC)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 96.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF111114))
                        .border(1.dp, Color(0xFF26262C), RoundedCornerShape(12.dp))
                        .padding(13.dp)
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF6D5DFC))
                        .clickable { onSaveNaive() }
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Сохранить", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF1D1D23))
                        .clickable { onClearNaive() }
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Очистить", color = Color(0xFFCFCFD6), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(text = "VLESS ссылка / конфиг", color = Color(0xFF8B8B93), fontSize = 11.sp)
                BasicTextField(
                    value = vlessCfg,
                    onValueChange = onVlessChange,
                    textStyle = androidx.compose.ui.text.TextStyle(
                        color = Color.White,
                        fontSize = 13.sp,
                        fontFamily = FontFamily.Monospace
                    ),
                    cursorBrush = SolidColor(Color(0xFF6D5DFC)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 96.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF111114))
                        .border(1.dp, Color(0xFF26262C), RoundedCornerShape(12.dp))
                        .padding(13.dp)
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF6D5DFC))
                        .clickable { onSaveVless() }
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Сохранить", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF1D1D23))
                        .clickable { onClearVless() }
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Очистить", color = Color(0xFFCFCFD6), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(text = "AmneziaWG конфиг (.conf)", color = Color(0xFF8B8B93), fontSize = 11.sp)
                BasicTextField(
                    value = awgCfg,
                    onValueChange = onAwgChange,
                    textStyle = androidx.compose.ui.text.TextStyle(
                        color = Color.White,
                        fontSize = 13.sp,
                        fontFamily = FontFamily.Monospace
                    ),
                    cursorBrush = SolidColor(Color(0xFF6D5DFC)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 120.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF111114))
                        .border(1.dp, Color(0xFF26262C), RoundedCornerShape(12.dp))
                        .padding(13.dp)
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF6D5DFC))
                        .clickable { onSaveAwg() }
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Сохранить", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF1D1D23))
                        .clickable { onClearAwg() }
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Очистить", color = Color(0xFFCFCFD6), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(text = "ByeDPI стратегия (аргументы)", color = Color(0xFF8B8B93), fontSize = 11.sp)
                BasicTextField(
                    value = byedpiCfg,
                    onValueChange = onByedpiChange,
                    textStyle = androidx.compose.ui.text.TextStyle(
                        color = Color.White,
                        fontSize = 13.sp,
                        fontFamily = FontFamily.Monospace
                    ),
                    cursorBrush = SolidColor(Color(0xFF6D5DFC)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 96.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF111114))
                        .border(1.dp, Color(0xFF26262C), RoundedCornerShape(12.dp))
                        .padding(13.dp)
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF6D5DFC))
                        .clickable { onSaveByedpi() }
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Сохранить", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF1D1D23))
                        .clickable { onClearByedpi() }
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Очистить", color = Color(0xFFCFCFD6), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(text = "Hysteria2 ссылка / конфиг", color = Color(0xFF8B8B93), fontSize = 11.sp)
                BasicTextField(
                    value = hysCfg,
                    onValueChange = onHysChange,
                    textStyle = androidx.compose.ui.text.TextStyle(
                        color = Color.White,
                        fontSize = 13.sp,
                        fontFamily = FontFamily.Monospace
                    ),
                    cursorBrush = SolidColor(Color(0xFF6D5DFC)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 96.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF111114))
                        .border(1.dp, Color(0xFF26262C), RoundedCornerShape(12.dp))
                        .padding(13.dp)
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF6D5DFC))
                        .clickable { onSaveHys() }
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Сохранить", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF1D1D23))
                        .clickable { onClearHys() }
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Очистить", color = Color(0xFFCFCFD6), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

// ===== ГЛАВНЫЙ: topbar + кольцо по центру + имя сервера (по дизайну) =====
@Composable
fun MainScreen(
    connected: Boolean,
    onToggle: () -> Unit,
    onJournal: () -> Unit,
    onProxy: () -> Unit,
    onToken: () -> Unit,
    transport: String,
    mieruHost: String,
    naiveHost: String,
    vlessHost: String,
    awgHost: String,
    byedpiHost: String,
    hysHost: String,
    onSelectTransport: (String) -> Unit,
    onExit: () -> Unit,
    onDeleteTransport: (String) -> Unit
) {
    var showMenu by remember { mutableStateOf(false) }
    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "YT PROXY",
                    color = Color(0xFF6F6F78),
                    fontSize = 13.sp,
                    letterSpacing = 2.sp
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier.size(40.dp).clip(CircleShape).clickable { onToken() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Default.Add,
                            contentDescription = "Add server",
                            tint = Color(0xFF8B8B93),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Box(
                        modifier = Modifier.size(40.dp).clip(CircleShape).clickable { showMenu = true },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Default.MoreVert,
                            contentDescription = "Menu",
                            tint = Color(0xFFCFCFD6),
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }
            Column(
                modifier = Modifier.fillMaxWidth().weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                ConnectRing(connected = connected, onToggle = onToggle)
                Spacer(Modifier.height(18.dp))
                ServerRow(
                    label = "Сервер 1 · non.sheremetev.fun",
                    active = transport == "tls",
                    connected = connected,
                    onClick = { onSelectTransport("tls") }
                )
                if (mieruHost.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    ServerRow(
                        label = "Mieru · $mieruHost",
                        active = transport == "mieru",
                        connected = connected,
                        onClick = { onSelectTransport("mieru") }
                    )
                }
                if (naiveHost.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    ServerRow(
                        label = "Naive · $naiveHost",
                        active = transport == "naive",
                        connected = connected,
                        onClick = { onSelectTransport("naive") }
                    )
                }
                if (vlessHost.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    ServerRow(
                        label = "VLESS · $vlessHost",
                        active = transport == "vless",
                        connected = connected,
                        onClick = { onSelectTransport("vless") }
                    )
                }
                if (awgHost.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    ServerRow(
                        label = "AWG · $awgHost",
                        active = transport == "awg",
                        connected = connected,
                        onClick = { onSelectTransport("awg") }
                    )
                }
                if (byedpiHost.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    ServerRow(
                        label = "ByeDPI · $byedpiHost",
                        active = transport == "byedpi",
                        connected = connected,
                        onClick = { onSelectTransport("byedpi") }
                    )
                }
                if (hysHost.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    ServerRow(
                        label = "Hysteria2 · $hysHost",
                        active = transport == "hys",
                        connected = connected,
                        onClick = { onSelectTransport("hys") }
                    )
                }
                Spacer(Modifier.height(36.dp))
            }
        }
        DesignMenu(
            expanded = showMenu,
            onDismiss = { showMenu = false },
            onJournal = { showMenu = false; onJournal() },
            onProxy = { showMenu = false; onProxy() },
            onToken = { showMenu = false; onToken() }
        )
    }
}

// ===== МЕНЮ: панель #141418 / border #26262C / radius 14, scale+fade 150ms =====
@Composable
fun DesignMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    onJournal: () -> Unit,
    onProxy: () -> Unit,
    onToken: () -> Unit
) {
    if (!expanded) return
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { visible = true }
    val scale by animateFloatAsState(if (visible) 1f else 0.95f, tween(150), label = "menuScale")
    val alpha by animateFloatAsState(if (visible) 1f else 0f, tween(150), label = "menuAlpha")
    val density = LocalDensity.current
    val ox = with(density) { -14.dp.roundToPx() }
    val oy = with(density) { 56.dp.roundToPx() }
    Popup(
        alignment = Alignment.TopEnd,
        offset = IntOffset(ox, oy),
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true)
    ) {
        Column(
            modifier = Modifier
                .graphicsLayer {
                    scaleX = scale; scaleY = scale; this.alpha = alpha
                    transformOrigin = TransformOrigin(1f, 0f)
                }
                .width(220.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0xFF141418))
                .border(1.dp, Color(0xFF26262C), RoundedCornerShape(14.dp))
                .padding(6.dp)
        ) {
            DesignMenuItem("Журнал", onJournal)
            DesignMenuItem("Проксирование", onProxy)
            DesignMenuItem("Токен", onToken)
        }
    }
}

@Composable
fun DesignMenuItem(text: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(9.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 11.dp)
    ) {
        Text(text, color = Color(0xFFE6E6EB), fontSize = 14.sp)
    }
}

// ===== КОЛЬЦО: 230dp, свечение при connected, вибрация на toggle =====
@Composable
fun ConnectRing(connected: Boolean, onToggle: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    val borderColor by animateColorAsState(
        if (connected) Color(0xFF6D5DFC) else Color(0xFF3A3A42), tween(250), label = "ringBorder")
    val glow by animateFloatAsState(if (connected) 1f else 0f, tween(250), label = "ringGlow")
    Box(modifier = Modifier.size(330.dp), contentAlignment = Alignment.Center) {
        Box(modifier = Modifier.matchParentSize().drawBehind {
            if (glow > 0f) drawCircle(brush = Brush.radialGradient(
                listOf(Color(0xFF6D5DFC).copy(alpha = 0.35f * glow), Color.Transparent),
                center = center, radius = size.minDimension / 2f))
        })
        Box(
            modifier = Modifier
                .size(230.dp)
                .clip(CircleShape)
                .drawBehind {
                    drawCircle(brush = Brush.radialGradient(
                        listOf(Color(0xFF6D5DFC).copy(alpha = 0.10f), Color.Transparent),
                        center = Offset(size.width * 0.5f, size.height * 0.45f),
                        radius = size.minDimension * 0.65f))
                    if (glow > 0f) drawCircle(brush = Brush.radialGradient(
                        listOf(Color.Transparent, Color(0xFF6D5DFC).copy(alpha = 0.12f * glow)),
                        center = center, radius = size.minDimension / 2f))
                }
                .border(1.5.dp, borderColor, CircleShape)
                .clickable {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onToggle()
                },
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = if (connected) "Отключиться" else "Подключиться",
                color = Color.White,
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

// ===== ПРОКСИРОВАНИЕ: адрес/порт + Сохранить/Очистить + Приложения =====
@Composable
fun ProxyScreen(
    host: String,
    port: String,
    onHostChange: (String) -> Unit,
    onPortChange: (String) -> Unit,
    onSave: () -> Unit,
    onClear: () -> Unit,
    onBack: () -> Unit,
    onApps: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 16.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.Default.ArrowBack, contentDescription = "Назад", tint = Color(0xFFCFCFD6))
            }
            Spacer(Modifier.width(10.dp))
            Text(
                text = "Проксирование",
                color = Color(0xFFE6E6EB),
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
        }
        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(Color(0xFF141418)))
        Column(
            modifier = Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Адрес прокси", color = Color(0xFF8B8B93), fontSize = 11.sp)
                BasicTextField(
                    value = host,
                    onValueChange = onHostChange,
                    singleLine = true,
                    textStyle = androidx.compose.ui.text.TextStyle(
                        color = Color.White, fontSize = 13.sp, fontFamily = FontFamily.Monospace),
                    cursorBrush = SolidColor(Color(0xFF6D5DFC)),
                    modifier = Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF111114))
                        .border(1.dp, Color(0xFF26262C), RoundedCornerShape(12.dp))
                        .padding(13.dp)
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Порт", color = Color(0xFF8B8B93), fontSize = 11.sp)
                BasicTextField(
                    value = port,
                    onValueChange = onPortChange,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    textStyle = androidx.compose.ui.text.TextStyle(
                        color = Color.White, fontSize = 13.sp, fontFamily = FontFamily.Monospace),
                    cursorBrush = SolidColor(Color(0xFF6D5DFC)),
                    modifier = Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF111114))
                        .border(1.dp, Color(0xFF26262C), RoundedCornerShape(12.dp))
                        .padding(13.dp)
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier.weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF6D5DFC))
                        .clickable { onSave() }
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) { Text("Сохранить", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
                Box(
                    modifier = Modifier.weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF1D1D23))
                        .clickable { onClear() }
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) { Text("Очистить", color = Color(0xFFCFCFD6), fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
            }
            Box(
                modifier = Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFF1D1D23))
                    .clickable { onApps() }
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.Center
            ) { Text("Приложения", color = Color(0xFFCFCFD6), fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
            
        }
    }
}

// ===== СТРОКА-СЕРВЕР: точка + имя; активная ярче, тап = выбор транспорта =====
@Composable
fun ServerRow(label: String, active: Boolean, connected: Boolean, onClick: () -> Unit, onDelete: (() -> Unit)? = null) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val dot = when {
            !active -> Color(0xFF3A3A42)
            connected -> Color(0xFF4ADE80)
            else -> Color(0xFF6D5DFC)
        }
        Box(
            modifier = Modifier.size(7.dp).drawBehind {
                drawCircle(brush = Brush.radialGradient(
                    listOf(dot.copy(alpha = 0.6f), Color.Transparent),
                    center = center, radius = size.minDimension * 1.6f))
            }.clip(CircleShape).background(dot)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = label,
            color = if (active) Color(0xFFE6E6EB) else Color(0xFF6F6F78),
            fontSize = 13.sp,
            letterSpacing = 0.4.sp
        )

    }
}
