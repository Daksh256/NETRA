package com.example.netra.mesh

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.netra.R
import com.example.netra.data.local.NetraDatabase
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.AdvertisingOptions
import com.google.android.gms.nearby.connection.ConnectionInfo
import com.google.android.gms.nearby.connection.ConnectionLifecycleCallback
import com.google.android.gms.nearby.connection.ConnectionResolution
import com.google.android.gms.nearby.connection.ConnectionsClient
import com.google.android.gms.nearby.connection.DiscoveredEndpointInfo
import com.google.android.gms.nearby.connection.DiscoveryOptions
import com.google.android.gms.nearby.connection.EndpointDiscoveryCallback
import com.google.android.gms.nearby.connection.Payload
import com.google.android.gms.nearby.connection.PayloadCallback
import com.google.android.gms.nearby.connection.PayloadTransferUpdate
import com.google.android.gms.nearby.connection.Strategy
import com.google.gson.Gson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Foreground service that maintains the Nearby Connections mesh.
 *
 * - Simultaneously advertises and discovers using P2P_CLUSTER
 * - Auto-accepts all connections
 * - Routes received payloads through [MeshRouter]
 * - Broadcasts device location every 30 seconds as LOCATION packets
 *
 * Callers must ensure BT/WiFi/Location permissions are granted before
 * starting this service, or it will crash on Android 12+.
 */
class MeshTransportService : Service() {

    companion object {
        private const val TAG = "MeshTransport"
        private const val SERVICE_ID = "com.example.netra.mesh"
        private const val CHANNEL_ID = "netra_mesh_channel"
        private const val NOTIFICATION_ID = 1
        private const val LOCATION_INTERVAL_MS = 30_000L
        private const val PREFS_NAME = "netra_mesh_prefs"
        private const val KEY_DEVICE_ID = "local_device_id"

        /** Singleton reference set during onCreate, cleared during onDestroy. */
        @Volatile
        var instance: MeshTransportService? = null
            private set

        fun start(context: Context) {
            val intent = Intent(context, MeshTransportService::class.java)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, MeshTransportService::class.java))
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val gson = Gson()

    private lateinit var connectionsClient: ConnectionsClient
    private lateinit var locationClient: FusedLocationProviderClient
    private lateinit var meshRouter: MeshRouter
    private lateinit var localDeviceId: String

    /** endpointId -> endpointName */
    private val connectedEndpoints = mutableMapOf<String, String>()

    // -- Lifecycle -------------------------------------------------------------

    override fun onCreate() {
        super.onCreate()
        instance = this
        localDeviceId = getOrCreateDeviceId()
        connectionsClient = Nearby.getConnectionsClient(this)
        locationClient = LocationServices.getFusedLocationProviderClient(this)

        val db = NetraDatabase.getInstance(this)
        meshRouter = MeshRouter(
            localDeviceId = localDeviceId,
            scope = serviceScope,
            context = applicationContext,
            chatMessageDao = db.chatMessageDao(),
            peerLocationDao = db.peerLocationDao(),
            triageReportDao = db.triageReportDao(),
            broadcastToAll = ::broadcastToAll,
            broadcastExcluding = ::broadcastExcluding
        )

        createNotificationChannel()
        startForeground(NOTIFICATION_ID, buildNotification())

        startAdvertising()
        startDiscovery()
        startLocationBroadcastLoop()

        Log.i(TAG, "MeshTransportService started (id=${localDeviceId.take(8)})")
    }

    override fun onDestroy() {
        instance = null
        meshRouter.destroy()
        connectionsClient.stopAllEndpoints()
        connectionsClient.stopAdvertising()
        connectionsClient.stopDiscovery()
        serviceScope.cancel()
        Log.i(TAG, "MeshTransportService destroyed")
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return START_STICKY
    }

    // -- Nearby Connections ----------------------------------------------------

    private fun startAdvertising() {
        val options = AdvertisingOptions.Builder()
            .setStrategy(Strategy.P2P_CLUSTER)
            .build()

        connectionsClient.startAdvertising(
            localDeviceId.take(8), SERVICE_ID, connectionLifecycleCallback, options
        ).addOnSuccessListener {
            Log.d(TAG, "Advertising started")
        }.addOnFailureListener { e ->
            Log.e(TAG, "Advertising failed", e)
        }
    }

    private fun startDiscovery() {
        val options = DiscoveryOptions.Builder()
            .setStrategy(Strategy.P2P_CLUSTER)
            .build()

        connectionsClient.startDiscovery(
            SERVICE_ID, endpointDiscoveryCallback, options
        ).addOnSuccessListener {
            Log.d(TAG, "Discovery started")
        }.addOnFailureListener { e ->
            Log.e(TAG, "Discovery failed", e)
        }
    }

