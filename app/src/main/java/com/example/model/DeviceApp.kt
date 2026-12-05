package com.example.model

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "device_apps")
data class DeviceApp(
    @PrimaryKey val packageName: String,
    val appName: String,
    val normalizedName: String,
    val category: String = "General",
    val isSystemApp: Boolean = false,
    val isLaunchable: Boolean = true,
    val versionName: String = "1.0",
    val lastSyncedAt: Long = System.currentTimeMillis(),
    val launchCount: Int = 0
)
