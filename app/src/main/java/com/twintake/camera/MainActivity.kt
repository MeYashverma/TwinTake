package com.twintake.camera

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.twintake.camera.ui.camera.CameraScreen
import com.twintake.camera.ui.camera.CameraViewModel
import com.twintake.camera.ui.camera.PhotoReviewPayload
import com.twintake.camera.ui.camera.ReviewPayload
import com.twintake.camera.ui.photo.PhotoReviewScreen
import com.twintake.camera.ui.photo.PhotoReviewViewModel
import com.twintake.camera.ui.review.ReviewScreen
import com.twintake.camera.ui.review.ReviewViewModel
import com.twintake.camera.ui.settings.CameraDiagnosticsScreen
import com.twintake.camera.ui.settings.SettingsScreen
import com.twintake.camera.ui.settings.SettingsViewModel
import com.twintake.camera.ui.theme.CameraBlack
import com.twintake.camera.ui.theme.Muted
import com.twintake.camera.ui.theme.OnCamera
import com.twintake.camera.ui.theme.TwinTakeTheme

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            TwinTakeTheme {
                TwinTakeRoot()
            }
        }
    }
}

private sealed interface Screen {
    data object Camera : Screen
    data object Settings : Screen
    data class Review(val payload: ReviewPayload) : Screen
    data class PhotoReview(val payload: PhotoReviewPayload) : Screen
    data object Diagnostics : Screen
}

@Composable
private fun TwinTakeRoot() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val cameraViewModel: CameraViewModel = viewModel()
    val settingsViewModel: SettingsViewModel = viewModel()
    val reviewViewModel: ReviewViewModel = viewModel()
    val photoReviewViewModel: PhotoReviewViewModel = viewModel()

    // If the previous run crashed, show its saved stack trace with a Copy button (on-device debugging).
    var crashTrace by remember { mutableStateOf<String?>(null) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        val f = java.io.File(context.filesDir, TwinTakeApp.CRASH_FILE)
        if (f.exists()) crashTrace = runCatching { f.readText() }.getOrNull()
    }
    crashTrace?.let { trace ->
        CrashReportDialog(trace = trace, onDismiss = {
            runCatching { java.io.File(context.filesDir, TwinTakeApp.CRASH_FILE).delete() }
            crashTrace = null
        })
    }

    var granted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED,
        )
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        granted = result[Manifest.permission.CAMERA] == true && result[Manifest.permission.RECORD_AUDIO] == true
        cameraViewModel.setPermission(granted)
    }
    androidx.compose.runtime.LaunchedEffect(granted, crashTrace) {
        // Hold camera init while a crash report is on screen so the app can't re-crash before the
        // user reads/copies the trace. Dismissing the dialog clears crashTrace and resumes startup.
        if (crashTrace != null) return@LaunchedEffect
        cameraViewModel.setPermission(granted)
        if (!granted) launcher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
    }

    var screen by remember { mutableStateOf<Screen>(Screen.Camera) }

    // Route to review when a take finishes (auto-show) or the user opens the last take.
    val cameraState by cameraViewModel.state.collectAsStateWithLifecycle()
    androidx.compose.runtime.LaunchedEffect(cameraState.reviewPayload) {
        val payload = cameraState.reviewPayload
        if (payload != null) {
            screen = Screen.Review(payload)
            cameraViewModel.consumeReview()
        }
    }
    androidx.compose.runtime.LaunchedEffect(cameraState.photo.reviewPayload) {
        val payload = cameraState.photo.reviewPayload
        if (payload != null) {
            screen = Screen.PhotoReview(payload)
            cameraViewModel.consumePhotoReview()
        }
    }

    BackHandler(enabled = screen != Screen.Camera) { screen = Screen.Camera }

    if (crashTrace == null) {
        when (val s = screen) {
            is Screen.Camera -> {
                if (granted) {
                    CameraScreen(cameraViewModel, onSettings = { screen = Screen.Settings })
                } else {
                    PermissionGate(onGrant = { launcher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)) })
                }
            }
            is Screen.Settings -> SettingsScreen(settingsViewModel, onBack = { screen = Screen.Camera }, onDiagnostics = { screen = Screen.Diagnostics })
            is Screen.Diagnostics -> CameraDiagnosticsScreen(cameraViewModel.cameraDiagnosticText(), onBack = { screen = Screen.Settings })
            is Screen.Review -> ReviewScreen(reviewViewModel, s.payload, onDone = { screen = Screen.Camera })
            is Screen.PhotoReview -> PhotoReviewScreen(photoReviewViewModel, s.payload, onDone = { screen = Screen.Camera })
        }
    }
}

@Composable
private fun PermissionGate(onGrant: () -> Unit) {
    Column(
        Modifier.fillMaxSize().background(CameraBlack).padding(32.dp),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("One take, two files.", style = MaterialTheme.typography.headlineSmall, color = OnCamera)
        Text(
            "TwinTake records portrait and landscape at the same time. Allow camera and microphone access to begin.",
            style = MaterialTheme.typography.bodyLarge, color = Muted, modifier = Modifier.padding(vertical = 16.dp),
        )
        Button(onClick = onGrant) { Text("Grant access") }
    }
}

/** Shows the previous run's saved crash trace with Copy / dismiss (deletes the file on dismiss). */
@Composable
private fun CrashReportDialog(trace: String, onDismiss: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("TwinTake crashed last time") },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                Text(
                    trace,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = OnCamera,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { clipboard.setText(AnnotatedString(trace)) }) { Text("Copy") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Dismiss") }
        },
    )
}
