/**
 * Security headers and reverse-proxy configuration for the Angular SSR server.
 *
 * CSP overrides are validated so a misconfigured environment variable cannot inject
 * additional directives or weaken the policy silently. The policy stays Report-Only
 * until Angular SSR/hydration and analytics can run without inline scripts.
 */
export const CSP_REPORT_ONLY_HEADER = 'Content-Security-Policy-Report-Only';

export const DEFAULT_CONNECT_SRC: readonly string[] = [
  "'self'",
  'https://api.othmanechaikhi.cv',
  'https://cloud.umami.is',
  'https://api-gateway.umami.dev',
];

export const DEFAULT_SCRIPT_SRC: readonly string[] = [
  "'self'",
  "'unsafe-inline'",
  'https://cloud.umami.is',
];

const HTTPS_OR_WSS_ORIGIN = /^(https|wss):\/\/([a-z0-9](?:[a-z0-9.-]*[a-z0-9])?)(?::(\d{1,5}))?$/i;
const HTTPS_ORIGIN = /^https:\/\/([a-z0-9](?:[a-z0-9.-]*[a-z0-9])?)(?::(\d{1,5}))?$/i;
const HTTP_LOOPBACK_ORIGIN = /^http:\/\/(localhost|127\.0\.0\.1)(?::(\d{1,5}))?$/i;
const SCRIPT_KEYWORDS = new Set(["'self'", "'unsafe-inline'", "'strict-dynamic'", "'none'"]);
const CONNECT_KEYWORDS = new Set(["'self'", "'none'"]);

function hasValidPort(port: string | undefined): boolean {
  if (port === undefined) {
    return true;
  }
  const numeric = Number(port);
  return numeric >= 1 && numeric <= 65535;
}

function validateConnectSource(token: string): string {
  if (CONNECT_KEYWORDS.has(token)) {
    return token;
  }
  const secureOrigin = HTTPS_OR_WSS_ORIGIN.exec(token);
  if (secureOrigin && hasValidPort(secureOrigin[3])) {
    return token;
  }
  const loopback = HTTP_LOOPBACK_ORIGIN.exec(token);
  if (loopback && hasValidPort(loopback[2])) {
    return token;
  }
  throw new Error(
    `Invalid CSP_CONNECT_SRC source "${token}": only 'self', 'none', https://, wss://, or http://localhost origins are allowed.`,
  );
}

function validateScriptSource(token: string): string {
  if (SCRIPT_KEYWORDS.has(token)) {
    return token;
  }
  const secureOrigin = HTTPS_ORIGIN.exec(token);
  if (secureOrigin && hasValidPort(secureOrigin[2])) {
    return token;
  }
  throw new Error(
    `Invalid CSP_SCRIPT_SRC source "${token}": only 'self', 'unsafe-inline', 'strict-dynamic', 'none', or https:// origins are allowed.`,
  );
}

function resolveSources(
  raw: string | undefined,
  defaults: readonly string[],
  directive: string,
  validate: (token: string) => string,
): string[] {
  const value = raw?.trim();
  if (!value) {
    return [...defaults];
  }
  const tokens = value.split(/[\s,]+/).filter(Boolean);
  if (tokens.length === 0) {
    throw new Error(`Invalid ${directive}: no valid sources were provided.`);
  }
  const validated = tokens.map(validate);
  if (validated.includes("'none'") && validated.length > 1) {
    throw new Error(`Invalid ${directive}: 'none' cannot be combined with other sources.`);
  }
  return Array.from(new Set(validated));
}

export function buildContentSecurityPolicy(
  env: Record<string, string | undefined>,
): string {
  const scriptSrc = resolveSources(
    env['CSP_SCRIPT_SRC'],
    DEFAULT_SCRIPT_SRC,
    'CSP_SCRIPT_SRC',
    validateScriptSource,
  );
  const connectSrc = resolveSources(
    env['CSP_CONNECT_SRC'],
    DEFAULT_CONNECT_SRC,
    'CSP_CONNECT_SRC',
    validateConnectSource,
  );

  return [
    "default-src 'self'",
    `script-src ${scriptSrc.join(' ')}`,
    "style-src 'self' 'unsafe-inline'",
    "img-src 'self' data: https:",
    "font-src 'self' data:",
    `connect-src ${connectSrc.join(' ')}`,
    'frame-src https://www.youtube-nocookie.com',
    "object-src 'none'",
    "base-uri 'self'",
    "form-action 'self'",
    "frame-ancestors 'none'",
  ].join('; ');
}

export function buildSecurityHeaders(
  env: Record<string, string | undefined>,
): Record<string, string> {
  return {
    'Strict-Transport-Security': 'max-age=15552000; includeSubDomains',
    'X-Content-Type-Options': 'nosniff',
    'X-Frame-Options': 'DENY',
    'Referrer-Policy': 'strict-origin-when-cross-origin',
    'Permissions-Policy': 'camera=(), microphone=(), geolocation=(), payment=()',
    'Cross-Origin-Opener-Policy': 'same-origin',
    [CSP_REPORT_ONLY_HEADER]: buildContentSecurityPolicy(env),
  };
}

/**
 * Resolves Express `trust proxy` from TRUST_PROXY.
 *
 * Defaults to one trusted hop (the TLS-terminating nginx/ingress in front of the SSR
 * server). "false"/"0" disables proxy trust; values such as "true" or arbitrary subnet
 * strings are rejected so a configuration typo cannot make Express trust spoofed
 * X-Forwarded-For / X-Forwarded-Proto headers.
 */
export function resolveTrustProxy(raw: string | undefined): number | false {
  if (raw === undefined || raw.trim() === '') {
    return 1;
  }
  const value = raw.trim().toLowerCase();
  if (value === 'false' || value === '0') {
    return false;
  }
  if (/^[1-9]\d?$/.test(value)) {
    const hops = Number(value);
    if (hops >= 1 && hops <= 10) {
      return hops;
    }
  }
  throw new Error(
    'Invalid TRUST_PROXY: expected "false" or a positive hop count between 1 and 10 (e.g. "1" behind a single reverse proxy).',
  );
}
