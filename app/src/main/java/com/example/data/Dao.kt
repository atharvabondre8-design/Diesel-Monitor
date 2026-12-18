package com.example.data

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface BusDao {
    @Query("SELECT * FROM buses ORDER BY busNumber ASC")
    fun getAllBuses(): Flow<List<Bus>>

    @Query("SELECT * FROM buses WHERE isActive = 1 ORDER BY busNumber ASC")
    fun getActiveBuses(): Flow<List<Bus>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBus(bus: Bus)

    @Update
    suspend fun updateBus(bus: Bus)

    @Delete
    suspend fun deleteBus(bus: Bus)
}

@Dao
interface UserDao {
    @Query("SELECT * FROM users ORDER BY userName ASC")
    fun getAllUsers(): Flow<List<User>>

    @Query("SELECT * FROM users WHERE email = :email LIMIT 1")
    suspend fun getUserByEmail(email: String): User?

    @Query("SELECT * FROM users WHERE schoolId = :schoolId ORDER BY userName ASC")
    fun getUsersBySchool(schoolId: String): Flow<List<User>>

    @Query("SELECT * FROM users WHERE schoolId = :schoolId AND role = 'Operator' ORDER BY userName ASC")
    fun getOperatorsBySchool(schoolId: String): Flow<List<User>>

    @Query("SELECT * FROM users WHERE schoolId = :schoolId AND role = 'Operator' AND isActive = 1")
    suspend fun getActiveOperatorsBySchoolOnce(schoolId: String): List<User>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertUser(user: User)

    @Update
    suspend fun updateUser(user: User)

    @Delete
    suspend fun deleteUser(user: User)
}

@Dao
interface DieselEntryDao {
    @Query("SELECT * FROM diesel_entries WHERE isSoftDeleted = 0 ORDER BY timestamp DESC")
    fun getAllEntries(): Flow<List<DieselEntry>>

    @Query("SELECT * FROM diesel_entries WHERE isSoftDeleted = 0 AND busNumber = :busNumber ORDER BY odometerReading DESC")
    fun getEntriesForBus(busNumber: String): Flow<List<DieselEntry>>

    @Query("SELECT * FROM diesel_entries WHERE isSoftDeleted = 0 AND busNumber = :busNumber AND odometerReading < :odometer ORDER BY odometerReading DESC LIMIT 1")
    suspend fun getPreviousEntryForBus(busNumber: String, odometer: Double): DieselEntry?

    @Query("SELECT * FROM diesel_entries WHERE id = :id LIMIT 1")
    suspend fun getEntryById(id: Long): DieselEntry?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEntry(entry: DieselEntry): Long

    @Update
    suspend fun updateEntry(entry: DieselEntry)

    @Query("SELECT EXISTS(SELECT 1 FROM diesel_entries WHERE isSoftDeleted = 0 AND billNumber = :billNumber LIMIT 1)")
    suspend fun existsBillNumber(billNumber: String): Boolean

    @Query("SELECT EXISTS(SELECT 1 FROM diesel_entries WHERE isSoftDeleted = 0 AND busNumber = :busNumber AND entryDate = :date AND odometerReading = :odometer LIMIT 1)")
    suspend fun existsDuplicateEntry(busNumber: String, date: String, odometer: Double): Boolean

    @Query("SELECT COUNT(*) FROM diesel_entries WHERE isSoftDeleted = 0 AND busNumber = :busNumber AND entryDate = :date")
    suspend fun getCountForBusOnDate(busNumber: String, date: String): Int
}

@Dao
interface AuditLogDao {
    @Query("SELECT * FROM audit_logs WHERE entryId = :entryId ORDER BY timestamp DESC")
    fun getAuditLogsForEntry(entryId: Long): Flow<List<AuditLog>>

    @Query("SELECT * FROM audit_logs ORDER BY timestamp DESC")
    fun getAllAuditLogs(): Flow<List<AuditLog>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAuditLog(log: AuditLog)
}
