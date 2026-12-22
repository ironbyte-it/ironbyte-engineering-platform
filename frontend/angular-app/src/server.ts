import {
  AngularNodeAppEngine,
  createNodeRequestHandler,
  isMainModule,
  writeResponseToNodeResponse,
} from '@angular/ssr/node';
import express from 'express';
import { join } from 'node:path';

const browserDistFolder = join(import.meta.dirname, '../browser');

const app = express();
const angularApp = new AngularNodeAppEngine();

// Do not advertise the framework, and trust the first reverse proxy (nginx / ingress)
// so that req.protocol and req.ip are correct behind TLS termination.
app.disable('x-powered-by');
app.set('trust proxy', 1);

/**
 * Content-Security-Policy is shipped in Report-Only mode first: Angular SSR/hydration
 * and the Umami snippet need inline scripts today. Watch the browser console / a report
 * endpoint for violations, then switch the header name to `Content-Security-Policy`
 * (ideally after moving to nonce-based scripts and removing 'unsafe-inline').
 */
const CSP_REPORT_ONLY = [
  "default-src 'self'",
  "script-src 'self' 'unsafe-inline' https://cloud.umami.is",
  "style-src 'self' 'unsafe-inline'",
  "img-src 'self' data: https:",
  "font-src 'self' data:",
  "connect-src 'self' https://api.othmanechaikhi.cv https://cloud.umami.is https://api-gateway.umami.dev",
  'frame-src https://www.youtube-nocookie.com',
  "object-src 'none'",
  "base-uri 'self'",
  "form-action 'self'",
  "frame-ancestors 'none'",
].join('; ');

app.use((_req, res, next) => {
  res.setHeader('Strict-Transport-Security', 'max-age=15552000; includeSubDomains');
  res.setHeader('X-Content-Type-Options', 'nosniff');
  res.setHeader('X-Frame-Options', 'DENY');
  res.setHeader('Referrer-Policy', 'strict-origin-when-cross-origin');
  res.setHeader('Permissions-Policy', 'camera=(), microphone=(), geolocation=(), payment=()');
  res.setHeader('Cross-Origin-Opener-Policy', 'same-origin');
  res.setHeader('Content-Security-Policy-Report-Only', CSP_REPORT_ONLY);
  next();
});

/**
 * Lightweight health check endpoint for Docker and Kubernetes probes.
 */
app.get('/health', (_req, res) => {
  res.setHeader('Cache-Control', 'no-store');
  res.status(200).json({ status: 'ok', service: 'engineering-portfolio-frontend' });
});

// Angular emits content-hashed file names (main-D2CLRZOA.js, chunk-XXXXXXXX.js, styles-XXXXXXXX.css).
const HASHED_ASSET = /-[A-Z0-9]{8}\.(?:js|css|woff2?)$/;

/**
 * Serve static files from /browser.
 * - hashed bundles: cached for 1 year, immutable
 * - JSON data / i18n files are NOT hashed and change on deploy: always revalidate
 * - everything else (images, favicon): 1 day
 */
app.use(
  express.static(browserDistFolder, {
    index: false,
    redirect: false,
    setHeaders: (res, filePath) => {
      if (HASHED_ASSET.test(filePath)) {
        res.setHeader('Cache-Control', 'public, max-age=31536000, immutable');
      } else if (filePath.endsWith('.json')) {
        res.setHeader('Cache-Control', 'no-cache');
      } else {
        res.setHeader('Cache-Control', 'public, max-age=86400');
      }
    },
  }),
);

/**
 * Handle all other requests by rendering the Angular application.
 */
app.use((req, res, next) => {
  angularApp
    .handle(req)
    .then((response) =>
      response ? writeResponseToNodeResponse(response, res) : next(),
    )
    .catch(next);
});

/**
 * Last-resort error handler: never leak stack traces to clients.
 */
app.use((err: unknown, _req: express.Request, res: express.Response, _next: express.NextFunction) => {
  console.error('Unhandled SSR error:', err);
  if (res.headersSent) {
    return;
  }
  res.status(500).type('text/plain').send('Internal Server Error');
});

/**
 * Start the server if this module is the main entry point, or it is ran via PM2.
 * The server listens on the port defined by the `PORT` environment variable, or defaults to 4000.
 */
if (isMainModule(import.meta.url) || process.env['pm_id']) {
  const port = process.env['PORT'] || 4000;
  const server = app.listen(port, (error) => {
    if (error) {
      throw error;
    }

    console.log(`Node Express server listening on port ${port}`);
  });

  // Graceful shutdown for Docker / Kubernetes rolling updates.
  const shutdown = (signal: string) => {
    console.log(`${signal} received, closing HTTP server...`);
    server.close(() => process.exit(0));
    setTimeout(() => process.exit(1), 10_000).unref();
  };
  process.on('SIGTERM', () => shutdown('SIGTERM'));
  process.on('SIGINT', () => shutdown('SIGINT'));
}

/**
 * Request handler used by the Angular CLI (for dev-server and during build) or Firebase Cloud Functions.
 */
export const reqHandler = createNodeRequestHandler(app);
