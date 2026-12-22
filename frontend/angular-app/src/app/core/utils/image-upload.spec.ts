import { describe, expect, it } from 'vitest';
import { MAX_IMAGE_BYTES, validateImageFile } from './image-upload';

describe('validateImageFile', () => {
  it('accepts png, jpeg and webp under the size limit', () => {
    for (const type of ['image/png', 'image/jpeg', 'image/webp']) {
      expect(validateImageFile({ type, size: 1024 })).toBeNull();
    }
  });

  it('rejects SVG and non-image types', () => {
    expect(validateImageFile({ type: 'image/svg+xml', size: 100 })).toBe('type');
    expect(validateImageFile({ type: 'text/html', size: 100 })).toBe('type');
    expect(validateImageFile({ type: '', size: 100 })).toBe('type');
  });

  it('rejects files larger than the limit', () => {
    expect(validateImageFile({ type: 'image/png', size: MAX_IMAGE_BYTES + 1 })).toBe('size');
    expect(validateImageFile({ type: 'image/png', size: MAX_IMAGE_BYTES })).toBeNull();
  });
});
