//! Experimental native pixel-buffer core for DELUSIONS.
//! JNI operates on caller-owned direct ByteBuffers; tiled processing uses scoped native threads.

use jni::objects::{JByteBuffer, JClass};
use jni::sys::{jfloat, jint};
use jni::JNIEnv;

pub fn rgba8_len(width: u32, height: u32) -> Option<usize> {
    if width == 0 || height == 0 {
        return None;
    }
    (width as usize)
        .checked_mul(height as usize)?
        .checked_mul(4)
}

fn validate(
    pixels: &[u8],
    width: u32,
    height: u32,
    stride: usize,
    exposure: f32,
) -> Result<(usize, usize), &'static str> {
    if width == 0 || height == 0 {
        return Err("zero dimensions");
    }
    let row = (width as usize)
        .checked_mul(4)
        .ok_or("dimension overflow")?;
    if stride < row {
        return Err("stride smaller than RGBA row");
    }
    let len = stride
        .checked_mul(height as usize - 1)
        .and_then(|v| v.checked_add(row))
        .ok_or("dimension overflow")?;
    if pixels.len() < len {
        return Err("buffer too small");
    }
    if !exposure.is_finite() || exposure < 0.0 {
        return Err("invalid exposure");
    }
    Ok((row, len))
}

fn expose_rows(rows: &mut [u8], row_bytes: usize, stride: usize, exposure: f32) {
    for row in rows.chunks_mut(stride) {
        let (rgba_pixels, _) = row[..row_bytes].as_chunks_mut::<4>();
        for px in rgba_pixels {
            px[0] = (px[0] as f32 * exposure).round().clamp(0.0, 255.0) as u8;
            px[1] = (px[1] as f32 * exposure).round().clamp(0.0, 255.0) as u8;
            px[2] = (px[2] as f32 * exposure).round().clamp(0.0, 255.0) as u8;
        }
    }
}

pub fn apply_grey_rgba8_strided(
    pixels: &mut [u8],
    width: u32,
    height: u32,
    stride: usize,
) -> Result<(), &'static str> {
    if width == 0 || height == 0 {
        return Err("zero dimensions");
    }
    let row = (width as usize)
        .checked_mul(4)
        .ok_or("dimension overflow")?;
    if stride < row {
        return Err("stride smaller than RGBA row");
    }
    let len = stride
        .checked_mul(height as usize - 1)
        .and_then(|v| v.checked_add(row))
        .ok_or("dimension overflow")?;
    if pixels.len() < len {
        return Err("buffer too small");
    }
    for y in 0..height as usize {
        let start = y * stride;
        for px in pixels[start..start + row].chunks_exact_mut(4) {
            let luma =
                (2126u32 * px[0] as u32 + 7152u32 * px[1] as u32 + 722u32 * px[2] as u32 + 5000)
                    / 10000;
            let value = luma.min(255) as u8;
            px[0] = value;
            px[1] = value;
            px[2] = value;
        }
    }
    Ok(())
}

#[no_mangle]
pub extern "system" fn Java_com_delusions_camera_nativeengine_NativePhotoEngine_nativeApplyGrey(
    env: JNIEnv,
    _class: JClass,
    buffer: JByteBuffer,
    width: jint,
    height: jint,
    stride: jint,
) -> jint {
    if width <= 0 || height <= 0 || stride <= 0 {
        return -1;
    }
    let address = match env.get_direct_buffer_address(&buffer) {
        Ok(p) if !p.is_null() => p,
        _ => return -2,
    };
    let capacity = match env.get_direct_buffer_capacity(&buffer) {
        Ok(n) => n,
        Err(_) => return -2,
    };
    let pixels = unsafe { std::slice::from_raw_parts_mut(address, capacity) };
    if apply_grey_rgba8_strided(pixels, width as u32, height as u32, stride as usize).is_ok() {
        0
    } else {
        -1
    }
}

