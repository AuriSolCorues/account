package com.copy.account.service

import com.copy.account.runtime.AutofillAccount
import com.copy.account.runtime.toAutofillAccount
import com.copy.account.security.SecureVaultStore
import javax.crypto.Cipher

internal object AutofillSelfHeal {

    const val EXTRA_SELF_HEAL = "com.copy.account.autofill.SELF_HEAL"

    /** 认证分支决策（纯逻辑，便于测试固定行为）。 */
    internal enum class AuthRoute { BIOMETRIC_CRYPTO, PASSWORD_KEK_INVALID, PASSWORD_NO_BACKUP }

    /**
     * 呼起后的路由决策：
     * - cipher 可用（wrapped DEK 存在且指纹密钥健康）→ 指纹 CryptoObject 验证，成功即解锁填充
     * - wrapped DEK 存在但指纹密钥初始化失败（指纹已变更）→ 提示后主密码兜底
     * - 无 wrapped DEK（未开启生物识别）→ 直接主密码兜底
     */
    internal fun decideAuthRoute(cipherAvailable: Boolean, biometricWrappedExists: Boolean): AuthRoute =
        when {
            cipherAvailable -> AuthRoute.BIOMETRIC_CRYPTO
            biometricWrappedExists -> AuthRoute.PASSWORD_KEK_INVALID
            else -> AuthRoute.PASSWORD_NO_BACKUP
        }

    fun unlockAccount(cipher: Cipher, store: SecureVaultStore, accountId: String): AutofillAccount? {
        val dek = runCatching { cipher.doFinal(store.biometricCiphertext() ?: return null) }
            .getOrNull() ?: return null
        try {
            return store.loadAccount(dek, accountId)?.toAutofillAccount()
        } finally {
            dek.fill(0)
        }
    }

    fun unlockAccountWithPassword(store: SecureVaultStore, password: String, accountId: String): AutofillAccount? {
        return runCatching {
            val unlocked = store.unlockWithPassword(password) ?: return null
            val dek = unlocked.dataKey
            unlocked.backupKey.clear()
            try {
                return store.loadAccount(dek, accountId)?.toAutofillAccount()
            } finally {
                dek.fill(0)
            }
        }.getOrNull()
    }
}
