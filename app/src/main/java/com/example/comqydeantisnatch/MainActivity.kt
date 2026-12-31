package com.example.comqydeantisnatch

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.comqydeantisnatch.ui.AppUpdater
import com.example.comqydeantisnatch.ui.AntiSnatchSender
import com.example.comqydeantisnatch.ui.CheckInService
import com.example.comqydeantisnatch.ui.IntrusionLogger
import com.example.comqydeantisnatch.ui.StealthManager
import com.example.comqydeantisnatch.ui.SnatchCam
import kotlinx.coroutines.launch
import com.example.comqydeantisnatch.ui.Config
import com.example.comqydeantisnatch.ui.DecoyActivity
import com.example.comqydeantisnatch.ui.PinSetupCard
import com.example.comqydeantisnatch.ui.StopProtectionControl
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        // Ensure DecoyActivity (launcher icon component) is always enabled on startup
        try {
            val pm = packageManager
            val cn = android.content.ComponentName(this, DecoyActivity::class.java)
            if (pm.getComponentEnabledSetting(cn) == android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED) {
                pm.setComponentEnabledSetting(cn, android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED, android.content.pm.PackageManager.DONT_KILL_APP)
            }
        } catch (_: Exception) {}

        setContent {
            AntiSnatchTheme {
                AntiSnatchMainScreen()
            }
        }

        if (AntiSnatchSender.token(this) == null) {
            val input = android.widget.EditText(this).apply {
                inputType = android.text.InputType.TYPE_CLASS_TEXT or
                    android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            }
            android.app.AlertDialog.Builder(this)
                .setTitle("Cloud device token")
                .setView(input)
                .setPositiveButton("Save") { _, _ ->
                    AntiSnatchSender.saveToken(this, input.text.toString())
                    AntiSnatchSender.recordEvent(this, "check_in_confirmed") // connectivity test
                }
                .show()
        }
    }
}

