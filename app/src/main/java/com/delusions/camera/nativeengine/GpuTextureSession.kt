package com.delusions.camera.nativeengine

import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES31
import android.opengl.GLES30
import android.hardware.HardwareBuffer
import androidx.opengl.EGLExt
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Isolated GLES 3.1 compute prototype.
 *
 * RGBA8 Bitmap bytes are already laid out as RGBA on Android's little-endian
 * ARGB_8888 storage. Reinterpreting each four-byte pixel as R32UI removes the
 * previous per-pixel CPU pack/unpack loops while preserving the shader layout.
 */
internal class GpuTextureSession(private val width: Int, private val height: Int) : AutoCloseable {
    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var context: EGLContext = EGL14.EGL_NO_CONTEXT
    private var surface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var texture = 0
    private var dissolveTexture = 0
    private var framebuffer = 0
    private var program = 0
    private var dissolveProgram = 0
    private var pixelPackBuffer = 0
    private var hardwareTexture = 0
    private var hardwareOutputTexture = 0
    private var hardwareProgram = 0
    private var closed = false
    var supportsHardwareBuffer: Boolean = false
        private set
    var glesVersion: String = ""
        private set
    var glesRenderer: String = ""
        private set
    var glesVendor: String = ""
        private set

    init {
        require(width > 0 && height > 0)
        require(ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN) {
            "R32UI raw RGBA path requires little-endian storage"
        }
        createContext()
        glesVersion = GLES31.glGetString(GLES31.GL_VERSION).orEmpty()
        glesRenderer = GLES31.glGetString(GLES31.GL_RENDERER).orEmpty()
        glesVendor = GLES31.glGetString(GLES31.GL_VENDOR).orEmpty()
        val eglExtensions = EGL14.eglQueryString(display, EGL14.EGL_EXTENSIONS).orEmpty()
        val glExtensions = GLES31.glGetString(GLES31.GL_EXTENSIONS).orEmpty()
        supportsHardwareBuffer =
            eglExtensions.contains("EGL_ANDROID_image_native_buffer") &&
                eglExtensions.contains("EGL_ANDROID_get_native_client_buffer") &&
                eglExtensions.contains("EGL_KHR_image_base") &&
                glExtensions.contains("GL_OES_EGL_image")
        check(glesVersion.contains("OpenGL ES 3.1") || glesVersion.contains("OpenGL ES 3.2")) {
            "GLES 3.1 required, got $glesVersion"
        }
        texture = createTexture()
        framebuffer = createFramebuffer()
        program = createProgram()
        pixelPackBuffer = createPixelPackBuffer()
    }

    fun upload(rgba: ByteBuffer) {
        ensureOpen()
        require(rgba.isDirect && rgba.remaining() >= byteCount())
        current()
        val src = rgba.duplicate().order(ByteOrder.nativeOrder()).apply { position(0) }
        GLES31.glBindTexture(GLES31.GL_TEXTURE_2D, texture)
        GLES31.glTexSubImage2D(
            GLES31.GL_TEXTURE_2D, 0, 0, 0, width, height,
            GLES31.GL_RED_INTEGER, GLES31.GL_UNSIGNED_INT, src
        )
        // Commands in one GL context are ordered. The first dependent operation
        // or readback provides the required synchronization; avoid a global stall.
        checkGl("upload raw RGBA8 → R32UI")
    }

    fun applyExposure(exposure: Float) {
        ensureOpen()
        require(exposure.isFinite() && exposure >= 0f)
        current()
        GLES31.glUseProgram(program)
        GLES31.glUniform1i(GLES31.glGetUniformLocation(program, "uMode"), 0)
        GLES31.glUniform1f(GLES31.glGetUniformLocation(program, "uExposure"), exposure)
        GLES31.glBindImageTexture(0, texture, 0, false, 0, GLES31.GL_READ_WRITE, GLES31.GL_R32UI)
        GLES31.glDispatchCompute((width + 15) / 16, (height + 15) / 16, 1)
        GLES31.glMemoryBarrier(
            GLES31.GL_SHADER_IMAGE_ACCESS_BARRIER_BIT or
                GLES31.GL_TEXTURE_FETCH_BARRIER_BIT or
                GLES31.GL_FRAMEBUFFER_BARRIER_BIT
        )
        // Keep the memory barrier; defer completion waits to the consuming operation.
        checkGl("exposure compute")
    }

