//! Experimental native pixel-buffer core for DELUSIONS.
//!
//! The crate exposes a checked RGBA8 processing API and a JNI bridge that operates
//! directly on a caller-owned direct ByteBuffer. It does not allocate or copy the
//! image buffer in the JNI path.

use jni::objects::{JByteBuffer, JClass};
use jni::sys::{jfloat, jint};
use jni::JNIEnv;

/// Validate packed RGBA8 dimensions and return the required byte length.
pub fn rgba8_len(width: u32, height: u32) -> Option<usize> {
    if width == 0 || height == 0 {
        return None;
    }
    let pixels = (width as usize).checked_mul(height as usize)?;
    pixels.checked_mul(4)
}

/// Apply an exposure multiplier to a tightly packed RGBA8 buffer in place.
pub fn apply_exposure_rgba8(
    pixels: &mut [u8],
    width: u32,
    height: u32,
    exposure: f32,
) -> Result<(), &'static str> {
    let row_stride = (width as usize)
        .checked_mul(4)
        .ok_or("image dimensions overflow")?;
    apply_exposure_rgba8_strided(pixels, width, height, row_stride, exposure)
}

/// Apply exposure to an RGBA8 image with an explicit row stride.
///
/// The stride is in bytes and may exceed width * 4. Padding bytes remain untouched.
pub fn apply_exposure_rgba8_strided(
    pixels: &mut [u8],
    width: u32,
    height: u32,
    row_stride: usize,
    exposure: f32,
) -> Result<(), &'static str> {
    if width == 0 || height == 0 {
        return Err("image dimensions must be non-zero");
    }

    let row_bytes = (width as usize)
        .checked_mul(4)
        .ok_or("image dimensions overflow")?;
    if row_stride < row_bytes {
        return Err("row stride is smaller than RGBA row width");
    }

    let required_len = row_stride
        .checked_mul(height as usize - 1)
        .and_then(|offset| offset.checked_add(row_bytes))
        .ok_or("image dimensions overflow")?;
    if pixels.len() < required_len {
        return Err("buffer is smaller than dimensions and row stride");
    }
    if !exposure.is_finite() || exposure < 0.0 {
        return Err("exposure must be finite and non-negative");
    }

    for y in 0..height as usize {
        let row_start = y * row_stride;
        let row = &mut pixels[row_start..row_start + row_bytes];
        let (rgba_pixels, _remainder) = row.as_chunks_mut::<4>();
        for px in rgba_pixels {
            px[0] = ((px[0] as f32 * exposure).round().clamp(0.0, 255.0)) as u8;
            px[1] = ((px[1] as f32 * exposure).round().clamp(0.0, 255.0)) as u8;
            px[2] = ((px[2] as f32 * exposure).round().clamp(0.0, 255.0)) as u8;
            // Alpha is deliberately unchanged.
        }
    }
    Ok(())
}

/// JNI smoke test. The Kotlin declaration is a static external method on
/// com.delusions.camera.nativeengine.NativePhotoEngine.
#[no_mangle]
pub extern "system" fn Java_com_delusions_camera_nativeengine_NativePhotoEngine_nativeVersion(
    _env: JNIEnv,
    _class: JClass,
) -> jint {
    1
}

/// Process a direct RGBA8 ByteBuffer in place without copying its pixel data.
///
/// Returns 0 on success, -1 for invalid dimensions/stride/data, and -2 when the
/// supplied object is not a usable direct ByteBuffer.
#[no_mangle]
pub extern "system" fn Java_com_delusions_camera_nativeengine_NativePhotoEngine_nativeApplyExposure(
    mut env: JNIEnv,
    _class: JClass,
    buffer: JByteBuffer,
    width: jint,
    height: jint,
    row_stride: jint,
    exposure: jfloat,
) -> jint {
    if width <= 0 || height <= 0 || row_stride <= 0 {
        return -1;
    }

    let address = match env.get_direct_buffer_address(&buffer) {
        Ok(address) if !address.is_null() => address,
        _ => return -2,
    };
    let capacity = match env.get_direct_buffer_capacity(&buffer) {
        Ok(capacity) => capacity,
        Err(_) => return -2,
    };

    // The address and capacity are provided by the JVM for this direct buffer.
    // The caller must not access the buffer concurrently during this call.
    let pixels = unsafe { std::slice::from_raw_parts_mut(address, capacity) };
    match apply_exposure_rgba8_strided(
        pixels,
        width as u32,
        height as u32,
        row_stride as usize,
        exposure,
    ) {
        Ok(()) => 0,
        Err(_) => -1,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn exposure_changes_rgb_and_preserves_alpha() {
        let mut pixels = [100, 80, 40, 77, 20, 40, 60, 99];
        apply_exposure_rgba8(&mut pixels, 2, 1, 2.0).unwrap();
        assert_eq!(pixels, [200, 160, 80, 77, 40, 80, 120, 99]);
    }

    #[test]
    fn exposure_clamps_channels() {
        let mut pixels = [200, 100, 50, 255];
        apply_exposure_rgba8(&mut pixels, 1, 1, 2.0).unwrap();
        assert_eq!(pixels, [255, 200, 100, 255]);
    }

    #[test]
    fn strided_rows_preserve_padding() {
        let mut pixels = [0; 24];
        pixels[..12].copy_from_slice(&[10, 20, 30, 40, 50, 60, 70, 80, 201, 202, 203, 204]);
        pixels[12..].copy_from_slice(&[1, 2, 3, 4, 5, 6, 7, 8, 205, 206, 207, 208]);

        apply_exposure_rgba8_strided(&mut pixels, 2, 2, 12, 2.0).unwrap();

        assert_eq!(
            &pixels[..12],
            &[20, 40, 60, 40, 100, 120, 140, 80, 201, 202, 203, 204]
        );
        assert_eq!(
            &pixels[12..],
            &[2, 4, 6, 4, 10, 12, 14, 8, 205, 206, 207, 208]
        );
    }

    #[test]
    fn rejects_wrong_buffer_size() {
        let mut pixels = [0; 4];
        assert!(apply_exposure_rgba8(&mut pixels, 2, 1, 1.0).is_err());
    }

    #[test]
    fn rejects_invalid_exposure() {
        let mut pixels = [0; 4];
        assert!(apply_exposure_rgba8(&mut pixels, 1, 1, f32::NAN).is_err());
    }

    #[test]
    fn rejects_invalid_stride() {
        let mut pixels = [0; 8];
        assert!(apply_exposure_rgba8_strided(&mut pixels, 2, 1, 7, 1.0).is_err());
    }
}
