/** Raster formats only: SVG is deliberately excluded (script-capable). */
export const ALLOWED_IMAGE_TYPES: ReadonlySet<string> = new Set([
  'image/png',
  'image/jpeg',
  'image/webp'
]);

export const MAX_IMAGE_BYTES = 2 * 1024 * 1024; // 2 MB

export type ImageValidationError = 'type' | 'size';

export function validateImageFile(file: Pick<File, 'type' | 'size'>): ImageValidationError | null {
  if (!ALLOWED_IMAGE_TYPES.has(file.type)) {
    return 'type';
  }
  if (file.size > MAX_IMAGE_BYTES) {
    return 'size';
  }
  return null;
}

export function readImageAsDataUrl(file: Blob): Promise<string> {
  return new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onload = () => resolve(reader.result as string);
    reader.onerror = () => reject(reader.error ?? new Error('Unable to read file'));
    reader.readAsDataURL(file);
  });
}