    fun applyGrey() {
        ensureOpen()
        current()
        GLES31.glUseProgram(program)
        GLES31.glUniform1i(GLES31.glGetUniformLocation(program, "uMode"), 1)
        GLES31.glBindImageTexture(0, texture, 0, false, 0, GLES31.GL_READ_WRITE, GLES31.GL_R32UI)
        GLES31.glDispatchCompute((width + 15) / 16, (height + 15) / 16, 1)
        GLES31.glMemoryBarrier(
            GLES31.GL_SHADER_IMAGE_ACCESS_BARRIER_BIT or
                GLES31.GL_TEXTURE_FETCH_BARRIER_BIT or
                GLES31.GL_FRAMEBUFFER_BARRIER_BIT
        )
        // Keep the memory barrier; defer completion waits to the consuming operation.
        checkGl("GREY compute")
    }


    /** DISSOLVE: neighborhood-aware, multi-scale procedural breakup. Uses ping-pong images to avoid read/write races. */
    fun applyDissolve() {
        ensureOpen()
        current()
        if (dissolveTexture == 0) dissolveTexture = createTexture()
        if (dissolveProgram == 0) dissolveProgram = createDissolveProgram()
        GLES31.glUseProgram(dissolveProgram)
        GLES31.glUniform2i(GLES31.glGetUniformLocation(dissolveProgram, "uSize"), width, height)
        GLES31.glUniform1i(
            GLES31.glGetUniformLocation(dissolveProgram, "uRadius"),
            (minOf(width, height) / 220).coerceAtLeast(2)
        )
        GLES31.glUniform1f(
            GLES31.glGetUniformLocation(dissolveProgram, "uCell"),
            (minOf(width, height).toFloat() / 42f).coerceAtLeast(5f)
        )
        GLES31.glBindImageTexture(0, texture, 0, false, 0, GLES31.GL_READ_ONLY, GLES31.GL_R32UI)
        GLES31.glBindImageTexture(1, dissolveTexture, 0, false, 0, GLES31.GL_WRITE_ONLY, GLES31.GL_R32UI)
        GLES31.glDispatchCompute((width + 15) / 16, (height + 15) / 16, 1)
        GLES31.glMemoryBarrier(
            GLES31.GL_SHADER_IMAGE_ACCESS_BARRIER_BIT or
                GLES31.GL_TEXTURE_FETCH_BARRIER_BIT or
                GLES31.GL_FRAMEBUFFER_BARRIER_BIT
        )
        checkGl("DISSOLVE compute")
        val previous = texture
        texture = dissolveTexture
        dissolveTexture = previous
    }

    fun readback(output: ByteBuffer) {
        ensureOpen()
        require(output.isDirect && output.remaining() >= byteCount())
        current()
        GLES31.glBindFramebuffer(GLES31.GL_FRAMEBUFFER, framebuffer)
        attachTextureToFramebuffer(texture)
        GLES31.glReadPixels(
            0, 0, width, height,
            GLES31.GL_RED_INTEGER, GLES31.GL_UNSIGNED_INT, output
        )
        // glReadPixels to client memory is synchronous with preceding framebuffer work.
        // A trailing glFinish would wait a second time without adding correctness.
        checkGl("R32UI readback")
    }

    data class HardwareBufferTimings(
        val importNs: Long,
        val computeNs: Long,
        val readbackNs: Long
    )

