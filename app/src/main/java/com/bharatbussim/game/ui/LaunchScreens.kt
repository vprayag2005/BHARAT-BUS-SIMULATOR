package com.bharatbussim.game.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bharatbussim.game.R
import com.bharatbussim.game.scenery.StartupProfiler
import com.bharatbussim.game.viewmodel.SimUiState
import kotlin.math.roundToInt

private const val HOME_ART_WIDTH = 1870f
private const val HOME_ART_HEIGHT = 841f
private val loadingAmber = Color(0xFFFFB335)

@Composable
internal fun LaunchSplashScreen() {
    Image(
        painter = painterResource(R.drawable.launch_splash),
        contentDescription = stringResource(R.string.app_name),
        contentScale = ContentScale.Fit,
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFFFAFAFA))
            .testTag("launch_splash")
    )
}

@Composable
internal fun LaunchLoadingScreen(stateProvider: () -> SimUiState) {
    val progress by remember(stateProvider) {
        derivedStateOf { stateProvider().loadingProgress.coerceIn(0f, 1f) }
    }
    val stage by remember(stateProvider) {
        derivedStateOf { stateProvider().loadingStageLabel }
    }

    LaunchedEffect(Unit) {
        StartupProfiler.markLoadingUiVisible()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF221B18))
            .testTag("loading_overlay")
    ) {
        Image(
            painter = painterResource(R.drawable.launch_loading),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(116.dp)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xD919100C))))
        )
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .safeDrawingPadding()
                .padding(start = 28.dp, end = 28.dp, bottom = 18.dp)
                .widthIn(max = 640.dp)
                .fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "$stage  ${(progress * 100).roundToInt()}%",
                color = Color(0xFFFFF4E1),
                textAlign = TextAlign.Center,
                fontSize = 13.sp,
                modifier = Modifier.padding(bottom = 7.dp)
            )
            LinearProgressIndicator(
                progress = { progress },
                color = loadingAmber,
                trackColor = Color(0xFF5A3D2B),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(50))
                    .testTag("loading_progress_bar")
            )
        }
    }
}

@Composable
internal fun LaunchHomeScreen(onPlay: () -> Unit) {
    val playLabel = stringResource(R.string.launch_play)

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF141B1F))
            .testTag("launch_home")
    ) {
        Image(
            painter = painterResource(R.drawable.launch_home),
            contentDescription = null,
            contentScale = ContentScale.FillBounds,
            modifier = Modifier.fillMaxSize()
        )

        // Scale the button from the same source coordinates as the full-screen artwork.
        Box(
            modifier = Modifier
                .offset(x = maxWidth * (44f / HOME_ART_WIDTH), y = maxHeight * (195f / HOME_ART_HEIGHT))
                .size(width = maxWidth * (349f / HOME_ART_WIDTH), height = maxHeight * (84f / HOME_ART_HEIGHT))
                .clip(RoundedCornerShape(20))
                .semantics { contentDescription = playLabel }
                .testTag("launch_play")
                .clickable(role = Role.Button, onClick = onPlay)
        )
    }
}
