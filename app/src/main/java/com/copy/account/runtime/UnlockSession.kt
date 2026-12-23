package com.copy.account.runtime

import android.content.Context
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal
import android.os.SystemClock
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.copy.account.R
import com.copy.account.data.model.Account
import com.copy.account.data.model.withUidFilled
import com.copy.account.data.model.Group
import com.copy.account.data.model.PersistedVault
import com.copy.account.data.model.initialAccounts
import com.copy.account.data.model.initialGroups
import com.copy.account.security.SecureVaultStore
import com.copy.account.security.VaultUnlock
import com.copy.account.security.isHotp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class UnlockSession(
    private val context: Context,
    private val scope: CoroutineScope,    private val store: SecureVaultStore,
    private val hostActivity: () -> ComponentActivity?,
    private val biometricEnabled: () -> Boolean,
    private val autofillEnabled: () -> Boolean,
    private val onBiometricEnabledChange: (Boolean) -> Unit,
    private val backgroundLockSeconds: () -> Int,
    private val kdfIterations: () -> Int,
    private val onUnlocked: () -> Unit,
    private val onLocked: () -> Unit,
) {
    var dataKey by mutableStateOf<ByteArray?>(null)
        private set
    var accounts by mutableStateOf(emptyList<Account>())
    var groups by mutableStateOf(initialGroups(context))
    var selectedGroupId by mutableStateOf("default")

    var lockGeneration by mutableIntStateOf(0)
        private set
    var passwordConfigured by mutableStateOf(store.hasMasterPassword())
        private set
    var biometricPromptActive by mutableStateOf(false)
        private set

    val isUnlocked: Boolean get() = dataKey != null

    init {
        ExtensionWiring.registerReleaseHook { scheduleBackgroundLock() }
    }

    private val vaultWriteLock = SecureVaultStore.VAULT_WRITE_LOCK

    suspend fun saveVault(
        nextAccounts: List<Account> = accounts,
        nextGroups: List<Group> = groups,
        nextSelectedGroupId: String = selectedGroupId
    ): Result<Unit> {
        val key = dataKey?.copyOf() ?: return Result.failure(IllegalStateException(context.getString(R.string.error_not_unlocked)))
        val snapshot = PersistedVault(accounts = nextAccounts, groups = nextGroups, selectedGroupId = nextSelectedGroupId)
        val result = try {
            withContext(Dispatchers.IO) { synchronized(vaultWriteLock) { runCatching { store.save(snapshot, key) } } }
        } finally {
            key.fill(0)
        }
        if (result.isSuccess && autofillEnabled()) {
            AutofillBridge.refresh(context, nextAccounts)
        }
        return result
    }

    fun persistVault() {
        scope.launch { saveVault() }
    }

    suspend fun unlockWithPassword(password: String, targetIterations: Int): Boolean {
        val firstRun = !passwordConfigured
        val unlocked = withContext(Dispatchers.Default) {
            if (firstRun) {
                val initialState = PersistedVault(accounts = initialAccounts(context), groups = initialGroups(context))
                store.createInitial(password, initialState)
            } else {
                store.unlockWithPassword(password, targetIterations)
            }
        }
        if (unlocked == null) return false
        withContext(Dispatchers.Default) {
            try {
                store.cacheBackupKey(unlocked.backupKey, unlocked.dataKey)
            } finally {
                unlocked.backupKey.clear()
            }
        }
        if (firstRun) passwordConfigured = true
        finishUnlock(unlocked)
        return true
    }

    fun lockApp() {
        dataKey?.fill(0)
        dataKey = null
        accounts = emptyList()
        groups = initialGroups(context)
        selectedGroupId = "default"
        lockGeneration++
        ExtensionWiring.onLocked()
        AutofillBridge.onSessionLocked()
        onLocked()
    }

    fun advanceHotp(id: String) {
        accounts = accounts.map { account ->
            if (account.id == id && account.isHotp) {
                account.copy(totpCounter = account.totpCounter + 1)
            } else account
        }
        persistVault()
    }

    private fun completeUnlock(key: ByteArray, state: PersistedVault) {
        dataKey?.fill(0)
        dataKey = key
        ExtensionWiring.onUnlocked()
        accounts = state.accounts.map { it.withUidFilled() }
        groups = state.groups.ifEmpty { initialGroups(context) }
        selectedGroupId = state.selectedGroupId.ifBlank { "default" }
        onUnlocked()
        if (autofillEnabled()) {
            AutofillBridge.enable(context, accounts, key)
        }
    }

    private fun finishUnlock(unlocked: VaultUnlock) = completeUnlock(unlocked.dataKey, unlocked.state)

    private fun finishBiometricUnlock(key: ByteArray, state: PersistedVault) = completeUnlock(key, state)

    fun authenticateBiometric(onError: () -> Unit = {}) {
        Log.d("UnlockSession", "authenticateBiometric: active=$biometricPromptActive enabled=${biometricEnabled()} avail=${store.biometricAvailable()}")
        if (biometricPromptActive) return
        val host = hostActivity() ?: return onError()
        if (!biometricEnabled() || !store.biometricAvailable()) return onError()
        val cipher = runCatching { store.beginBiometricDecrypt() }.getOrNull() ?: return onError()
        val encryptedDek = store.biometricCiphertext() ?: return onError()
        biometricPromptActive = true
        fun failBiometric() {
            biometricPromptActive = false
            onError()
        }
        val executor = context.mainExecutor
        val signal = CancellationSignal()
        val prompt = BiometricPrompt.Builder(context)
            .setTitle(context.getString(R.string.autofill_prompt_title_app))
            .setSubtitle(context.getString(R.string.unlock_biometric_subtitle))
            .setNegativeButton(context.getString(R.string.unlock_use_password_action), executor) { _, _ ->
                biometricPromptActive = false
                onError()
            }
            .build()
        prompt.authenticate(
            BiometricPrompt.CryptoObject(cipher),
            signal,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    val key = runCatching { result.cryptoObject?.cipher?.doFinal(encryptedDek) }.getOrNull()
                    if (key != null) {
                        val state = store.load(key)
                        biometricPromptActive = false
                        if (state != null) finishBiometricUnlock(key, state)
                        else {
                            key.fill(0)
                            onError()
                        }
                    } else {
                        biometricPromptActive = false
                        onError()
                    }
                }
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) { failBiometric() }
                override fun onAuthenticationFailed() { }
            }
        )
    }

    fun configureBiometric(enable: Boolean) {
        if (!enable) {
            store.disableBiometric()
            onBiometricEnabledChange(false)
            return
        }
        val key = dataKey?.copyOf() ?: return
        if (!store.biometricAvailable()) {
            key.fill(0)
            return
        }
        val cipher = runCatching { store.beginBiometricEncrypt() }.getOrNull() ?: run {
            key.fill(0)
            return
        }
        val prompt = BiometricPrompt.Builder(context)
            .setTitle(context.getString(R.string.unlock_enroll_title))
            .setSubtitle(context.getString(R.string.unlock_enroll_subtitle))
            .setNegativeButton(context.getString(R.string.action_cancel), context.mainExecutor) { _, _ -> }
            .build()
        prompt.authenticate(
            BiometricPrompt.CryptoObject(cipher),
            CancellationSignal(),
            context.mainExecutor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    try {
                        if (!isUnlocked) return
                        runCatching { store.saveBiometricWrapped(result.cryptoObject?.cipher ?: cipher, key) }
                            .onSuccess {
                                onBiometricEnabledChange(true)
                            }
                    } finally {
                        key.fill(0)
                    }
                }
            }
        )
    }

    fun onAppPause() {
        biometricPromptActive = false
    }

    fun onAppResume() {
        backgroundLockHandler.removeCallbacks(backgroundLockRunnable)
    }

    fun onAppStop() {
        if (!isUnlocked || !ExtensionWiring.shouldLockOnStop(SystemClock.uptimeMillis())) return
        scheduleBackgroundLock()
    }

    private fun scheduleBackgroundLock() {
        backgroundedAtMs = SystemClock.uptimeMillis()
        backgroundDelaySec = backgroundLockSeconds().coerceIn(0, 300)
        if (backgroundDelaySec <= 0) {
            lockApp()
        } else {
            backgroundLockHandler.postDelayed(backgroundLockRunnable, backgroundDelaySec * 1000L)
        }
    }

    private var backgroundedAtMs = 0L
    private var backgroundDelaySec = 0

    private val backgroundLockHandler = android.os.Handler(android.os.Looper.getMainLooper())

    private val backgroundLockRunnable = Runnable {
        if (isUnlocked && !AutofillBridge.isBackgroundLockHeld() &&
            backgroundLockDue(SystemClock.uptimeMillis() - backgroundedAtMs, backgroundDelaySec)
        ) lockApp()
    }
}

