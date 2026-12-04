package com.luna.storynote

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.luna.storynote.model.StudioDestination
import com.luna.storynote.storage.ShowcaseBookSeeder
import com.luna.storynote.ui.StoryStudioRoot

class MainActivity : ComponentActivity() {
    private var pendingGrantedCallback: (() -> Unit)? = null
    private lateinit var env: AndroidPlatformEnvironment
    private lateinit var controller: BookStudioController

    private val requestMicLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val cb = pendingGrantedCallback
        pendingGrantedCallback = null
        if (granted) {
            cb?.invoke()
        } else {
            Toast.makeText(this, "需要开启麦克风权限才能讲故事哦", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        env = AndroidPlatformEnvironment(
            appContext = applicationContext,
            activityProvider = { this },
        )
        ShowcaseBookSeeder.seedIfFirstLaunch(env.storageRoot, env.privateConfigDir)
        controller = BookStudioController(
            env = env,
            ensureMicPermission = { onGranted ->
                val ok = ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.RECORD_AUDIO,
                ) == PackageManager.PERMISSION_GRANTED
                if (ok) {
                    onGranted()
                } else {
                    pendingGrantedCallback = onGranted
                    requestMicLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
            },
        )

        setContent {
            val uiState by controller.uiState.collectAsState()
            val isReadingBook = uiState.destination == StudioDestination.BOOK
            val rootBackground = if (isReadingBook) {
                Color(0xFFFAF7F0)
            } else {
                Color(0xFFEAE3D4)
            }
            LaunchedEffect(isReadingBook) {
                val insetsController = WindowCompat.getInsetsController(window, window.decorView)
                insetsController.isAppearanceLightStatusBars = true
                insetsController.isAppearanceLightNavigationBars = true
                if (isReadingBook) {
                    insetsController.systemBarsBehavior =
                        WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    insetsController.hide(WindowInsetsCompat.Type.systemBars())
                } else {
                    insetsController.show(WindowInsetsCompat.Type.systemBars())
                }
            }
            BackHandler(
                enabled = uiState.isFullTextEditorOpen ||
                    uiState.isTimeMachineOpen ||
                    uiState.isParentSettingsOpen ||
                    uiState.inspectedWord != null ||
                    uiState.selectedClauseId != null ||
                    uiState.destination != StudioDestination.SHELF,
            ) {
                when {
                    uiState.isFullTextEditorOpen -> controller.closeFullTextEditor()
                    uiState.isTimeMachineOpen -> controller.closeTimeMachine()
                    uiState.isParentSettingsOpen -> controller.closeParentSettings()
                    uiState.inspectedWord != null || uiState.selectedClauseId != null -> controller.dismissSelectionAndPopovers()
                    uiState.destination != StudioDestination.SHELF -> controller.returnToShelf()
                }
            }
            MaterialTheme {
                val systemInsetsMod = if (isReadingBook) {
                    Modifier.displayCutoutPadding()
                } else {
                    Modifier.statusBarsPadding().navigationBarsPadding()
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(rootBackground)
                        .then(systemInsetsMod),
                ) {
                    StoryStudioRoot(
                        uiState = uiState,
                        controller = controller,
                    )
                }
            }
        }
    }

    override fun onDestroy() {
        if (isFinishing) {
            controller.dispose()
            env.shutdown()
        }
        super.onDestroy()
    }
}
