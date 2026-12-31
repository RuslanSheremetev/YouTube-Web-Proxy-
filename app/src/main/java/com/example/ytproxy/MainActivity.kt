package com.example.ytproxy

import android.content.Intent
import android.net.VpnService
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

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

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 1 && resultCode == RESULT_OK) startVpn()
    }
}

@Composable
fun Screen(connected: Boolean, onToggle: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .padding(24.dp)
    ) {
        // Центральное кольцо
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .size(220.dp)
                .clip(CircleShape)
                .background(Color(0xFF0A0A0A))
                .border(
                    width = 2.dp,
                    brush = Brush.radialGradient(
                        colors = listOf(Color.White, Color(0xFF6A6A6A))
                    ),
                    shape = CircleShape
                )
                .clickable { onToggle() },
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = if (connected) "Отключиться" else "Подключиться",
                color = Color.White,
                fontSize = 20.sp,
                fontWeight = FontWeight.Medium
            )
        }

        // Раздельное туннелирование
        Row(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(bottom = 170.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("↗", color = Color(0xFF9E9E9E), fontSize = 18.sp)
            Spacer(Modifier.width(10.dp))
            Text(
                "Раздельное туннелирование включено",
                color = Color(0xFF9E9E9E),
                fontSize = 14.sp
            )
            Spacer(Modifier.width(8.dp))
            Text("⌄", color = Color(0xFF9E9E9E), fontSize = 16.sp)
        }

        // Карточка сервера
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(Color(0xFF1A1A1A))
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "Сервер 1",
                color = Color.White,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "AmneziaWG | 13.143.129.34",
                color = Color(0xFF9E9E9E),
                fontSize = 14.sp
            )
        }
    }
}