internal fun backgroundLockDue(elapsedMs: Long, delaySec: Int): Boolean =
    delaySec <= 0 || elapsedMs >= delaySec * 1000L

@Composable
internal fun rememberUnlockSession(
    store: SecureVaultStore,
    biometricEnabled: () -> Boolean,
    autofillEnabled: () -> Boolean,
    onBiometricEnabledChange: (Boolean) -> Unit,
    backgroundLockSeconds: () -> Int,
    kdfIterations: () -> Int,
    onUnlocked: () -> Unit,
    onLocked: () -> Unit,
): UnlockSession {
    val currentBiometricEnabled by rememberUpdatedState(biometricEnabled)
    val currentAutofillEnabled by rememberUpdatedState(autofillEnabled)
    val currentOnBiometricEnabledChange by rememberUpdatedState(onBiometricEnabledChange)
    val currentBackgroundLockSeconds by rememberUpdatedState(backgroundLockSeconds)
    val currentKdfIterations by rememberUpdatedState(kdfIterations)
    val currentOnUnlocked by rememberUpdatedState(onUnlocked)
    val currentOnLocked by rememberUpdatedState(onLocked)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    return remember {
        UnlockSession(
            context = context,
            scope = scope,
            store = store,
            hostActivity = { context as? ComponentActivity },
            biometricEnabled = { currentBiometricEnabled() },
            autofillEnabled = { currentAutofillEnabled() },
            onBiometricEnabledChange = { currentOnBiometricEnabledChange(it) },
            backgroundLockSeconds = { currentBackgroundLockSeconds() },
            kdfIterations = { currentKdfIterations() },
            onUnlocked = { currentOnUnlocked() },
            onLocked = { currentOnLocked() }
        )
    }
}
