import { AppEnvironment } from './environment.model';

/**
 * Validates environment configuration at application startup so unsafe or
 * misconfigured production settings fail fast.
 */
export function validateEnvironment(env: AppEnvironment): void {
  if (!env.apiGatewayUrl || !env.authApiUrl) {
    throw new Error('Environment configuration error: apiGatewayUrl and authApiUrl are required.');
  }

  if (env.production || env.mode === 'production') {
    if (!env.production || env.mode !== 'production') {
      throw new Error('Production environment mismatch: both production=true and mode="production" are required.');
    }
    if (!env.useApi || !env.useAuthApi) {
      throw new Error('Invalid production configuration: useApi and useAuthApi must both be true.');
    }
    if (env.enableDemoAuth) {
      throw new Error('Security violation: enableDemoAuth must be false in production.');
    }
    if (env.allowLocalFallback) {
      throw new Error('Invalid production configuration: allowLocalFallback must be false in production.');
    }
    if (env.demoProviders && env.demoProviders.length > 0) {
      throw new Error('Security violation: demoProviders must be empty in production.');
    }
    if (!env.apiGatewayUrl.startsWith('https://') || !env.authApiUrl.startsWith('https://')) {
      throw new Error('Security violation: production API URLs must use HTTPS.');
    }
  }
}
