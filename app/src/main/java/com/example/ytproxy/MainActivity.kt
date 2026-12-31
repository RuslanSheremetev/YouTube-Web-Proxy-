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
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(40.dp))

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

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = {
                val text = LogStore.snapshot().joinToString("\n")
                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("logs", text))
            }) { Text("Скопировать") }

            Button(onClick = { LogStore.clear(); logs = emptyList() }) { Text("Очистить") }
            Button(onClick = { testSocks5() }) { Text("Тест SOCKS5") }
        }

        Spacer(Modifier.height(12.dp))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0xFF1A1A1A))
                .padding(8.dp)
                .verticalScroll(rememberScrollState())
        ) {
            logs.forEach { line ->
                Text(
                    text = line,
                    color = Color(0xFFBDBDBD),
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
        }
    }
}


private fun testSocks5() {
    Thread {
        try {
            val s = Socket("127.0.0.1", 1080)
            s.soTimeout = 5000
            val out = s.getOutputStream()
            val ins = s.getInputStream()

            // greeting
            out.write(byteArrayOf(5, 1, 0)); out.flush()
            val resp = ByteArray(2); val n1 = ins.read(resp)
            if (n1 < 2 || resp[0].toInt() != 5 || resp[1].toInt() != 0) {
                LogStore.add("Socks5Test", "greeting failed: ${resp.joinToString()}")
                s.close(); return@Thread
            }

            // CONNECT www.youtube.com:443
            val host = "www.youtube.com"
            val hb = host.toByteArray()
            val req = ByteArray(4 + 1 + hb.size + 2)
            req[0] = 5.toByte(); req[1] = 1.toByte(); req[2] = 0.toByte(); req[3] = 3.toByte()
            req[4] = hb.size.toByte()
            System.arraycopy(hb, 0, req, 5, hb.size)
            req[5 + hb.size] = 0x01.toByte(); req[6 + hb.size] = 0xBB.toByte() // 443
            out.write(req); out.flush()

            val hdr = ByteArray(4); val n2 = ins.read(hdr)
            if (n2 < 4) {
                LogStore.add("Socks5Test", "connect response short")
                s.close(); return@Thread
            }
            if (hdr[1].toInt() != 0) {
                LogStore.add("Socks5Test", "CONNECT rejected: ${hdr.joinToString()}")
                s.close(); return@Thread
            }
            // дочитать остаток (atyp + addr + port)
            val atyp = hdr[3].toInt() and 0xFF
            val len = when (atyp) {
                1 -> 4 + 2
                4 -> 16 + 2
                3 -> { val l = ins.read(); l + 2 }
                else -> 0
            }
            if (len > 0) {
                val skip = ByteArray(len); ins.read(skip)
            }
            LogStore.add("Socks5Test", "OK: CONNECT $host:443 succeeded")
            s.close()
        } catch (e: Throwable) {
            LogStore.add("Socks5Test", "failed: ${e.javaClass.simpleName}: ${e.message}")
        }
    }.start()
}
