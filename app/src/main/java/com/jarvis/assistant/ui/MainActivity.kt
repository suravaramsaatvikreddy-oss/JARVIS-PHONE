package com.jarvis.assistant.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import com.jarvis.assistant.ai.Brain
import com.jarvis.assistant.ai.PROVIDERS
import com.jarvis.assistant.ai.prefs
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.jarvis.assistant.service.JarvisForegroundService

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFF00E5FF), background = Color.Black)) {
                val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
                    JarvisForegroundService.start(this)
                }
                Surface(Modifier.fillMaxSize(), color = Color.Black) {
                    Column(Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
                        Text("JARVIS", style = MaterialTheme.typography.displayMedium, color = Color(0xFF00E5FF))
                        Button(onClick = {
                            ask.launch(if (Build.VERSION.SDK_INT >= 33)
                                arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS)
                                else arrayOf(Manifest.permission.RECORD_AUDIO))
                        }) { Text("Grant and start") }
                        Button(onClick = {
                            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.parse("package:$packageName")))
                        }) { Text("Battery: set Unrestricted") }
                        Button(onClick = {
                            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:$packageName")))
                        }) { Text("Allow display over other apps") }
                        Button(onClick = { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }) {
                            Text("Accessibility access")
                        }
                        Button(onClick = { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }) {
                            Text("Notification access")
                        }
                        SettingsForm()
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsForm() {
    val context = LocalContext.current
    val p = remember { prefs(context) }
    var status by remember { mutableStateOf("") }

    @Composable
    fun field(key: String, label: String, initial: String = "", secret: Boolean = false) {
        var value by remember { mutableStateOf(p.getString(key, initial).orEmpty()) }
        OutlinedTextField(value, {
            value = it
            p.edit().putString(key, it.trim()).apply()
        }, label = { Text(label) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None)
    }

    field("order", "Failover order", PROVIDERS.keys.joinToString(","))
    field("lang", "Listening language (en-IN or te-IN)", "en-IN")
    PROVIDERS.keys.forEach {
        field("$it.key", "$it API key", secret = true)
        field("$it.model", "$it model name")
    }
    Button(onClick = {
        status = "Testing..."
        Thread {
            val reply = Brain(context.applicationContext).ask("Say hello", false)
            (context as ComponentActivity).runOnUiThread { status = reply }
        }.start()
    }) { Text("Test connection") }
    Text(status, color = Color(0xFFFFB300))
}
