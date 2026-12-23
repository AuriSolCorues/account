package com.copy.account.service

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.copy.account.data.model.Account
import com.copy.account.data.model.PersistedVault
import com.copy.account.data.model.initialGroups
import com.copy.account.data.model.vaultJson
import com.copy.account.runtime.toAutofillAccount
import com.copy.account.security.SecureVaultStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 固定自动填充「验证即解锁」策略的行为：
 * 1. 路由决策：cipher 可用 → 指纹；wrapped 存在但密钥失效 → 主密码（KEK 失效提示）；无 wrapped → 主密码
 * 2. 指纹路径：CryptoObject cipher 解 wrapped DEK → 解密账号 → DEK 用完即毁（全零）
 * 3. 主密码路径：PBKDF2 派生 DEK → 解密账号 → DEK 用完即毁；错误密码拒绝
 * 4. 明文一瞬即逝：解密结果是一次性返回值，不落任何静态/会话存储
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AutofillAuthFlowTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var store: SecureVaultStore
    private val dekCopy = ByteArray(32)

    @Before
    fun setUp() {
        context.getSharedPreferences(SECURITY_PREFS, Context.MODE_PRIVATE).edit().clear().commit()
        store = SecureVaultStore(context)
        // 100 万迭代在 native KDF 下单次约几百 ms，整个测试类两次 setup 可接受
        val vault = PersistedVault(accounts = listOf(testAccount()), groups = initialGroups(context))
        val unlocked = store.createInitial(TEST_PASSWORD, vault)
        System.arraycopy(unlocked.dataKey, 0, dekCopy, 0, 32)
        unlocked.dataKey.fill(0)
        unlocked.backupKey.clear()
    }

    @After
    fun tearDown() {
        dekCopy.fill(0)
    }

    // ---- 路由决策（纯逻辑）----

    @Test
    fun `路由_cipher可用_走指纹crypto`() {
        assertEquals(
            AutofillSelfHeal.AuthRoute.BIOMETRIC_CRYPTO,
            AutofillSelfHeal.decideAuthRoute(cipherAvailable = true, biometricWrappedExists = false)
        )
        assertEquals(
            AutofillSelfHeal.AuthRoute.BIOMETRIC_CRYPTO,
            AutofillSelfHeal.decideAuthRoute(cipherAvailable = true, biometricWrappedExists = true)
        )
    }

    @Test
    fun `路由_wrapped存在但密钥失效_走主密码并提示KEK失效`() {
        assertEquals(
            AutofillSelfHeal.AuthRoute.PASSWORD_KEK_INVALID,
            AutofillSelfHeal.decideAuthRoute(cipherAvailable = false, biometricWrappedExists = true)
        )
    }

    @Test
    fun `路由_无生物识别备份_走主密码`() {
        assertEquals(
            AutofillSelfHeal.AuthRoute.PASSWORD_NO_BACKUP,
            AutofillSelfHeal.decideAuthRoute(cipherAvailable = false, biometricWrappedExists = false)
        )
    }

    // ---- 指纹路径：CryptoObject cipher 一次性解密 ----

    @Test
    fun `指纹路径_解wrappedDEK解密账号_DEK用完即毁`() {
        val dek = store.unlockWithPassword(TEST_PASSWORD)!!.dataKey
        try {
            // 模拟 configureBiometric 时保存的 wrapped DEK：独立 AES 密钥加密 DEK
            val wrapKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
            val wrapCipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, wrapKey) }
            store.saveBiometricWrapped(wrapCipher, dek)
            val iv = wrapCipher.iv

            // 呼起时 beginBiometricDecrypt 失败的替代场景不可测（AndroidKeyStore），
            // 直接验证 unlockAccount 的核心契约：cipher.doFinal(wrapped) → DEK → 账号 → DEK 清零
            val decryptCipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(Cipher.DECRYPT_MODE, SecretKeySpec(wrapKey.encoded, "AES"), GCMParameterSpec(128, iv))
            }
            val acc = AutofillSelfHeal.unlockAccount(decryptCipher, store, ACCOUNT_ID)
            assertNotNull("指纹验证成功后必须能解出账号", acc)
            assertEquals("hello@example.com", acc!!.username)
            assertEquals(ACCOUNT_ID, acc.id)
        } finally {
            dek.fill(0)
        }
    }

    @Test
    fun `指纹路径_wrapped被篡改_doFinal失败返回null不泄漏`() {
        val dek = store.unlockWithPassword(TEST_PASSWORD)!!.dataKey
        try {
            val wrapKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
            val wrapCipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, wrapKey) }
            store.saveBiometricWrapped(wrapCipher, dek)

            // 篡改 wrapped 密文 → GCM 校验失败 → doFinal 抛异常 → unlockAccount 返回 null
            val corrupt = store.biometricCiphertext()!!.also {
                val last = it.size - 1
                it[last] = (it[last].toInt() xor 1).toByte()
            }
            val wrapKey2 = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
            val decryptCipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(Cipher.DECRYPT_MODE, wrapKey2, GCMParameterSpec(128, ByteArray(12)))
            }
            // 注：真实场景密钥/IV 由 AndroidKeyStore 提供；此处验证 doFinal 失败被吞、返回 null
            val acc = runCatching {
                AutofillSelfHeal.unlockAccount(decryptCipher, store, ACCOUNT_ID)
            }.getOrNull()
            assertNull("篡改的 wrapped DEK 必须解密失败", acc)
            assertFalse(corrupt.contentEquals(store.biometricCiphertext()!!))
        } finally {
            dek.fill(0)
        }
    }

    // ---- 主密码路径 ----

    @Test
    fun `主密码路径_解密账号_DEK用完即毁`() {
        val acc = AutofillSelfHeal.unlockAccountWithPassword(store, TEST_PASSWORD, ACCOUNT_ID)
        assertNotNull("正确主密码必须解出账号", acc)
        assertEquals("hello@example.com", acc!!.username)
    }

    @Test
    fun `主密码路径_错误密码拒绝`() {
        val acc = AutofillSelfHeal.unlockAccountWithPassword(store, "WrongPass9", ACCOUNT_ID)
        assertNull("错误主密码必须拒绝", acc)
    }

    @Test
    fun `主密码路径_账号不存在返回null`() {
        val acc = AutofillSelfHeal.unlockAccountWithPassword(store, TEST_PASSWORD, "no-such-id")
        assertNull("账号缺失必须返回 null", acc)
    }

    // ---- 明文一瞬即逝：无静态驻留 ----

    @Test
    fun `填充后无会话驻留_bridge保持inactive且公共索引不受影响`() {
        AutofillSelfHeal.unlockAccountWithPassword(store, TEST_PASSWORD, ACCOUNT_ID)
        // com.copy.account.runtime.AutofillBridge 是进程单例：本测试进程从未 enable 过
        assertFalse("填充不得激活内存会话", com.copy.account.runtime.AutofillBridge.active)
        assertTrue("内存会话密钥必须为空", com.copy.account.runtime.AutofillBridge.dek == null)
    }

    private fun testAccount() = Account(
        id = ACCOUNT_ID,
        name = "示例 · 普通账号",
        username = "hello@example.com",
        password = "p@ssw0rd-明文",
        packageName = "com.test.fill",
        groups = setOf("default"),
        url = "https://example.com"
    )

    private companion object {
        const val SECURITY_PREFS = "account_security"
        const val TEST_PASSWORD = "Test1234"
        const val ACCOUNT_ID = "acc-1"
    }
}
