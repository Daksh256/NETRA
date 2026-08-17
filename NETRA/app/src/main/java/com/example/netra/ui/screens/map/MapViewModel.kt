package com.example.netra.ui.screens.map

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.netra.data.local.NetraDatabase
import com.example.netra.data.local.entity.PeerLocation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import org.json.JSONObject
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.offline.OfflineManager
import org.maplibre.android.offline.OfflineRegion
import org.maplibre.android.offline.OfflineRegionError
import org.maplibre.android.offline.OfflineRegionStatus
import org.maplibre.android.offline.OfflineTilePyramidRegionDefinition

/**
 * UI model for a downloaded offline map region.
 */
data class OfflineRegionInfo(
    val id: Long,
    val name: String,
    val sizeBytes: Long,
    val isComplete: Boolean,
    val completedResources: Long,
    val requiredResources: Long,
    val region: OfflineRegion
)

/**
 * ViewModel for the Map screen.
 *
 * - Exposes live [peerLocations] from Room
 * - Manages offline tile regions (download, list, delete)
 */
class MapViewModel(application: Application) : AndroidViewModel(application) {

    private val db = NetraDatabase.getInstance(application)
    private val peerLocationDao = db.peerLocationDao()
    private val triageReportDao = db.triageReportDao()

    /** Local device ID — used to exclude self from peer markers on the map. */
    val localDeviceId: String
        get() = getApplication<Application>()
            .getSharedPreferences("netra_mesh_prefs", 0)
            .getString("local_device_id", null) ?: "unknown"

    val peerLocations: StateFlow<List<PeerLocation>> = peerLocationDao.getLatestPerPeer()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val triageReports: StateFlow<List<com.example.netra.data.local.entity.TriageReport>> =
        triageReportDao.getAll()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _offlineRegions = MutableStateFlow<List<OfflineRegionInfo>>(emptyList())
    val offlineRegions: StateFlow<List<OfflineRegionInfo>> = _offlineRegions.asStateFlow()

    private val _downloadProgress = MutableStateFlow<Float?>(null)
    val downloadProgress: StateFlow<Float?> = _downloadProgress.asStateFlow()

    private val _downloadError = MutableStateFlow<String?>(null)
    val downloadError: StateFlow<String?> = _downloadError.asStateFlow()

    private val offlineManager: OfflineManager =
        OfflineManager.getInstance(application)

    init {
        refreshOfflineRegions()
    }

    companion object {
        private const val TAG = "MapViewModel"
    }

    // -- Offline region management ------------------------------------------------

    fun refreshOfflineRegions() {
        offlineManager.listOfflineRegions(object : OfflineManager.ListOfflineRegionsCallback {
            override fun onList(offlineRegions: Array<OfflineRegion>?) {
                if (offlineRegions.isNullOrEmpty()) {
                    _offlineRegions.value = emptyList()
                    return
                }
                val infos = mutableListOf<OfflineRegionInfo>()
                var remaining = offlineRegions.size

                for (region in offlineRegions) {
                    val name = try {
                        val json = String(region.metadata, Charsets.UTF_8)
                        JSONObject(json).optString("name", "Unnamed")
                    } catch (e: Exception) {
                        "Unnamed"
                    }

                    region.getStatus(object : OfflineRegion.OfflineRegionStatusCallback {
                        override fun onStatus(status: OfflineRegionStatus?) {
                            infos.add(
                                OfflineRegionInfo(
                                    id = region.id,
                                    name = name,
                                    sizeBytes = status?.completedResourceSize ?: 0L,
                                    isComplete = status?.isComplete ?: false,
                                    completedResources = status?.completedResourceCount ?: 0L,
                                    requiredResources = status?.requiredResourceCount ?: 0L,
                                    region = region
                                )
                            )
                            remaining--
                            if (remaining == 0) {
                                _offlineRegions.value = infos.sortedBy { it.name }
                            }
                        }

                        override fun onError(error: String?) {
                            remaining--
                            if (remaining == 0) {
                                _offlineRegions.value = infos.sortedBy { it.name }
                            }
                        }
                    })
                }
            }

            override fun onError(error: String) {
                Log.e(TAG, "Failed to list offline regions: $error")
            }
        })
    }

    fun downloadOfflineRegion(
        name: String,
        bounds: LatLngBounds,
        minZoom: Double,
        maxZoom: Double,
        styleUrl: String
    ) {
        val definition = OfflineTilePyramidRegionDefinition(
            styleUrl,
            bounds,
            minZoom,
            maxZoom,
            getApplication<Application>().resources.displayMetrics.density
        )

        val metadata = JSONObject().put("name", name).toString().toByteArray(Charsets.UTF_8)

        _downloadProgress.value = 0f
        _downloadError.value = null

        offlineManager.createOfflineRegion(
            definition,
            metadata,
            object : OfflineManager.CreateOfflineRegionCallback {
                override fun onCreate(offlineRegion: OfflineRegion) {
                    offlineRegion.setObserver(object : OfflineRegion.OfflineRegionObserver {
                        override fun onStatusChanged(status: OfflineRegionStatus) {
                            if (status.isComplete) {
                                _downloadProgress.value = null
                                refreshOfflineRegions()
                                Log.d(TAG, "Download complete: $name")
                            } else if (status.requiredResourceCount > 0) {
                                val pct = status.completedResourceCount.toFloat() /
                                        status.requiredResourceCount.toFloat()
                                _downloadProgress.value = pct
                            }
                        }

                        override fun onError(error: OfflineRegionError) {
                            Log.e(TAG, "Download error: ${error.reason} - ${error.message}")
                            _downloadError.value = error.message
                            _downloadProgress.value = null
                        }

                        override fun mapboxTileCountLimitExceeded(limit: Long) {
                            Log.w(TAG, "Tile count limit exceeded: $limit")
                            _downloadError.value = "Tile limit exceeded ($limit tiles)"
                            _downloadProgress.value = null
                        }
                    })

                    offlineRegion.setDownloadState(OfflineRegion.STATE_ACTIVE)
                }

                override fun onError(error: String) {
                    Log.e(TAG, "Failed to create offline region: $error")
                    _downloadError.value = error
                    _downloadProgress.value = null
                }
            }
        )
    }

    fun deleteOfflineRegion(info: OfflineRegionInfo) {
        info.region.delete(object : OfflineRegion.OfflineRegionDeleteCallback {
            override fun onDelete() {
                Log.d(TAG, "Deleted offline region: ${info.name}")
                refreshOfflineRegions()
            }

            override fun onError(error: String) {
                Log.e(TAG, "Failed to delete region ${info.name}: $error")
            }
        })
    }

    fun clearDownloadError() {
        _downloadError.value = null
    }
}
