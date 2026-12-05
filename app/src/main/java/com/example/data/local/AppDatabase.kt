package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        BankAccountEntity::class,
        TransactionEntity::class,
        BudgetEntity::class,
        InvestmentEntity::class,
        CryptoHoldingEntity::class,
        SalaryMemberEntity::class,
        SalaryEntryEntity::class,
        DaArrearEntity::class,
        ExtraIncomeEntity::class,
        InsurancePolicyEntity::class,
        LendingEntryEntity::class,
        RecurringItemEntity::class,
        LoanEntity::class,
        FinancialGoalEntity::class,
        NetWorthSnapshotEntity::class
    ],
    version = 7,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun bankAccountDao(): BankAccountDao
    abstract fun transactionDao(): TransactionDao
    abstract fun budgetDao(): BudgetDao
    abstract fun investmentDao(): InvestmentDao
    abstract fun cryptoDao(): CryptoDao
    abstract fun salaryMemberDao(): SalaryMemberDao
    abstract fun salaryDao(): SalaryDao
    abstract fun daArrearDao(): DaArrearDao
    abstract fun extraIncomeDao(): ExtraIncomeDao
    abstract fun insuranceDao(): InsuranceDao
    abstract fun lendingDao(): LendingDao
    abstract fun recurringItemDao(): RecurringItemDao
    abstract fun loanDao(): LoanDao
    abstract fun financialGoalDao(): FinancialGoalDao
    abstract fun netWorthSnapshotDao(): NetWorthSnapshotDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS salary_members (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        name TEXT NOT NULL,
                        relation TEXT NOT NULL DEFAULT 'Self',
                        designation TEXT NOT NULL DEFAULT '',
                        joiningDateMillis INTEGER NOT NULL DEFAULT 0,
                        targetEndDateMillis INTEGER NOT NULL DEFAULT 0,
                        isDefaultSelf INTEGER NOT NULL DEFAULT 0
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS extra_incomes (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        memberName TEXT NOT NULL DEFAULT 'Self',
                        creditDateMillis INTEGER NOT NULL DEFAULT 0,
                        amount REAL NOT NULL DEFAULT 0.0,
                        category TEXT NOT NULL DEFAULT 'Honorarium',
                        description TEXT NOT NULL DEFAULT '',
                        paymentModeOrBank TEXT NOT NULL DEFAULT '',
                        isTaxable INTEGER NOT NULL DEFAULT 1,
                        notes TEXT NOT NULL DEFAULT ''
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS recurring_items (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        title TEXT NOT NULL,
                        type TEXT NOT NULL DEFAULT 'EXPENSE',
                        amount REAL NOT NULL DEFAULT 0.0,
                        category TEXT NOT NULL DEFAULT 'Bills & Utilities',
                        dayOfMonth INTEGER NOT NULL DEFAULT 5,
                        accountId INTEGER NOT NULL DEFAULT 0,
                        isActive INTEGER NOT NULL DEFAULT 1,
                        lastLoggedMonthKey TEXT NOT NULL DEFAULT '',
                        profileTag TEXT NOT NULL DEFAULT 'Personal',
                        notes TEXT NOT NULL DEFAULT ''
                    )
                    """.trimIndent()
                )
                // Upgrade salary_entries columns safely
                db.execSQL("ALTER TABLE salary_entries ADD COLUMN memberName TEXT NOT NULL DEFAULT 'Self'")
                db.execSQL("ALTER TABLE salary_entries ADD COLUMN creditDateMillis INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE salary_entries ADD COLUMN hraAmountOverride REAL NOT NULL DEFAULT -1.0")
                db.execSQL("ALTER TABLE salary_entries ADD COLUMN tdsAmount REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE salary_entries ADD COLUMN profTaxAmount REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE salary_entries ADD COLUMN gisInsAmount REAL NOT NULL DEFAULT 0.0")

                // Upgrade da_arrears columns safely
                db.execSQL("ALTER TABLE da_arrears ADD COLUMN memberName TEXT NOT NULL DEFAULT 'Self'")
                db.execSQL("ALTER TABLE da_arrears ADD COLUMN periodLabel TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE da_arrears ADD COLUMN grossArrearOverride REAL NOT NULL DEFAULT -1.0")
                db.execSQL("ALTER TABLE da_arrears ADD COLUMN employeeNpsOverride REAL NOT NULL DEFAULT -1.0")
                db.execSQL("ALTER TABLE da_arrears ADD COLUMN employerNpsOverride REAL NOT NULL DEFAULT -1.0")
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE bank_accounts ADD COLUMN accountNumber TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE bank_accounts ADD COLUMN ifscCode TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE bank_accounts ADD COLUMN walletMobileNumber TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE bank_accounts ADD COLUMN upiId TEXT NOT NULL DEFAULT ''")
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE crypto_holdings ADD COLUMN network TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE crypto_holdings ADD COLUMN destinationTag TEXT NOT NULL DEFAULT ''")
            }
        }

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE crypto_holdings ADD COLUMN notes TEXT NOT NULL DEFAULT ''")
            }
        }

        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS loans (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        loanType TEXT NOT NULL DEFAULT 'HOME',
                        lenderName TEXT NOT NULL,
                        loanTitle TEXT NOT NULL DEFAULT '',
                        accountNumber TEXT NOT NULL DEFAULT '',
                        originalPrincipal REAL NOT NULL DEFAULT 0.0,
                        outstandingPrincipal REAL NOT NULL DEFAULT 0.0,
                        interestRate REAL NOT NULL DEFAULT 8.5,
                        emiAmount REAL NOT NULL DEFAULT 0.0,
                        tenureMonths INTEGER NOT NULL DEFAULT 120,
                        paidInstallments INTEGER NOT NULL DEFAULT 0,
                        startDateMillis INTEGER NOT NULL DEFAULT 0,
                        emiDueDay INTEGER NOT NULL DEFAULT 5,
                        profileTag TEXT NOT NULL DEFAULT 'Personal',
                        familyMember TEXT NOT NULL DEFAULT 'Self',
                        notes TEXT NOT NULL DEFAULT ''
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS financial_goals (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        title TEXT NOT NULL,
                        category TEXT NOT NULL DEFAULT 'EMERGENCY',
                        targetAmount REAL NOT NULL DEFAULT 0.0,
                        savedAmount REAL NOT NULL DEFAULT 0.0,
                        monthlyContribution REAL NOT NULL DEFAULT 0.0,
                        targetDateMillis INTEGER NOT NULL DEFAULT 0,
                        linkedAssetBucket TEXT NOT NULL DEFAULT 'MANUAL',
                        priority TEXT NOT NULL DEFAULT 'HIGH',
                        profileTag TEXT NOT NULL DEFAULT 'Personal',
                        familyMember TEXT NOT NULL DEFAULT 'Self',
                        notes TEXT NOT NULL DEFAULT ''
                    )
                    """.trimIndent()
                )
            }
        }

        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS net_worth_snapshots (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        monthKey TEXT NOT NULL,
                        recordedAtMillis INTEGER NOT NULL DEFAULT 0,
                        totalAssets REAL NOT NULL DEFAULT 0.0,
                        totalLiabilities REAL NOT NULL DEFAULT 0.0,
                        netWorth REAL NOT NULL DEFAULT 0.0,
                        banksTotal REAL NOT NULL DEFAULT 0.0,
                        investmentsTotal REAL NOT NULL DEFAULT 0.0,
                        cryptoTotal REAL NOT NULL DEFAULT 0.0,
                        profileTag TEXT NOT NULL DEFAULT 'Personal'
                    )
                    """.trimIndent()
                )
            }
        }

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "dhanvault.db"
                ).addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7)
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
