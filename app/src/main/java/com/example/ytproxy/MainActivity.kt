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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.net.Socket
import java.net.InetAddress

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
                }
            )
        }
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
fun Screen(connected: Boolean, onToggle: () -> Unit) {
    val ctx = LocalContext.current
    var logs by remember { mutableStateOf(LogStore.snapshot()) }
    val prefs = ctx.getSharedPreferences("ytproxy", Context.MODE_PRIVATE)
    var token by remember { mutableStateOf(prefs.getString("proxy_token", "") ?: "") }
    var showMenu by remember { mutableStateOf(false) }
    var showAppSelector by remember { mutableStateOf(false) }
    var screen by remember { mutableStateOf("main") }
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

    if (screen == "token") {
        TokenScreen(
            token = token,
            onTokenChange = { token = it },
            onSave = { prefs.edit().putString("proxy_token", token.trim()).apply() },
            onClear = { token = ""; prefs.edit().remove("proxy_token").apply() },
            onBack = { screen = "main" }
        )
    } else if (screen == "journal") {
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
    } else Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {

                Spacer(Modifier.height(24.dp))


        Box(
            modifier = Modifier
                .size(200.dp)
                .clip(CircleShape)
                .background(Color(0xFF0A0A0A))
                .border(
                    width = 2.dp,
                    brush = Brush.radialGradient(listOf(Color.White, Color(0xFF6A6A6A))),
                    shape = CircleShape
                )
                .clickable { onToggle() },
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = if (connected) "Отключиться" else "Подключиться",
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.Medium
            )
        }

        Spacer(Modifier.height(24.dp))

            
        }
        
        // Меню три точки
        Box(modifier = Modifier.align(Alignment.TopEnd)) {
            IconButton(onClick = { showMenu = true }) {
                Icon(
                    imageVector = androidx.compose.material.icons.Icons.Default.MoreVert,
                    contentDescription = "Menu",
                    tint = Color.White
                )
            }
            DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                DropdownMenuItem(
                    text = { Text("Журнал") },
                    onClick = { showMenu = false; screen = "journal" }
                )
                DropdownMenuItem(
                    text = { Text("Токен") },
                    onClick = { showMenu = false; screen = "token" }
                )
                DropdownMenuItem(
                    text = { Text("Select Apps") },
                    onClick = {
                        showMenu = false
                        showAppSelector = true
                    }
                )
            }
        }
    }
    
    // Диалог выбора приложений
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
    onBack: () -> Unit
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
            modifier = Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 16.dp),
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
        }
    }
}
