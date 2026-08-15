package com.example.netra.ui.screens.peers

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import com.example.netra.data.local.NetraDatabase
import com.example.netra.data.local.entity.PeerLocation
import kotlinx.coroutines.flow.Flow

/**
 * ViewModel backing [PeersScreen]. Exposes the latest location for
 * each discovered peer as a reactive Flow.
 */
class PeersViewModel(application: Application) : AndroidViewModel(application) {

    private val peerLocationDao = NetraDatabase.getInstance(application).peerLocationDao()

    /** One row per unique peerId, ordered by most-recently-seen first. */
    val latestPeers: Flow<List<PeerLocation>> = peerLocationDao.getLatestPerPeer()
}