/// Copies and converts an RGBA8 image using disjoint row bands. Source and
/// destination may have different row strides; padding bytes are left untouched.
pub fn apply_grey_copy_rgba8_tiled(
    source: &[u8],
    destination: &mut [u8],
    width: u32,
    height: u32,
    source_stride: usize,
    destination_stride: usize,
    requested_threads: usize,
) -> Result<(), &'static str> {
    if width == 0 || height == 0 {
        return Err("zero dimensions");
    }
    let row_bytes = (width as usize)
        .checked_mul(4)
        .ok_or("dimension overflow")?;
    if source_stride < row_bytes || destination_stride < row_bytes {
        return Err("stride smaller than RGBA row");
    }
    let source_len = source_stride
        .checked_mul(height as usize - 1)
        .and_then(|v| v.checked_add(row_bytes))
        .ok_or("dimension overflow")?;
    let destination_len = destination_stride
        .checked_mul(height as usize - 1)
        .and_then(|v| v.checked_add(row_bytes))
        .ok_or("dimension overflow")?;
    if source.len() < source_len || destination.len() < destination_len {
        return Err("buffer too small");
    }

    let workers = requested_threads.max(1).min(height as usize);
    let rows_per_worker = (height as usize).div_ceil(workers);
    std::thread::scope(|scope| {
        let mut source_remaining = &source[..source_len];
        let mut destination_remaining = &mut destination[..destination_len];
        let mut remaining_rows = height as usize;

        while remaining_rows > 0 {
            let rows = rows_per_worker.min(remaining_rows);
            let source_chunk_len = if rows == remaining_rows {
                source_remaining.len()
            } else {
                rows * source_stride
            };
            let destination_chunk_len = if rows == remaining_rows {
                destination_remaining.len()
            } else {
                rows * destination_stride
            };
            let (source_chunk, source_tail) = source_remaining.split_at(source_chunk_len);
            let (destination_chunk, destination_tail) =
                destination_remaining.split_at_mut(destination_chunk_len);
            source_remaining = source_tail;
            destination_remaining = destination_tail;
            remaining_rows -= rows;

            scope.spawn(move || {
                for y in 0..rows {
                    let source_start = y * source_stride;
                    let destination_start = y * destination_stride;
                    let source_row = &source_chunk[source_start..source_start + row_bytes];
                    let destination_row =
                        &mut destination_chunk[destination_start..destination_start + row_bytes];
                    for (source_pixel, destination_pixel) in source_row
                        .chunks_exact(4)
                        .zip(destination_row.chunks_exact_mut(4))
                    {
                        let luma = (2126u32 * source_pixel[0] as u32
                            + 7152u32 * source_pixel[1] as u32
                            + 722u32 * source_pixel[2] as u32
                            + 5000)
                            / 10000;
                        let value = luma.min(255) as u8;
                        destination_pixel[0] = value;
                        destination_pixel[1] = value;
                        destination_pixel[2] = value;
                        destination_pixel[3] = source_pixel[3];
                    }
                }
            });
        }
    });
    Ok(())
}

pub fn apply_exposure_rgba8_strided(
    pixels: &mut [u8],
    width: u32,
    height: u32,
    stride: usize,
    exposure: f32,
) -> Result<(), &'static str> {
    let (row, len) = validate(pixels, width, height, stride, exposure)?;
    expose_rows(&mut pixels[..len], row, stride, exposure);
    Ok(())
}

