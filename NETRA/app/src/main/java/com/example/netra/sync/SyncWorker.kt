package com.example.netra.sync

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.netra.data.local.NetraDatabase
import com.example.netra.data.remote.RetrofitInstance
import com.example.netra.data.repository.NetraRepository

/**
 * Background worker that pushes all unsynced Room rows to the server.
 *
 * Scheduled by [SyncManager] as both a periodic (15 min) and one-shot
 * work request. Returns [Result.retry] on transient failures so
 * WorkManager can back-off and retry automatically.
 */
class SyncWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    companion object {
        const val TAG = "SyncWorker"
    }

    override suspend fun doWork(): Result {
        Log.d(TAG, "SyncWorker started")

        val db = NetraDatabase.getInstance(applicationContext)
        val repository = NetraRepository(
            chatDao = db.chatMessageDao(),
            bulletinDao = db.bulletinPostDao(),
            peerLocationDao = db.peerLocationDao(),
            api = RetrofitInstance.api
        )

        return try {
            val count = repository.pushUnsynced()
            Log.d(TAG, "SyncWorker finished — synced $count rows")
            Result.success()
        } catch (e: Exception) {
            Log.e(TAG, "SyncWorker failed, will retry", e)
            Result.retry()
        }
    }
}
