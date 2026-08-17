package com.example.netra

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.netra.mesh.MeshTransportService
import com.example.netra.ui.navigation.BottomNavBar
import com.example.netra.ui.navigation.NavGraph
import com.example.netra.ui.theme.NETRATheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        enableEdgeToEdge()
        setContent {
            NETRATheme {
                MeshPermissionGate()
            }
        }
    }
}

/**
 * The mesh permissions required before starting [MeshTransportService].
 * On Android 12+ (API 31+) we need BT_SCAN, BT_ADVERTISE, BT_CONNECT,
 * NEARBY_WIFI_DEVICES; on all versions we need ACCESS_FINE_LOCATION.
 */
private fun meshPermissions(): Array<String> {
    val perms = mutableListOf(
        Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.SEND_SMS
    )
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        perms += Manifest.permission.BLUETOOTH_SCAN
        perms += Manifest.permission.BLUETOOTH_ADVERTISE
        perms += Manifest.permission.BLUETOOTH_CONNECT
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        perms += Manifest.permission.NEARBY_WIFI_DEVICES
    }
    return perms.toTypedArray()
}

/**
 * Checks mesh permissions, requests if needed, auto-starts the mesh service
 * once all are granted, or shows a rationale with a re-request button.
 */
@Composable
private fun MeshPermissionGate() {
    val context = LocalContext.current
    val requiredPerms = remember { meshPermissions() }

    var allGranted by remember {
        mutableStateOf(
            requiredPerms.all {
                ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
            }
        )
    }
    var permissionsDenied by remember { mutableStateOf(false) }
    var meshStarted by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        allGranted = results.values.all { it }
        permissionsDenied = !allGranted
    }

    // Request permissions on first composition if not already granted
    LaunchedEffect(Unit) {
        if (!allGranted) {
            permissionLauncher.launch(requiredPerms)
        }
    }

    // Auto-start mesh service once permissions are confirmed
    LaunchedEffect(allGranted) {
        if (allGranted && !meshStarted) {
            MeshTransportService.start(context)
            meshStarted = true
        }
    }

    if (allGranted) {
        // Normal app UI
        MainScaffold()
    } else if (permissionsDenied) {
        // Rationale screen
        PermissionRationale(onRetry = {
            permissionsDenied = false
            permissionLauncher.launch(requiredPerms)
        })
    }
    // else: waiting for permission dialog result -- show nothing / blank
}

@Composable
private fun MainScaffold() {
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route

    // Hide bottom nav on sub-routes like chat/{roomTag}
    val showBottomBar = currentRoute != null &&
            !currentRoute.startsWith("chat/")

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        bottomBar = {
            if (showBottomBar) {
                BottomNavBar(
                    currentRoute = currentRoute,
                    onItemSelected = { item ->
                        navController.navigate(item.route) {
                            popUpTo(navController.graph.startDestinationId) {
                                saveState = true
                            }
                            launchSingleTop = true
                            restoreState = true
                        }
                    }
                )
            }
        }
    ) { innerPadding ->
        NavGraph(
            navController = navController,
            modifier = Modifier
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
        )
    }
}

@Composable
private fun PermissionRationale(onRetry: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "Mesh Permissions Required",
            style = MaterialTheme.typography.headlineSmall
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = "NETRA needs Bluetooth, Wi-Fi, and Location\npermissions to connect with nearby peers.\nMesh features won't work until granted.",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(horizontal = 32.dp)
        )
        Spacer(modifier = Modifier.height(24.dp))
        Button(onClick = onRetry) {
            Text("Grant Permissions")
        }
    }
}