pub fn apply_exposure_rgba8_tiled(
    pixels: &mut [u8],
    width: u32,
    height: u32,
    stride: usize,
    exposure: f32,
    requested_threads: usize,
) -> Result<(), &'static str> {
    let (row, len) = validate(pixels, width, height, stride, exposure)?;
    let requested = if requested_threads == 0 {
        std::thread::available_parallelism()
            .map(usize::from)
            .unwrap_or(1)
    } else {
        requested_threads
    };
    let workers = requested.max(1).min(height as usize);
    if workers == 1 {
        expose_rows(&mut pixels[..len], row, stride, exposure);
        return Ok(());
    }

    let rows_per_worker = (height as usize).div_ceil(workers);
    let chunk_bytes = stride.checked_mul(rows_per_worker).ok_or("tile overflow")?;
    std::thread::scope(|scope| {
        for chunk in pixels[..len].chunks_mut(chunk_bytes) {
            scope.spawn(move || expose_rows(chunk, row, stride, exposure));
        }
    });
    Ok(())
}

#[no_mangle]
pub extern "system" fn Java_com_delusions_camera_nativeengine_NativePhotoEngine_nativeVersion(
    _env: JNIEnv,
    _class: JClass,
) -> jint {
    2
}

#[no_mangle]
pub extern "system" fn Java_com_delusions_camera_nativeengine_NativePhotoEngine_nativeApplyExposure(
    env: JNIEnv,
    _class: JClass,
    buffer: JByteBuffer,
    width: jint,
    height: jint,
    stride: jint,
    exposure: jfloat,
) -> jint {
    process(env, buffer, width, height, stride, exposure, 1)
}

#[no_mangle]
pub extern "system" fn Java_com_delusions_camera_nativeengine_NativePhotoEngine_nativeApplyExposureTiled(
    env: JNIEnv,
    _class: JClass,
    buffer: JByteBuffer,
    width: jint,
    height: jint,
    stride: jint,
    exposure: jfloat,
    threads: jint,
) -> jint {
    if threads < 0 {
        return -1;
    }
    process(
        env,
        buffer,
        width,
        height,
        stride,
        exposure,
        threads as usize,
    )
}

fn process(
    env: JNIEnv,
    buffer: JByteBuffer,
    width: jint,
    height: jint,
    stride: jint,
    exposure: jfloat,
    threads: usize,
) -> jint {
    if width <= 0 || height <= 0 || stride <= 0 {
        return -1;
    }
    let address = match env.get_direct_buffer_address(&buffer) {
        Ok(p) if !p.is_null() => p,
        _ => return -2,
    };
    let capacity = match env.get_direct_buffer_capacity(&buffer) {
        Ok(n) => n,
        Err(_) => return -2,
    };
    let pixels = unsafe { std::slice::from_raw_parts_mut(address, capacity) };
    let result = if threads == 1 {
        apply_exposure_rgba8_strided(
            pixels,
            width as u32,
            height as u32,
            stride as usize,
            exposure,
        )
    } else {
        apply_exposure_rgba8_tiled(
            pixels,
            width as u32,
            height as u32,
            stride as usize,
            exposure,
            threads,
        )
    };
    if result.is_ok() {
        0
    } else {
        -1
    }
}


