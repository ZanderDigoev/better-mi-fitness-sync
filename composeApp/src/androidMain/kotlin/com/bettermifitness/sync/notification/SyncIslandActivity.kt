package com.bettermifitness.sync.notification

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bettermifitness.sync.shared.R

/** Translucent tap target. Does not request permission to draw over other apps. */
class SyncIslandActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val scheme = if (isSystemInDarkTheme()) {
                darkColorScheme(primary = Color(0xFFFF986A))
            } else {
                lightColorScheme(primary = Color(0xFF9D3809))
            }
            MaterialTheme(colorScheme = scheme) {
                val progress by AndroidSyncProgressNotifier.progress.collectAsStateWithLifecycle()
                val lastResult = remember { AndroidSyncProgressNotifier.lastResult(this) }
                IslandPanel(progress ?: lastResult, onClose = ::finish, onOpenApp = ::openApp)
            }
        }
    }

    private fun openApp() {
        packageManager.getLaunchIntentForPackage(packageName)?.let { startActivity(it) }
        finish()
    }
}

@Composable
private fun IslandPanel(progress: IslandProgress?, onClose: () -> Unit, onOpenApp: () -> Unit) {
    val visibility = remember { MutableTransitionState(false).apply { targetState = true } }
    val dismiss = { visibility.targetState = false }
    BackHandler(onBack = dismiss)
    LaunchedEffect(visibility.currentState, visibility.targetState, visibility.isIdle) {
        if (visibility.isIdle && !visibility.targetState) onClose()
    }

    Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures(onTap = { dismiss() }) }) {
        AnimatedVisibility(
            visibleState = visibility,
            modifier = Modifier.align(Alignment.TopCenter)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(start = 16.dp, end = 16.dp, top = 8.dp),
            enter = slideInVertically(tween(330, easing = FastOutSlowInEasing)) { -it / 2 } + fadeIn(tween(230)),
            exit = slideOutVertically(tween(200, easing = FastOutSlowInEasing)) { -it / 2 } + fadeOut(tween(180)),
        ) {
            IslandCard(progress, dismiss, onOpenApp)
        }
    }
}

@Composable
private fun IslandCard(progress: IslandProgress?, onDismiss: () -> Unit, onOpenApp: () -> Unit) {
    val context = LocalContext.current
    val displayedProgress by animateFloatAsState(
        targetValue = (progress?.percent ?: 0) / 100f,
        animationSpec = tween(320, easing = FastOutSlowInEasing),
        label = "syncProgress",
    )
    Surface(
        modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 12.dp,
    ) {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 8.dp)) {
            Text(stringResource(R.string.island_title), style = MaterialTheme.typography.titleLarge)
            Text(
                text = progress?.displayText(context) ?: stringResource(R.string.island_idle),
                modifier = Modifier.padding(top = 4.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
            if (progress != null) {
                LinearProgressIndicator(
                    progress = { displayedProgress },
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                )
            }
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.island_close)) }
                TextButton(onClick = onOpenApp) { Text(stringResource(R.string.island_open_app)) }
            }
        }
    }
}