    /**
     * Imports an ImageReader HardwareBuffer as an EGLImage-backed GLES texture.
     * This route avoids glTexSubImage2D; the source Bitmap-to-HardwareBuffer
     * render is measured by the caller as a separate stage.
     */
    fun processHardwareBuffer(
        hardwareBuffer: HardwareBuffer,
        output: ByteBuffer
    ): HardwareBufferTimings {
        ensureOpen()
        require(supportsHardwareBuffer) { "Required EGL/GL HardwareBuffer extensions are unavailable" }
        require(output.isDirect && output.remaining() >= byteCount())
        current()

        val importStart = System.nanoTime()
        val eglImage = EGLExt.eglCreateImageFromHardwareBuffer(display, hardwareBuffer)
            ?: error("Could not import HardwareBuffer as EGLImage")
        try {
            if (hardwareTexture == 0) {
                val ids = IntArray(1)
                GLES31.glGenTextures(1, ids, 0)
                hardwareTexture = ids[0]
                check(hardwareTexture != 0) { "Could not allocate HardwareBuffer texture" }
            }
            GLES31.glBindTexture(GLES31.GL_TEXTURE_2D, hardwareTexture)
            GLES31.glTexParameteri(GLES31.GL_TEXTURE_2D, GLES31.GL_TEXTURE_MIN_FILTER, GLES31.GL_NEAREST)
            GLES31.glTexParameteri(GLES31.GL_TEXTURE_2D, GLES31.GL_TEXTURE_MAG_FILTER, GLES31.GL_NEAREST)
            GLES31.glTexParameteri(GLES31.GL_TEXTURE_2D, GLES31.GL_TEXTURE_WRAP_S, GLES31.GL_CLAMP_TO_EDGE)
            GLES31.glTexParameteri(GLES31.GL_TEXTURE_2D, GLES31.GL_TEXTURE_WRAP_T, GLES31.GL_CLAMP_TO_EDGE)
            EGLExt.glEGLImageTargetTexture2DOES(GLES31.GL_TEXTURE_2D, eglImage)
            checkGl("HardwareBuffer EGLImage import")
            val importNs = System.nanoTime() - importStart

            if (hardwareOutputTexture == 0) hardwareOutputTexture = createTexture()
            GLES31.glBindFramebuffer(GLES31.GL_FRAMEBUFFER, framebuffer)
            attachTextureToFramebuffer(hardwareOutputTexture)
            check(
                GLES31.glCheckFramebufferStatus(GLES31.GL_FRAMEBUFFER) ==
                    GLES31.GL_FRAMEBUFFER_COMPLETE
            ) { "HardwareBuffer output framebuffer is incomplete" }

            if (hardwareProgram == 0) hardwareProgram = createHardwareProgram()
            GLES31.glUseProgram(hardwareProgram)
            GLES31.glActiveTexture(GLES31.GL_TEXTURE0)
            GLES31.glBindTexture(GLES31.GL_TEXTURE_2D, hardwareTexture)
            GLES31.glUniform1i(GLES31.glGetUniformLocation(hardwareProgram, "uSource"), 0)
            GLES31.glBindImageTexture(
                0,
                hardwareOutputTexture,
                0,
                false,
                0,
                GLES31.GL_WRITE_ONLY,
                GLES31.GL_R32UI
            )
            val computeStart = System.nanoTime()
            GLES31.glDispatchCompute((width + 15) / 16, (height + 15) / 16, 1)
            GLES31.glMemoryBarrier(
                GLES31.GL_SHADER_IMAGE_ACCESS_BARRIER_BIT or
                    GLES31.GL_FRAMEBUFFER_BARRIER_BIT
            )
            checkGl("HardwareBuffer sampler → R32UI GREY compute")
            val computeNs = System.nanoTime() - computeStart

            val readbackStart = System.nanoTime()
            GLES31.glReadPixels(
                0,
                0,
                width,
                height,
                GLES31.GL_RED_INTEGER,
                GLES31.GL_UNSIGNED_INT,
                output
            )
            checkGl("HardwareBuffer readback")
            val readbackNs = System.nanoTime() - readbackStart
            return HardwareBufferTimings(importNs, computeNs, readbackNs)
        } finally {
            check(EGLExt.eglDestroyImageKHR(display, eglImage)) {
                "Could not destroy imported HardwareBuffer EGLImage"
            }
        }
    }

    private fun attachTextureToFramebuffer(textureId: Int) {
        GLES31.glFramebufferTexture2D(
            GLES31.GL_FRAMEBUFFER,
            GLES31.GL_COLOR_ATTACHMENT0,
            GLES31.GL_TEXTURE_2D,
            textureId,
            0
        )
    }

