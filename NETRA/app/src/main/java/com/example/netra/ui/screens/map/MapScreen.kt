package com.example.netra.ui.screens.map

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.example.netra.data.local.entity.PeerLocation
import kotlinx.coroutines.launch
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.location.LocationComponentActivationOptions
import org.maplibre.android.location.modes.CameraMode
import org.maplibre.android.location.modes.RenderMode
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Point
import java.util.Locale

private const val STYLE_URL = "https://tiles.openfreemap.org/styles/liberty"
private const val PEERS_SOURCE_ID = "peers-source"
private const val PEERS_LAYER_ID = "peers-layer"
private const val PEERS_LABEL_LAYER_ID = "peers-label-layer"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MapScreen(viewModel: MapViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    // -- State --
    val peerLocations by viewModel.peerLocations.collectAsState()
    val offlineRegions by viewModel.offlineRegions.collectAsState()
    val downloadProgress by viewModel.downloadProgress.collectAsState()
    val downloadError by viewModel.downloadError.collectAsState()

    var hasLocationPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
                    PackageManager.PERMISSION_GRANTED
        )
    }

    var mapLibreMap by remember { mutableStateOf<MapLibreMap?>(null) }
    var isSelectingRegion by remember { mutableStateOf(false) }
    var showRegionNameDialog by remember { mutableStateOf(false) }
    var showOfflineSheet by remember { mutableStateOf(false) }
    var regionName by remember { mutableStateOf("") }

    // -- Permission launcher --
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasLocationPermission = granted
        if (granted) {
            mapLibreMap?.let { map ->
                map.style?.let { style -> enableLocationComponent(map, style, context) }
            }
        }
    }

    // -- Request permission on first composition --
    LaunchedEffect(Unit) {
        if (!hasLocationPermission) {
            permissionLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
        }
    }

    // -- Show download errors as snackbar --
    LaunchedEffect(downloadError) {
        downloadError?.let { err ->
            snackbarHostState.showSnackbar(err)
            viewModel.clearDownloadError()
        }
    }

    // -- MapView --
    val mapView = rememberMapViewWithLifecycle()

    Scaffold(
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        floatingActionButton = {
            Column(horizontalAlignment = Alignment.End) {
                // Offline regions button
                SmallFloatingActionButton(
                    onClick = {
                        viewModel.refreshOfflineRegions()
                        showOfflineSheet = true
                    },
                    containerColor = MaterialTheme.colorScheme.secondaryContainer
                ) {
                    Icon(Icons.Default.Layers, contentDescription = "Offline Regions")
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Download / confirm / cancel FAB
                if (isSelectingRegion) {
                    Row {
                        SmallFloatingActionButton(
                            onClick = { isSelectingRegion = false },
                            containerColor = MaterialTheme.colorScheme.errorContainer
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "Cancel")
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        FloatingActionButton(
                            onClick = {
                                regionName = ""
                                showRegionNameDialog = true
                            },
                            containerColor = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Icon(Icons.Default.Check, contentDescription = "Confirm Region")
                        }
                    }
                } else {
                    FloatingActionButton(
                        onClick = { isSelectingRegion = true },
                        containerColor = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Icon(Icons.Default.Download, contentDescription = "Download Offline Area")
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            // -- Map --
            AndroidView(
                factory = {
                    mapView.apply {
                        getMapAsync { map ->
                            mapLibreMap = map

                            map.setStyle(STYLE_URL) { style ->
                                // User location
                                if (hasLocationPermission) {
                                    enableLocationComponent(map, style, context)
                                }

                                // Peer markers source + layer
                                setupPeerLayers(style)

                                // Update with current data
                                updatePeerMarkers(style, peerLocations)
                            }

                            map.cameraPosition = CameraPosition.Builder()
                                .target(LatLng(20.5937, 78.9629)) // India center default
                                .zoom(4.0)
                                .build()
                        }
                    }
                },
                modifier = Modifier.fillMaxSize(),
                update = {
                    // Update peer markers whenever peerLocations changes
                    mapLibreMap?.style?.let { style ->
                        updatePeerMarkers(style, peerLocations)
                    }
                }
            )

            // -- Selection overlay when downloading --
            if (isSelectingRegion) {
                SelectionOverlay()
            }

            // -- Download progress bar --
            downloadProgress?.let { progress ->
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                )
            }
        }
    }

    // -- Region name dialog --
    if (showRegionNameDialog) {
        AlertDialog(
            onDismissRequest = { showRegionNameDialog = false },
            title = { Text("Download Region") },
            text = {
                Column {
                    Text(
                        "Pan and zoom the map to frame the area you want. " +
                                "The visible area will be downloaded for offline use.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedTextField(
                        value = regionName,
                        onValueChange = { regionName = it },
                        label = { Text("Region name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    mapLibreMap?.let { map ->
                        Spacer(modifier = Modifier.height(8.dp))
                        val bounds = map.projection.visibleRegion.latLngBounds
                        Text(
                            "Zoom: ${String.format(Locale.US, "%.1f", map.cameraPosition.zoom)} | " +
                                    "Tiles: z${map.cameraPosition.zoom.toInt()}-${
                                        (map.cameraPosition.zoom + 2).toInt().coerceAtMost(16)
                                    }",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val name = regionName.ifBlank { "Region" }
                        mapLibreMap?.let { map ->
                            val bounds = map.projection.visibleRegion.latLngBounds
                            val currentZoom = map.cameraPosition.zoom
                            viewModel.downloadOfflineRegion(
                                name = name,
                                bounds = bounds,
                                minZoom = currentZoom,
                                maxZoom = (currentZoom + 2).coerceAtMost(16.0),
                                styleUrl = STYLE_URL
                            )
                        }
                        showRegionNameDialog = false
                        isSelectingRegion = false
                        scope.launch {
                            snackbarHostState.showSnackbar("Downloading \"$name\"...")
                        }
                    },
                    enabled = regionName.isNotBlank()
                ) {
                    Text("Download")
                }
            },
            dismissButton = {
                TextButton(onClick = { showRegionNameDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    // -- Offline regions bottom sheet --
    if (showOfflineSheet) {
        ModalBottomSheet(
            onDismissRequest = { showOfflineSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ) {
            OfflineRegionsSheet(
                regions = offlineRegions,
                onDelete = { info ->
                    viewModel.deleteOfflineRegion(info)
                    scope.launch {
                        snackbarHostState.showSnackbar("Deleted \"${info.name}\"")
                    }
                }
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Map helpers
// ---------------------------------------------------------------------------

private fun enableLocationComponent(
    map: MapLibreMap,
    style: Style,
    context: android.content.Context
) {
    try {
        val locationComponent = map.locationComponent
        locationComponent.activateLocationComponent(
            LocationComponentActivationOptions.builder(context, style).build()
        )
        locationComponent.isLocationComponentEnabled = true
        locationComponent.cameraMode = CameraMode.TRACKING
        locationComponent.renderMode = RenderMode.COMPASS
    } catch (e: SecurityException) {
        // Permission not granted -- ignore
    }
}

private fun setupPeerLayers(style: Style) {
    // Source
    if (style.getSource(PEERS_SOURCE_ID) == null) {
        style.addSource(GeoJsonSource(PEERS_SOURCE_ID))
    }

    // Circle layer for dots
    if (style.getLayer(PEERS_LAYER_ID) == null) {
        val circleLayer = CircleLayer(PEERS_LAYER_ID, PEERS_SOURCE_ID).apply {
            setProperties(
                PropertyFactory.circleRadius(8f),
                PropertyFactory.circleColor(Color.rgb(220, 50, 50)),
                PropertyFactory.circleStrokeColor(Color.WHITE),
                PropertyFactory.circleStrokeWidth(2f),
                PropertyFactory.circleOpacity(0.9f)
            )
        }
        style.addLayer(circleLayer)
    }

    // Label layer for peer IDs
    if (style.getLayer(PEERS_LABEL_LAYER_ID) == null) {
        val labelLayer = SymbolLayer(PEERS_LABEL_LAYER_ID, PEERS_SOURCE_ID).apply {
            setProperties(
                PropertyFactory.textField(Expression.get("peerId")),
                PropertyFactory.textSize(11f),
                PropertyFactory.textOffset(arrayOf(0f, 1.8f)),
                PropertyFactory.textColor(Color.DKGRAY),
                PropertyFactory.textHaloColor(Color.WHITE),
                PropertyFactory.textHaloWidth(1f),
                PropertyFactory.textAllowOverlap(false)
            )
        }
        style.addLayer(labelLayer)
    }
}

private fun updatePeerMarkers(style: Style, peers: List<PeerLocation>) {
    val source = style.getSourceAs<GeoJsonSource>(PEERS_SOURCE_ID) ?: return

    val features = peers.map { peer ->
        Feature.fromGeometry(
            Point.fromLngLat(peer.longitude, peer.latitude)
        ).apply {
            addStringProperty("peerId", peer.peerId)
            addStringProperty("id", peer.id)
        }
    }

    source.setGeoJson(FeatureCollection.fromFeatures(features))
}

// ---------------------------------------------------------------------------
// Selection overlay
// ---------------------------------------------------------------------------

@Composable
private fun SelectionOverlay() {
    Box(modifier = Modifier.fillMaxSize()) {
        // Semi-transparent border rectangle in center
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .size(240.dp, 180.dp)
                .border(
                    width = 3.dp,
                    color = MaterialTheme.colorScheme.primary,
                    shape = RoundedCornerShape(8.dp)
                )
                .background(
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f),
                    shape = RoundedCornerShape(8.dp)
                )
        )

        // Instruction text
        Text(
            text = "Pan & zoom to frame the area, then tap the checkmark",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 12.dp)
                .background(
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                    shape = RoundedCornerShape(16.dp)
                )
                .padding(horizontal = 16.dp, vertical = 6.dp)
        )
    }
}

// ---------------------------------------------------------------------------
// Offline regions bottom sheet content
// ---------------------------------------------------------------------------

@Composable
private fun OfflineRegionsSheet(
    regions: List<OfflineRegionInfo>,
    onDelete: (OfflineRegionInfo) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(bottom = 32.dp)
    ) {
        Text(
            text = "Offline Regions",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(8.dp))

        if (regions.isEmpty()) {
            Text(
                text = "No offline regions downloaded yet.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 24.dp)
            )
        } else {
            LazyColumn {
                items(regions, key = { it.id }) { info ->
                    OfflineRegionItem(info = info, onDelete = { onDelete(info) })
                    HorizontalDivider()
                }
            }
        }
    }
}

@Composable
private fun OfflineRegionItem(
    info: OfflineRegionInfo,
    onDelete: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = info.name,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = formatSize(info.sizeBytes),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.width(8.dp))
                if (info.isComplete) {
                    Text(
                        text = "Complete",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                } else {
                    Text(
                        text = "${info.completedResources}/${info.requiredResources} tiles",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                }
            }
        }

        IconButton(onClick = onDelete) {
            Icon(
                Icons.Default.Delete,
                contentDescription = "Delete region",
                tint = MaterialTheme.colorScheme.error
            )
        }
    }
}

private fun formatSize(bytes: Long): String {
    return when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
        else -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    }
}
