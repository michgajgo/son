package com.sisland.app.ui

import android.app.Activity
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** The system owns enrollment and matching. Only transient UI messages leave this class. */
internal class SystemBiometricCheck(private val activity: Activity, private val hideIsland: (Boolean) -> Unit) {
    private var request: CancellationSignal? = null
    var running by mutableStateOf(false)
        private set
    var message by mutableStateOf("시스템 인증 창에서 등록된 얼굴이나 지문을 사용해요.")
        private set

    fun start() {
        if (request!=null || activity.isFinishing || activity.isDestroyed) return
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_WEAK
        val availability = runCatching {
            activity.getSystemService(BiometricManager::class.java)?.canAuthenticate(authenticators)
        }.getOrNull()
        if (availability != BiometricManager.BIOMETRIC_SUCCESS) {
            message = when (availability) {
                BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> "등록된 생체 정보가 없어요. 휴대폰 설정에서 먼저 등록해 주세요."
                BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE -> "이 기기는 사용할 수 있는 생체 인증을 지원하지 않아요."
                BiometricManager.BIOMETRIC_ERROR_SECURITY_UPDATE_REQUIRED -> "휴대폰 보안 업데이트 후 다시 시도해 주세요."
                else -> "지금은 생체 인증을 사용할 수 없어요. 나중에 다시 시도해 주세요."
            }
            return
        }
        val signal = CancellationSignal()
        request = signal
        running = true
        message = "시스템 인증 창에서 진행해 주세요."
        hideIsland(true)
        runCatching {
            BiometricPrompt.Builder(activity)
                .setTitle("샘손 아일랜드 생체 인증 테스트")
                .setSubtitle("인증 결과는 저장하지 않아요.")
                .setAllowedAuthenticators(authenticators)
                .setNegativeButton("취소",activity.mainExecutor) { _, _ ->
                    if (request === signal) cancel()
                }
                .build().authenticate(signal,activity.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) =
                        finish(signal,"생체 인증에 성공했어요.")

                    override fun onAuthenticationFailed() {
                        if (request === signal) message = "일치하지 않았어요. 시스템 창에서 다시 시도할 수 있어요."
                    }

                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence) = finish(signal,when (errorCode) {
                        BiometricPrompt.BIOMETRIC_ERROR_CANCELED, BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED -> cancelled
                        BiometricPrompt.BIOMETRIC_ERROR_NO_BIOMETRICS -> "등록된 생체 정보가 없어요."
                        BiometricPrompt.BIOMETRIC_ERROR_HW_NOT_PRESENT -> "이 기기는 생체 인증을 지원하지 않아요."
                        BiometricPrompt.BIOMETRIC_ERROR_LOCKOUT, BiometricPrompt.BIOMETRIC_ERROR_LOCKOUT_PERMANENT ->
                            "시스템에서 생체 인증을 잠갔어요. 휴대폰 잠금을 해제한 뒤 다시 시도해 주세요."
                        BiometricPrompt.BIOMETRIC_ERROR_TIMEOUT -> "인증 시간이 지났어요. 다시 시도해 주세요."
                        else -> unavailable
                    })
                })
        }.onFailure { finish(signal,unavailable) }
    }

    private fun finish(signal: CancellationSignal, text: String) {
        if (request !== signal) return
        request = null
        running = false
        message = text
        hideIsland(false)
    }

    fun cancel() {
        val signal = request ?: return
        try { signal.cancel() } finally { finish(signal,cancelled) }
    }

    private companion object {
        const val cancelled = "생체 인증 테스트를 취소했어요."
        const val unavailable = "인증을 완료하지 못했어요. 휴대폰 설정을 확인하고 다시 시도해 주세요."
    }
}