    private val endpointDiscoveryCallback = object : EndpointDiscoveryCallback() {
        override fun onEndpointFound(endpointId: String, info: DiscoveredEndpointInfo) {
            Log.d(TAG, "Discovered endpoint: $endpointId (${info.endpointName})")
            connectionsClient.requestConnection(
                localDeviceId.take(8), endpointId, connectionLifecycleCallback
            ).addOnFailureListener { e ->
                Log.w(TAG, "requestConnection to $endpointId failed", e)
            }
        }

        override fun onEndpointLost(endpointId: String) {
            Log.d(TAG, "Lost endpoint: $endpointId")
        }
    }

    private val connectionLifecycleCallback = object : ConnectionLifecycleCallback() {
        override fun onConnectionInitiated(endpointId: String, info: ConnectionInfo) {
            Log.d(TAG, "Connection initiated with $endpointId (${info.endpointName})")
            connectionsClient.acceptConnection(endpointId, payloadCallback)
        }

        override fun onConnectionResult(endpointId: String, result: ConnectionResolution) {
            if (result.status.isSuccess) {
                connectedEndpoints[endpointId] = endpointId
                updateNotification()
                Log.i(TAG, "Connected to $endpointId (${connectedEndpoints.size} peers)")
            } else {
                Log.w(TAG, "Connection to $endpointId failed: ${result.status}")
            }
        }

        override fun onDisconnected(endpointId: String) {
            connectedEndpoints.remove(endpointId)
            updateNotification()
            Log.i(TAG, "Disconnected from $endpointId (${connectedEndpoints.size} peers)")
        }
    }

    private val payloadCallback = object : PayloadCallback() {
        override fun onPayloadReceived(endpointId: String, payload: Payload) {
            val bytes = payload.asBytes() ?: return
            try {
                val packet = gson.fromJson(String(bytes, Charsets.UTF_8), MeshPacket::class.java)
                meshRouter.onPacketReceived(endpointId, packet)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to deserialize payload from $endpointId", e)
            }
        }

        override fun onPayloadTransferUpdate(endpointId: String, update: PayloadTransferUpdate) {
            // Byte payloads are delivered in a single shot; nothing to track.
        }
    }

    // -- Send -----------------------------------------------------------------

    private fun broadcastToAll(packet: MeshPacket) {
        val bytes = gson.toJson(packet).toByteArray(Charsets.UTF_8)
        val payload = Payload.fromBytes(bytes)
        for (endpointId in connectedEndpoints.keys.toList()) {
            connectionsClient.sendPayload(endpointId, payload)
                .addOnFailureListener { e ->
                    Log.w(TAG, "sendPayload to $endpointId failed", e)
                }
        }
    }

    private fun broadcastExcluding(packet: MeshPacket, excludeEndpointId: String) {
        val bytes = gson.toJson(packet).toByteArray(Charsets.UTF_8)
        val payload = Payload.fromBytes(bytes)
        for (endpointId in connectedEndpoints.keys.toList()) {
            if (endpointId == excludeEndpointId) continue
            connectionsClient.sendPayload(endpointId, payload)
                .addOnFailureListener { e ->
                    Log.w(TAG, "sendPayload to $endpointId failed", e)
                }
        }
    }

    /**
     * Public entry point for the chat UI to originate a packet via the singleton.
     */
    fun originatePacket(type: PacketType, payloadJson: String) {
        meshRouter.originatePacket(type, payloadJson)
    }

    // -- Location broadcast loop ----------------------------------------------

    private fun startLocationBroadcastLoop() {
        serviceScope.launch {
            while (isActive) {
                broadcastOwnLocation()
                delay(LOCATION_INTERVAL_MS)
            }
        }
    }

    private fun broadcastOwnLocation() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
            != PackageManager.PERMISSION_GRANTED
        ) return

        locationClient.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, null)
            .addOnSuccessListener { location ->
                location ?: return@addOnSuccessListener
                val json = JSONObject().apply {
                    put("latitude", location.latitude)
                    put("longitude", location.longitude)
                    put("displayName", localDeviceId.take(8))
                }.toString()
                meshRouter.originatePacket(PacketType.LOCATION, json)
            }
    }

    // -- Device ID ------------------------------------------------------------

    private fun getOrCreateDeviceId(): String {
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        return prefs.getString(KEY_DEVICE_ID, null) ?: run {
            val id = java.util.UUID.randomUUID().toString()
            prefs.edit().putString(KEY_DEVICE_ID, id).apply()
            id
        }
    }

    // -- Notification ----------------------------------------------------------

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "NETRA Mesh",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Keeps the peer-to-peer mesh active"
        }
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val count = connectedEndpoints.size
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("NETRA Mesh Active")
            .setContentText("$count peer(s) connected")
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setOngoing(true)
            .build()
    }

    private fun updateNotification() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(NOTIFICATION_ID, buildNotification())
    }
}
