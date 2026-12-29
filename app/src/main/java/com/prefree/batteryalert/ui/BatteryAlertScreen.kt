package com.prefree.batteryalert.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.BatteryStd
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver

private val BgDark = Color(0xFF12161C)
private val CardDark = Color(0xFF1C222B)
private val AccentGreen = Color(0xFF66BB6A)
private val AccentAmber = Color(0xFFFFB74D)
private val AccentRed = Color(0xFFEF5350)
private val MutedText = Color(0xFF9AA7B4)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BatteryAlertScreen(viewModel: MainViewModel) {
    val state by viewModel.uiState.collectAsState()
    val cfg = state.config
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val snackbarHostState = remember { SnackbarHostState() }

    var showPassword by remember { mutableStateOf(false) }
    var pendingSmsAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    val smsPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.refreshSystemStatus()
        if (granted) pendingSmsAction?.invoke()
        pendingSmsAction = null
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshSystemStatus()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(state.snackbarMessage) {
        val msg = state.snackbarMessage
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearSnackbar()
        }
    }

    Scaffold(
        containerColor = BgDark,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.BatteryAlert, contentDescription = null, tint = AccentGreen)
                        Spacer(Modifier.width(8.dp))
                        Text("배터리 알림이", fontWeight = FontWeight.Bold, color = Color.White)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = CardDark)
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 760.dp),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // 1) 현재 태블릿 배터리 상태 및 감시 ON/OFF 카드
                item {
                    val bat = state.battery
                    val isLow = bat.levelPercent in 1..cfg.thresholdPercent
                    val batColor = when {
                        bat.isCharging -> AccentGreen
                        isLow -> AccentRed
                        bat.levelPercent <= 25 -> AccentAmber
                        else -> AccentGreen
                    }

                    Card(
                        colors = CardDefaults.cardColors(containerColor = CardDark),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = if (bat.isCharging) Icons.Default.BatteryChargingFull else Icons.Default.BatteryStd,
                                        contentDescription = null,
                                        tint = batColor,
                                        modifier = Modifier.size(44.dp)
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Column {
                                        Text(
                                            text = if (bat.levelPercent >= 0) "${bat.levelPercent}%" else "--%",
                                            fontSize = 34.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = batColor
                                        )
                                        Text(
                                            text = buildString {
                                                append(if (bat.isCharging) "충전 중" else "방전(대기) 중")
                                                if (bat.temperatureC > 0f) {
                                                    append(" · %.1f°C".format(bat.temperatureC))
                                                }
                                            },
                                            color = MutedText,
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    }
                                }

                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        modifier = Modifier
                                            .size(10.dp)
                                            .clip(CircleShape)
                                            .background(if (state.serviceRunning) AccentGreen else AccentRed)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = if (state.serviceRunning) "상시 감시 중" else "감시 중지",
                                        color = if (state.serviceRunning) AccentGreen else AccentRed,
                                        fontWeight = FontWeight.Bold,
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                }
                            }

                            HorizontalDivider(color = Color(0xFF2B3440))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "백그라운드 배터리 상시 감시",
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        "태블릿 화면이 꺼져 있어도 ${cfg.thresholdPercent}% 이하가 되면 자동 발송합니다.",
                                        color = MutedText,
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                                Switch(
                                    checked = cfg.monitoringEnabled,
                                    onCheckedChange = { on ->
                                        viewModel.updateConfig { it.copy(monitoringEnabled = on) }
                                    }
                                )
                            }

                            // 절전(도즈) 모드 방지 설정 안내
                            if (state.ignoringBatteryOptimizations) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        Icons.Default.CheckCircle,
                                        contentDescription = null,
                                        tint = AccentGreen,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        "배터리 최적화 제외 적용됨 (장시간 방치해도 알림 정상 작동)",
                                        color = AccentGreen,
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                }
                            } else {
                                OutlinedButton(
                                    onClick = {
                                        val intent = Intent(
                                            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                            Uri.parse("package:${context.packageName}")
                                        )
                                        runCatching { context.startActivity(intent) }.onFailure {
                                            runCatching {
                                                context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                                            }
                                        }
                                    },
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = AccentAmber),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(Icons.Default.Warning, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("배터리 최적화 제외 허용 (필수 권장 — 절전 시 발송 누락 방지)")
                                }
                            }
                        }
                    }
                }

                // 2) 기기 이름 및 알림 기준 설정 카드
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = CardDark),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.NotificationsActive, contentDescription = null, tint = AccentGreen)
                                Spacer(Modifier.width(8.dp))
                                Text("알림 기준 설정", color = AccentGreen, fontWeight = FontWeight.Bold)
                            }

                            OutlinedTextField(
                                value = cfg.deviceName,
                                onValueChange = { v -> viewModel.updateConfig { it.copy(deviceName = v) } },
                                label = { Text("기기 이름 (메일·문자 제목에 표시)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )

                            Text("충전 알림 발송 기준", color = MutedText, style = MaterialTheme.typography.labelMedium)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                listOf(10, 15, 20, 25, 30).forEach { pct ->
                                    FilterChip(
                                        selected = cfg.thresholdPercent == pct,
                                        onClick = { viewModel.updateConfig { it.copy(thresholdPercent = pct) } },
                                        label = { Text("${pct}% 이하") }
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("미충전 시 10% · 5% 추가 재알림", color = Color.White, fontWeight = FontWeight.Medium)
                                    Text(
                                        "첫 알림을 놓쳐도 방전 전 한 번 더 알려줍니다.",
                                        color = MutedText,
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                                Switch(
                                    checked = cfg.extraReminders,
                                    onCheckedChange = { on ->
                                        viewModel.updateConfig { it.copy(extraReminders = on) }
                                    }
                                )
                            }
                        }
                    }
                }

                // 3) 이메일(SMTP) 자동 발송 카드 (Wi-Fi 태블릿 핵심)
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = CardDark),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.Email, contentDescription = null, tint = AccentGreen)
                                    Spacer(Modifier.width(8.dp))
                                    Text("이메일 자동 발송 (Wi-Fi 태블릿 추천)", color = AccentGreen, fontWeight = FontWeight.Bold)
                                }
                                Switch(
                                    checked = cfg.emailEnabled,
                                    onCheckedChange = { on ->
                                        viewModel.updateConfig { it.copy(emailEnabled = on) }
                                    }
                                )
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilterChip(
                                    selected = cfg.smtpHost.equals("smtp.gmail.com", ignoreCase = true),
                                    onClick = {
                                        viewModel.updateConfig {
                                            it.copy(smtpHost = "smtp.gmail.com", smtpPort = 465)
                                        }
                                    },
                                    label = { Text("Gmail (465)") }
                                )
                                FilterChip(
                                    selected = cfg.smtpHost.equals("smtp.naver.com", ignoreCase = true),
                                    onClick = {
                                        viewModel.updateConfig {
                                            it.copy(smtpHost = "smtp.naver.com", smtpPort = 465)
                                        }
                                    },
                                    label = { Text("네이버 (465)") }
                                )
                                FilterChip(
                                    selected = cfg.smtpHost.equals("smtp.daum.net", ignoreCase = true),
                                    onClick = {
                                        viewModel.updateConfig {
                                            it.copy(smtpHost = "smtp.daum.net", smtpPort = 465)
                                        }
                                    },
                                    label = { Text("다음/카카오 (465)") }
                                )
                            }

                            OutlinedTextField(
                                value = cfg.emailTo,
                                onValueChange = { v -> viewModel.updateConfig { it.copy(emailTo = v) } },
                                label = { Text("알림 받을 이메일 주소 (쉼표로 여러 개 가능)") },
                                placeholder = { Text("myemail@gmail.com") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                                modifier = Modifier.fillMaxWidth()
                            )

                            OutlinedTextField(
                                value = cfg.smtpUser,
                                onValueChange = { v -> viewModel.updateConfig { it.copy(smtpUser = v) } },
                                label = { Text("보내는 이메일 계정 (SMTP 로그인 아이디)") },
                                placeholder = { Text("myemail@gmail.com") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                                modifier = Modifier.fillMaxWidth()
                            )

                            OutlinedTextField(
                                value = cfg.smtpPassword,
                                onValueChange = { v -> viewModel.updateConfig { it.copy(smtpPassword = v) } },
                                label = { Text("앱 비밀번호 (16자리)") },
                                singleLine = true,
                                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                                trailingIcon = {
                                    IconButton(onClick = { showPassword = !showPassword }) {
                                        Icon(
                                            imageVector = if (showPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                            contentDescription = "비밀번호 보기"
                                        )
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedTextField(
                                    value = cfg.smtpHost,
                                    onValueChange = { v -> viewModel.updateConfig { it.copy(smtpHost = v) } },
                                    label = { Text("SMTP 서버") },
                                    singleLine = true,
                                    modifier = Modifier.weight(2f)
                                )
                                OutlinedTextField(
                                    value = cfg.smtpPort.toString(),
                                    onValueChange = { v ->
                                        v.filter { it.isDigit() }.toIntOrNull()?.let { port ->
                                            viewModel.updateConfig { it.copy(smtpPort = port) }
                                        }
                                    },
                                    label = { Text("포트") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            Button(
                                onClick = { viewModel.sendTestEmail() },
                                enabled = !state.isSendingTest &&
                                    cfg.parsedEmailRecipients().isNotEmpty() &&
                                    cfg.smtpUser.isNotBlank() &&
                                    cfg.smtpPassword.isNotBlank(),
                                colors = ButtonDefaults.buttonColors(containerColor = AccentGreen, contentColor = Color.Black),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                if (state.isSendingTest) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.Black)
                                    Spacer(Modifier.width(8.dp))
                                }
                                Text("테스트 메일 지금 보내기", fontWeight = FontWeight.Bold)
                            }

                            Text(
                                text = "• Gmail: Google 계정 → 보안 → 2단계 인증 → '앱 비밀번호' 생성\n" +
                                    "• 네이버: 네이버 메일 환경설정 → POP3/IMAP 사용 허용 → 내정보 보안에서 앱 비밀번호 생성",
                                color = MutedText,
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                }

                // 4) 문자(SMS) 자동 발송 카드 (LTE 태블릿 / 스마트폰용)
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = CardDark),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.Sms, contentDescription = null, tint = AccentGreen)
                                    Spacer(Modifier.width(8.dp))
                                    Text("문자(SMS) 자동 발송 (유심 장착 기기)", color = AccentGreen, fontWeight = FontWeight.Bold)
                                }
                                Switch(
                                    checked = cfg.smsEnabled,
                                    enabled = state.supportsSms,
                                    onCheckedChange = { on ->
                                        if (on && !state.hasSmsPermission) {
                                            pendingSmsAction = {
                                                viewModel.updateConfig { it.copy(smsEnabled = true) }
                                            }
                                            smsPermissionLauncher.launch(Manifest.permission.SEND_SMS)
                                        } else {
                                            viewModel.updateConfig { it.copy(smsEnabled = on) }
                                        }
                                    }
                                )
                            }

                            if (!state.supportsSms) {
                                Text(
                                    "이 기기는 Wi-Fi 전용 태블릿으로 문자(SMS) 하드웨어가 없습니다. 위의 이메일 자동 발송을 사용해 주세요.",
                                    color = AccentAmber,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            } else {
                                OutlinedTextField(
                                    value = cfg.smsRecipients,
                                    onValueChange = { v -> viewModel.updateConfig { it.copy(smsRecipients = v) } },
                                    label = { Text("알림 받을 전화번호 (쉼표로 여러 명 가능)") },
                                    placeholder = { Text("010-1234-5678") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                    modifier = Modifier.fillMaxWidth()
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (!state.hasSmsPermission) {
                                        OutlinedButton(
                                            onClick = { smsPermissionLauncher.launch(Manifest.permission.SEND_SMS) },
                                            colors = ButtonDefaults.outlinedButtonColors(contentColor = AccentRed)
                                        ) {
                                            Text("문자 권한 허용")
                                        }
                                    }
                                    Button(
                                        onClick = {
                                            if (!state.hasSmsPermission) {
                                                pendingSmsAction = { viewModel.sendTestSms() }
                                                smsPermissionLauncher.launch(Manifest.permission.SEND_SMS)
                                            } else {
                                                viewModel.sendTestSms()
                                            }
                                        },
                                        enabled = !state.isSendingTest && cfg.parsedSmsRecipients().isNotEmpty(),
                                        colors = ButtonDefaults.buttonColors(containerColor = AccentGreen, contentColor = Color.Black),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("테스트 문자 지금 보내기", fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }
                }

                // 5) 최근 발송 기록 카드
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = CardDark),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.History, contentDescription = null, tint = AccentGreen)
                                Spacer(Modifier.width(8.dp))
                                Text("최근 알림 기록", color = AccentGreen, fontWeight = FontWeight.Bold)
                            }
                            if (state.history.isEmpty()) {
                                Text("아직 발송 기록이 없습니다. 위에서 테스트 발송을 눌러 확인해 보세요.", color = MutedText, style = MaterialTheme.typography.bodySmall)
                            } else {
                                state.history.forEach { line ->
                                    Text(line, color = Color.White, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(20.dp))
                }
            }
        }
    }
}
