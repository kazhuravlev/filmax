package com.filmax.feature.player.tv

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.LifecycleStartEffect

@Composable
internal fun TvPlayer(session: TvPlayerSession, modifier: Modifier = Modifier) {
    LifecycleStartEffect(session.player) {
        onStopOrDispose { session.player.pause() }
    }
    Ui2PlayerUi.Content(session, modifier)
}
