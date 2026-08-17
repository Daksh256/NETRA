package com.example.netra.ui.screens.triage

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.netra.data.local.NetraDatabase
import com.example.netra.data.local.entity.TriageReport
import com.example.netra.mesh.MeshTransportService
import com.example.netra.mesh.PacketType
import com.example.netra.mesh.TriageStatus
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * ViewModel for the Triage screen.
 * Handles report submission (GPS + mesh originate) and exposes the report list.
 */
class TriageViewModel(application: Application) : AndroidViewModel(application) {

    companion object {
        private const val TAG = "TriageViewModel"
    }

    private val db = NetraDatabase.getInstance(application)
    private val triageReportDao = db.triageReportDao()
    private val locationClient = LocationServices.getFusedLocationProviderClient(application)

    /** Device ID — reads from the same SharedPreferences as the mesh service. */
    val localDeviceId: String by lazy {
        val prefs = application.getSharedPreferences("netra_mesh_prefs", 0)
        prefs.getString("local_device_id", null) ?: "unknown"
    }

    val allReports: StateFlow<List<TriageReport>> = triageReportDao.getAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _submitState = MutableStateFlow<SubmitState>(SubmitState.Idle)
    val submitState: StateFlow<SubmitState> = _submitState.asStateFlow()

    /**
     * Submits a triage report: fetches current GPS, builds the payload JSON,
     * and sends via mesh (or falls back to direct DAO insert).
     */
    fun submitReport(status: TriageStatus, peopleCount: Int, notes: String) {
        if (_submitState.value == SubmitState.Submitting) return
        _submitState.value = SubmitState.Submitting

        val app = getApplication<Application>()
        if (ContextCompat.checkSelfPermission(app, Manifest.permission.ACCESS_FINE_LOCATION)
            != PackageManager.PERMISSION_GRANTED
        ) {
            _submitState.value = SubmitState.Error("Location permission not granted")
            return
        }

        locationClient.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, null)
            .addOnSuccessListener { location ->
                if (location == null) {
                    _submitState.value = SubmitState.Error("Could not get GPS fix")
                    return@addOnSuccessListener
                }

                val payloadJson = JSONObject().apply {
                    put("reporterId", localDeviceId)
                    put("triageStatus", status.name)
                    put("peopleCount", peopleCount)
                    put("latitude", location.latitude)
                    put("longitude", location.longitude)
                    put("notes", notes)
                    put("timestamp", System.currentTimeMillis())
                }.toString()

                val service = MeshTransportService.instance
                if (service != null) {
                    service.originatePacket(PacketType.TRIAGE_REPORT, payloadJson)
                } else {
                    // Mesh service not running — insert directly so report isn't lost
                    viewModelScope.launch {
                        triageReportDao.insert(
                            TriageReport(
                                reporterId = localDeviceId,
                                triageStatus = status.name,
                                peopleCount = peopleCount,
                                latitude = location.latitude,
                                longitude = location.longitude,
                                notes = notes
                            )
                        )
                    }
                }

                _submitState.value = SubmitState.Success
                Log.d(TAG, "Triage report submitted: ${status.name}, $peopleCount people")
            }
            .addOnFailureListener { e ->
                _submitState.value = SubmitState.Error("GPS error: ${e.message}")
                Log.e(TAG, "Failed to get location for triage report", e)
            }
    }

    fun resetSubmitState() {
        _submitState.value = SubmitState.Idle
    }

    fun shortId(fullId: String): String = fullId.take(8)
}

sealed class SubmitState {
    data object Idle : SubmitState()
    data object Submitting : SubmitState()
    data object Success : SubmitState()
    data class Error(val message: String) : SubmitState()
}
