package com.mazan.app.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface JobDao {
    @Query("SELECT * FROM jobs ORDER BY archived, createdAt")
    fun observeAll(): Flow<List<JobEntity>>

    @Query("SELECT * FROM jobs ORDER BY archived, createdAt")
    suspend fun all(): List<JobEntity>

    @Query("SELECT * FROM jobs WHERE id = :id")
    suspend fun get(id: Long): JobEntity?

    @Upsert suspend fun upsert(job: JobEntity): Long
    @Delete suspend fun delete(job: JobEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertAll(list: List<JobEntity>)
    @Query("DELETE FROM jobs") suspend fun clear()
}

@Dao
interface ShiftDao {
    @Query("SELECT * FROM shifts WHERE startMillis >= :from AND startMillis < :to ORDER BY startMillis")
    fun observeRange(from: Long, to: Long): Flow<List<ShiftEntity>>

    @Query("SELECT * FROM shifts WHERE startMillis >= :from AND startMillis < :to ORDER BY startMillis")
    suspend fun range(from: Long, to: Long): List<ShiftEntity>

    @Query("SELECT * FROM shifts WHERE endMillis IS NULL ORDER BY startMillis")
    fun observeRunning(): Flow<List<ShiftEntity>>

    @Query("SELECT * FROM shifts WHERE endMillis IS NULL ORDER BY startMillis")
    suspend fun running(): List<ShiftEntity>

    @Query("SELECT * FROM shifts WHERE id = :id")
    suspend fun get(id: Long): ShiftEntity?

    @Query("SELECT * FROM shifts WHERE jobId = :jobId ORDER BY startMillis DESC LIMIT 1")
    suspend fun lastForJob(jobId: Long): ShiftEntity?

    @Query("SELECT * FROM shifts ORDER BY startMillis") suspend fun all(): List<ShiftEntity>

    /** Each job's earliest shift start (where missing days start being looked for). */
    @Query("SELECT jobId, MIN(startMillis) AS firstStart FROM shifts GROUP BY jobId")
    fun observeFirstStarts(): Flow<List<JobFirstStart>>

    @Query("SELECT * FROM shifts WHERE jobId = :jobId AND kind = 'WORK' AND endMillis IS NOT NULL ORDER BY startMillis DESC LIMIT 1")
    suspend fun lastWorkForJob(jobId: Long): ShiftEntity?

    @Upsert suspend fun upsert(shift: ShiftEntity): Long
    @Insert suspend fun insertAll(list: List<ShiftEntity>)
    @Delete suspend fun delete(shift: ShiftEntity)
    @Query("DELETE FROM shifts") suspend fun clear()
}

@Dao
interface PaymentDao {
    @Query("SELECT * FROM payments ORDER BY archived, title")
    fun observeAll(): Flow<List<PaymentEntity>>

    @Query("SELECT * FROM payments WHERE archived = 0")
    suspend fun active(): List<PaymentEntity>

    @Query("SELECT * FROM payments ORDER BY id") suspend fun all(): List<PaymentEntity>

    @Query("SELECT * FROM payments WHERE id = :id")
    suspend fun get(id: Long): PaymentEntity?

    @Upsert suspend fun upsert(p: PaymentEntity): Long
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertAll(list: List<PaymentEntity>)
    @Delete suspend fun delete(p: PaymentEntity)
    @Query("DELETE FROM payments") suspend fun clear()

    @Query("SELECT * FROM payment_marks")
    fun observeMarks(): Flow<List<PaymentMarkEntity>>

    @Query("SELECT * FROM payment_marks") suspend fun marks(): List<PaymentMarkEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun mark(m: PaymentMarkEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertMarks(list: List<PaymentMarkEntity>)

    @Query("DELETE FROM payment_marks WHERE paymentId = :paymentId AND dueEpochDay = :due")
    suspend fun unmark(paymentId: Long, due: Long)
}

@Dao
interface PayslipDao {
    @Query("SELECT * FROM payslips ORDER BY year DESC, month DESC")
    fun observeAll(): Flow<List<PayslipEntity>>

    @Query("SELECT * FROM payslips ORDER BY id") suspend fun all(): List<PayslipEntity>

    @Query("SELECT * FROM payslips WHERE id = :id")
    suspend fun get(id: Long): PayslipEntity?

    @Upsert suspend fun upsert(p: PayslipEntity): Long
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertAll(list: List<PayslipEntity>)
    @Delete suspend fun delete(p: PayslipEntity)
    @Query("DELETE FROM payslips") suspend fun clear()
}

data class JobFirstStart(val jobId: Long, val firstStart: Long)

@Dao
interface DayOffDao {
    @Query("SELECT * FROM day_offs ORDER BY epochDay")
    fun observeAll(): Flow<List<DayOffEntity>>

    @Query("SELECT * FROM day_offs ORDER BY id") suspend fun all(): List<DayOffEntity>

    @Query("DELETE FROM day_offs WHERE jobId = :jobId AND epochDay = :day")
    suspend fun remove(jobId: Long, day: Long)

    @Insert suspend fun insert(d: DayOffEntity): Long
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertAll(list: List<DayOffEntity>)
    @Query("DELETE FROM day_offs") suspend fun clear()
}

@Dao
interface AdvanceDao {
    @Query("SELECT * FROM advances ORDER BY epochDay")
    fun observeAll(): Flow<List<AdvanceEntity>>

    @Query("SELECT * FROM advances ORDER BY id") suspend fun all(): List<AdvanceEntity>

    @Query("SELECT * FROM advances WHERE epochDay >= :from AND epochDay <= :to ORDER BY epochDay")
    suspend fun range(from: Long, to: Long): List<AdvanceEntity>

    @Upsert suspend fun upsert(a: AdvanceEntity): Long
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertAll(list: List<AdvanceEntity>)
    @Delete suspend fun delete(a: AdvanceEntity)
    @Query("DELETE FROM advances") suspend fun clear()
}
