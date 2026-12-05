package com.example.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.model.DeviceApp
import kotlinx.coroutines.flow.Flow

@Dao
interface DeviceAppDao {
    @Query("SELECT * FROM device_apps ORDER BY isLaunchable DESC, launchCount DESC, appName ASC")
    fun getAllAppsFlow(): Flow<List<DeviceApp>>

    @Query("SELECT * FROM device_apps ORDER BY isLaunchable DESC, launchCount DESC, appName ASC")
    suspend fun getAllApps(): List<DeviceApp>

    @Query("SELECT * FROM device_apps WHERE isLaunchable = 1 ORDER BY appName ASC")
    suspend fun getLaunchableApps(): List<DeviceApp>

    @Query("SELECT * FROM device_apps WHERE normalizedName LIKE '%' || :query || '%' OR LOWER(packageName) LIKE '%' || :query || '%' ORDER BY isLaunchable DESC, launchCount DESC, LENGTH(appName) ASC")
    suspend fun searchApps(query: String): List<DeviceApp>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(apps: List<DeviceApp>)

    @Query("UPDATE device_apps SET launchCount = launchCount + 1, lastSyncedAt = :timestamp WHERE packageName = :packageName")
    suspend fun incrementLaunchCount(packageName: String, timestamp: Long = System.currentTimeMillis())

    @Query("SELECT COUNT(*) FROM device_apps")
    suspend fun getCount(): Int
}
