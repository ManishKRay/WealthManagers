package com.example.ui.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.*
import com.example.data.network.LiveMarketApi
import com.example.data.preferences.AppFontOption
import com.example.data.preferences.AppPreferencesRepository
import com.example.data.preferences.ThemeMode
import com.example.data.preferences.UserPreferences
import com.example.data.security.ImageCompressionUtil
import com.example.data.security.LocalSnapshotInfo
import com.example.data.security.VaultCryptoManager
import com.example.domain.FinanceCalculators
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class DhanVaultViewModel(application: Application) : AndroidViewModel(application) {
    private val db = AppDatabase.getInstance(application)
    private val prefsRepo = AppPreferencesRepository(application)

    private val initialPrefs: UserPreferences = prefsRepo.readSnapshotSync().also {
        FinanceCalculators.setCurrency(it.currencyCode)
    }

    val preferences: StateFlow<UserPreferences> = prefsRepo.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, initialPrefs)

    private val _isUnlocked = MutableStateFlow(false)
    val isUnlocked: StateFlow<Boolean> = _isUnlocked.asStateFlow()

    private val _isQuickExpenseMode = MutableStateFlow(false)
    val isQuickExpenseMode: StateFlow<Boolean> = _isQuickExpenseMode.asStateFlow()

    private val _isDecoyMode = MutableStateFlow(false)
    val isDecoyMode: StateFlow<Boolean> = _isDecoyMode.asStateFlow()

    private val _failedPinAttempts = MutableStateFlow(0)
    val failedPinAttempts: StateFlow<Int> = _failedPinAttempts.asStateFlow()

    private val _pinLockoutUntilMillis = MutableStateFlow(0L)
    val pinLockoutUntilMillis: StateFlow<Long> = _pinLockoutUntilMillis.asStateFlow()

    private var backgroundedAtMillis: Long = 0L
    private var suppressNextAutoLock: Boolean = false

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _isSyncingLivePrices = MutableStateFlow(false)
    val isSyncingLivePrices: StateFlow<Boolean> = _isSyncingLivePrices.asStateFlow()

    private val _localSnapshots = MutableStateFlow<List<LocalSnapshotInfo>>(emptyList())
    val localSnapshots: StateFlow<List<LocalSnapshotInfo>> = _localSnapshots.asStateFlow()

    val rawBankAccounts: StateFlow<List<BankAccountEntity>> = db.bankAccountDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val rawTransactions: StateFlow<List<TransactionEntity>> = db.transactionDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val budgets: StateFlow<List<BudgetEntity>> = db.budgetDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val rawInvestments: StateFlow<List<InvestmentEntity>> = db.investmentDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val rawCryptoHoldings: StateFlow<List<CryptoHoldingEntity>> = db.cryptoDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val salaryMembers: StateFlow<List<SalaryMemberEntity>> = db.salaryMemberDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val salaryEntries: StateFlow<List<SalaryEntryEntity>> = db.salaryDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val daArrears: StateFlow<List<DaArrearEntity>> = db.daArrearDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val extraIncomes: StateFlow<List<ExtraIncomeEntity>> = db.extraIncomeDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val rawInsurancePolicies: StateFlow<List<InsurancePolicyEntity>> = db.insuranceDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val lendingEntries: StateFlow<List<LendingEntryEntity>> = db.lendingDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val recurringItems: StateFlow<List<RecurringItemEntity>> = db.recurringItemDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val rawLoans: StateFlow<List<LoanEntity>> = db.loanDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val rawFinancialGoals: StateFlow<List<FinancialGoalEntity>> = db.financialGoalDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val rawNetWorthSnapshots: StateFlow<List<NetWorthSnapshotEntity>> = db.netWorthSnapshotDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Profile & Family-filtered views (and Decoy clean profile isolation)
    val bankAccounts: StateFlow<List<BankAccountEntity>> = combine(
        rawBankAccounts, preferences, isDecoyMode
    ) { list, prefs, decoy ->
        if (decoy) emptyList() else list.filter { matchesFilters(it.profileTag, it.familyMember, prefs) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val transactions: StateFlow<List<TransactionEntity>> = combine(
        rawTransactions, preferences, isDecoyMode
    ) { list, prefs, decoy ->
        if (decoy) emptyList() else list.filter { matchesFilters(it.profileTag, it.familyMember, prefs) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val investments: StateFlow<List<InvestmentEntity>> = combine(
        rawInvestments, preferences, isDecoyMode
    ) { list, prefs, decoy ->
        if (decoy) emptyList() else list.filter { matchesFilters(it.profileTag, it.familyMember, prefs) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val cryptoHoldings: StateFlow<List<CryptoHoldingEntity>> = combine(
        rawCryptoHoldings, preferences, isDecoyMode
    ) { list, prefs, decoy ->
        if (decoy) emptyList() else list.filter { matchesFilters(it.profileTag, it.familyMember, prefs) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val insurancePolicies: StateFlow<List<InsurancePolicyEntity>> = combine(
        rawInsurancePolicies, preferences, isDecoyMode
    ) { list, prefs, decoy ->
        if (decoy) emptyList() else list.filter { matchesFilters(it.profileTag, it.coveredMember, prefs) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val loans: StateFlow<List<LoanEntity>> = combine(
        rawLoans, preferences, isDecoyMode
    ) { list, prefs, decoy ->
        if (decoy) emptyList() else list.filter { matchesFilters(it.profileTag, it.familyMember, prefs) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val financialGoals: StateFlow<List<FinancialGoalEntity>> = combine(
        rawFinancialGoals, preferences, isDecoyMode
    ) { list, prefs, decoy ->
        if (decoy) emptyList() else list.filter { matchesFilters(it.profileTag, it.familyMember, prefs) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val netWorthSnapshots: StateFlow<List<NetWorthSnapshotEntity>> = combine(
        rawNetWorthSnapshots, preferences, isDecoyMode
    ) { list, prefs, decoy ->
        if (decoy) {
            emptyList()
        } else if (prefs.activeProfile == "All") {
            list.groupBy { it.monthKey }.entries.sortedBy { it.key }.map { (mk, items) ->
                NetWorthSnapshotEntity(
                    id = items.first().id,
                    monthKey = mk,
                    recordedAtMillis = items.maxOf { it.recordedAtMillis },
                    totalAssets = items.sumOf { it.totalAssets },
                    totalLiabilities = items.sumOf { it.totalLiabilities },
                    netWorth = items.sumOf { it.netWorth },
                    banksTotal = items.sumOf { it.banksTotal },
                    investmentsTotal = items.sumOf { it.investmentsTotal },
                    cryptoTotal = items.sumOf { it.cryptoTotal },
                    profileTag = "All"
                )
            }
        } else {
            list.filter { it.profileTag.equals(prefs.activeProfile, ignoreCase = true) }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    init {
        refreshLocalSnapshots()
        viewModelScope.launch {
            if (db.salaryMemberDao().getAllOnce().isEmpty()) {
                db.salaryMemberDao().upsert(
                    SalaryMemberEntity(
                        name = "Self",
                        relation = "Self",
                        designation = "",
                        joiningDateMillis = 0L,
                        isDefaultSelf = true
                    )
                )
            }
        }
    }

    private fun matchesFilters(profile: String, member: String, prefs: UserPreferences): Boolean {
        val profileOk = prefs.activeProfile == "All" || profile.equals(prefs.activeProfile, ignoreCase = true)
        val memberOk = prefs.activeFamilyMember == "All" || member.equals(prefs.activeFamilyMember, ignoreCase = true)
        return profileOk && memberOk
    }

    fun clearStatusMessage() {
        _statusMessage.value = null
    }

    fun showMessage(msg: String) {
        _statusMessage.value = msg
    }

    // --- Biometric Gate, Auto-Lock & Vault PIN ---
    sealed class PinVerifyResult {
        data object Success : PinVerifyResult()
        data class Invalid(val remainingAttempts: Int) : PinVerifyResult()
        data class LockedOut(val remainingSeconds: Int) : PinVerifyResult()
    }

    suspend fun verifyPin(pin: String): PinVerifyResult {
        val now = System.currentTimeMillis()
        val lockoutUntil = _pinLockoutUntilMillis.value
        if (lockoutUntil > now) {
            val secs = (((lockoutUntil - now) + 999L) / 1000L).toInt().coerceAtLeast(1)
            return PinVerifyResult.LockedOut(secs)
        }

        val prefs = preferences.value
        val (matchedPrimary, matchedDecoy) = withContext(Dispatchers.Default) {
            val primaryOk = prefs.pinHash.isNotEmpty() && VaultCryptoManager.verifyPinHash(pin, prefs.pinHash)
            val decoyOk = !primaryOk && prefs.decoyPinHash.isNotEmpty() && VaultCryptoManager.verifyPinHash(pin, prefs.decoyPinHash)
            primaryOk to decoyOk
        }

        return when {
            matchedPrimary -> {
                _failedPinAttempts.value = 0
                _pinLockoutUntilMillis.value = 0L
                _isDecoyMode.value = false
                _isQuickExpenseMode.value = false
                _isUnlocked.value = true
                // Transparently upgrade legacy SHA-256 PIN hash or backfill pinLength
                if (VaultCryptoManager.isLegacyPinHash(prefs.pinHash) || prefs.pinLength != pin.length) {
                    viewModelScope.launch(Dispatchers.Default) {
                        val upgradedHash = if (VaultCryptoManager.isLegacyPinHash(prefs.pinHash)) {
                            VaultCryptoManager.hashPin(pin)
                        } else prefs.pinHash
                        prefsRepo.saveAppLock(
                            enabled = true,
                            pinHash = upgradedHash,
                            decoyPinHash = prefs.decoyPinHash,
                            pinLength = pin.length,
                            decoyPinLength = prefs.decoyPinLength
                        )
                    }
                }
                PinVerifyResult.Success
            }
            matchedDecoy -> {
                _failedPinAttempts.value = 0
                _pinLockoutUntilMillis.value = 0L
                _isDecoyMode.value = true
                _isQuickExpenseMode.value = false
                _isUnlocked.value = true
                PinVerifyResult.Success
            }
            else -> {
                val nextAttempts = _failedPinAttempts.value + 1
                if (nextAttempts >= 5) {
                    _failedPinAttempts.value = 0
                    val until = System.currentTimeMillis() + 30_000L
                    _pinLockoutUntilMillis.value = until
                    PinVerifyResult.LockedOut(30)
                } else {
                    _failedPinAttempts.value = nextAttempts
                    PinVerifyResult.Invalid(remainingAttempts = 5 - nextAttempts)
                }
            }
        }
    }

    /**
     * Auto-verifies while the user types their PIN so the app opens immediately without
     * needing to press Submit. Respects configured pinLength to avoid premature errors on
     * longer PINs while preserving brute-force lockout protection.
     */
    suspend fun tryAutoVerifyPin(pin: String): PinVerifyResult? {
        if (pin.length < 4) return null
        val now = System.currentTimeMillis()
        val lockoutUntil = _pinLockoutUntilMillis.value
        if (lockoutUntil > now) {
            val secs = (((lockoutUntil - now) + 999L) / 1000L).toInt().coerceAtLeast(1)
            return PinVerifyResult.LockedOut(secs)
        }

        val prefs = preferences.value
        val expectedPrimaryLen = prefs.pinLength
        val expectedDecoyLen = prefs.decoyPinLength

        // If we know the exact PIN length(s), wait until the typed length matches one of them
        if (expectedPrimaryLen >= 4) {
            val maxExpected = maxOf(expectedPrimaryLen, expectedDecoyLen)
            val matchesAnyLen = pin.length == expectedPrimaryLen ||
                (expectedDecoyLen >= 4 && pin.length == expectedDecoyLen)
            if (!matchesAnyLen) return null

            val (matchedPrimary, matchedDecoy) = withContext(Dispatchers.Default) {
                val pOk = prefs.pinHash.isNotEmpty() && VaultCryptoManager.verifyPinHash(pin, prefs.pinHash)
                val dOk = !pOk && prefs.decoyPinHash.isNotEmpty() && VaultCryptoManager.verifyPinHash(pin, prefs.decoyPinHash)
                pOk to dOk
            }
            if (matchedPrimary || matchedDecoy) {
                return verifyPin(pin)
            }
            // Only penalize once the user has reached the full configured PIN length
            return if (pin.length >= maxExpected) {
                verifyPin(pin)
            } else {
                null
            }
        }

        // Legacy PIN without stored length: silently check for an exact match on lengths 4..8
        val (matchedPrimary, matchedDecoy) = withContext(Dispatchers.Default) {
            val pOk = prefs.pinHash.isNotEmpty() && VaultCryptoManager.verifyPinHash(pin, prefs.pinHash)
            val dOk = !pOk && prefs.decoyPinHash.isNotEmpty() && VaultCryptoManager.verifyPinHash(pin, prefs.decoyPinHash)
            pOk to dOk
        }
        return when {
            matchedPrimary || matchedDecoy -> verifyPin(pin)
            pin.length >= 8 -> verifyPin(pin)
            else -> null
        }
    }

    fun enterQuickExpenseMode() {
        if (!preferences.value.quickExpenseBypassEnabled) {
            showMessage("Quick Open Expenses is turned off in Settings.")
            return
        }
        _isQuickExpenseMode.value = true
    }

    fun exitQuickExpenseMode() {
        _isQuickExpenseMode.value = false
    }

    fun setQuickExpenseBypassEnabled(enabled: Boolean) = viewModelScope.launch {
        prefsRepo.setQuickExpenseBypassEnabled(enabled)
        if (!enabled) _isQuickExpenseMode.value = false
        showMessage(
            if (enabled) "Quick Open Expenses from lock screen enabled."
            else "Quick Open Expenses from lock screen disabled."
        )
    }

    fun getSqliteDatabaseSizeKb(): Long {
        val dbFile = getApplication<Application>().getDatabasePath("dhanvault.db")
        val walFile = File("${dbFile.absolutePath}-wal")
        val bytes = (if (dbFile.exists()) dbFile.length() else 0L) +
            (if (walFile.exists()) walFile.length() else 0L)
        return (bytes / 1024L).coerceAtLeast(if (dbFile.exists()) 1L else 0L)
    }

    fun lockNow() {
        if (preferences.value.isDashboardAuthRequired) {
            _isQuickExpenseMode.value = false
            _isUnlocked.value = false
        }
    }

    fun suppressNextAutoLockOnce() {
        suppressNextAutoLock = true
    }

    fun onAppBackgrounded() {
        backgroundedAtMillis = System.currentTimeMillis()
        val prefs = preferences.value
        if (prefs.isDashboardAuthRequired && prefs.autoLockTimeoutSeconds == 0 && !suppressNextAutoLock) {
            _isQuickExpenseMode.value = false
            _isUnlocked.value = false
        }
    }

    fun onAppForegrounded() {
        if (suppressNextAutoLock) {
            suppressNextAutoLock = false
            backgroundedAtMillis = 0L
            return
        }
        val prefs = preferences.value
        if (prefs.isDashboardAuthRequired && _isUnlocked.value && backgroundedAtMillis > 0L) {
            val elapsedSec = (System.currentTimeMillis() - backgroundedAtMillis) / 1000L
            if (elapsedSec >= prefs.autoLockTimeoutSeconds) {
                _isQuickExpenseMode.value = false
                _isUnlocked.value = false
            }
        }
        backgroundedAtMillis = 0L
    }

    fun unlockWithBiometric() {
        _failedPinAttempts.value = 0
        _pinLockoutUntilMillis.value = 0L
        _isDecoyMode.value = false
        _isQuickExpenseMode.value = false
        _isUnlocked.value = true
    }

    fun setBiometricEnabled(enabled: Boolean) = viewModelScope.launch {
        prefsRepo.setBiometricEnabled(enabled)
        if (!enabled && !preferences.value.hasVaultPin) {
            _isQuickExpenseMode.value = false
            _isUnlocked.value = true
        }
        showMessage(
            if (enabled) "Biometric dashboard lock enabled."
            else "Biometric dashboard lock disabled."
        )
    }

    fun setAutoLockTimeoutSeconds(seconds: Int) = viewModelScope.launch {
        prefsRepo.setAutoLockTimeoutSeconds(seconds)
        val label = when (seconds) {
            0 -> "Immediately on background"
            30 -> "After 30 seconds"
            60 -> "After 1 minute"
            300 -> "After 5 minutes"
            else -> "After ${seconds}s"
        }
        showMessage("Auto-lock set to: $label.")
    }

    fun setupQuickVaultPin(pin: String) {
        viewModelScope.launch {
            if (pin.length < 4) {
                showMessage("Vault PIN must be at least 4 digits.")
                return@launch
            }
            val pHash = withContext(Dispatchers.Default) { VaultCryptoManager.hashPin(pin) }
            prefsRepo.saveAppLock(
                enabled = true,
                pinHash = pHash,
                decoyPinHash = "",
                pinLength = pin.length,
                decoyPinLength = 0
            )
            _failedPinAttempts.value = 0
            _pinLockoutUntilMillis.value = 0L
            _isDecoyMode.value = false
            _isQuickExpenseMode.value = false
            _isUnlocked.value = true
            showMessage("Vault PIN created and dashboard unlocked.")
        }
    }

    fun saveBullionRates(city: String, gold24k10g: Double, gold22k10g: Double, silverKg: Double) = viewModelScope.launch {
        prefsRepo.saveBullionRates(city, gold24k10g, gold22k10g, silverKg)
        val revalued = applyBullionRatesToHoldings(gold24k10g, gold22k10g, silverKg)
        val suffix = if (revalued > 0) " Updated $revalued gold/silver holding(s)." else ""
        showMessage("Saved $city Gold & Silver rates.$suffix")
    }

    fun syncLiveBullionRates(silentIfEmpty: Boolean = false) = viewModelScope.launch {
        if (!preferences.value.enableLiveApiSync) {
            if (!silentIfEmpty) showMessage("Live Market API Sync is OFF in Settings.")
            return@launch
        }
        _isSyncingLivePrices.value = true
        LiveMarketApi.fetchLiveBullionRates()
            .onSuccess { quote ->
                prefsRepo.saveBullionRates(
                    city = "Live • ${quote.sourceName}",
                    gold24k10g = quote.gold24kPer10g,
                    gold22k10g = quote.gold22kPer10g,
                    silverKg = quote.silverPerKg
                )
                val revalued = applyBullionRatesToHoldings(
                    gold24k10g = quote.gold24kPer10g,
                    gold22k10g = quote.gold22kPer10g,
                    silverKg = quote.silverPerKg
                )
                if (!silentIfEmpty || revalued > 0) {
                    val holdNote = if (revalued > 0) " • Updated $revalued holding(s)" else ""
                    showMessage(
                        "Live bullion synced (${quote.sourceName}): 24K ${FinanceCalculators.formatInr(quote.gold24kPerGram)}/g, Silver ${FinanceCalculators.formatInr(quote.silverPerGram, showDecimals = true)}/g$holdNote."
                    )
                }
            }
            .onFailure { err ->
                if (!silentIfEmpty) {
                    showMessage("Bullion sync failed: ${err.message ?: "Check internet"}")
                }
            }
        _isSyncingLivePrices.value = false
    }

    private suspend fun applyBullionRatesToHoldings(
        gold24k10g: Double,
        gold22k10g: Double,
        silverKg: Double
    ): Int {
        val allBullion = db.investmentDao().getAllOnce().filter {
            it.assetClass == "GOLD_SILVER" || it.assetClass == "SGB"
        }
        var updated = 0
        for (inv in allBullion) {
            if (inv.units <= 0.0) continue
            val metalCode = if (inv.assetClass == "SGB") "GOLD_24K" else FinanceCalculators.resolveBullionMetalType(inv)
            val ratePerGram = FinanceCalculators.bullionPerGramFromRates(metalCode, gold24k10g, gold22k10g, silverKg)
            if (ratePerGram > 0.0) {
                db.investmentDao().update(
                    inv.copy(
                        tickerOrSchemeCode = if (inv.assetClass == "SGB") inv.tickerOrSchemeCode.ifBlank { "SGB_24K" } else metalCode,
                        currentUnitPrice = ratePerGram,
                        currentValue = inv.units * ratePerGram
                    )
                )
                updated++
            }
        }
        return updated
    }

    fun saveAppLockConfig(enabled: Boolean, primaryPin: String, decoyPin: String) {
        viewModelScope.launch {
            if (enabled && primaryPin.length < 4) {
                showMessage("Primary PIN must be at least 4 digits.")
                return@launch
            }
            val (pHash, dHash) = withContext(Dispatchers.Default) {
                val p = if (enabled) VaultCryptoManager.hashPin(primaryPin) else ""
                val d = if (enabled && decoyPin.length >= 4) VaultCryptoManager.hashPin(decoyPin) else ""
                p to d
            }
            prefsRepo.saveAppLock(
                enabled = enabled,
                pinHash = pHash,
                decoyPinHash = dHash,
                pinLength = if (enabled) primaryPin.length else 0,
                decoyPinLength = if (enabled && decoyPin.length >= 4) decoyPin.length else 0
            )
            _isQuickExpenseMode.value = false
            _isUnlocked.value = true
            _isDecoyMode.value = false
            showMessage(if (enabled) "Backup Vault PIN enabled." else "Backup Vault PIN removed.")
        }
    }

    // --- Preferences & Theme Studio ---
    fun setThemeMode(mode: ThemeMode) = viewModelScope.launch { prefsRepo.setThemeMode(mode) }
    fun setFontOption(font: AppFontOption) = viewModelScope.launch { prefsRepo.setFontOption(font) }
    fun setAccentColor(argb: Int) = viewModelScope.launch { prefsRepo.setAccentColor(argb) }
    fun togglePrivacyMode() = viewModelScope.launch {
        prefsRepo.togglePrivacyMasked(!preferences.value.isPrivacyMasked)
    }
    fun setActiveProfile(profile: String) = viewModelScope.launch { prefsRepo.setActiveProfile(profile) }
    fun setActiveFamilyMember(member: String) = viewModelScope.launch { prefsRepo.setActiveFamilyMember(member) }
    fun setFiscalYearMode(isAprMar: Boolean) = viewModelScope.launch { prefsRepo.setFiscalYearMode(isAprMar) }
    fun setModuleToggle(key: String, enabled: Boolean) = viewModelScope.launch {
        prefsRepo.setModuleToggle(key, enabled)
    }
    fun setCurrencyCode(code: String) = viewModelScope.launch {
        FinanceCalculators.setCurrency(code)
        prefsRepo.setCurrencyCode(code)
        val opt = FinanceCalculators.activeCurrencyOption(code)
        showMessage("Currency switched to ${opt.displayLabel} (${opt.symbol}).")
    }
    fun addCustomCategory(name: String) = viewModelScope.launch {
        val trimmed = name.trim()
        if (trimmed.isNotBlank()) {
            prefsRepo.addCustomCategory(trimmed)
            showMessage("Category \"$trimmed\" added.")
        }
    }
    fun clearSuggestionHistory() = viewModelScope.launch {
        prefsRepo.clearSuggestionHistory()
        showMessage("Auto-suggestion history cleared.")
    }

    // --- Last Visited Screen & Sub-Tab Persistence ---
    fun setLastMainTab(tabName: String) = viewModelScope.launch { prefsRepo.setLastMainTab(tabName) }
    fun setLastWealthSection(sectionName: String) = viewModelScope.launch { prefsRepo.setLastWealthSection(sectionName) }
    fun setLastExpensesTab(tabName: String) = viewModelScope.launch { prefsRepo.setLastExpensesTab(tabName) }
    fun setLastSalarySubTab(tabName: String) = viewModelScope.launch { prefsRepo.setLastSalarySubTab(tabName) }
    fun setLastVaultTab(tabName: String) = viewModelScope.launch { prefsRepo.setLastVaultTab(tabName) }
    fun setLastSettingsTab(tabIndex: Int) = viewModelScope.launch { prefsRepo.setLastSettingsTab(tabIndex) }

    // --- Attachments ---
    suspend fun compressAttachment(uri: Uri, prefix: String): String? {
        return ImageCompressionUtil.compressAndSaveUri(getApplication(), uri, prefix)
    }

    // --- Bank Accounts ---
    fun saveBankAccount(account: BankAccountEntity) = viewModelScope.launch {
        db.bankAccountDao().upsert(account)
        showMessage("${account.bankName} account saved.")
    }

    fun deleteBankAccount(id: Long) = viewModelScope.launch {
        db.bankAccountDao().deleteById(id)
        showMessage("Account deleted.")
    }

    // --- Transactions ---
    fun saveTransaction(tx: TransactionEntity, isEdit: Boolean = false) = viewModelScope.launch {
        db.transactionDao().upsert(tx)
        if (!isEdit) {
            when (tx.type) {
                "EXPENSE" -> if (tx.accountId > 0) db.bankAccountDao().adjustBalance(tx.accountId, -tx.amount)
                "INCOME" -> if (tx.accountId > 0) db.bankAccountDao().adjustBalance(tx.accountId, tx.amount)
                "TRANSFER" -> {
                    if (tx.accountId > 0) db.bankAccountDao().adjustBalance(tx.accountId, -tx.amount)
                    if (tx.toAccountId > 0) db.bankAccountDao().adjustBalance(tx.toAccountId, tx.amount)
                }
            }
        }
        showMessage("${tx.type.lowercase().replaceFirstChar { it.uppercase() }} saved.")
    }

    fun deleteTransaction(tx: TransactionEntity) = viewModelScope.launch {
        db.transactionDao().deleteById(tx.id)
        when (tx.type) {
            "EXPENSE" -> if (tx.accountId > 0) db.bankAccountDao().adjustBalance(tx.accountId, tx.amount)
            "INCOME" -> if (tx.accountId > 0) db.bankAccountDao().adjustBalance(tx.accountId, -tx.amount)
            "TRANSFER" -> {
                if (tx.accountId > 0) db.bankAccountDao().adjustBalance(tx.accountId, tx.amount)
                if (tx.toAccountId > 0) db.bankAccountDao().adjustBalance(tx.toAccountId, -tx.amount)
            }
        }
        showMessage("Transaction deleted and account balance adjusted.")
    }

    fun autoCategorizeUncategorizedTransactions() = viewModelScope.launch {
        val updatedCount = withContext(Dispatchers.IO) {
            val all = db.transactionDao().getAllOnce()
            val toUpdate = mutableListOf<TransactionEntity>()
            for (tx in all) {
                if (tx.type == "TRANSFER") continue
                val isGeneric = tx.category.isBlank() ||
                    tx.category.equals("Other", ignoreCase = true) ||
                    tx.category.equals("Other Income", ignoreCase = true) ||
                    tx.category.equals("General", ignoreCase = true)
                if (!isGeneric) continue
                val suggested = FinanceCalculators.autoCategorizeTransaction(
                    description = tx.merchantOrNote,
                    isExpense = tx.type != "INCOME",
                    pastTransactions = all
                )
                if (!suggested.isNullOrBlank() && !suggested.equals(tx.category, ignoreCase = true)) {
                    toUpdate.add(tx.copy(category = suggested))
                }
            }
            if (toUpdate.isNotEmpty()) {
                db.transactionDao().upsertAll(toUpdate)
            }
            toUpdate.size
        }
        if (updatedCount > 0) {
            showMessage("Auto-categorized $updatedCount transaction(s) successfully.")
        } else {
            showMessage("All transactions are already categorized.")
        }
    }

    fun saveBudget(category: String, limit: Double) = viewModelScope.launch {
        val normalizedCat = if (FinanceCalculators.isOverallBudget(category)) {
            FinanceCalculators.OVERALL_BUDGET_CATEGORY
        } else {
            category.trim()
        }
        val existing = budgets.value.find {
            if (normalizedCat == FinanceCalculators.OVERALL_BUDGET_CATEGORY) {
                FinanceCalculators.isOverallBudget(it.category)
            } else {
                it.category.equals(normalizedCat, ignoreCase = true)
            }
        }
        db.budgetDao().upsert(
            BudgetEntity(
                id = existing?.id ?: 0,
                category = normalizedCat,
                monthlyLimit = limit,
                profileTag = preferences.value.activeProfile.takeIf { it != "All" } ?: "Personal"
            )
        )
        showMessage("Budget set for ${FinanceCalculators.budgetDisplayLabel(normalizedCat)}.")
    }

    fun saveOverallBudget(limit: Double) {
        saveBudget(FinanceCalculators.OVERALL_BUDGET_CATEGORY, limit)
    }

    fun deleteBudget(id: Long) = viewModelScope.launch {
        db.budgetDao().deleteById(id)
        showMessage("Budget limit removed.")
    }

    // --- CSV & PDF Import / Export ---
    fun exportCsvToUri(uri: Uri, onlyExpenses: Boolean = false) = viewModelScope.launch {
        runCatching {
            val list = if (onlyExpenses) {
                transactions.value.filter { it.type == "EXPENSE" }
            } else {
                transactions.value
            }
            val accMap = rawBankAccounts.value.associateBy { it.id }
            com.example.data.export.ExportImportManager.exportTransactionsToCsv(
                context = getApplication(),
                uri = uri,
                transactions = list,
                accountsById = accMap
            )
        }.onSuccess { count ->
            showMessage("Exported $count ${if (onlyExpenses) "expense" else "ledger"} entries to CSV.")
        }.onFailure {
            showMessage("CSV export failed: ${it.message}")
        }
    }

    fun exportPdfToUri(uri: Uri, onlyExpenses: Boolean = false) = viewModelScope.launch {
        runCatching {
            val list = if (onlyExpenses) {
                transactions.value.filter { it.type == "EXPENSE" }
            } else {
                transactions.value
            }
            val accMap = rawBankAccounts.value.associateBy { it.id }
            com.example.data.export.ExportImportManager.exportTransactionsToPdf(
                context = getApplication(),
                uri = uri,
                reportTitle = if (onlyExpenses) "Expense Statement" else "Full Ledger Statement",
                transactions = list,
                accountsById = accMap
            )
        }.onSuccess { count ->
            showMessage("Exported $count entries to PDF report.")
        }.onFailure {
            showMessage("PDF export failed: ${it.message}")
        }
    }

    // --- CSV Importer ---
    fun importCsvFromUri(
        uri: Uri,
        targetAccountId: Long,
        dateCol: Int,
        descCol: Int,
        debitCol: Int,
        creditCol: Int
    ) = viewModelScope.launch {
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val text = getApplication<Application>().contentResolver
                    .openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    ?: throw IllegalStateException("Could not read CSV file.")
                val existing = db.transactionDao().getAllOnce()
                val (newTxs, skipped) = FinanceCalculators.parseCsvTransactions(
                    csvText = text,
                    existing = existing,
                    targetAccountId = targetAccountId,
                    dateCol = dateCol,
                    descCol = descCol,
                    debitCol = debitCol,
                    creditCol = creditCol
                )
                if (newTxs.isNotEmpty()) {
                    db.transactionDao().upsertAll(newTxs)
                }
                newTxs.size to skipped
            }
        }
        result.onSuccess { (added, skipped) ->
            showMessage("Imported $added entries ($skipped duplicates skipped).")
        }.onFailure {
            showMessage("CSV import failed: ${it.message}")
        }
    }

    // --- Investments (FD, Bonds, Stocks, Mutual Funds, NPS, Gold, Real Estate) ---
    fun saveInvestment(investment: InvestmentEntity) = viewModelScope.launch {
        db.investmentDao().upsert(investment)
        showMessage("${investment.name} saved.")
        if (preferences.value.enableLiveApiSync) {
            if ((investment.assetClass == "MUTUAL_FUND" || investment.assetClass == "STOCK") &&
                investment.currentUnitPrice <= 0.0
            ) {
                syncMutualFundNavs(silentIfEmpty = true)
            } else if ((investment.assetClass == "GOLD_SILVER" || investment.assetClass == "SGB") &&
                investment.units > 0.0 &&
                investment.currentUnitPrice <= 0.0
            ) {
                syncLiveBullionRates(silentIfEmpty = true)
            }
        }
    }

    fun deleteInvestment(id: Long) = viewModelScope.launch {
        db.investmentDao().deleteById(id)
        showMessage("Investment removed.")
    }

    // --- Active Loans & Liabilities ---
    fun saveLoan(loan: LoanEntity) = viewModelScope.launch {
        db.loanDao().upsert(loan)
        val label = loan.loanTitle.ifBlank { "${loan.lenderName} ${loan.loanType.lowercase().replaceFirstChar { it.uppercase() }} Loan" }
        showMessage("$label saved.")
    }

    fun recordLoanPayment(loan: LoanEntity, principalReduction: Double, countAsEmi: Boolean = true) = viewModelScope.launch {
        val updatedOutstanding = (loan.outstandingPrincipal - principalReduction.coerceAtLeast(0.0)).coerceAtLeast(0.0)
        val updatedPaid = if (countAsEmi) (loan.paidInstallments + 1).coerceAtMost(loan.tenureMonths.coerceAtLeast(1)) else loan.paidInstallments
        db.loanDao().upsert(
            loan.copy(
                outstandingPrincipal = updatedOutstanding,
                paidInstallments = updatedPaid
            )
        )
        showMessage("Loan balance updated.")
    }

    fun deleteLoan(id: Long) = viewModelScope.launch {
        db.loanDao().deleteById(id)
        showMessage("Loan removed.")
    }

    // --- Financial Goals ---
    fun saveFinancialGoal(goal: FinancialGoalEntity) = viewModelScope.launch {
        db.financialGoalDao().upsert(goal)
        showMessage("Goal '${goal.title}' saved.")
    }

    fun topUpFinancialGoal(goal: FinancialGoalEntity, delta: Double) = viewModelScope.launch {
        val nextSaved = (goal.savedAmount + delta).coerceAtLeast(0.0)
        db.financialGoalDao().upsert(goal.copy(savedAmount = nextSaved))
        showMessage("Updated progress for '${goal.title}'.")
    }

    fun deleteFinancialGoal(id: Long) = viewModelScope.launch {
        db.financialGoalDao().deleteById(id)
        showMessage("Goal removed.")
    }

    suspend fun parsePortfolioStatement(
        uri: Uri,
        source: com.example.data.export.PortfolioStatementSource,
        password: String = ""
    ): com.example.data.export.PortfolioParseResult = withContext(Dispatchers.IO) {
        com.example.data.export.PortfolioStatementParser.parseFromUri(
            context = getApplication(),
            uri = uri,
            source = source,
            password = password
        )
    }

    fun importParsedInvestments(
        items: List<com.example.data.export.ParsedHoldingItem>,
        updateExisting: Boolean = true
    ) = viewModelScope.launch {
        if (items.isEmpty()) {
            showMessage("No holdings selected to import.")
            return@launch
        }
        val (added, updated) = withContext(Dispatchers.IO) {
            val prefs = preferences.value
            val profile = prefs.activeProfile.takeIf { it != "All" } ?: "Personal"
            val member = prefs.activeFamilyMember.takeIf { it != "All" } ?: "Self"
            val existingList = db.investmentDao().getAllOnce()
            var addCount = 0
            var updCount = 0

            for (item in items) {
                val matched = if (updateExisting) {
                    existingList.find { ex ->
                        ex.assetClass == item.assetClass && (
                            (item.isinOrCode.isNotBlank() && ex.tickerOrSchemeCode.equals(item.isinOrCode, ignoreCase = true)) ||
                                ex.name.equals(item.name, ignoreCase = true)
                            )
                    }
                } else null

                if (matched != null) {
                    db.investmentDao().update(
                        matched.copy(
                            name = item.name,
                            bankOrInstitutionCode = item.institutionCode,
                            bankOrInstitutionName = item.institutionName,
                            tickerOrSchemeCode = item.isinOrCode.ifBlank { matched.tickerOrSchemeCode },
                            investedAmount = if (item.investedAmount > 0.0) item.investedAmount else matched.investedAmount,
                            currentValue = if (item.currentValue > 0.0) item.currentValue else matched.currentValue,
                            units = if (item.units > 0.0) item.units else matched.units,
                            avgBuyPrice = if (item.avgBuyPrice > 0.0) item.avgBuyPrice else matched.avgBuyPrice,
                            currentUnitPrice = if (item.currentUnitPrice > 0.0) item.currentUnitPrice else matched.currentUnitPrice,
                            notes = item.folioOrNotes.ifBlank { matched.notes }
                        )
                    )
                    updCount++
                } else {
                    db.investmentDao().upsert(
                        InvestmentEntity(
                            assetClass = item.assetClass,
                            name = item.name,
                            bankOrInstitutionCode = item.institutionCode,
                            bankOrInstitutionName = item.institutionName,
                            tickerOrSchemeCode = item.isinOrCode,
                            investedAmount = item.investedAmount,
                            currentValue = item.currentValue,
                            units = item.units,
                            avgBuyPrice = item.avgBuyPrice,
                            currentUnitPrice = item.currentUnitPrice,
                            profileTag = profile,
                            familyMember = member,
                            notes = item.folioOrNotes
                        )
                    )
                    addCount++
                }
            }
            addCount to updCount
        }
        val summary = buildString {
            append("Imported ${added + updated} holdings")
            if (added > 0 && updated > 0) append(" ($added new, $updated updated)")
            else if (updated > 0) append(" ($updated updated)")
            append(".")
        }
        showMessage(summary)
    }

    fun exportSamplePortfolioCsv(uri: Uri) = viewModelScope.launch {
        runCatching {
            withContext(Dispatchers.IO) {
                getApplication<Application>().contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(com.example.data.export.PortfolioStatementParser.buildSampleCsvTemplate().toByteArray(Charsets.UTF_8))
                } ?: throw IllegalStateException("Unable to open output stream.")
            }
        }.onSuccess {
            showMessage("Sample Stock, MF & NPS CSV template saved.")
        }.onFailure {
            showMessage("Could not save template: ${it.message}")
        }
    }

    /**
     * Syncs live market prices for BOTH Mutual Funds (AMFI / MFapi.in by code or name search)
     * AND Stocks (NSE / BSE via Yahoo Finance by ticker, ISIN, or company name) to compute accurate wealth.
     */
    fun syncMutualFundNavs(silentIfEmpty: Boolean = false) = viewModelScope.launch {
        if (!preferences.value.enableLiveApiSync) {
            if (!silentIfEmpty) showMessage("Live Market API Sync is disabled in Settings.")
            return@launch
        }
        val all = db.investmentDao().getAllOnce()
        val mfs = all.filter { it.assetClass == "MUTUAL_FUND" }
        val stocks = all.filter { it.assetClass == "STOCK" }
        if (mfs.isEmpty() && stocks.isEmpty()) {
            if (!silentIfEmpty) showMessage("Add or import a Mutual Fund or Stock first to sync live prices.")
            return@launch
        }
        _isSyncingLivePrices.value = true
        var mfUpdated = 0
        var stockUpdated = 0

        for (mf in mfs) {
            LiveMarketApi.resolveAndFetchMutualFundNav(mf.tickerOrSchemeCode, mf.name).onSuccess { quote ->
                if (quote.nav > 0.0) {
                    val derivedUnits = when {
                        mf.units > 0.0 -> mf.units
                        mf.avgBuyPrice > 0.0 && mf.investedAmount > 0.0 -> mf.investedAmount / mf.avgBuyPrice
                        else -> 0.0
                    }
                    val newVal = if (derivedUnits > 0.0) derivedUnits * quote.nav else mf.currentValue
                    db.investmentDao().update(
                        mf.copy(
                            tickerOrSchemeCode = if (mf.tickerOrSchemeCode.isBlank() || !mf.tickerOrSchemeCode.all(Char::isDigit)) {
                                quote.schemeCode
                            } else mf.tickerOrSchemeCode,
                            units = if (mf.units > 0.0) mf.units else derivedUnits,
                            currentUnitPrice = quote.nav,
                            currentValue = newVal
                        )
                    )
                    mfUpdated++
                }
            }
        }

        for (st in stocks) {
            LiveMarketApi.fetchStockLivePrice(st.tickerOrSchemeCode, st.name).onSuccess { quote ->
                if (quote.priceInr > 0.0) {
                    val derivedUnits = when {
                        st.units > 0.0 -> st.units
                        st.avgBuyPrice > 0.0 && st.investedAmount > 0.0 -> st.investedAmount / st.avgBuyPrice
                        else -> 0.0
                    }
                    val newVal = if (derivedUnits > 0.0) derivedUnits * quote.priceInr else st.currentValue
                    db.investmentDao().update(
                        st.copy(
                            tickerOrSchemeCode = if (st.tickerOrSchemeCode.isBlank()) quote.symbol else st.tickerOrSchemeCode,
                            units = if (st.units > 0.0) st.units else derivedUnits,
                            currentUnitPrice = quote.priceInr,
                            currentValue = newVal
                        )
                    )
                    stockUpdated++
                }
            }
        }

        _isSyncingLivePrices.value = false
        val totalUpdated = mfUpdated + stockUpdated
        if (!silentIfEmpty || totalUpdated > 0) {
            showMessage(
                if (totalUpdated > 0) {
                    val parts = buildList {
                        if (stockUpdated > 0) add("$stockUpdated stock${if (stockUpdated > 1) "s" else ""}")
                        if (mfUpdated > 0) add("$mfUpdated mutual fund${if (mfUpdated > 1) "s" else ""}")
                    }.joinToString(" & ")
                    "Live prices synced for $parts."
                } else {
                    "Could not fetch live Stock/MF quotes. Check ticker/scheme name or internet."
                }
            )
        }
    }

    // --- Crypto Wallets & Real-Time Price + On-Chain Balance Sync ---
    fun saveCryptoHolding(holding: CryptoHoldingEntity) = viewModelScope.launch {
        db.cryptoDao().upsert(holding)
        showMessage("${holding.symbol} holding saved.")
        if (preferences.value.enableLiveApiSync) {
            syncLiveCryptoPrices(silentIfEmpty = true)
        }
    }

    fun deleteCryptoHolding(id: Long) = viewModelScope.launch {
        db.cryptoDao().deleteById(id)
        showMessage("Crypto holding removed.")
    }

    suspend fun parseCryptoAddressesFromUri(uri: Uri): com.example.data.export.CryptoAddressParseResult {
        return com.example.data.export.CryptoAddressExportImport.parseFromUri(getApplication(), uri)
    }

    fun importParsedCryptoAddresses(
        items: List<com.example.data.export.ParsedCryptoAddressItem>,
        autoSyncBalances: Boolean = true
    ) = viewModelScope.launch {
        if (items.isEmpty()) {
            showMessage("No crypto addresses selected.")
            return@launch
        }
        val (added, updated) = withContext(Dispatchers.IO) {
            val prefs = preferences.value
            val profile = prefs.activeProfile.takeIf { it != "All" } ?: "Personal"
            val member = prefs.activeFamilyMember.takeIf { it != "All" } ?: "Self"
            val existing = db.cryptoDao().getAllOnce()
            var addCount = 0
            var updCount = 0
            for (item in items) {
                val matched = existing.find { ex ->
                    ex.coinId.equals(item.coinId, ignoreCase = true) &&
                        ex.publicAddress.equals(item.publicAddress, ignoreCase = true) &&
                        ex.network.equals(item.network, ignoreCase = true) &&
                        ex.destinationTag.equals(item.destinationTag, ignoreCase = true)
                }
                if (matched != null) {
                    db.cryptoDao().update(
                        matched.copy(
                            walletName = if (item.walletName != "Watch-Only") item.walletName else matched.walletName,
                            quantity = if (item.quantity > 0.0) item.quantity else matched.quantity,
                            avgBuyPriceInr = if (item.avgBuyPriceInr > 0.0) item.avgBuyPriceInr else matched.avgBuyPriceInr,
                            notes = item.notes.ifBlank { matched.notes }
                        )
                    )
                    updCount++
                } else {
                    db.cryptoDao().upsert(
                        CryptoHoldingEntity(
                            coinId = item.coinId,
                            symbol = item.symbol,
                            coinName = item.coinName,
                            walletName = item.walletName,
                            publicAddress = item.publicAddress,
                            network = item.network,
                            destinationTag = item.destinationTag,
                            quantity = item.quantity,
                            avgBuyPriceInr = item.avgBuyPriceInr,
                            profileTag = profile,
                            familyMember = member,
                            notes = item.notes
                        )
                    )
                    addCount++
                }
            }
            addCount to updCount
        }
        val msg = buildString {
            append("Imported ${added + updated} crypto address(es)")
            if (added > 0 && updated > 0) append(" ($added new, $updated updated)")
            else if (updated > 0) append(" ($updated updated)")
            append(".")
        }
        showMessage(msg)
        if (autoSyncBalances && preferences.value.enableLiveApiSync) {
            syncLiveCryptoPrices(silentIfEmpty = false)
        }
    }

    fun exportCryptoAddressesToExcel(uri: Uri) = viewModelScope.launch {
        runCatching {
            val list = cryptoHoldings.value
            com.example.data.export.CryptoAddressExportImport.exportToExcelXlsx(getApplication(), uri, list)
        }.onSuccess { count ->
            showMessage("Exported $count crypto address(es) to Excel (.xlsx).")
        }.onFailure {
            showMessage("Excel export failed: ${it.message}")
        }
    }

    fun exportCryptoAddressesToPdf(uri: Uri) = viewModelScope.launch {
        runCatching {
            val list = cryptoHoldings.value
            com.example.data.export.CryptoAddressExportImport.exportToPdf(getApplication(), uri, list)
        }.onSuccess { count ->
            showMessage("Exported $count crypto address(es) to PDF.")
        }.onFailure {
            showMessage("PDF export failed: ${it.message}")
        }
    }

    fun syncLiveCryptoPrices(silentIfEmpty: Boolean = false) = viewModelScope.launch {
        if (!preferences.value.enableLiveApiSync) {
            if (!silentIfEmpty) showMessage("Live Market API Sync is OFF in Settings.")
            return@launch
        }
        val holdings = db.cryptoDao().getAllOnce()
        if (holdings.isEmpty()) {
            if (!silentIfEmpty) showMessage("Add a crypto holding first to track live prices.")
            return@launch
        }
        _isSyncingLivePrices.value = true
        val ids = holdings.map { it.coinId }.distinct()
        var walletSyncedCount = 0

        // Refresh on-chain balances for any watch-only public addresses first
        val refreshedHoldings = holdings.map { h ->
            if (h.publicAddress.isNotBlank()) {
                val balResult = LiveMarketApi.fetchCryptoWalletBalance(
                    coinId = h.coinId,
                    rawAddress = h.publicAddress,
                    network = h.network,
                    destinationTag = h.destinationTag
                )
                balResult.getOrNull()?.let { res ->
                    walletSyncedCount++
                    h.copy(quantity = res.balance)
                } ?: h
            } else h
        }

        LiveMarketApi.fetchCryptoPrices(ids).onSuccess { quotes ->
            val now = System.currentTimeMillis()
            var updated = 0
            for (h in refreshedHoldings) {
                val q = quotes[h.coinId.lowercase()]
                if (q != null) {
                    db.cryptoDao().update(
                        h.copy(
                            currentPriceInr = q.priceInr,
                            currentPriceUsd = q.priceUsd,
                            change24hPercent = q.change24hPercent,
                            lastSyncedMillis = now
                        )
                    )
                    updated++
                } else if (h.publicAddress.isNotBlank()) {
                    db.cryptoDao().update(h.copy(lastSyncedMillis = now))
                }
            }
            val walletNote = if (walletSyncedCount > 0) " & $walletSyncedCount wallet balance(s)" else ""
            showMessage("Live crypto prices updated for $updated coin(s)$walletNote.")
        }.onFailure { err ->
            showMessage("Live price sync failed: ${err.message}")
        }
        _isSyncingLivePrices.value = false
    }

    // --- Salary Members (Self & Family), Salary Ledger, DA Arrears & Extra/Misc Income ---
    fun saveSalaryMember(member: SalaryMemberEntity, previousName: String? = null) = viewModelScope.launch {
        val cleanedName = member.name.trim().ifBlank { "Member" }
        val updated = member.copy(name = cleanedName)
        db.salaryMemberDao().upsert(updated)
        if (!previousName.isNullOrBlank() && previousName != cleanedName) {
            db.salaryDao().renameMember(previousName, cleanedName)
            db.daArrearDao().renameMember(previousName, cleanedName)
            db.extraIncomeDao().renameMember(previousName, cleanedName)
        }
        showMessage("$cleanedName salary profile saved.")
    }

    fun deleteSalaryMember(member: SalaryMemberEntity) = viewModelScope.launch {
        if (member.isDefaultSelf) {
            showMessage("Default Self profile cannot be deleted.")
            return@launch
        }
        db.salaryDao().deleteByMember(member.name)
        db.daArrearDao().deleteByMember(member.name)
        db.extraIncomeDao().deleteByMember(member.name)
        db.salaryMemberDao().deleteById(member.id)
        showMessage("${member.name} removed from Salary Tracker.")
    }

    fun generateSalaryPeriod(
        memberName: String,
        startYear: Int,
        startMonth: Int,
        endYear: Int,
        endMonth: Int,
        startingBasic: Double,
        daPercent: Double,
        hraPercent: Double,
        taAmount: Double,
        medicalAllowance: Double,
        incrementMonth: Int, // 1..12 (e.g. 7 for July)
        incrementPercent: Double
    ) = viewModelScope.launch {
        val existingMap = db.salaryDao().getByMemberOnce(memberName).associateBy { it.year to it.month }
        var curYear = startYear
        var curMonth = startMonth
        var runningBasic = startingBasic
        val toInsert = mutableListOf<SalaryEntryEntity>()
        var safetyCounter = 0

        while ((curYear < endYear || (curYear == endYear && curMonth <= endMonth)) && safetyCounter < 480) {
            val isStart = (curYear == startYear && curMonth == startMonth)
            if (!isStart && curMonth == incrementMonth && incrementPercent > 0.0) {
                runningBasic = (kotlin.math.round((runningBasic * (1.0 + incrementPercent / 100.0)) / 100.0) * 100.0)
            }
            val existing = existingMap[curYear to curMonth]
            if (existing == null) {
                toInsert.add(
                    SalaryEntryEntity(
                        memberName = memberName,
                        year = curYear,
                        month = curMonth,
                        basicPay = runningBasic,
                        daPercent = daPercent,
                        hraPercent = hraPercent,
                        taAmount = taAmount,
                        medicalAllowance = medicalAllowance
                    )
                )
            } else {
                runningBasic = existing.basicPay
            }

            curMonth++
            if (curMonth > 12) {
                curMonth = 1
                curYear++
            }
            safetyCounter++
        }
        if (toInsert.isNotEmpty()) {
            db.salaryDao().upsertAll(toInsert)
        }
        showMessage("Generated ${toInsert.size} salary month(s) for $memberName.")
    }

    fun saveSalaryEntry(entry: SalaryEntryEntity) = viewModelScope.launch {
        db.salaryDao().upsert(entry)
        showMessage("Salary row for ${FinanceCalculators.formatMonthYear(entry.year, entry.month)} saved.")
    }

    fun deleteSalaryEntry(id: Long) = viewModelScope.launch {
        db.salaryDao().deleteById(id)
        showMessage("Salary month deleted.")
    }

    fun bulkUpdateSalaryRates(memberName: String, fromYear: Int, fromMonth: Int, newDa: Double?, newHra: Double?) = viewModelScope.launch {
        if (newDa != null) db.salaryDao().bulkUpdateDaFrom(memberName, fromYear, fromMonth, newDa)
        if (newHra != null) db.salaryDao().bulkUpdateHraFrom(memberName, fromYear, fromMonth, newHra)
        showMessage("Updated $memberName ledger from ${FinanceCalculators.formatMonthYear(fromYear, fromMonth)} onward.")
    }

    fun saveDaArrear(arrear: DaArrearEntity) = viewModelScope.launch {
        db.daArrearDao().upsert(arrear)
        showMessage("DA Arrear record saved.")
    }

    fun deleteDaArrear(id: Long) = viewModelScope.launch {
        db.daArrearDao().deleteById(id)
        showMessage("DA Arrear removed.")
    }

    fun saveExtraIncome(item: ExtraIncomeEntity) = viewModelScope.launch {
        db.extraIncomeDao().upsert(item)
        showMessage("Extra / Misc income saved.")
    }

    fun deleteExtraIncome(id: Long) = viewModelScope.launch {
        db.extraIncomeDao().deleteById(id)
        showMessage("Extra income deleted.")
    }

    fun exportSalaryBundleCsvToUri(uri: Uri, memberName: String?) = viewModelScope.launch {
        runCatching {
            val member = memberName?.let { n -> salaryMembers.value.find { it.name == n } }
            val label = memberName ?: "All Family Combined"
            val sList = if (memberName == null) salaryEntries.value else salaryEntries.value.filter { it.memberName == memberName }
            val aList = if (memberName == null) daArrears.value else daArrears.value.filter { it.memberName == memberName }
            val eList = if (memberName == null) extraIncomes.value else extraIncomes.value.filter { it.memberName == memberName }
            com.example.data.export.ExportImportManager.exportSalaryBundleToCsv(
                context = getApplication(),
                uri = uri,
                member = member,
                memberLabel = label,
                salaries = sList,
                arrears = aList,
                extras = eList
            )
        }.onSuccess { count ->
            showMessage("Exported $count Salary, DA & Misc records with live auto-formulas to CSV.")
        }.onFailure {
            showMessage("Salary CSV export failed: ${it.message}")
        }
    }

    fun importSalaryBundleCsvFromUri(uri: Uri, memberName: String) = viewModelScope.launch {
        runCatching {
            val result = com.example.data.export.ExportImportManager.importSalaryBundleFromCsv(
                context = getApplication(),
                uri = uri,
                targetMemberName = memberName
            )
            val existingSalaries = salaryEntries.value
                .filter { it.memberName.equals(memberName, ignoreCase = true) }
                .associateBy { it.year to it.month }
            val salariesToSave = result.salaries.map { row ->
                val existing = existingSalaries[row.year to row.month]
                if (existing != null) row.copy(id = existing.id, slipImagePath = existing.slipImagePath) else row
            }
            if (salariesToSave.isNotEmpty()) {
                db.salaryDao().upsertAll(salariesToSave)
            }

            val existingArrears = daArrears.value
                .filter { it.memberName.equals(memberName, ignoreCase = true) }
                .associateBy { "${it.eventTitle.trim().lowercase()}|${it.periodLabel.trim().lowercase()}" }
            result.arrears.forEach { a ->
                val key = "${a.eventTitle.trim().lowercase()}|${a.periodLabel.trim().lowercase()}"
                val existing = existingArrears[key]
                db.daArrearDao().upsert(if (existing != null) a.copy(id = existing.id) else a)
            }

            val existingExtras = extraIncomes.value
                .filter { it.memberName.equals(memberName, ignoreCase = true) }
                .associateBy {
                    "${FinanceCalculators.dayKey(it.creditDateMillis)}|${it.amount.toLong()}|${it.description.trim().lowercase()}"
                }
            result.extras.forEach { e ->
                val key = "${FinanceCalculators.dayKey(e.creditDateMillis)}|${e.amount.toLong()}|${e.description.trim().lowercase()}"
                val existing = existingExtras[key]
                db.extraIncomeDao().upsert(if (existing != null) e.copy(id = existing.id) else e)
            }

            if (result.joiningDateMillis > 0L || result.designation.isNotBlank()) {
                val member = salaryMembers.value.find { it.name.equals(memberName, ignoreCase = true) }
                if (member != null) {
                    db.salaryMemberDao().upsert(
                        member.copy(
                            joiningDateMillis = if (member.joiningDateMillis == 0L && result.joiningDateMillis > 0L) result.joiningDateMillis else member.joiningDateMillis,
                            designation = member.designation.ifBlank { result.designation }
                        )
                    )
                }
            }
            Triple(salariesToSave.size, result.arrears.size, result.extras.size)
        }.onSuccess { (salCount, arrCount, extCount) ->
            val total = salCount + arrCount + extCount
            if (total == 0) {
                showMessage("No Salary, DA Arrear, or Extra Income rows found in selected file.")
            } else {
                val parts = buildList {
                    if (salCount > 0) add("$salCount salary month${if (salCount > 1) "s" else ""}")
                    if (arrCount > 0) add("$arrCount DA arrear${if (arrCount > 1) "s" else ""}")
                    if (extCount > 0) add("$extCount misc/extra")
                }.joinToString(", ")
                showMessage("Imported $parts for $memberName.")
            }
        }.onFailure {
            showMessage("Salary CSV import failed: ${it.message}")
        }
    }

    fun exportSalaryBundlePdfToUri(uri: Uri, memberName: String?) = viewModelScope.launch {
        runCatching {
            val member = memberName?.let { n -> salaryMembers.value.find { it.name == n } }
            val label = memberName ?: "All Family Combined"
            val sList = if (memberName == null) salaryEntries.value else salaryEntries.value.filter { it.memberName == memberName }
            val aList = if (memberName == null) daArrears.value else daArrears.value.filter { it.memberName == memberName }
            val eList = if (memberName == null) extraIncomes.value else extraIncomes.value.filter { it.memberName == memberName }
            com.example.data.export.ExportImportManager.exportSalaryBundleToPdf(
                context = getApplication(),
                uri = uri,
                member = member,
                memberLabel = label,
                salaries = sList,
                arrears = aList,
                extras = eList
            )
        }.onSuccess { count ->
            showMessage("Exported $count Salary, DA & Misc records to PDF.")
        }.onFailure {
            showMessage("Salary PDF export failed: ${it.message}")
        }
    }

    // --- Recurring Bills, EMIs & SIPs ---
    fun saveRecurringItem(item: RecurringItemEntity) = viewModelScope.launch {
        db.recurringItemDao().upsert(item)
        showMessage("${item.title} reminder saved.")
    }

    fun toggleRecurringItemActive(item: RecurringItemEntity) = viewModelScope.launch {
        db.recurringItemDao().upsert(item.copy(isActive = !item.isActive))
    }

    fun deleteRecurringItem(id: Long) = viewModelScope.launch {
        db.recurringItemDao().deleteById(id)
        showMessage("Reminder removed.")
    }

    fun logRecurringItemNow(item: RecurringItemEntity) = viewModelScope.launch {
        val txType = if (item.type == "INCOME") "INCOME" else "EXPENSE"
        val tx = TransactionEntity(
            type = txType,
            amount = item.amount,
            category = item.category,
            merchantOrNote = "${item.title} (${item.type})",
            dateMillis = System.currentTimeMillis(),
            accountId = item.accountId,
            profileTag = item.profileTag,
            familyMember = preferences.value.activeFamilyMember.takeIf { it != "All" } ?: "Self"
        )
        db.transactionDao().upsert(tx)
        if (item.accountId > 0L) {
            val delta = if (txType == "INCOME") item.amount else -item.amount
            db.bankAccountDao().adjustBalance(item.accountId, delta)
        }
        db.recurringItemDao().upsert(item.copy(lastLoggedMonthKey = FinanceCalculators.currentMonthKey()))
        showMessage("Logged ${item.title} (${FinanceCalculators.formatInr(item.amount)}) & updated balance.")
    }

    // --- Insurance Policies & Lending ---
    fun saveInsurancePolicy(policy: InsurancePolicyEntity) = viewModelScope.launch {
        db.insuranceDao().upsert(policy)
        showMessage("${policy.insurerName} policy saved to Insurance Vault.")
    }

    fun deleteInsurancePolicy(id: Long) = viewModelScope.launch {
        db.insuranceDao().deleteById(id)
        showMessage("Policy removed.")
    }

    fun saveLendingEntry(entry: LendingEntryEntity) = viewModelScope.launch {
        db.lendingDao().upsert(entry)
        showMessage("Lending record updated.")
    }

    fun deleteLendingEntry(id: Long) = viewModelScope.launch {
        db.lendingDao().deleteById(id)
    }

    // --- Credit Card Bill Payment ---
    fun payCreditCardBill(
        card: BankAccountEntity,
        fromBank: BankAccountEntity,
        amount: Double
    ) = viewModelScope.launch {
        if (amount <= 0.0) return@launch
        val newCardBal = (card.balance - amount).coerceAtLeast(0.0)
        db.bankAccountDao().upsert(card.copy(balance = newCardBal))
        db.bankAccountDao().adjustBalance(fromBank.id, -amount)
        db.transactionDao().upsert(
            TransactionEntity(
                type = "TRANSFER",
                amount = amount,
                category = "Bills & Utilities",
                merchantOrNote = "Credit Card Bill Paid • ${card.accountLabel}",
                dateMillis = System.currentTimeMillis(),
                accountId = fromBank.id,
                toAccountId = card.id,
                profileTag = card.profileTag,
                familyMember = card.familyMember
            )
        )
        showMessage("Paid ${FinanceCalculators.formatInr(amount)} towards ${card.accountLabel} from ${fromBank.accountLabel}.")
    }

    // --- Net Worth History Snapshots ---
    fun saveNetWorthSnapshot(
        monthKey: String,
        totalAssets: Double,
        totalLiabilities: Double,
        banksTotal: Double,
        investmentsTotal: Double,
        cryptoTotal: Double,
        profileTag: String = preferences.value.activeProfile.let { if (it == "All") "Personal" else it },
        silent: Boolean = false
    ) = viewModelScope.launch {
        if (monthKey.isBlank()) return@launch
        val existing = db.netWorthSnapshotDao().getByMonthAndProfile(monthKey, profileTag)
        val nw = totalAssets - totalLiabilities
        db.netWorthSnapshotDao().upsert(
            NetWorthSnapshotEntity(
                id = existing?.id ?: 0L,
                monthKey = monthKey,
                recordedAtMillis = System.currentTimeMillis(),
                totalAssets = totalAssets,
                totalLiabilities = totalLiabilities,
                netWorth = nw,
                banksTotal = banksTotal,
                investmentsTotal = investmentsTotal,
                cryptoTotal = cryptoTotal,
                profileTag = profileTag
            )
        )
        if (!silent) {
            showMessage("Net Worth snapshot saved for $monthKey.")
        }
    }

    fun deleteNetWorthSnapshot(id: Long) = viewModelScope.launch {
        db.netWorthSnapshotDao().deleteById(id)
        showMessage("Snapshot removed.")
    }

    // --- Family Emergency Wealth Dossier PDF Export ---
    fun exportWealthDossierPdf(uri: Uri, maskSensitive: Boolean = false) = viewModelScope.launch {
        runCatching {
            com.example.data.export.WealthDossierPdfExporter.exportToUri(
                context = getApplication(),
                uri = uri,
                profileLabel = preferences.value.activeProfile,
                bankAccounts = bankAccounts.value,
                investments = investments.value,
                cryptoHoldings = cryptoHoldings.value,
                insurancePolicies = insurancePolicies.value,
                loans = loans.value,
                lendingEntries = lendingEntries.value,
                goals = financialGoals.value,
                maskSensitive = maskSensitive
            )
        }.onSuccess { pages ->
            showMessage("Family Emergency Wealth Dossier exported ($pages page${if (pages == 1) "" else "s"} PDF).")
        }.onFailure { err ->
            showMessage("Dossier PDF export failed: ${err.message}")
        }
    }

    // --- AES-256 Encrypted Backup & Restore ---
    fun refreshLocalSnapshots() {
        _localSnapshots.value = VaultCryptoManager.listLocalSnapshots(getApplication())
    }

    fun createLocalEncryptedSnapshot(password: String) = viewModelScope.launch {
        runCatching {
            VaultCryptoManager.saveLocalEncryptedSnapshot(getApplication(), db, password)
        }.onSuccess { info ->
            prefsRepo.recordBackupMetadata(info.sizeBytes, "Local Encrypted Snapshot")
            refreshLocalSnapshots()
            showMessage("AES-256 encrypted snapshot saved (${info.sizeBytes / 1024} KB).")
        }.onFailure {
            showMessage("Encryption failed: ${it.message}")
        }
    }

    fun exportEncryptedBackupToUri(uri: Uri, password: String) = viewModelScope.launch {
        runCatching {
            VaultCryptoManager.exportEncryptedToUri(getApplication(), db, uri, password)
        }.onSuccess { bytes ->
            prefsRepo.recordBackupMetadata(bytes, "Google Drive / External Vault")
            showMessage("AES-256 encrypted backup exported (${bytes / 1024} KB).")
        }.onFailure {
            showMessage("Backup export failed: ${it.message}")
        }
    }

    fun restoreEncryptedFromUri(uri: Uri, password: String) = viewModelScope.launch {
        runCatching {
            VaultCryptoManager.restoreFromUri(getApplication(), db, uri, password)
        }.onSuccess { count ->
            showMessage("Decrypted & restored $count records successfully.")
        }.onFailure {
            showMessage("Restore failed — verify backup password/PIN.")
        }
    }

    fun restoreFromLocalSnapshot(filePath: String, password: String) = viewModelScope.launch {
        runCatching {
            val bytes = withContext(Dispatchers.IO) { File(filePath).readBytes() }
            VaultCryptoManager.restoreFromEncryptedBytes(getApplication(), db, bytes, password)
        }.onSuccess { count ->
            showMessage("Snapshot decrypted & restored ($count records).")
        }.onFailure {
            showMessage("Decryption failed — wrong backup password/PIN.")
        }
    }

    fun deleteLocalSnapshot(filePath: String) {
        File(filePath).delete()
        refreshLocalSnapshots()
        showMessage("Snapshot deleted.")
    }
}
