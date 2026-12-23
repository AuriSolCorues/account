package com.copy.account.service

import android.app.Activity
import android.content.Intent
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Bundle
import android.os.CancellationSignal
import android.service.autofill.Dataset
import android.service.autofill.FillResponse
import android.view.autofill.AutofillId
import android.view.autofill.AutofillManager
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.ComponentActivity
import androidx.core.content.IntentCompat
import com.copy.account.runtime.AutofillAccount
import com.copy.account.R
import com.copy.account.runtime.LogEvents
import com.copy.account.runtime.appendLog
import com.copy.account.security.SecureVaultStore
import com.copy.account.runtime.toAutofillAccount
import com.copy.account.ui.components.AppBottomSheet
import com.copy.account.ui.components.AutofillPasswordSheetItems
import com.copy.account.ui.components.OverlayThemeHost
import javax.crypto.Cipher

class AutofillAuthActivity : ComponentActivity() {

    private val vaultStore by lazy { SecureVaultStore(this) }

    private var accountId: String = ""
    private var usernameIds: List<AutofillId> = emptyList()
    private var phoneIds: List<AutofillId> = emptyList()
    private var emailIds: List<AutofillId> = emptyList()
    private var passwordIds: List<AutofillId> = emptyList()
    private var authenticating = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        accountId = intent.getStringExtra(AutofillMatcher.EXTRA_ACCOUNT_ID).orEmpty()
        usernameIds = readIds(AutofillMatcher.EXTRA_USERNAME_IDS)
        phoneIds = readIds(AutofillMatcher.EXTRA_PHONE_IDS)
        emailIds = readIds(AutofillMatcher.EXTRA_EMAIL_IDS)
        passwordIds = readIds(AutofillMatcher.EXTRA_PASSWORD_IDS)
        val hasTargets = usernameIds.isNotEmpty() || passwordIds.isNotEmpty() ||
                phoneIds.isNotEmpty() || emailIds.isNotEmpty()
        val hasAccountRef = accountId.isNotBlank()
        val valid = hasAccountRef && hasTargets
        if (!valid) {
            diag("认证呼起参数缺失：accountRef=$hasAccountRef targets=$hasTargets")
            finishCancel()
            return
        }
        if (savedInstanceState != null) {
            finishCancel()
            return
        }
        window.decorView.post {
            if (!authenticating && !isFinishing) startAuthentication()
        }
    }

    private fun readIds(key: String): List<AutofillId> =
        IntentCompat.getParcelableArrayListExtra(intent, key, AutofillId::class.java).orEmpty()

    private fun diag(message: String) {
        try {
            appendLog(this, LogEvents.AUTOFILL, message)
        } catch (_: Exception) {
        }
    }

    private fun beginSelfHealCipher(): Cipher? = try {
        vaultStore.beginBiometricDecrypt()
    } catch (_: Exception) {
        null
    }

    private fun lockedModeUsesBiometric(): Boolean =
        runCatching { vaultStore.biometricCiphertext() }.getOrNull() != null

    // 统一策略：验证即解锁——呼起指纹（CryptoObject）→ 成功当场解 wrapped DEK → 解密单账号 →
    // 构建数据集 → 回复 → DEK/明文即刻销毁。全程不读内存会话密钥，后台锁定竞态不再影响填充。
    // 无生物识别备份（未开启/未录入/指纹变更致 KEK 失效）→ 主密码验证，同样一次性解密。
    private fun startAuthentication() {
        authenticating = true
        when (AutofillSelfHeal.decideAuthRoute(
            cipherAvailable = beginSelfHealCipher() != null,
            biometricWrappedExists = lockedModeUsesBiometric()
        )) {
            AutofillSelfHeal.AuthRoute.BIOMETRIC_CRYPTO -> promptBiometric(beginSelfHealCipher()!!)
            AutofillSelfHeal.AuthRoute.PASSWORD_KEK_INVALID -> {
                diag("指纹密钥初始化失败（指纹可能已变更），降级主密码验证")
                Toast.makeText(this, getString(R.string.autofill_selfheal_need_unlock), Toast.LENGTH_SHORT).show()
                showPasswordEntry()
            }
            AutofillSelfHeal.AuthRoute.PASSWORD_NO_BACKUP -> showPasswordEntry()
        }
    }

    private fun showPasswordEntry() {
        setContent {
            OverlayThemeHost {
                AppBottomSheet(onDismiss = { finishCancel() }) {
                    AutofillPasswordSheetItems(
                        onConfirm = { entered ->
                            Thread {
                                val acc = AutofillSelfHeal.unlockAccountWithPassword(vaultStore, entered, accountId)
                                runOnUiThread {
                                    if (acc != null) {
                                        replyFilled(listOf(acc))
                                    } else {
                                        Toast.makeText(this@AutofillAuthActivity, getString(R.string.autofill_password_wrong), Toast.LENGTH_SHORT).show()
                                        finishCancel()
                                    }
                                }
                            }.start()
                        },
                        onCancel = { finishCancel() }
                    )
                }
            }
        }
    }

    // 统一出口：验证成功 → 解密账号 → 构建数据集 → 回复系统。
    // AutofillSelfHeal.unlockAccount 内部 finally 已将 DEK 清零；明文仅存活到 Dataset 构建完成。
    private fun replyWithUnlockedAccount(load: () -> AutofillAccount?) {
        val acc = try {
            load()
        } catch (e: Exception) {
            diag("解密账号异常：${e.javaClass.simpleName}")
            null
        }
        if (acc == null) {
            diag("验证成功但解密账号失败（wrapped DEK 解开失败或账号缺失）")
            Toast.makeText(this, getString(R.string.autofill_account_missing), Toast.LENGTH_SHORT).show()
            finishCancel()
            return
        }
        replyFilled(listOf(acc))
    }

    private fun promptBiometric(cipher: Cipher) {
        val executor = mainExecutor
        val title = getString(R.string.autofill_prompt_title_fill)
        val subtitle = getString(R.string.autofill_prompt_subtitle_credential)
        // crypto 密钥仅认 BIOMETRIC_STRONG：若组合 DEVICE_CREDENTIAL，锁屏密码能通过提示
        // 但密钥 doFinal 必失败。锁屏密码场景归入主密码兜底路径。
        val strongOnly = BiometricPrompt.Builder(this)
            .setTitle(title)
            .setSubtitle(subtitle)
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            .setNegativeButton(getString(R.string.action_cancel), executor) { _, _ -> finishCancel() }
            .build()
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                authenticating = false
                val resultCipher = result.cryptoObject?.cipher
                if (resultCipher != null) {
                    replyWithUnlockedAccount { AutofillSelfHeal.unlockAccount(resultCipher, vaultStore, accountId) }
                } else {
                    diag("认证成功但 CryptoObject 缺失")
                    Toast.makeText(this@AutofillAuthActivity, getString(R.string.autofill_selfheal_retry), Toast.LENGTH_SHORT).show()
                    finishCancel()
                }
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                authenticating = false
                diag("认证失败：code=$errorCode msg=$errString")
                finishCancel()
            }
        }
        val crypto = BiometricPrompt.CryptoObject(cipher)
        val signal = CancellationSignal()
        try {
            strongOnly.authenticate(crypto, signal, executor, callback)
        } catch (e: Exception) {
            authenticating = false
            diag("authenticate 发起失败：${e.javaClass.simpleName}")
            finishCancel()
        }
    }

    private fun replyFilled(accounts: List<AutofillAccount>) {
        val datasets = runCatching {
            AutofillMatcher.buildDatasets(accounts) { acc -> buildFilledDatasetFor(acc) }
        }.getOrNull().orEmpty()
        if (datasets.isEmpty()) {
            diag("填充回复失败：dataset 构建为空（ids 全空或异常）")
            finishCancel()
            return
        }
        val result = if (datasets.size == 1) {
            datasets.single()
        } else {
            FillResponse.Builder().apply { for (dataset in datasets) addDataset(dataset) }.build()
        }
        setResult(Activity.RESULT_OK, Intent().putExtra(AutofillManager.EXTRA_AUTHENTICATION_RESULT, result))
        finish()
    }

    private fun buildFilledDatasetFor(acc: AutofillAccount): Dataset {
        val presentation = AutofillMatcher.buildPresentation(
            this,
            acc.name.ifBlank { acc.username }
        )
        return AutofillMatcher.buildFilledDataset(
            presentation,
            acc,
            usernameIds,
            phoneIds,
            emailIds,
            passwordIds
        )
    }

    private fun finishCancel() {
        setResult(Activity.RESULT_CANCELED)
        finish()
    }

    companion object
}