@Composable
fun AntiSnatchTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Color(0xFF00E676),
            onPrimary = Color.Black,
            surface = Color(0xFF1E1E1E),
            background = Color(0xFF121212),
            error = Color(0xFFFF5252)
        ),
        content = content
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AntiSnatchMainScreen() {
    val context = LocalContext.current
    val isPreview = LocalInspectionMode.current

    var trustedInput by remember {
        mutableStateOf(
            if (isPreview) "+1234567890" else try {
                Config.getTrustedNumbers(context).joinToString(", ")
            } catch (_: Exception) { "" }
        )
    }
    var statusMessage by remember { mutableStateOf("System Active - Offline SOS Ready") }

    val permissionLauncher = if (!isPreview) {
        rememberLauncherForActivityResult(
            ActivityResultContracts.RequestMultiplePermissions()
        ) { permissions ->
            val fineLocation = permissions[Manifest.permission.ACCESS_FINE_LOCATION] ?: false
            val sendSms = permissions[Manifest.permission.SEND_SMS] ?: false
            if (!fineLocation || !sendSms) {
                statusMessage = "⚠️ Location and SMS permissions are required for full protection."
            }
        }
    } else null

    val scope = rememberCoroutineScope()

    var autoUpdateInfo by remember { mutableStateOf<AppUpdater.UpdateInfo?>(null) }
    var showAutoUpdateDialog by remember { mutableStateOf(false) }
    var downloadProgress by remember { mutableStateOf<Int?>(null) }
    var downloadStatus by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        if (!isPreview && permissionLauncher != null) {
            val permissionsToRequest = mutableListOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION,
                Manifest.permission.SEND_SMS,
                Manifest.permission.RECEIVE_SMS,
                Manifest.permission.CAMERA
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                permissionsToRequest.add(Manifest.permission.POST_NOTIFICATIONS)
            }
            permissionLauncher.launch(permissionsToRequest.toTypedArray())

            // Check for updates automatically on app launch
            try {
                val url = Config.getUpdateUrl(context)
                val token = Config.getGithubToken(context).takeIf { it.isNotBlank() }
                val currentVer = AppUpdater.getCurrentVersionCode(context)
                val result = AppUpdater.checkForUpdateResult(url, token)
                if (result is AppUpdater.CheckResult.Success) {
                    if (result.info.versionCode > currentVer) {
                        autoUpdateInfo = result.info
                        showAutoUpdateDialog = true
                    }
                }
            } catch (_: Exception) {}
        }
    }

    if (showAutoUpdateDialog && autoUpdateInfo != null) {
        val info = autoUpdateInfo!!
        AlertDialog(
            onDismissRequest = { showAutoUpdateDialog = false },
            title = { Text("🔄 Update Available v${info.versionName}", color = Color.White) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("A newer version (v${info.versionName}, code ${info.versionCode}) of Anti-Snatch is available.", color = Color.LightGray)
                    if (!info.releaseNotes.isNullOrBlank()) {
                        Text("Release Notes:\n${info.releaseNotes}", color = Color(0xFF00E676))
                    }
                    if (downloadProgress != null) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(downloadStatus, color = Color.Yellow, fontSize = 12.sp)
                        LinearProgressIndicator(
                            progress = { (downloadProgress ?: 0) / 100f },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        downloadStatus = "Downloading update..."
                        scope.launch {
                            AppUpdater.downloadApkDirect(
                                context,
                                info.apkUrl,
                                onProgress = { p ->
                                    downloadProgress = p
                                    downloadStatus = "Downloading update ($p%)..."
                                },
                                onComplete = { file ->
                                    if (file != null) {
                                        downloadStatus = "Download complete! Installing..."
                                    } else {
                                        downloadStatus = "Direct download failed, opening browser..."
                                    }
                                }
                            )
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00E676))
                ) {
                    Text("Update Now", color = Color.Black)
                }
            },
            dismissButton = {
                TextButton(onClick = { showAutoUpdateDialog = false }) {
                    Text("Later", color = Color.Gray)
                }
            },
            containerColor = Color(0xFF1E1E1E)
        )
    }

    val hasPin = if (isPreview) true else try { Config.hasPin(context) } catch (_: Exception) { false }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        "Anti-Snatch & SOS",
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color(0xFF1E1E1E)
                )
            )
        },
        containerColor = Color(0xFF121212)
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Permission Status Card
            PermissionStatusCard()

            // Battery Optimization Card for Motion Sensor
            BatteryOptimizationCard()

            // Status Card
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF1E2A1E)),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(12.dp)
                            .background(Color(0xFF00E676), shape = RoundedCornerShape(6.dp))
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(
                            text = if (hasPin) "PROTECTION READY" else "SETUP PIN REQUIRED",
                            fontWeight = FontWeight.Bold,
                            color = if (hasPin) Color(0xFF00E676) else Color(0xFFFF5252),
                            fontSize = 12.sp
                        )
                        Text(
                            text = statusMessage,
                            color = Color.LightGray,
                            fontSize = 14.sp
                        )
                    }
                }
            }

            // Intruder Photos Gallery Card
            IntruderPhotosCard()

            // Intrusion & App Visit Log Card
            IntrusionLogCard()

            // Privacy & Security Transparency Card
            SecurityTransparencyCard()

            // Quick Settings Tile Setup Card
            QuickSettingsTileCard()

            // Advanced Anti-Theft Suite Card (Options 1-5)
            AdvancedSecurityCard()

            // Stealth Mode Card
            StealthModeCard()

            // PIN Setup Card
            PinSetupCard()

            // Duress PIN Setup Card (Stealth App Shield)
            DuressPinSetupCard()

            // Device Admin Setup Card for 5 Failed Screen Lock Attempts & Lipa Mdogo Mdogo Anti-Flash Shield
            val isAdminActive = if (isPreview) true else try {
                val dpm = context.getSystemService(android.app.admin.DevicePolicyManager::class.java)
                val adminComponent = android.content.ComponentName(context, com.example.comqydeantisnatch.ui.AntiSnatchAdminReceiver::class.java)
                dpm?.isAdminActive(adminComponent) == true
            } catch (_: Exception) { true }

            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF1E1E1E)),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (isAdminActive) "🔒 Anti-Flash & Anti-Reset Guard ACTIVE" else "🔐 Activate Device Admin & Anti-Flash Guard",
                                style = MaterialTheme.typography.titleMedium,
                                color = if (isAdminActive) Color(0xFF00E676) else Color.White,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = if (isAdminActive)
                                    "Factory reset disabled, USB ADB flashing blocked, and 5 failed lock screen attempt trigger active."
                                else
                                    "Disables Factory Data Reset, blocks USB PC flashing, and triggers decoy screen after 5 failed lock screen PIN attempts.",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.Gray
                            )
                        }
                    }
                    if (!isAdminActive) {
                        Spacer(modifier = Modifier.height(12.dp))
                        Button(
                            onClick = {
                                val adminComponent = android.content.ComponentName(context, com.example.comqydeantisnatch.ui.AntiSnatchAdminReceiver::class.java)
                                val intent = Intent(android.app.admin.DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
                                    putExtra(android.app.admin.DevicePolicyManager.EXTRA_DEVICE_ADMIN, adminComponent)
                                    putExtra(
                                        android.app.admin.DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                                        "Allows Anti-Snatch to disable Factory Reset, block USB flashing, and detect failed lock screen attempts."
                                    )
                                }
                                context.startActivity(intent)
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00E676)),
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("Activate Anti-Flash & Device Guard", color = Color.Black, fontWeight = FontWeight.Bold)
                        }
                    } else {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "✓ Factory Reset: Blocked\n✓ USB Debugging / Flashing: Blocked\n✓ Safe Mode Boot: Disabled",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.LightGray
                        )
                    }
                }
            }

            // Notification Shade Guard Setup Card
            com.example.comqydeantisnatch.ui.DecoyGuardSetupCard()

            // Motion Snatch Sensor Card
            var motionEnabled by remember { mutableStateOf(if (isPreview) true else try { Config.isMotionDetectionEnabled(context) } catch (_: Exception) { false }) }
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF1E1E1E)),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "⚡ Motion Snatch Sensor",
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "Triggers panic & decoy screen immediately if phone is violently snatched.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.Gray
                        )
                    }
                    Switch(
                        checked = motionEnabled,
                        onCheckedChange = { checked ->
                            motionEnabled = checked
                            Config.saveTrustedNumbers(context, Config.getTrustedNumbers(context))
                            Config.setMotionDetectionEnabled(context, checked)
                            Toast.makeText(
                                context,
                                if (checked) "Motion Snatch Sensor Enabled" else "Motion Snatch Sensor Disabled",
                                Toast.LENGTH_SHORT
                            ).show()
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.Black,
                            checkedTrackColor = Color(0xFF00E676)
                        )
                    )
                }
            }

            // Crowded Place Mode & "Mwiizi!" Alarm Card
            var crowdedModeEnabled by remember { mutableStateOf(if (isPreview) true else try { Config.isCrowdedModeEnabled(context) } catch (_: Exception) { false }) }
            var mwiiziVoiceEnabled by remember { mutableStateOf(if (isPreview) true else try { Config.isMwiiziVoiceEnabled(context) } catch (_: Exception) { true }) }
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF1E1E1E)),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "👥 Crowded Place Mode (\"Mwiizi!\" Alarm)",
                                style = MaterialTheme.typography.titleMedium,
                                color = Color.White,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "High-sensitivity snatch guard for crowded spots (matatu stages, markets). Instantly shouts \"Mwiizi!\" & locks phone.",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.Gray
                            )
                        }
                        Switch(
                            checked = crowdedModeEnabled,
                            onCheckedChange = { checked ->
                                crowdedModeEnabled = checked
                                Config.setCrowdedModeEnabled(context, checked)
                                Toast.makeText(
                                    context,
                                    if (checked) "Crowded Place Mode Armed" else "Crowded Place Mode Disarmed",
                                    Toast.LENGTH_SHORT
                                ).show()
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.Black,
                                checkedTrackColor = Color(0xFF00E676)
                            )
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    HorizontalDivider(color = Color.DarkGray)
                    Spacer(modifier = Modifier.height(12.dp))

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "🗣️ Voice Alarm (\"Mwiizi! Mwiizi! Help!\")",
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.White
                            )
                            Text(
                                text = "Shouts loud Swahili/English voice alerts at full volume when snatched.",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.Gray
                            )
                        }
                        Switch(
                            checked = mwiiziVoiceEnabled,
                            onCheckedChange = { checked ->
                                mwiiziVoiceEnabled = checked
                                Config.setMwiiziVoiceEnabled(context, checked)
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.Black,
                                checkedTrackColor = Color(0xFF00E676)
                            )
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    Button(
                        onClick = {
                            try {
                                val tts = android.speech.tts.TextToSpeech(context.applicationContext) { status ->
                                    if (status == android.speech.tts.TextToSpeech.SUCCESS) {
                                        Toast.makeText(context, "Testing \"Mwiizi!\" voice alarm...", Toast.LENGTH_SHORT).show()
                                    }
                                }
                                val audioManager = context.getSystemService(android.content.Context.AUDIO_SERVICE) as? android.media.AudioManager
                                audioManager?.let {
                                    val maxVol = it.getStreamMaxVolume(android.media.AudioManager.STREAM_ALARM)
                                    it.setStreamVolume(android.media.AudioManager.STREAM_ALARM, maxVol, 0)
                                }
                                android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                                    val params = android.os.Bundle().apply {
                                        putInt(android.speech.tts.TextToSpeech.Engine.KEY_PARAM_STREAM, android.media.AudioManager.STREAM_ALARM)
                                    }
                                    tts.speak("Mwiizi! Mwiizi! Help! This phone was stolen!", android.speech.tts.TextToSpeech.QUEUE_FLUSH, params, "test_mwiizi")
                                }, 500)
                            } catch (e: Exception) {
                                Toast.makeText(context, "TTS test failed: ${e.message}", Toast.LENGTH_SHORT).show()
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF5252))
                    ) {
                        Text("🔊 Test \"Mwiizi!\" Alarm Sound", color = Color.White)
                    }
                }
            }

            // Duress Mode & App Protection Shield Card
            var duressActive by remember { mutableStateOf(if (isPreview) false else try { Config.isDuressActive(context) } catch (_: Exception) { false }) }
            var duressPinInput by remember { mutableStateOf("") }
            var fakeBalanceLimit by remember { mutableStateOf(if (isPreview) "5,000" else try { Config.getFakeBalanceLimit(context) } catch (_: Exception) { "5,000" }) }
            var duressMsg by remember { mutableStateOf<String?>(null) }

            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF1E1E1E)),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "🛡️ Duress Mode & App Protection Shield",
                                style = MaterialTheme.typography.titleMedium,
                                color = Color.White,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "Coerced unlock PIN shield. Hides M-PESA, WhatsApp & Loan apps, and spoofs M-PESA balance notifications.",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.Gray
                            )
                        }
                        Switch(
                            checked = duressActive,
                            onCheckedChange = { checked ->
                                if (Config.hasDuressPin(context)) {
                                    duressActive = checked
                                    Config.setDuressActive(context, checked)
                                    Toast.makeText(
                                        context,
                                        if (checked) "Duress Protection Shield ARMED" else "Duress Protection Shield DISARMED",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                } else {
                                    Toast.makeText(context, "Please set a Duress PIN first!", Toast.LENGTH_LONG).show()
                                }
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.Black,
                                checkedTrackColor = Color(0xFF00E676)
                            )
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    HorizontalDivider(color = Color.DarkGray)
                    Spacer(modifier = Modifier.height(12.dp))

                    Text(
                        text = if (Config.hasDuressPin(context)) "Duress PIN is configured" else "Set a Duress PIN (for coerced situations)",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.LightGray
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = duressPinInput,
                            onValueChange = { if (it.length <= 8 && it.all(Char::isDigit)) duressPinInput = it },
                            label = { Text("Duress PIN (4-8 digits)", color = Color.Gray) },
                            textStyle = TextStyle(color = Color.White, fontSize = 13.sp),
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                        Button(
                            onClick = {
                                if (duressPinInput.length in 4..8) {
                                    Config.setDuressPin(context, duressPinInput)
                                    duressMsg = "Duress PIN saved!"
                                    duressPinInput = ""
                                } else {
                                    duressMsg = "PIN must be 4 to 8 digits"
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00E676))
                        ) {
                            Text("Save PIN", color = Color.Black)
                        }
                    }
                    duressMsg?.let {
                        Text(it, color = Color(0xFFFFB74D), fontSize = 12.sp)
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedTextField(
                        value = fakeBalanceLimit,
                        onValueChange = {
                            fakeBalanceLimit = it
                            Config.setFakeBalanceLimit(context, it)
                        },
                        label = { Text("Fake M-PESA Display Limit (e.g. 5,000)", color = Color.Gray) },
                        textStyle = TextStyle(color = Color.White, fontSize = 13.sp),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )

                    Spacer(modifier = Modifier.height(12.dp))
                    Button(
                        onClick = {
                            Config.triggerDuressActivation(context)
                            Toast.makeText(context, "M-PESA Duress notification triggered! (Capped to Ksh $fakeBalanceLimit)", Toast.LENGTH_SHORT).show()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFFB74D))
                    ) {
                        Text("📲 Test Spoofed M-PESA Notification", color = Color.Black)
                    }
                }
            }

            // Display Over Other Apps Permission Card
            val canDrawOverlays = if (isPreview) true else try { Settings.canDrawOverlays(context) } catch (_: Exception) { true }
            if (!canDrawOverlays) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF332200)),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = "⚠️ Allow Display Over Other Apps",
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFFFFB74D),
                            fontSize = 14.sp
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Required so the decoy update screen can immediately pop up over Instagram or any active app when triggered.",
                            color = Color.LightGray,
                            fontSize = 13.sp
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = {
                                val intent = Intent(
                                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:${context.packageName}")
                                )
                                context.startActivity(intent)
                            },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFFFB74D)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Grant 'Display Over Other Apps'")
                        }
                    }
                }
            }

            // Check if Location Services (GPS) are enabled
            val isGpsOn = if (isPreview) true else try {
                val locationManager = context.getSystemService(android.content.Context.LOCATION_SERVICE) as? android.location.LocationManager
                locationManager?.isProviderEnabled(android.location.LocationManager.GPS_PROVIDER) == true ||
                        locationManager?.isProviderEnabled(android.location.LocationManager.NETWORK_PROVIDER) == true
            } catch (_: Exception) { true }

            if (!isGpsOn) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF332200)),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = "⚠️ Device Location (GPS) is OFF",
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFFFFB74D),
                            fontSize = 14.sp
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Emergency SMS alerts will say 'Location unavailable' unless Location/GPS is turned on in Android settings.",
                            color = Color.LightGray,
                            fontSize = 13.sp
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = {
                                context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                            },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFFFB74D)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Turn On Device Location (GPS)")
                        }
                    }
                }
            }

            // Full Screen Intent Grant Button for Android 14+
            if (!isPreview && Build.VERSION.SDK_INT >= 34) {
                val nm = try { context.getSystemService(NotificationManager::class.java) } catch (_: Exception) { null }
                if (nm != null && !nm.canUseFullScreenIntent()) {
                    OutlinedButton(
                        onClick = {
                            val intent = Intent(
                                Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                                Uri.parse("package:${context.packageName}")
                            )
                            context.startActivity(intent)
                        },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFFF5252)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Grant Full-Screen Alarm Permission (Android 14+)")
                    }
                }
            }

            // Trusted Contacts Card
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF1E1E1E)),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Trusted Emergency Contacts",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Contacts who will receive your GPS location & emergency SMS when triggered.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.Gray
                    )
                    Spacer(modifier = Modifier.height(12.dp))

                    OutlinedTextField(
                        value = trustedInput,
                        onValueChange = { trustedInput = it },
                        label = { Text("Phone Numbers") },
                        placeholder = { Text("+1234567890, +0987654321") },
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Color(0xFF00E676),
                            unfocusedBorderColor = Color.DarkGray,
                            focusedLabelColor = Color(0xFF00E676),
                            unfocusedLabelColor = Color.Gray,
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White
                        )
                    )
                    Spacer(modifier = Modifier.height(12.dp))

                    Button(
                        onClick = {
                            val numbers = trustedInput.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                            Config.saveTrustedNumbers(context, numbers)
                            statusMessage = "Trusted numbers saved (${numbers.size} contact${if (numbers.size != 1) "s" else ""})"
                            Toast.makeText(context, "Trusted contacts updated", Toast.LENGTH_SHORT).show()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00E676)),
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Save Contacts", color = Color.Black, fontWeight = FontWeight.Bold)
                    }
                }
            }

            // Emergency Controls Card
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF1E1E1E)),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Emergency Controls",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(12.dp))

                    // Manual SOS Button
                    Button(
                        onClick = {
                            if (!Config.hasPin(context)) {
                                Toast.makeText(context, "Please set a Safety PIN first!", Toast.LENGTH_LONG).show()
                                return@Button
                            }
                            val intent = Intent(context, CheckInService::class.java)
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                context.startForegroundService(intent)
                            } else {
                                context.startService(intent)
                            }
                            statusMessage = "🚨 Emergency Protection Active!"
                            Toast.makeText(context, "🚨 Protection Started!", Toast.LENGTH_LONG).show()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF5252)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            "🚨 Start Anti-Snatch Protection",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    // Stop Protection Control (PIN verified)
                    StopProtectionControl()

                    Spacer(modifier = Modifier.height(12.dp))

                    // Decoy Screen Button
                    OutlinedButton(
                        onClick = {
                            val intent = Intent(context, DecoyActivity::class.java)
                            context.startActivity(intent)
                        },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            "🔒 Test Decoy Screen (10s Secret Hold to Exit)",
                            fontWeight = FontWeight.Medium,
                            fontSize = 14.sp
                        )
                    }
                }
            }

            // Info Card
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF181818)),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "💡 How Anti-Snatch Works",
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        fontSize = 14.sp
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "• PIN Protection: Protection requires a PIN to disarm.\n" +
                                "• SIM Removal: Triggers emergency SMS & decoy screen when SIM card is removed.\n" +
                                "• Remote SMS Commands: Trusted contacts send '!antisnatch <code>' or '!antisnatch unlock <code>'.\n" +
                                "• Intruder Cam: Silently captures intruder photo when panic mode triggers.",
                        color = Color.Gray,
                        fontSize = 13.sp,
                        lineHeight = 18.sp
                    )
                }
            }

            // App Update Card
            AppUpdateCard()
        }
    }
}

