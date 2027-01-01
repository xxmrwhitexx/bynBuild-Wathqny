package com.wathiqni.app

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import android.os.Bundle
import android.os.PersistableBundle
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

val Bg = Color(0xFF0B0F19)
val CardBg = Color(0xFF161F33)
val Accent = Color(0xFF818CF8)

class MainActivity : FragmentActivity() {
    val store by lazy { Store(applicationContext) }
    var locked by mutableStateOf(false)
    private var leftAt = 0L
    private val auths = BIOMETRIC_WEAK or DEVICE_CREDENTIAL

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        window.statusBarColor = 0xFF0B0F19.toInt()
        window.navigationBarColor = 0xFF0B0F19.toInt()
        locked = store.lock
        setContent {
            MaterialTheme(darkColorScheme(
                primary = Accent, onPrimary = Bg, background = Bg, surface = Bg,
                surfaceContainerLow = CardBg, surfaceContainerHigh = CardBg, surfaceContainer = CardBg
            )) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) { App(this) }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        leftAt = SystemClock.elapsedRealtime()
    }

    override fun onStart() {
        super.onStart()
        // مهلة قصيرة حتى لا يُقفل التطبيق أثناء مسح QR أو اختيار ملف
        if (leftAt > 0 && store.lock && SystemClock.elapsedRealtime() - leftAt > 30_000) locked = true
    }

    fun auth(onError: (String) -> Unit, onOk: () -> Unit) {
        if (BiometricManager.from(this).canAuthenticate(auths) != BiometricManager.BIOMETRIC_SUCCESS) {
            if (locked && BiometricManager.from(this).canAuthenticate(auths) == BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED) onOk()
            else onError("فعّل قفل الشاشة (بصمة أو PIN) على الجهاز أولاً")
            return
        }
        BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onOk()
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) = onError(errString.toString())
        }).authenticate(
            BiometricPrompt.PromptInfo.Builder().setTitle("فتح وثقني").setAllowedAuthenticators(auths).build()
        )
    }

    fun copy(code: String) {
        val clip = ClipData.newPlainText("code", code)
        if (Build.VERSION.SDK_INT >= 24) clip.description.extras =
            PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
        (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(clip)
    }
}
