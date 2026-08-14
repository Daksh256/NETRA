package com.example.netra

import android.app.Application
import android.util.Log
import com.example.netra.data.local.NetraDatabase
import com.example.netra.sync.SyncManager
import org.maplibre.android.MapLibre

/**
 * Application subclass that bootstraps the Room database and
 * schedules the periodic WorkManager sync on first launch.
 */
class NetraApplication : Application() {

    /** Lazily initialised database singleton, accessible app-wide. */
    val database: NetraDatabase by lazy {
        NetraDatabase.getInstance(this)
    }

    override fun onCreate() {
        super.onCreate()
        Log.d(TAG, "NetraApplication.onCreate -- initialising")

        // Initialise MapLibre (must happen before any MapView is created)
        MapLibre.getInstance(this)

        // Warm the database so Room runs its CREATE TABLE on first access
        database

        // Schedule the periodic background sync (idempotent via KEEP policy)
        SyncManager.schedulePeriodic(this)
    }

    companion object {
        private const val TAG = "NetraApplication"
    }
}