fn smoothstep(edge0: f32, edge1: f32, x: f32) -> f32 {
    let t = ((x - edge0) / (edge1 - edge0)).clamp(0.0, 1.0);
    t * t * (3.0 - 2.0 * t)
}
fn dissolve_hash(x: f32, y: f32) -> f32 {
    let value = (x * 127.1 + y * 311.7).sin() * 43758.5453;\n    (value - value.floor()) * 2.0 - 1.0
}
fn dissolve_noise(x: f32, y: f32) -> f32 {
    let ix = x.floor(); let iy = y.floor();
    let fx0 = x - ix; let fy0 = y - iy;
    let fx = fx0 * fx0 * (3.0 - 2.0 * fx0);
    let fy = fy0 * fy0 * (3.0 - 2.0 * fy0);
    let a = dissolve_hash(ix, iy);
    let b = dissolve_hash(ix + 1.0, iy);
    let c = dissolve_hash(ix, iy + 1.0);
    let d = dissolve_hash(ix + 1.0, iy + 1.0);
    let top = a + (b - a) * fx;
    let bottom = c + (d - c) * fx;
    top + (bottom - top) * fy
}
fn luma(r: f32, g: f32, b: f32) -> f32 { 0.2126 * r + 0.7152 * g + 0.0722 * b }
fn sample_rgba(src: &[u8], x: usize, y: usize, width: usize, stride: usize) -> [f32; 3] {
    let i = y * stride + x * 4;
    [src[i] as f32 / 255.0, src[i+1] as f32 / 255.0, src[i+2] as f32 / 255.0]
}
pub fn apply_dissolve_rgba8(
    source: &[u8], destination: &mut [u8], width: u32, height: u32,
    source_stride: usize, destination_stride: usize, requested_threads: usize,
) -> Result<(), &'static str> {
    if width == 0 || height == 0 { return Err("zero dimensions"); }
    let w = width as usize; let h = height as usize;
    let row_bytes = w.checked_mul(4).ok_or("dimension overflow")?;
    if source_stride < row_bytes || destination_stride < row_bytes { return Err("stride smaller than RGBA row"); }
    let src_len = source_stride.checked_mul(h-1).and_then(|v| v.checked_add(row_bytes)).ok_or("dimension overflow")?;
    let dst_len = destination_stride.checked_mul(h-1).and_then(|v| v.checked_add(row_bytes)).ok_or("dimension overflow")?;
    if source.len() < src_len || destination.len() < dst_len { return Err("buffer too small"); }
    let radius = ((w.min(h) as f32 / 220.0).floor() as usize).max(2);
    let cell = (w.min(h) as f32 / 42.0).max(5.0);
    let workers = requested_threads.max(1).min(h);
    let rows_per_worker = h.div_ceil(workers);
    std::thread::scope(|scope| {
        let mut src_rest = &source[..src_len];
        let mut dst_rest = &mut destination[..dst_len];
        let mut y_base = 0usize;
        while y_base < h {
            let rows = rows_per_worker.min(h - y_base);
            let src_chunk_len = if rows == h-y_base { src_rest.len() } else { rows * source_stride };
            let dst_chunk_len = if rows == h-y_base { dst_rest.len() } else { rows * destination_stride };
            let (src_chunk, src_tail) = src_rest.split_at(src_chunk_len);
            let (dst_chunk, dst_tail) = dst_rest.split_at_mut(dst_chunk_len);
            src_rest = src_tail; dst_rest = dst_tail;
            let y_start = y_base;
            y_base += rows;
            scope.spawn(move || {
                for local_y in 0..rows {
                    let y = y_start + local_y;
                    let src_row = &src_chunk[local_y * source_stride..local_y * source_stride + row_bytes];
                    let dst_row = &mut dst_chunk[local_y * destination_stride..local_y * destination_stride + row_bytes];
                    for x in 0..w {
                        let i = x * 4;
                        let c = [src_row[i] as f32/255.0, src_row[i+1] as f32/255.0, src_row[i+2] as f32/255.0];
                        let l = (luma(c[0],c[1],c[2])*255.0).round()/255.0;
                        let coords = [
                            (x.saturating_sub(radius),y),
                            ((x+radius).min(w-1),y),
                            (x,y.saturating_sub(radius)),
                            (x,(y+radius).min(h-1)),
                            (x.saturating_sub(radius),y.saturating_sub(radius)),
                            ((x+radius).min(w-1),y.saturating_sub(radius)),
                            (x.saturating_sub(radius),(y+radius).min(h-1)),
                            ((x+radius).min(w-1),(y+radius).min(h-1))
                        ];
                        let mut neighbors = [[0.0f32;3];8];
                        let mut mean = [0.0f32;3];
                        for n in 0..8 {
                            neighbors[n] = sample_rgba(source,coords[n].0,coords[n].1,w,source_stride);
                            for ch in 0..3 { mean[ch] += neighbors[n][ch] * 0.125; }
                        }
                        let weights = [0.30f32,0.59,0.11];
                        let mut target = neighbors[0];
                        let mut best = f32::MAX;
                        for q in neighbors {
                            let mut dist = 0.0;
                            for ch in 0..3 { let d=c[ch]-q[ch]; dist += d*d*weights[ch]; }
                            if dist < best { best=dist; target=q; }
                        }
                        let mut outlier_sq = 0.0;
                        for ch in 0..3 { let d=c[ch]-mean[ch]; outlier_sq += d*d*weights[ch]; }
                        let outlier = outlier_sq.max(0.0).sqrt();
                        let px = (x as f32 + 0.5) / cell;
                        let py = (y as f32 + 0.5) / cell;
                        let organic = dissolve_noise(px*0.72,py*0.72)*0.52
                            + dissolve_noise(px*1.65+19.7,py*1.65-8.3)*0.31
                            + dissolve_noise(px*3.4-4.1,py*3.4+13.2)*0.17;
                        let patch = smoothstep(-0.18,0.30,organic+outlier*1.25-0.10);
                        let chromatic = smoothstep(0.055,0.28,outlier);
                        let amount = (patch*chromatic*0.82).clamp(0.0,0.78);
                        let target_l = luma(target[0],target[1],target[2]);
                        let source_l = luma(c[0],c[1],c[2]);
                        let mean_l = luma(mean[0],mean[1],mean[2]);
                        let correction = (source_l-target_l)*0.42+(l-mean_l)*0.22;
                        for ch in 0..3 {
                            let dissolved = (target[ch]+correction).clamp(0.0,1.0);
                            let value = (c[ch]+(dissolved-c[ch])*amount).clamp(0.0,1.0);
                            dst_row[i+ch] = (value*255.0).round().clamp(0.0,255.0) as u8;
                        }
                        dst_row[i+3] = src_row[i+3];
                    }
                }
            });
        }
    });
    Ok(())
}