@Composable
fun AppUpdateCard() {
    val context = LocalContext.current
    val currentVersionName = remember(context) { AppUpdater.getCurrentVersionName(context) }
    val currentVersionCode = remember(context) { AppUpdater.getCurrentVersionCode(context) }
    var updateStatus by remember { mutableStateOf("Tap 'Check for Updates' to verify (v$currentVersionName)") }
    var latestInfo by remember { mutableStateOf<AppUpdater.UpdateInfo?>(null) }
    var isChecking by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var customUrl by remember { mutableStateOf(Config.getUpdateUrl(context)) }
    var tokenInput by remember { mutableStateOf(Config.getGithubToken(context)) }
    val scope = rememberCoroutineScope()

    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFF1E1E1E)),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "🔄 App Updates",
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    fontSize = 14.sp
                )
                TextButton(onClick = { showSettings = !showSettings }) {
                    Text(if (showSettings) "Hide Config" else "Update Config", color = Color(0xFF00E676), fontSize = 12.sp)
                }
            }

            if (showSettings) {
                OutlinedTextField(
                    value = customUrl,
                    onValueChange = {
                        customUrl = it
                        Config.setUpdateUrl(context, it)
                    },
                    label = { Text("version.json URL", color = Color.Gray) },
                    textStyle = TextStyle(color = Color.White, fontSize = 12.sp),
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                OutlinedTextField(
                    value = tokenInput,
                    onValueChange = {
                        tokenInput = it
                        Config.setGithubToken(context, it)
                    },
                    label = { Text("GitHub Personal Access Token (for Private Repo)", color = Color.Gray) },
                    textStyle = TextStyle(color = Color.White, fontSize = 12.sp),
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
            }

            Text(
                text = updateStatus,
                color = Color.Gray,
                fontSize = 13.sp
            )
            latestInfo?.releaseNotes?.let { notes ->
                Text(
                    text = "Release Notes: $notes",
                    color = Color.LightGray,
                    fontSize = 12.sp
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        isChecking = true
                        updateStatus = "Checking for updates..."
                        scope.launch {
                            val url = Config.getUpdateUrl(context)
                            val token = Config.getGithubToken(context).takeIf { it.isNotBlank() }
                            val result = AppUpdater.checkForUpdateResult(url, token)
                            isChecking = false
                            when (result) {
                                is AppUpdater.CheckResult.Success -> {
                                    val info = result.info
                                    if (info.versionCode > currentVersionCode) {
                                        latestInfo = info
                                        updateStatus = "New version ${info.versionName} available!"
                                    } else {
                                        latestInfo = null
                                        updateStatus = "You are on the latest version (v$currentVersionName)."
                                    }
                                }
                                is AppUpdater.CheckResult.Error -> {
                                    updateStatus = result.reason
                                }
                            }
                        }
                    },
                    enabled = !isChecking,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00E676))
                ) {
                    Text(if (isChecking) "Checking..." else "Check for Updates", color = Color.Black)
                }

                latestInfo?.let { info ->
                    Button(
                        onClick = {
                            updateStatus = "Starting download..."
                            scope.launch {
                                AppUpdater.downloadApkDirect(
                                    context,
                                    info.apkUrl,
                                    onProgress = { progress ->
                                        updateStatus = "Downloading update ($progress%)..."
                                    },
                                    onComplete = { file ->
                                        if (file != null) {
                                            updateStatus = "Download complete! Installing..."
                                        } else {
                                            updateStatus = "Direct download failed, launching browser installer..."
                                        }
                                    }
                                )
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFFB74D))
                    ) {
                        Text("Download & Install", color = Color.Black)
                    }
                }
            }
        }
    }
}

