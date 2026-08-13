package com.example.netra.sync

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

/**
 * Manages periodic and on-demand sync scheduling via WorkManager.
 *
 * Call [schedulePeriodic] once at app startup (idempotent via KEEP policy).
 * Call [enqueueOneTimeSync] whenever you want an immediate push attempt
 * (e.g. after inserting a new local row).
 */
object SyncManager {

    private const val TAG = "SyncManager"
    private const val PERIODIC_WORK_NAME = "netra_periodic_sync"

    /**
     * Enqueues a periodic sync every 15 minutes, constrained to
     * [NetworkType.CONNECTED]. Uses KEEP policy so calling this
     * multiple times is harmless.
     */
    fun schedulePeriodic(context: Context) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val periodicRequest = PeriodicWorkRequestBuilder<SyncWorker>(
            15, TimeUnit.MINUTES
        )
            .setConstraints(constraints)
            .addTag(PERIODIC_WORK_NAME)
            .build()

        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            PERIODIC_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            periodicRequest
        )

        Log.d(TAG, "Periodic sync scheduled (15 min, requires network)")
    }

    /**
     * Fires a one-time sync immediately (still requires network).
     */
    fun enqueueOneTimeSync(context: Context) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val oneTimeRequest = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(constraints)
            .build()

        WorkManager.getInstance(context).enqueue(oneTimeRequest)
        Log.d(TAG, "One-time sync enqueued")
    }
}