// Android NDK Bitmap access. This path keeps pixels in Bitmap-owned memory and
// avoids allocating/copying through a Java DirectByteBuffer.
#[cfg(target_os = "android")]
#[repr(C)]
struct AndroidBitmapInfo {
    width: u32,
    height: u32,
    stride: u32,
    format: u32,
    flags: u32,
}

#[cfg(target_os = "android")]
const ANDROID_BITMAP_RESULT_SUCCESS: i32 = 0;
#[cfg(target_os = "android")]
const ANDROID_BITMAP_FORMAT_RGBA_8888: u32 = 1;

#[link(name = "jnigraphics")]
#[cfg(target_os = "android")]
unsafe extern "C" {
    fn AndroidBitmap_getInfo(
        env: *mut jni::sys::JNIEnv,
        bitmap: jni::sys::jobject,
        info: *mut AndroidBitmapInfo,
    ) -> i32;
    fn AndroidBitmap_lockPixels(
        env: *mut jni::sys::JNIEnv,
        bitmap: jni::sys::jobject,
        pixels: *mut *mut std::ffi::c_void,
    ) -> i32;
    fn AndroidBitmap_unlockPixels(env: *mut jni::sys::JNIEnv, bitmap: jni::sys::jobject) -> i32;
}

#[cfg(target_os = "android")]
#[no_mangle]
pub extern "system" fn Java_com_delusions_camera_nativeengine_NativePhotoEngine_nativeApplyGreyBitmap(
    env: JNIEnv,
    _class: JClass,
    input: jni::objects::JObject,
    output: jni::objects::JObject,
) -> jint {
    if input.is_null() || output.is_null() {
        return -1;
    }

    let raw_env = env.get_raw();
    let input_raw = input.as_raw();
    let output_raw = output.as_raw();
    let mut input_info = AndroidBitmapInfo {
        width: 0,
        height: 0,
        stride: 0,
        format: 0,
        flags: 0,
    };
    let mut output_info = AndroidBitmapInfo {
        width: 0,
        height: 0,
        stride: 0,
        format: 0,
        flags: 0,
    };

    let info_ok = unsafe {
        AndroidBitmap_getInfo(raw_env, input_raw, &mut input_info) == ANDROID_BITMAP_RESULT_SUCCESS
            && AndroidBitmap_getInfo(raw_env, output_raw, &mut output_info)
                == ANDROID_BITMAP_RESULT_SUCCESS
    };
    if !info_ok
        || input_info.width == 0
        || input_info.height == 0
        || input_info.width != output_info.width
        || input_info.height != output_info.height
        || input_info.format != ANDROID_BITMAP_FORMAT_RGBA_8888
        || output_info.format != ANDROID_BITMAP_FORMAT_RGBA_8888
        || input_info.stride < input_info.width.saturating_mul(4)
        || output_info.stride < output_info.width.saturating_mul(4)
    {
        return -2;
    }

    let mut input_pixels: *mut std::ffi::c_void = std::ptr::null_mut();
    let mut output_pixels: *mut std::ffi::c_void = std::ptr::null_mut();
    if unsafe { AndroidBitmap_lockPixels(raw_env, input_raw, &mut input_pixels) }
        != ANDROID_BITMAP_RESULT_SUCCESS
        || input_pixels.is_null()
    {
        return -3;
    }

    if unsafe { AndroidBitmap_lockPixels(raw_env, output_raw, &mut output_pixels) }
        != ANDROID_BITMAP_RESULT_SUCCESS
        || output_pixels.is_null()
    {
        unsafe {
            AndroidBitmap_unlockPixels(raw_env, input_raw);
        }
        return -4;
    }

    let row_bytes = input_info.width as usize * 4;
    let input_stride = input_info.stride as usize;
    let output_stride = output_info.stride as usize;
    let height = input_info.height as usize;
    let input_len = input_stride
        .checked_mul(height - 1)
        .and_then(|value| value.checked_add(row_bytes));
    let output_len = output_stride
        .checked_mul(height - 1)
        .and_then(|value| value.checked_add(row_bytes));

    let result = match (input_len, output_len) {
        (Some(input_len), Some(output_len)) => unsafe {
            let src = std::slice::from_raw_parts(input_pixels.cast::<u8>(), input_len);
            let dst = std::slice::from_raw_parts_mut(output_pixels.cast::<u8>(), output_len);
            let threads = std::thread::available_parallelism()
                .map(usize::from)
                .unwrap_or(1);
            apply_grey_copy_rgba8_tiled(
                src,
                dst,
                input_info.width,
                input_info.height,
                input_stride,
                output_stride,
                threads,
            )
        },
        _ => Err("dimension overflow"),
    };

    let output_unlock = unsafe { AndroidBitmap_unlockPixels(raw_env, output_raw) };
    let input_unlock = unsafe { AndroidBitmap_unlockPixels(raw_env, input_raw) };
    if result.is_ok()
        && output_unlock == ANDROID_BITMAP_RESULT_SUCCESS
        && input_unlock == ANDROID_BITMAP_RESULT_SUCCESS
    {
        0
    } else {
        -5
    }
}