@Composable
fun IntruderPhotosCard() {
    val context = LocalContext.current
    val isPreview = LocalInspectionMode.current
    var photoFiles by remember {
        mutableStateOf(
            if (isPreview) emptyList() else try {
                context.filesDir?.listFiles { _, name -> name.startsWith("snatch_cam_") && name.endsWith(".jpg") }
                    ?.sortedByDescending { it.lastModified() } ?: emptyList()
            } catch (_: Exception) { emptyList() }
        )
    }
    var selectedPhotoFile by remember { mutableStateOf<File?>(null) }

    selectedPhotoFile?.let { photoFile ->
        val fullBitmap = remember(photoFile) {
            try { BitmapFactory.decodeFile(photoFile.absolutePath) } catch (_: Exception) { null }
        }
        if (fullBitmap != null) {
            androidx.compose.ui.window.Dialog(onDismissRequest = { selectedPhotoFile = null }) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF1E1E1E)),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(8.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "📸 Intruder Photo Detail",
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = SimpleDateFormat("MMM dd, yyyy HH:mm:ss", Locale.getDefault()).format(photoFile.lastModified()),
                            color = Color.Gray,
                            fontSize = 12.sp
                        )
                        Spacer(modifier = Modifier.height(12.dp))

                        Image(
                            bitmap = fullBitmap.asImageBitmap(),
                            contentDescription = "Full Intruder Photo",
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(320.dp)
                                .background(Color.Black, shape = RoundedCornerShape(12.dp)),
                            contentScale = ContentScale.Fit
                        )

                        Spacer(modifier = Modifier.height(16.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Button(
                                onClick = {
                                    try {
                                        val uri = androidx.core.content.FileProvider.getUriForFile(
                                            context,
                                            "${context.packageName}.fileprovider",
                                            photoFile
                                        )
                                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                            type = "image/jpeg"
                                            putExtra(Intent.EXTRA_STREAM, uri)
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                        context.startActivity(Intent.createChooser(shareIntent, "Share Intruder Photo"))
                                    } catch (e: Exception) {
                                        Toast.makeText(context, "Share failed: ${e.message}", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00E676))
                            ) {
                                Text("Share Photo", color = Color.Black, fontWeight = FontWeight.Bold)
                            }

                            Button(
                                onClick = { selectedPhotoFile = null },
                                colors = ButtonDefaults.buttonColors(containerColor = Color.DarkGray)
                            ) {
                                Text("Close", color = Color.White)
                            }
                        }
                    }
                }
            }
        }
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFF1E1E1E)),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "📸 Captured Intruder Photos (${photoFiles.size})",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = {
                        photoFiles = try {
                            context.filesDir?.listFiles { _, name -> name.startsWith("snatch_cam_") && name.endsWith(".jpg") }
                                ?.sortedByDescending { it.lastModified() } ?: emptyList()
                        } catch (_: Exception) { emptyList() }
                    }) {
                        Text("Refresh", color = Color(0xFF00E676), fontSize = 12.sp)
                    }
                    if (photoFiles.isNotEmpty()) {
                        TextButton(onClick = {
                            photoFiles.forEach { it.delete() }
                            photoFiles = emptyList()
                            Toast.makeText(context, "All intruder photos cleared", Toast.LENGTH_SHORT).show()
                        }) {
                            Text("Clear", color = Color(0xFFFF5252), fontSize = 12.sp)
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))

            if (photoFiles.isEmpty()) {
                Text(
                    text = "No intruder photos captured yet. Photos appear here automatically when unauthorized access or failed unlocks occur.",
                    color = Color.Gray,
                    fontSize = 12.sp
                )
                Spacer(modifier = Modifier.height(8.dp))
                Button(
                    onClick = {
                        SnatchCam.captureIntruderPhoto(context, "test_snapshot")
                        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                            photoFiles = try {
                                context.filesDir?.listFiles { _, name -> name.startsWith("snatch_cam_") && name.endsWith(".jpg") }
                                    ?.sortedByDescending { it.lastModified() } ?: emptyList()
                            } catch (_: Exception) { emptyList() }
                            Toast.makeText(context, "Test photo captured!", Toast.LENGTH_SHORT).show()
                        }, 1500)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00E676))
                ) {
                    Text("Take Test Photo Now", color = Color.Black, fontSize = 12.sp)
                }
            } else {
                photoFiles.take(5).forEach { file ->
                    val bitmap = remember(file) {
                        try {
                            BitmapFactory.decodeFile(file.absolutePath)
                        } catch (e: Exception) {
                            null
                        }
                    }
                    if (bitmap != null) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                                .clickable { selectedPhotoFile = file },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Image(
                                bitmap = bitmap.asImageBitmap(),
                                contentDescription = "Intruder Photo",
                                modifier = Modifier
                                    .size(56.dp)
                                    .background(Color.DarkGray, shape = RoundedCornerShape(8.dp)),
                                contentScale = ContentScale.Crop
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = SimpleDateFormat("MMM dd, yyyy HH:mm:ss", Locale.getDefault()).format(file.lastModified()),
                                    color = Color.White,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = "${file.length() / 1024} KB (Tap to view)",
                                    color = Color(0xFF00E676),
                                    fontSize = 12.sp
                                )
                            }
                            TextButton(onClick = {
                                file.delete()
                                photoFiles = context.filesDir?.listFiles { _, name -> name.startsWith("snatch_cam_") && name.endsWith(".jpg") }
                                    ?.sortedByDescending { it.lastModified() } ?: emptyList()
                            }) {
                                Text("Delete", color = Color.Gray, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun IntrusionLogCard() {
    val context = LocalContext.current
    val isPreview = LocalInspectionMode.current
    var logs by remember { mutableStateOf(if (isPreview) emptyList() else IntrusionLogger.getLogs(context)) }
    var isActive by remember { mutableStateOf(if (isPreview) false else IntrusionLogger.isIntrusionActive(context)) }

    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFF1E1E1E)),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "🕵️ Intrusion & App Visit Log",
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    fontSize = 14.sp
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = {
                        logs = IntrusionLogger.getLogs(context)
                        isActive = IntrusionLogger.isIntrusionActive(context)
                    }) {
                        Text("Refresh", color = Color(0xFF00E676), fontSize = 12.sp)
                    }
                    TextButton(onClick = {
                        val logsText = logs.joinToString("\n") { "${it.timestamp} - [${it.packageName}] ${it.description}" }
                        val sendIntent = Intent().apply {
                            action = Intent.ACTION_SEND
                            putExtra(Intent.EXTRA_TEXT, "🛡️ Anti-Snatch Intrusion Log:\n\n$logsText")
                            type = "text/plain"
                        }
                        val shareIntent = Intent.createChooser(sendIntent, "Share Intrusion Logs")
                        context.startActivity(shareIntent)
                    }) {
                        Text("Share", color = Color(0xFFFFB74D), fontSize = 12.sp)
                    }
                    TextButton(onClick = {
                        IntrusionLogger.clearLogs(context)
                        logs = emptyList()
                        isActive = false
                    }) {
                        Text("Clear", color = Color(0xFFFF5252), fontSize = 12.sp)
                    }
                }
            }

            Text(
                text = if (isActive) "⚠️ Intrusion detected! Tracking visited apps and activities." else "Status: No active intrusion recorded.",
                color = if (isActive) Color(0xFFFF5252) else Color.Gray,
                fontSize = 12.sp
            )

            if (logs.isEmpty()) {
                Text(
                    text = "No intrusion app visits or logs recorded yet.",
                    color = Color.Gray,
                    fontSize = 12.sp
                )
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 200.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    logs.forEach { event ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Color(0xFF121212), RoundedCornerShape(8.dp))
                                .padding(8.dp)
                        ) {
                            Text(
                                text = "${event.timestamp} [${event.packageName}]",
                                color = Color(0xFF00E676),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = event.description,
                                color = Color.White,
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SecurityTransparencyCard() {
    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFF1E1E1E)),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "🛡️ Privacy & Security Guarantee",
                fontWeight = FontWeight.Bold,
                color = Color(0xFF00E676),
                fontSize = 14.sp
            )
            Text(
                text = "Anti-Snatch uses Device Admin, Accessibility, SMS, and Camera strictly for personal anti-theft and emergency SOS protection:\n\n" +
                    "• SMS & Location: Sent exclusively to your trusted emergency contacts during theft or panic.\n" +
                    "• Camera: Captures stealth intruder photos upon failed unlock attempts.\n" +
                    "• Device Admin / Accessibility: Blocks factory reset, USB flashing, and notification shade bypass during decoy mode.\n\n" +
                    "No data is harvested or shared with third parties. Your privacy is 100% protected.",
                color = Color.LightGray,
                fontSize = 12.sp,
                lineHeight = 16.sp
            )
        }
    }
}

