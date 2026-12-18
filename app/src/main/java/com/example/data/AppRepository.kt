package com.example.data

import kotlinx.coroutines.flow.Flow

class AppRepository(
    private val busDao: BusDao,
    private val userDao: UserDao,
    private val dieselEntryDao: DieselEntryDao,
    private val auditLogDao: AuditLogDao
) {
    // Bus operations
    val allBuses: Flow<List<Bus>> = busDao.getAllBuses()
    val activeBuses: Flow<List<Bus>> = busDao.getActiveBuses()

    suspend fun insertBus(bus: Bus) = busDao.insertBus(bus)
    suspend fun updateBus(bus: Bus) = busDao.updateBus(bus)
    suspend fun deleteBus(bus: Bus) = busDao.deleteBus(bus)

    // User operations
    val allUsers: Flow<List<User>> = userDao.getAllUsers()
    suspend fun getUserByEmail(email: String): User? = userDao.getUserByEmail(email)
    suspend fun insertUser(user: User) = userDao.insertUser(user)
    suspend fun updateUser(user: User) = userDao.updateUser(user)
    suspend fun deleteUser(user: User) = userDao.deleteUser(user)
    fun getUsersBySchool(schoolId: String): Flow<List<User>> = userDao.getUsersBySchool(schoolId)
    fun getOperatorsBySchool(schoolId: String): Flow<List<User>> = userDao.getOperatorsBySchool(schoolId)
    suspend fun getActiveOperatorsBySchoolOnce(schoolId: String): List<User> = userDao.getActiveOperatorsBySchoolOnce(schoolId)

    // Diesel Entry operations
    val allEntries: Flow<List<DieselEntry>> = dieselEntryDao.getAllEntries()
    fun getEntriesForBus(busNumber: String): Flow<List<DieselEntry>> = dieselEntryDao.getEntriesForBus(busNumber)
    suspend fun getEntryById(id: Long): DieselEntry? = dieselEntryDao.getEntryById(id)
    suspend fun getPreviousEntryForBus(busNumber: String, odometer: Double): DieselEntry? =
        dieselEntryDao.getPreviousEntryForBus(busNumber, odometer)

    suspend fun insertEntry(entry: DieselEntry): Long = dieselEntryDao.insertEntry(entry)
    suspend fun updateEntry(entry: DieselEntry) = dieselEntryDao.updateEntry(entry)
    suspend fun existsBillNumber(billNumber: String): Boolean = dieselEntryDao.existsBillNumber(billNumber)
    suspend fun existsDuplicateEntry(busNumber: String, date: String, odometer: Double): Boolean =
        dieselEntryDao.existsDuplicateEntry(busNumber, date, odometer)
    suspend fun getCountForBusOnDate(busNumber: String, date: String): Int =
        dieselEntryDao.getCountForBusOnDate(busNumber, date)

    // Audit Log operations
    val allAuditLogs: Flow<List<AuditLog>> = auditLogDao.getAllAuditLogs()
    fun getAuditLogsForEntry(entryId: Long): Flow<List<AuditLog>> = auditLogDao.getAuditLogsForEntry(entryId)
    suspend fun insertAuditLog(log: AuditLog) = auditLogDao.insertAuditLog(log)
}