#[cfg(target_os = "android")]
#[no_mangle]
pub extern "system" fn Java_com_delusions_camera_nativeengine_NativePhotoEngine_nativeApplyDissolveBitmap(
    env: JNIEnv, _class: JClass, input: jni::objects::JObject, output: jni::objects::JObject,
) -> jint {
    if input.is_null() || output.is_null() { return -1; }
    let raw_env = env.get_raw();
    let input_raw = input.as_raw(); let output_raw = output.as_raw();
    let mut ii = AndroidBitmapInfo { width:0,height:0,stride:0,format:0,flags:0 };
    let mut oi = AndroidBitmapInfo { width:0,height:0,stride:0,format:0,flags:0 };
    let ok = unsafe {
        AndroidBitmap_getInfo(raw_env,input_raw,&mut ii)==ANDROID_BITMAP_RESULT_SUCCESS &&
        AndroidBitmap_getInfo(raw_env,output_raw,&mut oi)==ANDROID_BITMAP_RESULT_SUCCESS
    };
    if !ok || ii.width==0 || ii.height==0 || ii.width!=oi.width || ii.height!=oi.height ||
        ii.format!=ANDROID_BITMAP_FORMAT_RGBA_8888 || oi.format!=ANDROID_BITMAP_FORMAT_RGBA_8888 ||
        ii.stride < ii.width.saturating_mul(4) || oi.stride < oi.width.saturating_mul(4) { return -2; }
    let mut ip: *mut std::ffi::c_void = std::ptr::null_mut();
    let mut op: *mut std::ffi::c_void = std::ptr::null_mut();
    if unsafe { AndroidBitmap_lockPixels(raw_env,input_raw,&mut ip) } != ANDROID_BITMAP_RESULT_SUCCESS || ip.is_null() { return -3; }
    if unsafe { AndroidBitmap_lockPixels(raw_env,output_raw,&mut op) } != ANDROID_BITMAP_RESULT_SUCCESS || op.is_null() {
        unsafe { AndroidBitmap_unlockPixels(raw_env,input_raw); } return -4;
    }
    let row_bytes=ii.width as usize*4; let h=ii.height as usize;
    let ilen=(ii.stride as usize).checked_mul(h-1).and_then(|v|v.checked_add(row_bytes));
    let olen=(oi.stride as usize).checked_mul(h-1).and_then(|v|v.checked_add(row_bytes));
    let result=match (ilen,olen) {
        (Some(il),Some(ol)) => unsafe {
            let src=std::slice::from_raw_parts(ip.cast::<u8>(),il);
            let dst=std::slice::from_raw_parts_mut(op.cast::<u8>(),ol);
            let threads=std::thread::available_parallelism().map(usize::from).unwrap_or(1);
            apply_dissolve_rgba8(src,dst,ii.width,ii.height,ii.stride as usize,oi.stride as usize,threads)
        },
        _ => Err("dimension overflow")
    };
    let ou=unsafe { AndroidBitmap_unlockPixels(raw_env,output_raw) };
    let iu=unsafe { AndroidBitmap_unlockPixels(raw_env,input_raw) };
    if result.is_ok() && ou==ANDROID_BITMAP_RESULT_SUCCESS && iu==ANDROID_BITMAP_RESULT_SUCCESS { 0 } else { -5 }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn grey_matches_delusions_integer_luma_and_preserves_alpha() {
        let mut p = [255, 0, 0, 77, 0, 255, 0, 99, 0, 0, 255, 55];
        apply_grey_rgba8_strided(&mut p, 3, 1, 12).unwrap();
        assert_eq!(p, [54, 54, 54, 77, 182, 182, 182, 99, 18, 18, 18, 55]);
    }

    #[test]
    fn tiled_grey_copy_matches_serial_and_preserves_padding() {
        let width = 3usize;
        let height = 7usize;
        let source_stride = 16usize;
        let destination_stride = 20usize;
        let mut source = vec![0u8; source_stride * (height - 1) + width * 4];
        for (index, value) in source.iter_mut().enumerate() {
            *value = (index % 251) as u8;
        }
        let mut output = vec![0xCDu8; destination_stride * (height - 1) + width * 4];
        apply_grey_copy_rgba8_tiled(
            &source,
            &mut output,
            width as u32,
            height as u32,
            source_stride,
            destination_stride,
            4,
        )
        .unwrap();

        for y in 0..height {
            for x in 0..width {
                let src = y * source_stride + x * 4;
                let dst = y * destination_stride + x * 4;
                let luma = (2126u32 * source[src] as u32
                    + 7152u32 * source[src + 1] as u32
                    + 722u32 * source[src + 2] as u32
                    + 5000)
                    / 10000;
                let value = luma as u8;
                assert_eq!(
                    &output[dst..dst + 4],
                    &[value, value, value, source[src + 3]]
                );
            }
            if y + 1 < height {
                assert!(
                    output[y * destination_stride + width * 4..(y + 1) * destination_stride]
                        .iter()
                        .all(|value| *value == 0xCD)
                );
            }
        }
    }

    #[test]
    fn exposure_preserves_alpha() {
        let mut p = [100, 80, 40, 77, 20, 40, 60, 99];
        apply_exposure_rgba8_strided(&mut p, 2, 1, 8, 2.0).unwrap();
        assert_eq!(p, [200, 160, 80, 77, 40, 80, 120, 99]);
    }

    #[test]
    fn tiled_matches_serial() {
        let mut a = vec![0u8; 17 * 13 * 4];
        for (i, v) in a.iter_mut().enumerate() {
            *v = (i % 251) as u8;
        }
        let mut b = a.clone();
        apply_exposure_rgba8_tiled(&mut b, 13, 17, 52, 1.37, 4).unwrap();
        apply_exposure_rgba8_strided(&mut a, 13, 17, 52, 1.37).unwrap();
        assert_eq!(a, b);
    }

    #[test]
    fn rejects_bad_stride_and_exposure() {
        let mut p = [0u8; 8];
        assert!(apply_exposure_rgba8_strided(&mut p, 2, 1, 7, 1.0).is_err());
        assert!(apply_exposure_rgba8_strided(&mut p, 1, 1, 4, f32::NAN).is_err());
    }

    #[test]
    fn strided_rows_preserve_padding() {
        let mut p = [
            10, 20, 30, 40, 50, 60, 70, 80, 201, 202, 203, 204, 1, 2, 3, 4, 5, 6, 7, 8, 205, 206,
            207, 208,
        ];
        apply_exposure_rgba8_strided(&mut p, 2, 2, 12, 2.0).unwrap();
        assert_eq!(&p[8..12], &[201, 202, 203, 204]);
        assert_eq!(&p[20..24], &[205, 206, 207, 208]);
    }

    #[test]
    fn dissolve_is_deterministic_and_preserves_alpha() {
        let width = 32usize;
        let height = 24usize;
        let mut source = vec![0u8; width * height * 4];
        for y in 0..height {
            for x in 0..width {
                let i = (y * width + x) * 4;
                source[i] = ((x * 13 + y * 7) % 256) as u8;
                source[i + 1] = ((x * 3 + y * 19) % 256) as u8;
                source[i + 2] = ((x * 23 + y * 5) % 256) as u8;
                source[i + 3] = ((x * 11 + y * 17) % 256) as u8;
            }
        }
        let mut serial = vec![0u8; source.len()];
        let mut parallel = vec![0u8; source.len()];
        apply_dissolve_rgba8(&source, &mut serial, width as u32, height as u32, width * 4, width * 4, 1).unwrap();
        apply_dissolve_rgba8(&source, &mut parallel, width as u32, height as u32, width * 4, width * 4, 4).unwrap();
        assert_eq!(serial, parallel);
        for i in (3..source.len()).step_by(4) {
            assert_eq!(serial[i], source[i], "alpha changed at byte {i}");
        }
        assert_ne!(serial, source, "DISSOLVE unexpectedly produced an unchanged image");
    }

    #[test]
    fn dissolve_rejects_invalid_stride_and_buffer() {
        let source = [0u8; 64];
        let mut output = [0u8; 64];
        assert!(apply_dissolve_rgba8(&source, &mut output, 4, 4, 15, 16, 2).is_err());
        assert!(apply_dissolve_rgba8(&source[..20], &mut output, 4, 4, 16, 16, 2).is_err());
    }
}
