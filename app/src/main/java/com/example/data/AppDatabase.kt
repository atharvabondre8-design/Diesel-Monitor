package com.example.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Locale

@Database(
    entities = [Bus::class, User::class, DieselEntry::class, AuditLog::class],
    version = 2,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun busDao(): BusDao
    abstract fun userDao(): UserDao
    abstract fun dieselEntryDao(): DieselEntryDao
    abstract fun auditLogDao(): AuditLogDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getDatabase(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "diesel_audit_database"
                )
                .fallbackToDestructiveMigration()
                .addCallback(DatabaseCallback(context))
                .build()
                INSTANCE = instance
                instance
            }
        }

        private class DatabaseCallback(
            private val context: Context
        ) : RoomDatabase.Callback() {
            override fun onCreate(db: SupportSQLiteDatabase) {
                super.onCreate(db)
                // Prepopulate database
                CoroutineScope(Dispatchers.IO).launch {
                    prepopulateDatabase()
                }
            }

            private suspend fun prepopulateDatabase() {
                val database = getDatabase(context)
                val busDao = database.busDao()
                val userDao = database.userDao()
                val entryDao = database.dieselEntryDao()

                // Insert default users
                userDao.insertUser(
                    User(
                        userName = "School Owner",
                        mobileNumber = "9988776655",
                        email = "owner@school.com",
                        role = "Admin",
                        passwordHash = "123",
                        isActive = true,
                        schoolId = "SCH-DEMO",
                        ownerId = "OWN-DEMO"
                    )
                )
                userDao.insertUser(
                    User(
                        userName = "School Operator",
                        mobileNumber = "8877665544",
                        email = "operator@school.com",
                        role = "Operator",
                        passwordHash = "123",
                        isActive = true,
                        schoolId = "SCH-DEMO"
                    )
                )

                // Insert buses
                val b1 = Bus(
                    busNumber = "Bus 01",
                    registrationNumber = "MH-12-AB-1234",
                    route = "Route A (North Side)",
                    driverName = "Ramesh Kumar",
                    driverMobile = "9876543210",
                    capacity = 40,
                    isActive = true
                )
                val b2 = Bus(
                    busNumber = "Bus 02",
                    registrationNumber = "MH-12-CD-5678",
                    route = "Route B (South Side)",
                    driverName = "Suresh Sharma",
                    driverMobile = "9876543211",
                    capacity = 50,
                    isActive = true
                )
                val b3 = Bus(
                    busNumber = "Bus 03",
                    registrationNumber = "MH-12-EF-9012",
                    route = "Route C (East Side)",
                    driverName = "Amit Patel",
                    driverMobile = "9876543212",
                    capacity = 40,
                    isActive = true
                )
                val b4 = Bus(
                    busNumber = "Bus 04",
                    registrationNumber = "MH-12-GH-3456",
                    route = "Route D (West Side)",
                    driverName = "Kiran Singh",
                    driverMobile = "9876543213",
                    capacity = 32,
                    isActive = true
                )

                busDao.insertBus(b1)
                busDao.insertBus(b2)
                busDao.insertBus(b3)
                busDao.insertBus(b4)

                // Prepopulate diesel entries
                val format = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)

                fun makeTime(dateStr: String): Long {
                    return try {
                        format.parse(dateStr)?.time ?: System.currentTimeMillis()
                    } catch (e: Exception) {
                        System.currentTimeMillis()
                    }
                }

                // Bus 01 entries
                entryDao.insertEntry(
                    DieselEntry(
                        entryDate = "2026-06-10",
                        entryTime = "08:15",
                        timestamp = makeTime("2026-06-10 08:15"),
                        busNumber = "Bus 01",
                        driverName = "Ramesh Kumar",
                        dieselFilled = 50.0,
                        amountPaid = 4625.0,
                        dieselRate = 92.5,
                        odometerReading = 34200.0,
                        petrolPumpName = "Hindustan Petroleum",
                        billNumber = "HP-1001",
                        remarks = "Initial June fill-up",
                        createdBy = "operator@school.com"
                    )
                )
                entryDao.insertEntry(
                    DieselEntry(
                        entryDate = "2026-06-20",
                        entryTime = "08:30",
                        timestamp = makeTime("2026-06-20 08:30"),
                        busNumber = "Bus 01",
                        driverName = "Ramesh Kumar",
                        dieselFilled = 60.0,
                        amountPaid = 5550.0,
                        dieselRate = 92.5,
                        odometerReading = 34550.0,
                        petrolPumpName = "Hindustan Petroleum",
                        billNumber = "HP-1052",
                        remarks = "Regular refill",
                        createdBy = "operator@school.com"
                    )
                )
                entryDao.insertEntry(
                    DieselEntry(
                        entryDate = "2026-07-01",
                        entryTime = "08:00",
                        timestamp = makeTime("2026-07-01 08:00"),
                        busNumber = "Bus 01",
                        driverName = "Ramesh Kumar",
                        dieselFilled = 55.0,
                        amountPaid = 5115.0,
                        dieselRate = 93.0,
                        odometerReading = 34920.0,
                        petrolPumpName = "Bharat Petroleum",
                        billNumber = "BP-509",
                        remarks = "First fill of July",
                        createdBy = "operator@school.com"
                    )
                )
                entryDao.insertEntry(
                    DieselEntry(
                        entryDate = "2026-07-12",
                        entryTime = "08:20",
                        timestamp = makeTime("2026-07-12 08:20"),
                        busNumber = "Bus 01",
                        driverName = "Ramesh Kumar",
                        dieselFilled = 58.0,
                        amountPaid = 5394.0,
                        dieselRate = 93.0,
                        odometerReading = 35280.0,
                        petrolPumpName = "Bharat Petroleum",
                        billNumber = "BP-612",
                        remarks = "High usage due to route detour",
                        createdBy = "operator@school.com"
                    )
                )

                // Bus 02 entries
                entryDao.insertEntry(
                    DieselEntry(
                        entryDate = "2026-06-12",
                        entryTime = "09:00",
                        timestamp = makeTime("2026-06-12 09:00"),
                        busNumber = "Bus 02",
                        driverName = "Suresh Sharma",
                        dieselFilled = 70.0,
                        amountPaid = 6475.0,
                        dieselRate = 92.5,
                        odometerReading = 45100.0,
                        petrolPumpName = "Indian Oil",
                        billNumber = "IOC-401",
                        remarks = "June start fill",
                        createdBy = "operator@school.com"
                    )
                )
                entryDao.insertEntry(
                    DieselEntry(
                        entryDate = "2026-06-25",
                        entryTime = "09:15",
                        timestamp = makeTime("2026-06-25 09:15"),
                        busNumber = "Bus 02",
                        driverName = "Suresh Sharma",
                        dieselFilled = 80.0,
                        amountPaid = 7400.0,
                        dieselRate = 92.5,
                        odometerReading = 45520.0,
                        petrolPumpName = "Indian Oil",
                        billNumber = "IOC-492",
                        remarks = "Refill after route completion",
                        createdBy = "operator@school.com"
                    )
                )
                entryDao.insertEntry(
                    DieselEntry(
                        entryDate = "2026-07-05",
                        entryTime = "08:45",
                        timestamp = makeTime("2026-07-05 08:45"),
                        busNumber = "Bus 02",
                        driverName = "Suresh Sharma",
                        dieselFilled = 75.0,
                        amountPaid = 6975.0,
                        dieselRate = 93.0,
                        odometerReading = 45950.0,
                        petrolPumpName = "Indian Oil",
                        billNumber = "IOC-599",
                        remarks = "July trip entry",
                        createdBy = "operator@school.com"
                    )
                )
                entryDao.insertEntry(
                    DieselEntry(
                        entryDate = "2026-07-14",
                        entryTime = "09:30",
                        timestamp = makeTime("2026-07-14 09:30"),
                        busNumber = "Bus 02",
                        driverName = "Suresh Sharma",
                        dieselFilled = 78.0,
                        amountPaid = 7269.60,
                        dieselRate = 93.2,
                        odometerReading = 46380.0,
                        petrolPumpName = "Indian Oil",
                        billNumber = "IOC-701",
                        remarks = "Regular school run",
                        createdBy = "operator@school.com"
                    )
                )
            }
        }
    }
}
