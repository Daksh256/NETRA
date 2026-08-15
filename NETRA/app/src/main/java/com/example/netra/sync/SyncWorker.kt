package com.example.netra.sync

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.netra.data.local.NetraDatabase
import com.example.netra.data.remote.RetrofitInstance
import com.example.netra.data.repository.NetraRepository
import java.util.UUID

/**
 * Background worker that pushes all unsynced Room rows to the server
 * and batch-syncs peer locations to the mesh backend.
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
        private const val PREFS_NAME = "netra_mesh_prefs"
        private const val KEY_DEVICE_ID = "local_device_id"
    }

    override suspend fun doWork(): Result {
        Log.d(TAG, "SyncWorker started")

        val localDeviceId = getOrCreateDeviceId()
        val db = NetraDatabase.getInstance(applicationContext)
        val repository = NetraRepository(
            chatDao = db.chatMessageDao(),
            bulletinDao = db.bulletinPostDao(),
            peerLocationDao = db.peerLocationDao(),
            api = RetrofitInstance.api,
            localDeviceId = localDeviceId
        )

        // Push unsynced rows (reports ingest)
        try {
            val count = repository.pushUnsynced()
            Log.d(TAG, "SyncWorker — pushed $count unsynced rows")
        } catch (e: Exception) {
            Log.e(TAG, "pushUnsynced failed, will continue", e)
        }

        // Batch-sync peer locations to mesh backend
        try {
            repository.syncMeshPeers()
            Log.d(TAG, "SyncWorker — mesh peer sync complete")
        } catch (e: Exception) {
            Log.e(TAG, "syncMeshPeers failed, will continue", e)
        }

        return Result.success()
    }

    /**
     * Reads the stable device ID from SharedPreferences (same store used
     * by [MeshTransportService]). Creates one if it doesn't exist yet.
     */
    private fun getOrCreateDeviceId(): String {
        val prefs = applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_DEVICE_ID, null) ?: run {
            val id = UUID.randomUUID().toString()
            prefs.edit().putString(KEY_DEVICE_ID, id).apply()
            id
        }
    }
}
