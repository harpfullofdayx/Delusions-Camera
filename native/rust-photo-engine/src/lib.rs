//! Experimental native pixel-buffer core for DELUSIONS.
//!
//! This crate intentionally has no Android or GPU dependency yet. It establishes
//! a small, testable buffer API before adding JNI / AHardwareBuffer interop.

/// Validate a tightly packed RGBA8 image and return its byte length.
pub fn rgba8_len(width: u32, height: u32) -> Option<usize> {
    let pixels = (width as usize).checked_mul(height as usize)?;
    pixels.checked_mul(4)
}

/// Apply an in-place exposure multiplier to a tightly packed RGBA8 buffer.
///
/// Alpha is preserved. This is a plumbing/benchmark primitive, not a production Look.
pub fn apply_exposure_rgba8(
    pixels: &mut [u8],
    width: u32,
    height: u32,
    exposure: f32,
) -> Result<(), &'static str> {
    let expected = rgba8_len(width, height).ok_or("image dimensions overflow")?;
    if pixels.len() != expected {
        return Err("buffer length does not match dimensions");
    }
    if !exposure.is_finite() || exposure < 0.0 {
        return Err("exposure must be finite and non-negative");
    }

    let (rgba_pixels, _remainder) = pixels.as_chunks_mut::<4>();
    for px in rgba_pixels {
        px[0] = ((px[0] as f32 * exposure).round().clamp(0.0, 255.0)) as u8;
        px[1] = ((px[1] as f32 * exposure).round().clamp(0.0, 255.0)) as u8;
        px[2] = ((px[2] as f32 * exposure).round().clamp(0.0, 255.0)) as u8;
        // Alpha is deliberately unchanged.
    }
    Ok(())
}

/// C ABI smoke-test entry point. Returns 0 on success and -1 on invalid input.
///
/// # Safety
/// `data` must point to a writable allocation of at least `data_len` bytes that
/// remains valid and exclusively borrowed for the duration of this call.
#[no_mangle]
pub unsafe extern "C" fn delusions_rgba8_apply_exposure(
    data: *mut u8,
    data_len: usize,
    width: u32,
    height: u32,
    exposure: f32,
) -> i32 {
    if data.is_null() {
        return -1;
    }
    let pixels = std::slice::from_raw_parts_mut(data, data_len);
    match apply_exposure_rgba8(pixels, width, height, exposure) {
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
    fn rejects_wrong_buffer_size() {
        let mut pixels = [0; 4];
        assert!(apply_exposure_rgba8(&mut pixels, 2, 1, 1.0).is_err());
    }

    #[test]
    fn rejects_invalid_exposure() {
        let mut pixels = [0; 4];
        assert!(apply_exposure_rgba8(&mut pixels, 1, 1, f32::NAN).is_err());
    }
}