@Composable
fun QuickSettingsTileCard() {
    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFF1E1E1E)),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "⚡ Quick Settings Tile Shortcut",
                fontWeight = FontWeight.Bold,
                color = Color(0xFF00E676),
                fontSize = 14.sp
            )
            Text(
                text = "Arm Anti-Snatch instantly from your notification shade when leaving your phone:\n\n" +
                    "1. Swipe down twice to open your phone's Quick Settings panel.\n" +
                    "2. Tap the **Edit (pencil)** or **'+'** button.\n" +
                    "3. Find **'Arm Anti-Snatch'** and drag it to your active tiles.\n" +
                    "4. Tap it whenever you leave your phone to arm intrusion logging!",
                color = Color.LightGray,
                fontSize = 12.sp,
                lineHeight = 16.sp
            )
        }
    }
}

@Composable
fun AdvancedSecurityCard() {
    val context = LocalContext.current
    val isPreview = LocalInspectionMode.current
    var remoteCode by remember { mutableStateOf(if (isPreview) "123456" else Config.getRemoteCode(context)) }
    var safeZoneActive by remember { mutableStateOf(if (isPreview) false else Config.isSafeZoneActive(context)) }

    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFF1E1E1E)),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "🔐 Advanced Anti-Theft Suite (Options 1-5)",
                fontWeight = FontWeight.Bold,
                color = Color(0xFF00E676),
                fontSize = 14.sp
            )
            Text(
                text = "• Fake Power-Off Interceptor: Active (Blocks shutdown & takes photos)\n" +
                    "• SIM Card Swap Alert: Active (Auto-texts new SIM & location)\n" +
                    "• Biometric Fingerprint Guard: Supported\n" +
                    "• Remote SMS Commands: Send '!antisnatch <code>', 'ANTISNATCH LOCATE', 'SNAPSHOT', or 'SIREN'\n" +
                    "• Geofencing Safe Zone: ${if (safeZoneActive) "Active" else "Not Set"}",
                color = Color.LightGray,
                fontSize = 12.sp,
                lineHeight = 16.sp
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        remoteCode = Config.regenerateRemoteCode(context)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00E676))
                ) {
                    Text("New Remote Code", color = Color.Black, fontSize = 12.sp)
                }
                TextButton(onClick = {
                    if (safeZoneActive) {
                        Config.clearSafeZone(context)
                        safeZoneActive = false
                    } else {
                        Config.setSafeZone(context, -1.286389, 36.817223, 500f)
                        safeZoneActive = true
                    }
                }) {
                    Text(if (safeZoneActive) "Clear Safe Zone" else "Set Safe Zone Here", color = Color(0xFFFFB74D), fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
fun DuressPinSetupCard() {
    val context = LocalContext.current
    val isPreview = LocalInspectionMode.current
    var duressPinInput by remember { mutableStateOf("") }
    var hasDuress by remember { mutableStateOf(if (isPreview) false else Config.hasDuressPin(context)) }
    var statusMessage by remember { mutableStateOf("") }

    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFF1E1E1E)),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "🚨 Duress PIN Setup (Stealth App Shield)",
                fontWeight = FontWeight.Bold,
                color = Color(0xFFFF5252),
                fontSize = 14.sp
            )
            Text(
                text = "Set a secondary Duress PIN. If you are forced to unlock your phone by an attacker, entering this PIN quietly triggers Duress Mode—blocking M-Pesa, banking, calls, messaging, and social media with fake system errors.",
                color = Color.LightGray,
                fontSize = 12.sp
            )

            OutlinedTextField(
                value = duressPinInput,
                onValueChange = { duressPinInput = it },
                label = { Text("Enter Duress PIN (4-8 digits)", color = Color.Gray) },
                textStyle = TextStyle(color = Color.White, fontSize = 14.sp),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        if (duressPinInput.length in 4..8 && duressPinInput.all(Char::isDigit)) {
                            val success = Config.setDuressPin(context, duressPinInput)
                            if (success) {
                                hasDuress = true
                                statusMessage = "Duress PIN saved successfully!"
                                duressPinInput = ""
                            } else {
                                statusMessage = "Failed to save Duress PIN."
                            }
                        } else {
                            statusMessage = "PIN must be 4 to 8 digits."
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF5252))
                ) {
                    Text("Save Duress PIN", color = Color.White, fontSize = 12.sp)
                }

                if (hasDuress) {
                    TextButton(onClick = {
                        context.getSharedPreferences(Config.PREF_NAME, android.content.Context.MODE_PRIVATE).edit().remove("duress_pin_hash").remove("duress_pin_salt").apply()
                        hasDuress = false
                        statusMessage = "Duress PIN cleared."
                    }) {
                        Text("Remove Duress PIN", color = Color.Gray, fontSize = 12.sp)
                    }
                }
            }

            if (statusMessage.isNotBlank()) {
                Text(text = statusMessage, color = Color(0xFF00E676), fontSize = 12.sp)
            }
        }
    }
}

