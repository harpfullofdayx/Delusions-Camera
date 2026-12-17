package com.delusions.camera.state

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.delusions.camera.look.Look

/** Artistic Look selection. Applied to the preview and to saved photos. */
@Stable
class LookState {
    var look by mutableStateOf(Look.NONE)
}
