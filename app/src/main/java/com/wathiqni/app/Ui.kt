@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.wathiqni.app

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.*

@Composable
fun App(act: MainActivity) {
    val scope = rememberCoroutineScope()
    val snack = remember { SnackbarHostState() }
    var list by remember { mutableStateOf(act.store.accounts) }
    var query by remember { mutableStateOf("") }
    var sheet by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var delete by remember { mutableStateOf<Account?>(null) }
    var backup by remember { mutableStateOf<Boolean?>(null) } // true تصدير، false استيراد
    var pass by remember { mutableStateOf("") }
    var lockOn by remember { mutableStateOf(act.store.lock) }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(100) } }

    fun say(m: String) { scope.launch { snack.currentSnackbarData?.dismiss(); snack.showSnackbar(m) } }
    fun save(new: List<Account>) { list = new.distinctBy { it.id }; act.store.accounts = list }
    fun add(make: () -> Account) {
        runCatching(make).onSuccess { save(list + it); sheet = false; say("تمت إضافة ${it.issuer}") }
            .onFailure { say("رمز أو رابط غير صالح (يُدعم TOTP فقط)") }
    }

    val scan = rememberLauncherForActivityResult(ScanContract()) { r -> r.contents?.let { add { parseUri(it) } } }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null && pass.isNotEmpty()) scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val text = encrypt(list, pass)
                    act.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(text.toByteArray()) }
                }
            }.onSuccess { say("تم حفظ النسخة المشفرة") }.onFailure { say("تعذر حفظ النسخة") }
            pass = ""
        }
    }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && pass.isNotEmpty()) scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    decrypt(act.contentResolver.openInputStream(uri)!!.use { it.readBytes() }.decodeToString(), pass)
                }
            }.onSuccess { save(list + it); say("تم الاسترجاع") }.onFailure { say("كلمة المرور أو الملف غير صحيح") }
            pass = ""
        }
    }

    if (act.locked) {
        fun unlock() = act.auth({ say(it) }) { act.locked = false }
        LaunchedEffect(Unit) { unlock() }
        Scaffold(snackbarHost = { SnackbarHost(snack) }) { p ->
            Column(Modifier.fillMaxSize().padding(p), Arrangement.Center, Alignment.CenterHorizontally) {
                Icon(Icons.Default.Lock, null, Modifier.size(64.dp), Accent)
                Spacer(Modifier.height(16.dp))
                Button({ unlock() }) { Text("فتح القفل") }
            }
        }
        return
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snack) },
        floatingActionButton = { FloatingActionButton({ sheet = true }) { Icon(Icons.Default.Add, "إضافة") } }
    ) { p ->
        Column(Modifier.fillMaxSize().padding(p).padding(horizontal = 16.dp)) {
            Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    query, { query = it }, Modifier.weight(1f), singleLine = true,
                    shape = RoundedCornerShape(28.dp), placeholder = { Text("ابحث في حساباتك") },
                    leadingIcon = { Icon(Icons.Default.Search, null) }
                )
                Box {
                    IconButton({ menu = true }) { Icon(Icons.Default.MoreVert, "المزيد") }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem({ Text(if (lockOn) "إيقاف قفل التطبيق" else "تفعيل قفل التطبيق") }, {
                            menu = false
                            act.auth({ say(it) }) { lockOn = !lockOn; act.store.lock = lockOn }
                        })
                        DropdownMenuItem({ Text("نسخ احتياطي مشفر") }, { menu = false; backup = true })
                        DropdownMenuItem({ Text("استرجاع نسخة") }, { menu = false; backup = false })
                    }
                }
            }
            val shown = list.filter { it.issuer.contains(query, true) || it.user.contains(query, true) }
            if (shown.isEmpty()) Box(Modifier.fillMaxSize(), Alignment.Center) {
                Text(if (list.isEmpty()) "اضغط + لإضافة أول حساب" else "لا توجد نتائج", color = Color.Gray)
            }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 96.dp)) {
                items(shown, key = { it.id }) { a ->
                    AccountCard(a, now, { code -> act.copy(code); say("تم نسخ الكود") }, { delete = a })
                }
            }
        }
    }

    if (sheet) ModalBottomSheet({ sheet = false }) {
        var issuer by remember { mutableStateOf("") }
        var user by remember { mutableStateOf("") }
        var secret by remember { mutableStateOf("") }
        var error by remember { mutableStateOf(false) }
        Column(
            Modifier.verticalScroll(rememberScrollState()).imePadding().padding(horizontal = 24.dp).padding(bottom = 32.dp),
            Arrangement.spacedBy(10.dp)
        ) {
            Button({
                scan.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                    .setPrompt("وجّه الكاميرا نحو رمز QR").setBeepEnabled(false).setOrientationLocked(false))
            }, Modifier.fillMaxWidth()) { Text("مسح رمز QR") }
            Text("أو أدخل يدويًا", color = Color.Gray)
            OutlinedTextField(issuer, { issuer = it }, Modifier.fillMaxWidth(), label = { Text("الخدمة") }, singleLine = true)
            OutlinedTextField(user, { user = it }, Modifier.fillMaxWidth(), label = { Text("الإيميل") }, singleLine = true)
            OutlinedTextField(secret, { secret = it; error = false }, Modifier.fillMaxWidth(),
                label = { Text("المفتاح السري أو رابط otpauth://") }, singleLine = true, isError = error,
                supportingText = if (error) ({ Text("المفتاح أو الرابط غير صالح") }) else null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
            OutlinedButton({
                val make = {
                    if (secret.trim().startsWith("otpauth://")) parseUri(secret) else account(issuer, user, secret)
                }
                if (runCatching(make).isSuccess) add(make) else error = true
            }, Modifier.fillMaxWidth()) { Text("إضافة") }
        }
    }

    delete?.let { a ->
        AlertDialog(
            onDismissRequest = { delete = null },
            title = { Text("حذف ${a.issuer}؟") },
            text = { Text("أوقف التحقق بخطوتين في الخدمة أولاً، وإلا قد تفقد الوصول للحساب.") },
            confirmButton = { TextButton({ save(list - a); delete = null }) { Text("حذف", color = Color(0xFFF87171)) } },
            dismissButton = { TextButton({ delete = null }) { Text("إلغاء") } }
        )
    }

    backup?.let { isExport ->
        var input by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { backup = null },
            title = { Text("كلمة مرور النسخة") },
            text = {
                OutlinedTextField(input, { input = it }, singleLine = true, label = { Text("8 أحرف على الأقل") },
                    visualTransformation = PasswordVisualTransformation())
            },
            confirmButton = {
                TextButton({
                    pass = input; backup = null
                    if (isExport) export.launch("wathiqni-backup.json") else import.launch(arrayOf("*/*"))
                }, enabled = input.length >= 8) { Text("متابعة") }
            },
            dismissButton = { TextButton({ backup = null }) { Text("إلغاء") } }
        )
    }
}