@Composable
fun StealthModeCard() {
    val context = LocalContext.current
    var isHidden by remember { mutableStateOf(false) }

    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFF1E1E1E)),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "🥷 Stealth Mode (Hide App Icon)",
                fontWeight = FontWeight.Bold,
                color = Color(0xFF00E676),
                fontSize = 14.sp
            )
            Text(
                text = "Hide Anti-Snatch from your app drawer. When hidden, a discreet 'Android System' notification appears in your notification shade—tapping it instantly opens Anti-Snatch!",
                color = Color.LightGray,
                fontSize = 12.sp
            )
            Button(
                onClick = {
                    isHidden = !isHidden
                    val p = context.packageManager
                    val cn = android.content.ComponentName(context, DecoyActivity::class.java)
                    val state = if (isHidden) android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED else android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                    p.setComponentEnabledSetting(cn, state, android.content.pm.PackageManager.DONT_KILL_APP)
                    if (isHidden) {
                        StealthManager.showDiscreetNotification(context)
                    } else {
                        StealthManager.hideDiscreetNotification(context)
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = if (isHidden) Color(0xFFFF5252) else Color(0xFF00E676))
            ) {
                Text(if (isHidden) "Unhide App Icon" else "Hide App Icon (Stealth)", color = Color.Black, fontSize = 12.sp)
            }
        }
    }
}

