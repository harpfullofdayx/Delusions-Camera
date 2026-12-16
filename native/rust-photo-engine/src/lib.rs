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
}
