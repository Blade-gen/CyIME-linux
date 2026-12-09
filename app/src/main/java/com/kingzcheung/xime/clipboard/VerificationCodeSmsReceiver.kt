package com.kingzcheung.xime.clipboard

import android.Manifest
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.PersistableBundle
import android.provider.Telephony
import android.util.Log
import androidx.core.content.ContextCompat
import com.kingzcheung.xime.settings.SettingsPreferences

/** Receives new SMS only after the user enables and authorizes the feature. */
class VerificationCodeSmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION ||
            !SettingsPreferences.isSmsCodeEnabled(context) ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECEIVE_SMS) != PackageManager.PERMISSION_GRANTED
        ) return
        val arrivedAt = System.currentTimeMillis()
        // 个别系统发来的短信解析不了（格式坏、双卡字段不全），解析失败不能让整个接收崩掉。
        val body = runCatching {
            Telephony.Sms.Intents.getMessagesFromIntent(intent).orEmpty().joinToString("") { it?.messageBody.orEmpty() }
        }.onFailure { Log.w(TAG, "Could not read SMS", it) }.getOrNull().orEmpty()
        val code = VerificationCodeExtractor.extract(body)
        SmsCodeInbox.recordSms(context, arrivedAt, code != null)
        if (code == null) return
        // 先直接交给键盘（同一进程），候选栏不再靠读剪贴板，见 SmsCodeInbox。
        SmsCodeInbox.post(code, arrivedAt)
        // 系统剪贴板照旧写一份，给手动粘贴；后台写剪贴板被系统拦下也不影响候选栏。
        runCatching {
            val clip = ClipData.newPlainText(CLIP_LABEL, code)
            clip.description.extras = PersistableBundle().apply {
                putBoolean("android.content.extra.IS_SENSITIVE", true)
            }
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            clipboard.setPrimaryClip(clip)
        }.onFailure { Log.w(TAG, "Could not copy SMS code", it) }
        // 「验证码发到其他设备」开着才发，只发给已配对的设备，见 VerificationCodeRelay。
        com.kingzcheung.xime.clipboard.sync.VerificationCodeRelay.send(context, code, arrivedAt)
    }

    companion object {
        const val CLIP_LABEL = "cyime_verification_code"
        private const val TAG = "VerificationCodeSms"
    }
}
