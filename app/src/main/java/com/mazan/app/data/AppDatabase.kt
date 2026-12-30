package com.mazan.app.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [JobEntity::class, ShiftEntity::class, PaymentEntity::class, PaymentMarkEntity::class, PayslipEntity::class, AdvanceEntity::class, DayOffEntity::class],
    version = 7,
    exportSchema = true,
)
@androidx.room.TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun jobs(): JobDao
    abstract fun shifts(): ShiftDao
    abstract fun payments(): PaymentDao
    abstract fun payslips(): PayslipDao
    abstract fun advances(): AdvanceDao
    abstract fun dayOffs(): DayOffDao

    companion object {
        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "mazan.db").addMigrations(*MIGRATIONS).build()

        /** v2: salary advances, job scope, advances on payslips. Keeps all existing data. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `jobs` ADD COLUMN `jobScopePct` REAL NOT NULL DEFAULT 100.0")
                db.execSQL("ALTER TABLE `payslips` ADD COLUMN `advances` REAL")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `advances` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `jobId` INTEGER NOT NULL, " +
                        "`epochDay` INTEGER NOT NULL, `amount` REAL NOT NULL, `note` TEXT NOT NULL, " +
                        "FOREIGN KEY(`jobId`) REFERENCES `jobs`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_advances_jobId` ON `advances` (`jobId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_advances_epochDay` ON `advances` (`epochDay`)")
            }
        }

        /** v3: fixed monthly advance per job; payment method and cheque series on payments. */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `jobs` ADD COLUMN `fixedAdvance` REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE `payments` ADD COLUMN `method` TEXT NOT NULL DEFAULT 'OTHER'")
                db.execSQL("ALTER TABLE `payments` ADD COLUMN `chequeFirstNumber` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `payments` ADD COLUMN `chequeCount` INTEGER")
                db.execSQL("ALTER TABLE `payments` ADD COLUMN `chequeFromEpochDay` INTEGER")
            }
        }

        /** v4: monthly travel/bonus and meals on jobs; full payslip breakdown (net salary, meals, balances…). */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                for (c in listOf("travelMonthly", "monthlyBonus", "mealPerShift", "mealMonthly"))
                    db.execSQL("ALTER TABLE `jobs` ADD COLUMN `$c` REAL NOT NULL DEFAULT 0.0")
                for (c in PAYSLIP_V4_COLUMNS) db.execSQL("ALTER TABLE `payslips` ADD COLUMN `$c` REAL")
            }
        }

        /** v5: the full parsed payslip, so settings can be updated later without scanning again. */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `payslips` ADD COLUMN `raw` TEXT")
            }
        }

        /** v6: "not paid" marks, so a payment that counts as paid by itself (standing order, card, cheque) can be unticked. */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `payment_marks` ADD COLUMN `unpaid` INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** v7: fixed weekly days off per job, and days marked "didn't work". */
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `jobs` ADD COLUMN `daysOff` TEXT")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `day_offs` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `jobId` INTEGER NOT NULL, " +
                        "`epochDay` INTEGER NOT NULL, `note` TEXT NOT NULL, " +
                        "FOREIGN KEY(`jobId`) REFERENCES `jobs`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_day_offs_jobId_epochDay` ON `day_offs` (`jobId`, `epochDay`)")
            }
        }

        val PAYSLIP_V4_COLUMNS = listOf(
            "netSalary", "meals", "otherDeductions", "bonus", "employerPension", "severance",
            "pensionableSalary", "vacationBalance", "sickBalance",
        )

        val MIGRATIONS = arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7)
    }
}
