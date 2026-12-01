package com.example.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Camera
import androidx.compose.material.icons.filled.ColorLens
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Camera
import androidx.compose.material.icons.outlined.ColorLens
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.settings.MainSection
import com.example.ui.screens.CameraWorkspaceScreen
import com.example.ui.screens.ColorLabScreen
import com.example.ui.screens.GalleryScreen
import com.example.ui.screens.LensStudioScreen
import com.example.ui.theme.CineAmber
import com.example.ui.theme.CineCharcoal
import com.example.ui.theme.CineIvory
import com.example.ui.theme.CineObsidian
import com.example.ui.theme.CineSilver
import com.example.ui.theme.CineSlate

@Composable
fun MainScreen(viewModel: CineFlowViewModel) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    var hasCameraPerm by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }

    val permLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val camGranted = results[Manifest.permission.CAMERA] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        hasCameraPerm = camGranted
        if (camGranted) {
            viewModel.onPermissionsGranted()
        }
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPerm) {
            permLauncher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
        }
    }

    LaunchedEffect(uiState.statusBannerMessage) {
        val msg = uiState.statusBannerMessage
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.dismissBanner()
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(CineObsidian)
    ) {
        val useRail = maxWidth >= 600.dp

        if (useRail) {
            Row(modifier = Modifier.fillMaxSize()) {
                NavigationRail(
                    containerColor = CineCharcoal,
                    contentColor = CineIvory,
                    modifier = Modifier.fillMaxHeight()
                ) {
                    Spacer(Modifier.height(16.dp))
                    MainSection.entries.forEach { section ->
                        val selected = uiState.currentSection == section
                        NavigationRailItem(
                            selected = selected,
                            onClick = { viewModel.selectSection(section) },
                            icon = { Icon(sectionIcon(section, selected), contentDescription = section.label) },
                            label = { Text(section.label, style = MaterialTheme.typography.labelSmall) },
                            colors = NavigationRailItemDefaults.colors(
                                selectedIconColor = CineObsidian,
                                selectedTextColor = CineAmber,
                                indicatorColor = CineAmber,
                                unselectedIconColor = CineSilver,
                                unselectedTextColor = CineSilver
                            ),
                            modifier = Modifier.testTag("nav_${section.name.lowercase()}")
                        )
                    }
                }
                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    MainSectionContent(
                        uiState = uiState,
                        viewModel = viewModel,
                        hasCameraPermission = hasCameraPerm,
                        onRequestPermissions = {
                            permLauncher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
                        }
                    )
                    SnackbarHost(
                        hostState = snackbarHostState,
                        modifier = Modifier.align(Alignment.BottomCenter)
                    )
                }
            }
        } else {
            Scaffold(
                containerColor = CineObsidian,
                snackbarHost = { SnackbarHost(snackbarHostState) },
                bottomBar = {
                    NavigationBar(
                        containerColor = CineCharcoal,
                        contentColor = CineIvory,
                        windowInsets = WindowInsets.navigationBars
                    ) {
                        MainSection.entries.forEach { section ->
                            val selected = uiState.currentSection == section
                            NavigationBarItem(
                                selected = selected,
                                onClick = { viewModel.selectSection(section) },
                                icon = { Icon(sectionIcon(section, selected), contentDescription = section.label) },
                                label = {
                                    Text(
                                        text = when (section) {
                                            MainSection.CAMERA -> "CAM"
                                            MainSection.CINEMATIC -> "CINE"
                                            MainSection.COLOR_LAB -> "COLOR"
                                            MainSection.LENS_STUDIO -> "LENS"
                                            MainSection.GALLERY -> "GALLERY"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = CineObsidian,
                                    selectedTextColor = CineAmber,
                                    indicatorColor = CineAmber,
                                    unselectedIconColor = CineSilver,
                                    unselectedTextColor = CineSilver
                                ),
                                modifier = Modifier.testTag("nav_${section.name.lowercase()}")
                            )
                        }
                    }
                }
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(bottom = innerPadding.calculateBottomPadding())
                ) {
                    MainSectionContent(
                        uiState = uiState,
                        viewModel = viewModel,
                        hasCameraPermission = hasCameraPerm,
                        onRequestPermissions = {
                            permLauncher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun MainSectionContent(
    uiState: CineFlowUiState,
    viewModel: CineFlowViewModel,
    hasCameraPermission: Boolean,
    onRequestPermissions: () -> Unit
) {
    when (uiState.currentSection) {
        MainSection.CAMERA, MainSection.CINEMATIC -> {
            if (hasCameraPermission) {
                CameraWorkspaceScreen(
                    uiState = uiState,
                    viewModel = viewModel,
                    hasCameraPermission = true
                )
            } else {
                CameraPermissionScreen(onRequestPermissions = onRequestPermissions)
            }
        }
        MainSection.COLOR_LAB -> ColorLabScreen(uiState = uiState, viewModel = viewModel)
        MainSection.LENS_STUDIO -> LensStudioScreen(uiState = uiState, viewModel = viewModel)
        MainSection.GALLERY -> GalleryScreen(uiState = uiState, viewModel = viewModel)
    }
}

@Composable
private fun CameraPermissionScreen(onRequestPermissions: () -> Unit) {
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(CineObsidian)
            .padding(28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(72.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(CineSlate),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Default.Videocam, contentDescription = null, tint = CineAmber, modifier = Modifier.size(36.dp))
        }
        Spacer(Modifier.height(18.dp))
        Text(
            text = stringResource(R.string.perm_camera_title),
            style = MaterialTheme.typography.headlineSmall,
            color = CineIvory,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.perm_camera_desc),
            style = MaterialTheme.typography.bodyMedium,
            color = CineSilver,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.perm_audio_note),
            style = MaterialTheme.typography.bodySmall,
            color = CineSilver,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(22.dp))
        Button(
            onClick = onRequestPermissions,
            colors = ButtonDefaults.buttonColors(containerColor = CineAmber, contentColor = CineObsidian),
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
                .testTag("grant_camera_permission_button")
        ) {
            Text(stringResource(R.string.perm_grant_button), style = MaterialTheme.typography.titleSmall)
        }
        Spacer(Modifier.height(10.dp))
        OutlinedButton(
            onClick = {
                val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.fromParts("package", context.packageName, null)
                }
                context.startActivity(intent)
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(stringResource(R.string.perm_open_settings), style = MaterialTheme.typography.labelMedium)
        }
    }
}

private fun sectionIcon(section: MainSection, selected: Boolean): ImageVector = when (section) {
    MainSection.CAMERA -> if (selected) Icons.Filled.Videocam else Icons.Outlined.Videocam
    MainSection.CINEMATIC -> if (selected) Icons.Filled.AutoAwesome else Icons.Outlined.AutoAwesome
    MainSection.COLOR_LAB -> if (selected) Icons.Filled.ColorLens else Icons.Outlined.ColorLens
    MainSection.LENS_STUDIO -> if (selected) Icons.Filled.Camera else Icons.Outlined.Camera
    MainSection.GALLERY -> if (selected) Icons.Filled.PhotoLibrary else Icons.Outlined.PhotoLibrary
}
