import {
  buildContentSecurityPolicy,
  buildSecurityHeaders,
  CSP_REPORT_ONLY_HEADER,
  DEFAULT_CONNECT_SRC,
  resolveTrustProxy,
} from './security-headers';

describe('Frontend security headers', () => {
  it('keeps the default CSP in Report-Only mode with the existing sources', () => {
    const headers = buildSecurityHeaders({});
    const csp = headers[CSP_REPORT_ONLY_HEADER];

    expect(csp).toContain("default-src 'self'");
    expect(csp).toContain("script-src 'self' 'unsafe-inline' https://cloud.umami.is");
    expect(csp).toContain(`connect-src ${DEFAULT_CONNECT_SRC.join(' ')}`);
    expect(csp).toContain("object-src 'none'");
    expect(csp).toContain("frame-ancestors 'none'");
    expect(headers['Content-Security-Policy']).toBeUndefined();
    expect(headers['X-Content-Type-Options']).toBe('nosniff');
    expect(headers['X-Frame-Options']).toBe('DENY');
  });

  it('allows overriding connect-src and script-src with validated sources', () => {
    const csp = buildContentSecurityPolicy({
      CSP_CONNECT_SRC: "'self', https://api.example.com, wss://api.example.com, http://localhost:8080",
      CSP_SCRIPT_SRC: "'self' https://cdn.example.com",
    });

    expect(csp).toContain(
      "connect-src 'self' https://api.example.com wss://api.example.com http://localhost:8080",
    );
    expect(csp).toContain("script-src 'self' https://cdn.example.com");
  });

  it('falls back to defaults for blank overrides', () => {
    const csp = buildContentSecurityPolicy({
      CSP_CONNECT_SRC: '   ',
      CSP_SCRIPT_SRC: '',
    });

    expect(csp).toContain(`connect-src ${DEFAULT_CONNECT_SRC.join(' ')}`);
    expect(csp).toContain("script-src 'self' 'unsafe-inline' https://cloud.umami.is");
  });

  it('rejects malformed or unsafe CSP_CONNECT_SRC overrides', () => {
    for (const invalid of [
      "'self'; script-src https://evil.example",
      'https://*.example.com',
      "'unsafe-inline'",
      'http://api.example.com',
      'https://api.example.com/path',
      'https://api.example.com:99999',
      "'none' 'self'",
    ]) {
      expect(() => buildContentSecurityPolicy({ CSP_CONNECT_SRC: invalid })).toThrow(/CSP_CONNECT_SRC/);
    }
  });

  it('rejects malformed or unsafe CSP_SCRIPT_SRC overrides', () => {
    for (const invalid of [
      "'unsafe-eval'",
      'http://cdn.example.com',
      'https://cdn.example.com; object-src *',
      'data:',
      'https://*.example.com',
      "'none' 'self'",
    ]) {
      expect(() => buildContentSecurityPolicy({ CSP_SCRIPT_SRC: invalid })).toThrow(/CSP_SCRIPT_SRC/);
    }
  });
});

describe('resolveTrustProxy', () => {
  it('defaults to one trusted proxy hop', () => {
    expect(resolveTrustProxy(undefined)).toBe(1);
    expect(resolveTrustProxy('')).toBe(1);
    expect(resolveTrustProxy('   ')).toBe(1);
  });

  it('supports explicit hop counts and disabling proxy trust', () => {
    expect(resolveTrustProxy('2')).toBe(2);
    expect(resolveTrustProxy('10')).toBe(10);
    expect(resolveTrustProxy('false')).toBe(false);
    expect(resolveTrustProxy('0')).toBe(false);
    expect(resolveTrustProxy(' FALSE ')).toBe(false);
  });

  it('rejects trust-all or non-numeric values', () => {
    for (const invalid of ['true', '*', 'loopback', '10.0.0.0/8', 'abc', '11', '-1', '1.5']) {
      expect(() => resolveTrustProxy(invalid)).toThrow(/TRUST_PROXY/);
    }
  });
});
