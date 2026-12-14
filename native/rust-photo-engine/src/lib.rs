//! Experimental native pixel-buffer core for DELUSIONS.
//!
//! This crate intentionally has no Android or GPU dependency yet. It establishes
//! a small, testable buffer API before adding JNI / AHardwareBuffer interop.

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

/// C ABI smoke-test entry point. Returns 0 on success and -1 on invalid input.
///
/// # Safety
/// data must point to a writable allocation of at least data_len bytes and remain
/// valid and exclusively borrowed for the duration of this call.
#[no_mangle]
pub unsafe extern "C" fn delusions_rgba8_apply_exposure(
    data: *mut u8,
    data_len: usize,
    width: u32,
    height: u32,
    row_stride: usize,
    exposure: f32,
) -> i32 {
    if data.is_null() {
        return -1;
    }
    let pixels = std::slice::from_raw_parts_mut(data, data_len);
    match apply_exposure_rgba8_strided(pixels, width, height, row_stride, exposure) {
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
