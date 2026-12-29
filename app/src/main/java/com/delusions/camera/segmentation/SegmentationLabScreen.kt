package com.delusions.camera.segmentation

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext

private val LabBackground = Color(0xFF090909)
private val LabPanel = Color(0xFF151515)
private val LabMuted = Color(0xFF9A9A9A)
private val LabAccent = Color(0xFF8F101C)

@Composable
fun SegmentationLabScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var sourceBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var maskBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var status by remember { mutableStateOf("SELECT AN IMAGE TO BEGIN") }
    var error by remember { mutableStateOf<String?>(null) }
    var processing by remember { mutableStateOf(false) }
    var processingTimeMs by remember { mutableStateOf<Long?>(null) }
    var inputSize by remember { mutableStateOf("—") }
    var maskSize by remember { mutableStateOf("—") }
    val latestSource by rememberUpdatedState(sourceBitmap)
    val latestMask by rememberUpdatedState(maskBitmap)

    DisposableEffect(Unit) {
        onDispose {
            latestSource?.recycle()
            latestMask?.recycle()
        }
    }

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            processing = true
            error = null
            status = "RUNNING SELFIE SEGMENTATION…"
            processingTimeMs = null
            maskBitmap?.recycle()
            maskBitmap = null

            SelfieSegmentationEngine.process(
                context = context,
                uri = uri,
                onSuccess = { result ->
                    sourceBitmap?.takeIf { it !== result.source }?.recycle()
                    sourceBitmap = result.source
                    maskBitmap = result.confidenceMap
                    processingTimeMs = result.processingTimeMs
                    inputSize = "${result.inputWidth} × ${result.inputHeight}"
                    maskSize = "${result.maskWidth} × ${result.maskHeight}"
                    status = "SEGMENTATION COMPLETE"
                    processing = false
                },
                onFailure = { message ->
                    status = "SEGMENTATION FAILED"
                    error = message
                    processing = false
                }
            )
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(LabBackground)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            TextButton(onClick = onBack) {
                Text("← BACK", color = Color.White, fontWeight = FontWeight.Bold)
            }
            Text("EXPERIMENT / 01", color = LabMuted, fontSize = 10.sp, letterSpacing = 1.4.sp)
        }

        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(
                "ML SEGMENTATION LAB",
                color = Color.White,
                fontSize = 21.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.2.sp
            )
            Text(
                "SELFIE SEGMENTATION · SINGLE IMAGE MODE",
                color = LabMuted,
                fontSize = 10.sp,
                letterSpacing = 1.sp
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            Button(
                onClick = { imagePicker.launch("image/*") },
                enabled = !processing,
                colors = ButtonDefaults.buttonColors(
                    containerColor = LabAccent,
                    contentColor = Color.White
                ),
                shape = RoundedCornerShape(8.dp)
            ) {
                Text("CHOOSE IMAGE", fontWeight = FontWeight.Bold)
            }
            OutlinedButton(
                onClick = {
                    sourceBitmap?.recycle()
                    maskBitmap?.recycle()
                    sourceBitmap = null
                    maskBitmap = null
                    inputSize = "—"
                    maskSize = "—"
                    processingTimeMs = null
                    error = null
                    status = "SELECT AN IMAGE TO BEGIN"
                },
                enabled = !processing && sourceBitmap != null,
                shape = RoundedCornerShape(8.dp)
            ) {
                Text("CLEAR", color = Color.White)
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(LabPanel, RoundedCornerShape(8.dp))
                .border(1.dp, Color(0xFF292929), RoundedCornerShape(8.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(status, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                if (processing) {
                    Text("PROCESSING", color = LabAccent, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                }
            }
            if (processing) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = LabAccent,
                    trackColor = Color(0xFF303030)
                )
            }
            error?.let {
                Text(it, color = Color(0xFFFF7777), fontSize = 12.sp)
            }
        }

        PreviewPanel(
            title = "01 / SOURCE IMAGE",
            subtitle = "Input normalized for EXIF orientation · max dimension 2048 px",
            bitmap = sourceBitmap,
            placeholder = "NO IMAGE SELECTED"
        )

        PreviewPanel(
            title = "02 / CONFIDENCE MAP",
            subtitle = "White = high person confidence · black = low confidence",
            bitmap = maskBitmap,
            placeholder = if (processing) "GENERATING MASK…" else "MASK WILL APPEAR HERE"
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(LabPanel, RoundedCornerShape(8.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            Text("MODEL OUTPUT", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
            MetricRow("INPUT", inputSize)
            MetricRow("MASK", maskSize)
            MetricRow("INFERENCE", processingTimeMs?.let { "${it} ms" } ?: "—")
            Spacer(Modifier.height(2.dp))
            Text(
                "This prototype only visualizes ML Kit output. It does not modify photos, camera preview, or existing Looks.",
                color = LabMuted,
                fontSize = 11.sp,
                lineHeight = 16.sp
            )
        }
    }
}

@Composable
private fun PreviewPanel(
    title: String,
    subtitle: String,
    bitmap: Bitmap?,
    placeholder: String
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(LabPanel, RoundedCornerShape(8.dp))
            .border(1.dp, Color(0xFF292929), RoundedCornerShape(8.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Text(title, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp)
        Text(subtitle, color = LabMuted, fontSize = 10.sp)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(230.dp)
                .background(Color(0xFF080808), RoundedCornerShape(5.dp)),
            contentAlignment = Alignment.Center
        ) {
            if (bitmap != null && !bitmap.isRecycled) {
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = title,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit
                )
            } else {
                Text(placeholder, color = LabMuted, fontSize = 10.sp, letterSpacing = 1.sp)
            }
        }
    }
}

@Composable
private fun MetricRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = LabMuted, fontSize = 10.sp, letterSpacing = 0.8.sp)
        Text(value, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium)
    }
}
