package com.delusions.camera.preview

import com.delusions.camera.look.ImageAdjustments
import com.delusions.camera.look.Look
import org.junit.Assert.assertTrue
import org.junit.Test

class PreviewShadersTest {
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