@Composable
fun AccountCard(a: Account, now: Long, onCopy: (String) -> Unit, onDelete: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    val code = a.code(now)
    val left = a.period * 1000L - now % (a.period * 1000L)
    val urgent = left <= 5000
    val pulse by rememberInfiniteTransition(label = "p").animateFloat(
        1f, 0.4f, infiniteRepeatable(tween(500), RepeatMode.Reverse), label = "a"
    )
    val color = if (urgent) Color(0xFFF87171) else Accent
    val avatar = listOf(0xFF4F46E5, 0xFF2563EB, 0xFF0D9488, 0xFF9333EA, 0xFFDB2777, 0xFFEA580C)
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = CardBg)
    ) {
        Column(
            Modifier.fillMaxWidth().combinedClickable(
                onClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); onCopy(code) },
                onLongClick = onDelete
            ).padding(16.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(44.dp).background(Color(avatar[Math.floorMod(a.issuer.hashCode(), avatar.size)]), CircleShape), Alignment.Center) {
                    Text(a.issuer.take(1).uppercase(), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                }
                Column(Modifier.padding(start = 12.dp)) {
                    Text(a.issuer, fontWeight = FontWeight.SemiBold)
                    Text(a.user, color = Color.Gray, fontSize = 13.sp)
                }
            }
            Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    code.chunked((code.length + 1) / 2).joinToString(" "), Modifier.weight(1f), color = color,
                    style = TextStyle(fontSize = 36.sp, fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace, textDirection = TextDirection.Ltr)
                )
                CircularProgressIndicator(
                    progress = { left / (a.period * 1000f) }, modifier = Modifier.size(30.dp),
                    color = if (urgent) color.copy(alpha = pulse) else color, strokeWidth = 4.dp
                )
            }
        }
    }
}
