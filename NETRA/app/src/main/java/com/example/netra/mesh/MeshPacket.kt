package com.example.netra.mesh

import java.util.UUID

/**
 * Types of packets that can be relayed through the mesh network.
 */
enum class PacketType {
    LOCATION,
    CHAT_MESSAGE,
    TRIAGE_REPORT
}

/**
 * Triage severity categories for disaster/emergency reporting.
 */
enum class TriageStatus {
    URGENT,
    INJURED,
    STABLE,
    DECEASED
}

/**
 * A single unit of data relayed through the Nearby Connections mesh.
 *
 * @param id         Unique packet identifier used for deduplication.
 * @param type       Discriminator for payload interpretation.
 * @param senderId   The device that is currently relaying this packet (changes per hop).
 * @param originId   The device that originally created this packet (immutable across hops).
 * @param payload    JSON-encoded payload specific to [type].
 * @param ttl        Time-to-live; decremented on each relay hop. Packet is not rebroadcast when 0.
 * @param timestamp  Epoch millis when the packet was first created.
 */
data class MeshPacket(
    val id: String = UUID.randomUUID().toString(),
    val type: PacketType,
    val senderId: String,
    val originId: String,
    val payload: String,
    val ttl: Int = 5,
    val timestamp: Long = System.currentTimeMillis()
)

