import { describe, it, expect } from 'vitest';
import { extractSafeYouTubeEmbedUrl, isSafeHttpUrl } from './url-security';

describe('url-security', () => {
  describe('extractSafeYouTubeEmbedUrl', () => {
    it('should convert standard watch URLs to youtube-nocookie embed URLs', () => {
      expect(extractSafeYouTubeEmbedUrl('https://www.youtube.com/watch?v=dQw4w9WgXcQ')).toBe(
        'https://www.youtube-nocookie.com/embed/dQw4w9WgXcQ?rel=0'
      );
    });

    it('should convert youtu.be short URLs to youtube-nocookie embed URLs', () => {
      expect(extractSafeYouTubeEmbedUrl('https://youtu.be/dQw4w9WgXcQ')).toBe(
        'https://www.youtube-nocookie.com/embed/dQw4w9WgXcQ?rel=0'
      );
    });

    it('should accept valid embed URLs and normalize to youtube-nocookie', () => {
      expect(extractSafeYouTubeEmbedUrl('https://www.youtube.com/embed/dQw4w9WgXcQ')).toBe(
        'https://www.youtube-nocookie.com/embed/dQw4w9WgXcQ?rel=0'
      );
    });

    it('should reject javascript:, http:, and untrusted domains', () => {
      expect(extractSafeYouTubeEmbedUrl('javascript:alert(1)')).toBeNull();
      expect(extractSafeYouTubeEmbedUrl('http://www.youtube.com/watch?v=dQw4w9WgXcQ')).toBeNull();
      expect(extractSafeYouTubeEmbedUrl('https://evil.example.com/embed/dQw4w9WgXcQ')).toBeNull();
      expect(extractSafeYouTubeEmbedUrl('https://www.youtube.com/watch?v=invalid')).toBeNull();
    });
  });

  describe('isSafeHttpUrl', () => {
    it('should allow https and http URLs and reject javascript/data schemes', () => {
      expect(isSafeHttpUrl('https://github.com/othmane-chaikhi')).toBe(true);
      expect(isSafeHttpUrl('http://localhost:4200')).toBe(true);
      expect(isSafeHttpUrl('javascript:alert(1)')).toBe(false);
      expect(isSafeHttpUrl('data:text/html,<script>alert(1)</script>')).toBe(false);
    });
  });
});
