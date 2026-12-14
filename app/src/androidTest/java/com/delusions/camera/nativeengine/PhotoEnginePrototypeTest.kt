package com.delusions.camera.nativeengine

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.system.measureNanoTime

@RunWith(AndroidJUnit4::class)
class PhotoEnginePrototypeTest {
    @Test fun compareRustTiledCpuWithResidentGpuTexture() {
        val w = 512; val h = 512; val stride = w * 4; val size = stride * h
        val source = ByteBuffer.allocateDirect(size)
        for (i in 0 until size step 4) {
            source.put(i, 48.toByte()); source.put(i + 1, 96.toByte())
            source.put(i + 2, 144.toByte()); source.put(i + 3, 255.toByte())
        }
        val cpu = ByteBuffer.allocateDirect(size)
        cpu.put(source.duplicate().apply { position(0) }).position(0)
        assertEquals(2, NativePhotoEngine.nativeVersion())
        val cpuNs = measureNanoTime {
            assertEquals(0, NativePhotoEngine.nativeApplyExposureTiled(cpu, w, h, stride, 1.5f, 0))
        }
        val gpu = GpuTextureSession(w, h)
        val gpuNs: Long
        val result = try {
            gpuNs = measureNanoTime {
                gpu.upload(source)
                gpu.applyExposure(1.25f)
                gpu.applyExposure(1.2f)
            }
            gpu.readback()
        } finally { gpu.close() }
        for (i in 0 until size step 4) {
            assertTrue(abs((cpu.get(i).toInt() and 255) - (result.get(i).toInt() and 255)) <= 1)
            assertTrue(abs((cpu.get(i + 1).toInt() and 255) - (result.get(i + 1).toInt() and 255)) <= 1)
            assertTrue(abs((cpu.get(i + 2).toInt() and 255) - (result.get(i + 2).toInt() and 255)) <= 1)
            assertEquals(255, result.get(i + 3).toInt() and 255)
        }
        Log.i("DelusionsRustBench", "512x512 cpu_tiled_ns=$cpuNs gpu_upload_two_passes_ns=$gpuNs (readback excluded)")
    }
}
