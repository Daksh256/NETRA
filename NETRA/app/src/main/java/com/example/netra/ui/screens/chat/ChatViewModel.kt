package com.example.netra.ui.screens.chat

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.netra.data.local.NetraDatabase
import com.example.netra.data.local.entity.ChatMessage
import com.example.netra.mesh.MeshTransportService
import com.example.netra.mesh.PacketType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * Hardcoded chat room definition.
 */
data class ChatRoom(
    val tag: String,
    val displayName: String
)

val CHAT_ROOMS = listOf(
    ChatRoom("general", "General"),
    ChatRoom("medical", "Medical"),
    ChatRoom("logistics", "Logistics")
)

/**
 * ViewModel for chat screens.
 * Provides room-filtered message streams and sends messages through the mesh.
 */
class ChatViewModel(application: Application) : AndroidViewModel(application) {

    private val db = NetraDatabase.getInstance(application)
    private val chatMessageDao = db.chatMessageDao()

    /** Device ID used as senderId -- reads from the same SharedPreferences as the mesh service. */
    val localDeviceId: String by lazy {
        val prefs = application.getSharedPreferences("netra_mesh_prefs", 0)
        prefs.getString("local_device_id", null) ?: "unknown"
    }

    val rooms: List<ChatRoom> = CHAT_ROOMS

    /**
     * Cache of per-room StateFlows so we don't create a new stateIn() on every
     * recomposition. Each roomTag gets exactly one shared StateFlow.
     */
    private val roomFlows = ConcurrentHashMap<String, StateFlow<List<ChatMessage>>>()

    fun getRoomMessages(roomTag: String): StateFlow<List<ChatMessage>> {
        return roomFlows.getOrPut(roomTag) {
            chatMessageDao.getByRoom(roomTag)
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
        }
    }

    /**
     * Returns the latest message per room for the room list preview.
     */
    fun allMessages(): Flow<List<ChatMessage>> = chatMessageDao.getAll()

    /**
     * Sends a message through the mesh transport layer.
     * MeshRouter.originatePacket() is the single source of truth: it inserts
     * into Room once (via the same processing path used for received packets)
     * AND broadcasts to all connected peers.
     *
     * If the mesh service isn't running yet, falls back to a direct DAO insert
     * so the message is never silently lost.
     */
    fun sendMessage(roomTag: String, content: String) {
        val payloadJson = JSONObject().apply {
            put("content", content)
            put("roomTag", roomTag)
        }.toString()

        val service = MeshTransportService.instance
        if (service != null) {
            service.originatePacket(PacketType.CHAT_MESSAGE, payloadJson)
        } else {
            // Mesh service not running -- insert directly so message isn't lost
            viewModelScope.launch {
                chatMessageDao.insert(
                    ChatMessage(
                        senderId = localDeviceId,
                        content = content,
                        roomTag = roomTag
                    )
                )
            }
        }
    }

    fun shortId(fullId: String): String = fullId.take(8)
}
