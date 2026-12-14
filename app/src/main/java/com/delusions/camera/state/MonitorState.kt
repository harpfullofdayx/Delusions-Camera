package com.delusions.camera.state

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Monitoring tools. Preview only; the photo pipeline never receives this object. */
class MonitorState {
    var falseColor by mutableStateOf(false)
}