    /**
     * PBO + fence readback experiment. This measures a complete PBO readback,
     * including fence wait and mapped-buffer copy into the caller's buffer.
     * It is intentionally a separate path from client-memory glReadPixels.
     */
    fun readbackPbo(output: ByteBuffer) {
        ensureOpen()
        require(output.isDirect && output.remaining() >= byteCount())
        current()
        check(pixelPackBuffer != 0) { "Pixel-pack buffer is unavailable" }
        GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, pixelPackBuffer)
        var sync = 0L
        try {
            GLES31.glBindFramebuffer(GLES31.GL_FRAMEBUFFER, framebuffer)
            attachTextureToFramebuffer(texture)
            GLES30.glReadPixels(
                0, 0, width, height,
                GLES31.GL_RED_INTEGER, GLES31.GL_UNSIGNED_INT, 0
            )
            sync = GLES30.glFenceSync(GLES30.GL_SYNC_GPU_COMMANDS_COMPLETE, 0)
            check(sync != 0L) { "Could not create GPU readback fence" }
            GLES30.glFlush()

            var wait = GLES30.glClientWaitSync(
                sync,
                GLES30.GL_SYNC_FLUSH_COMMANDS_BIT,
                1_000_000_000L
            )
            var attempts = 0
            while (wait == GLES30.GL_TIMEOUT_EXPIRED && attempts < 4) {
                wait = GLES30.glClientWaitSync(sync, 0, 1_000_000_000L)
                attempts++
            }
            check(
                wait == GLES30.GL_ALREADY_SIGNALED ||
                    wait == GLES30.GL_CONDITION_SATISFIED
            ) { "GPU PBO readback fence wait failed: 0x${wait.toString(16)}" }

            val mapped = GLES30.glMapBufferRange(
                GLES30.GL_PIXEL_PACK_BUFFER,
                0,
                byteCount(),
                GLES30.GL_MAP_READ_BIT
            ) as? ByteBuffer ?: error("Could not map pixel-pack buffer")
            mapped.position(0)
            mapped.limit(byteCount())
            output.put(mapped)
            check(GLES30.glUnmapBuffer(GLES30.GL_PIXEL_PACK_BUFFER)) {
                "Pixel-pack buffer became invalid while mapped"
            }
        } finally {
            if (sync != 0L) GLES30.glDeleteSync(sync)
            GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, 0)
        }
        checkGl("PBO + fence readback")
    }

    private fun createContext() {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        check(display != EGL14.EGL_NO_DISPLAY)
        val versions = IntArray(2)
        check(EGL14.eglInitialize(display, versions, 0, versions, 1))
        check(EGL14.eglBindAPI(EGL14.EGL_OPENGL_ES_API))
        val attrs = intArrayOf(
            EGL14.EGL_RENDERABLE_TYPE, 0x0040,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_NONE
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        check(EGL14.eglChooseConfig(display, attrs, 0, configs, 0, 1, count, 0) && count[0] > 0)
        context = EGL14.eglCreateContext(
            display, configs[0], EGL14.EGL_NO_CONTEXT,
            intArrayOf(0x3098, 3, EGL14.EGL_NONE), 0
        )
        check(context != EGL14.EGL_NO_CONTEXT)
        surface = EGL14.eglCreatePbufferSurface(
            display, configs[0],
            intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0
        )
        check(surface != EGL14.EGL_NO_SURFACE)
        current()
    }

    private fun current() {
        check(EGL14.eglMakeCurrent(display, surface, surface, context))
    }

    private fun createTexture(): Int {
        val ids = IntArray(1)
        GLES31.glGenTextures(1, ids, 0)
        GLES31.glBindTexture(GLES31.GL_TEXTURE_2D, ids[0])
        GLES31.glTexStorage2D(GLES31.GL_TEXTURE_2D, 1, GLES31.GL_R32UI, width, height)
        checkGl("R32UI texture allocation")
        return ids[0]
    }

    private fun createHardwareProgram(): Int {
        val source = """#version 310 es
            layout(local_size_x=16, local_size_y=16) in;
            uniform highp sampler2D uSource;
            layout(r32ui, binding=0) uniform highp writeonly uimage2D uOutput;

            void main() {
                ivec2 p = ivec2(gl_GlobalInvocationID.xy);
                ivec2 s = textureSize(uSource, 0);
                if (p.x >= s.x || p.y >= s.y) return;

                vec4 color = texelFetch(uSource, p, 0);
                uint r = uint(floor(clamp(color.r, 0.0, 1.0) * 255.0 + 0.5));
                uint g = uint(floor(clamp(color.g, 0.0, 1.0) * 255.0 + 0.5));
                uint b = uint(floor(clamp(color.b, 0.0, 1.0) * 255.0 + 0.5));
                uint a = uint(floor(clamp(color.a, 0.0, 1.0) * 255.0 + 0.5));
                uint y = (2126u * r + 7152u * g + 722u * b + 5000u) / 10000u;
                uint packed = y | (y << 8u) | (y << 16u) | (a << 24u);
                imageStore(uOutput, p, uvec4(packed, 0u, 0u, 0u));
            }"""
        val shader = GLES31.glCreateShader(GLES31.GL_COMPUTE_SHADER)
        GLES31.glShaderSource(shader, source)
        GLES31.glCompileShader(shader)
        val ok = IntArray(1)
        GLES31.glGetShaderiv(shader, GLES31.GL_COMPILE_STATUS, ok, 0)
        check(ok[0] == GLES31.GL_TRUE) { GLES31.glGetShaderInfoLog(shader) }
        val linked = GLES31.glCreateProgram()
        GLES31.glAttachShader(linked, shader)
        GLES31.glLinkProgram(linked)
        GLES31.glGetProgramiv(linked, GLES31.GL_LINK_STATUS, ok, 0)
        GLES31.glDeleteShader(shader)
        check(ok[0] == GLES31.GL_TRUE) { GLES31.glGetProgramInfoLog(linked) }
        return linked
    }

    private fun createPixelPackBuffer(): Int {
        val ids = IntArray(1)
        GLES30.glGenBuffers(1, ids, 0)
        check(ids[0] != 0) { "Could not allocate pixel-pack buffer" }
        GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, ids[0])
        GLES30.glBufferData(
            GLES30.GL_PIXEL_PACK_BUFFER,
            byteCount(),
            null,
            GLES30.GL_STREAM_READ
        )
        GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, 0)
        checkGl("pixel-pack buffer allocation")
        return ids[0]
    }

    private fun createFramebuffer(): Int {
        val ids = IntArray(1)
        GLES31.glGenFramebuffers(1, ids, 0)
        GLES31.glBindFramebuffer(GLES31.GL_FRAMEBUFFER, ids[0])
        GLES31.glFramebufferTexture2D(
            GLES31.GL_FRAMEBUFFER, GLES31.GL_COLOR_ATTACHMENT0,
            GLES31.GL_TEXTURE_2D, texture, 0
        )
        check(GLES31.glCheckFramebufferStatus(GLES31.GL_FRAMEBUFFER) == GLES31.GL_FRAMEBUFFER_COMPLETE) {
            "R32UI framebuffer is incomplete"
        }
        return ids[0]
    }


    private fun createDissolveProgram(): Int {
        val source = """#version 310 es
            layout(local_size_x=16, local_size_y=16) in;
            layout(r32ui, binding=0) readonly uniform highp uimage2D uInput;
            layout(r32ui, binding=1) writeonly uniform highp uimage2D uOutput;
            uniform highp ivec2 uSize;
            uniform highp int uRadius;
            uniform highp float uCell;
            const vec3 LUMA = vec3(0.2126,0.7152,0.0722);
            const vec3 DISTANCE_WEIGHTS = vec3(0.30,0.59,0.11);
            float hash21(vec2 p) { return fract(sin(dot(p,vec2(127.1,311.7)))*43758.5453)*2.0-1.0; }
            float noise21(vec2 p) {
                vec2 i=floor(p); vec2 f=fract(p); f=f*f*(3.0-2.0*f);
                float a=hash21(i); float b=hash21(i+vec2(1.0,0.0));
                float c=hash21(i+vec2(0.0,1.0)); float d=hash21(i+vec2(1.0,1.0));
                return mix(mix(a,b,f.x),mix(c,d,f.x),f.y);
            }
            vec3 unpackRgb(uint packed) {
                return vec3(float(packed&255u),float((packed>>8u)&255u),float((packed>>16u)&255u))/255.0;
            }
            void main() {
                ivec2 p=ivec2(gl_GlobalInvocationID.xy);
                if(p.x>=uSize.x || p.y>=uSize.y) return;
                uint centerPacked=imageLoad(uInput,p).r;
                vec3 c=unpackRgb(centerPacked);
                float l=floor(dot(c,LUMA)*255.0+0.5)/255.0;
                ivec2 r=ivec2(uRadius);
                ivec2 offsets[8]=ivec2[8](
                    ivec2(-r.x,0),ivec2(r.x,0),ivec2(0,-r.y),ivec2(0,r.y),
                    ivec2(-r.x,-r.y),ivec2(r.x,-r.y),ivec2(-r.x,r.y),ivec2(r.x,r.y)
                );
                vec3 q[8]; vec3 meanColor=vec3(0.0);
                for(int i=0;i<8;i++) {
                    ivec2 at=clamp(p+offsets[i],ivec2(0),uSize-ivec2(1));
                    q[i]=unpackRgb(imageLoad(uInput,at).r);
                    meanColor+=q[i]*0.125;
                }
                vec3 target=q[0]; float best=1e6;
                for(int i=0;i<8;i++) {
                    vec3 delta=c-q[i];
                    float dist=dot(delta*delta,DISTANCE_WEIGHTS);
                    if(dist<best) { best=dist; target=q[i]; }
                }
                vec3 outlierDelta=c-meanColor;
                float outlier=sqrt(max(dot(outlierDelta*outlierDelta,DISTANCE_WEIGHTS),0.0));
                vec2 coord=(vec2(p)+vec2(0.5))/uCell;
                float organic=noise21(coord*0.72)*0.52
                    +noise21(coord*1.65+vec2(19.7,-8.3))*0.31
                    +noise21(coord*3.4+vec2(-4.1,13.2))*0.17;
                float patchAmount=smoothstep(-0.18,0.30,organic+outlier*1.25-0.10);
                float chromatic=smoothstep(0.055,0.28,outlier);
                float amount=clamp(patchAmount*chromatic*0.82,0.0,0.78);
                float targetL=dot(target,LUMA);
                float sourceL=dot(c,LUMA);
                float meanL=dot(meanColor,LUMA);
                float correction=(sourceL-targetL)*0.42+(l-meanL)*0.22;
                vec3 dissolved=clamp(target+vec3(correction),0.0,1.0);
                vec3 result=mix(c,dissolved,amount);
                uvec3 rgb=uvec3(round(clamp(result,0.0,1.0)*255.0));
                uint alpha=(centerPacked>>24u)&255u;
                uint packed=rgb.r|(rgb.g<<8u)|(rgb.b<<16u)|(alpha<<24u);
                imageStore(uOutput,p,uvec4(packed,0u,0u,0u));
            }"""
        val shader = GLES31.glCreateShader(GLES31.GL_COMPUTE_SHADER)
        GLES31.glShaderSource(shader, source)
        GLES31.glCompileShader(shader)
        val ok = IntArray(1)
        GLES31.glGetShaderiv(shader, GLES31.GL_COMPILE_STATUS, ok, 0)
        check(ok[0] == GLES31.GL_TRUE) { "DISSOLVE shader compile: " + GLES31.glGetShaderInfoLog(shader) }
        val linked = GLES31.glCreateProgram()
        GLES31.glAttachShader(linked, shader)
        GLES31.glLinkProgram(linked)
        GLES31.glGetProgramiv(linked, GLES31.GL_LINK_STATUS, ok, 0)
        GLES31.glDeleteShader(shader)
        check(ok[0] == GLES31.GL_TRUE) { "DISSOLVE program link: " + GLES31.glGetProgramInfoLog(linked) }
        return linked
    }

    private fun createProgram(): Int {
        val source = """#version 310 es
            layout(local_size_x=16, local_size_y=16) in;
            layout(r32ui, binding=0) uniform highp uimage2D uImage;
            uniform highp float uExposure;
            uniform highp int uMode;

            uint scaleByte(uint value, float exposure) {
                float scaled = clamp(float(value) * exposure, 0.0, 255.0);
                return uint(floor(scaled + 0.5));
            }

            void main() {
                ivec2 p = ivec2(gl_GlobalInvocationID.xy);
                ivec2 s = imageSize(uImage);
                if (p.x >= s.x || p.y >= s.y) return;

                uint packed = imageLoad(uImage, p).r;
                uint r = packed & 255u;
                uint g = (packed >> 8u) & 255u;
                uint b = (packed >> 16u) & 255u;
                uint a = (packed >> 24u) & 255u;

                if (uMode == 1) {
                    uint y = (2126u * r + 7152u * g + 722u * b + 5000u) / 10000u;
                    r = y;
                    g = y;
                    b = y;
                } else {
                    r = scaleByte(r, uExposure);
                    g = scaleByte(g, uExposure);
                    b = scaleByte(b, uExposure);
                }

                uint result = r | (g << 8u) | (b << 16u) | (a << 24u);
                imageStore(uImage, p, uvec4(result, 0u, 0u, 0u));
            }"""
        val shader = GLES31.glCreateShader(GLES31.GL_COMPUTE_SHADER)
        GLES31.glShaderSource(shader, source)
        GLES31.glCompileShader(shader)
        val ok = IntArray(1)
        GLES31.glGetShaderiv(shader, GLES31.GL_COMPILE_STATUS, ok, 0)
        check(ok[0] == GLES31.GL_TRUE) { GLES31.glGetShaderInfoLog(shader) }
        val linked = GLES31.glCreateProgram()
        GLES31.glAttachShader(linked, shader)
        GLES31.glLinkProgram(linked)
        GLES31.glGetProgramiv(linked, GLES31.GL_LINK_STATUS, ok, 0)
        GLES31.glDeleteShader(shader)
        check(ok[0] == GLES31.GL_TRUE) { GLES31.glGetProgramInfoLog(linked) }
        return linked
    }

    private fun byteCount() = Math.multiplyExact(Math.multiplyExact(width, height), 4)

    private fun checkGl(stage: String) {
        val error = GLES31.glGetError()
        check(error == GLES31.GL_NO_ERROR) {
            "GL error 0x" + error.toString(16) + " at " + stage
        }
    }

    private fun ensureOpen() = check(!closed)

    override fun close() {
        if (closed) return
        closed = true
        if (display != EGL14.EGL_NO_DISPLAY && context != EGL14.EGL_NO_CONTEXT) {
            EGL14.eglMakeCurrent(display, surface, surface, context)
            if (program != 0) GLES31.glDeleteProgram(program)
            if (dissolveProgram != 0) GLES31.glDeleteProgram(dissolveProgram)
            if (hardwareProgram != 0) GLES31.glDeleteProgram(hardwareProgram)
            if (hardwareTexture != 0) GLES31.glDeleteTextures(1, intArrayOf(hardwareTexture), 0)
            if (hardwareOutputTexture != 0) GLES31.glDeleteTextures(1, intArrayOf(hardwareOutputTexture), 0)
            if (pixelPackBuffer != 0) GLES30.glDeleteBuffers(1, intArrayOf(pixelPackBuffer), 0)
            if (framebuffer != 0) GLES31.glDeleteFramebuffers(1, intArrayOf(framebuffer), 0)
            if (texture != 0) GLES31.glDeleteTextures(1, intArrayOf(texture), 0)
            if (dissolveTexture != 0) GLES31.glDeleteTextures(1, intArrayOf(dissolveTexture), 0)
            EGL14.eglMakeCurrent(
                display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT
            )
            if (surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface)
            EGL14.eglDestroyContext(display, context)
            EGL14.eglTerminate(display)
        }
    }
}
