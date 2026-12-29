package com.delusions.camera.preview

import com.delusions.camera.look.ImageAdjustments
import com.delusions.camera.look.Look
import org.junit.Assert.assertTrue
import org.junit.Test

class PreviewShadersTest {
    @Test
    fun handleLookPreservesOriginalAgslParametersAndTripCategory() {
        val source = PreviewShaders.build(Look.HANDLE, false)

        assertTrue(Look.HANDLE.category.name == "TRIP")
        assertTrue(source.contains("uniform float intensity;"))
        assertTrue(source.contains("float3(0.004, 0.006, 0.012)"))
        assertTrue(source.contains("float3(0.20, 0.34, 0.53)"))
        assertTrue(source.contains("float3(0.40, 0.55, 0.73)"))
        assertTrue(source.contains("smoothstep(0.035, 0.19, redDominance)"))
        assertTrue(source.contains("handleHash(floor(effectCoord * 1.7) + 19.0)"))
        assertTrue(source.contains("mapped += grain * 0.045;"))
        assertTrue(source.contains("mapped += fineGrain * 0.018;"))
    }


    @Test
    fun redLookPreservesSourceRedChannel() {
        val source = PreviewShaders.build(Look.RED, false)

        assertTrue(source.contains("o = float3(c.r, 0.0, 0.0);"))
    }

    @Test
    fun toneAdjustmentsUseTheCpuLumaBasisAndTintFormula() {
        val source = PreviewShaders.build(
            Look.NONE,
            false,
            ImageAdjustments(
                exposure = 1f,
                tint = 1f,
                shadows = 0.5f,
                highlights = 0.5f
            )
        )

        val lumaIndex = source.indexOf("float adjustmentLum = dot(o")
        val exposureIndex = source.indexOf("o = (o *")
        val tintIndex = source.indexOf("o += float3(0.03000, 0.05500, 0.02500)")
        val liftIndex = source.indexOf("adjustmentLum) * 0.22")

        assertTrue("Adjustment luma must be sampled before exposure", lumaIndex >= 0 && lumaIndex < exposureIndex)
        assertTrue("Tint must match the CPU red/green/blue offsets", tintIndex > exposureIndex)
        assertTrue("Shadows and highlights must use the pre-adjustment luma", liftIndex > tintIndex)
    }
}