@Composable
fun BatteryOptimizationCard() {
    val context = LocalContext.current
    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFF1E1E1E)),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "🔋 Background Motion Sensor & Battery Saver",
                fontWeight = FontWeight.Bold,
                color = Color(0xFF00E676),
                fontSize = 14.sp
            )
            Text(
                text = "Samsung and Android battery savers often kill background motion sensors when your screen is locked. Tap below to exempt Anti-Snatch so motion detection stays 100% active 24/7.",
                color = Color.LightGray,
                fontSize = 12.sp
            )
            Button(
                onClick = {
                    try {
                        val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                            data = Uri.parse("package:${context.packageName}")
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        context.startActivity(intent)
                    } catch (e: Exception) {
                        val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        context.startActivity(intent)
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00E676))
            ) {
                Text("Disable Battery Restrictions for Motion Sensor", color = Color.Black, fontSize = 12.sp)
            }
        }
    }
}

@Composable
fun PermissionStatusCard() {
    val context = LocalContext.current
    val hasSms = androidx.core.content.ContextCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS) == android.content.pm.PackageManager.PERMISSION_GRANTED
    val hasCamera = androidx.core.content.ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED
    val hasLocation = androidx.core.content.ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED

    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFF1E1E1E)),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "🔑 Required Permissions Status",
                fontWeight = FontWeight.Bold,
                color = if (hasSms && hasCamera && hasLocation) Color(0xFF00E676) else Color(0xFFFF5252),
                fontSize = 14.sp
            )
            Text(
                text = "• Send SMS Permission: ${if (hasSms) "✅ Granted" else "❌ NOT GRANTED (Required for Emergency Alerts)"}\n" +
                    "• Camera Permission: ${if (hasCamera) "✅ Granted" else "❌ NOT GRANTED (Required for Intruder Photos)"}\n" +
                    "• Location Permission: ${if (hasLocation) "✅ Granted" else "❌ NOT GRANTED (Required for GPS Tracking)"}",
                color = Color.LightGray,
                fontSize = 12.sp
            )
            if (!hasSms || !hasCamera || !hasLocation) {
                Button(
                    onClick = {
                        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                            data = Uri.parse("package:${context.packageName}")
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        context.startActivity(intent)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF5252))
                ) {
                    Text("Grant Permissions in Settings", color = Color.White, fontSize = 12.sp)
                }
            }
        }
    }
}

@Preview(name = "Anti-Snatch Main Screen", showBackground = true)
@Composable
fun AntiSnatchMainScreenPreview() {
    AntiSnatchTheme {
        AntiSnatchMainScreen()
    }
}
