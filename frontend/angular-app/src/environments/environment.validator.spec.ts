import { environment as activeEnvironment } from './environment';
import { environment as devEnvironment } from './environment.development';
import { environment as testEnvironment } from './environment.testing';
import { AppEnvironment } from './environment.model';
import { validateEnvironment } from './environment.validator';

describe('Environment Configuration Validation', () => {
  const validProdCandidate: AppEnvironment = {
    production: true,
    mode: 'production',
    useApi: true,
    useAuthApi: true,
    enableDemoAuth: false,
    allowLocalFallback: false,
    apiGatewayUrl: 'https://api.othmanechaikhi.cv/api/v1',
    authApiUrl: 'https://api.othmanechaikhi.cv/api/v1',
    endpoints: activeEnvironment.endpoints,
    demoProviders: []
  };

  it('uses testing environment during unit test configuration', () => {
    expect(activeEnvironment.production).toBe(false);
    expect(activeEnvironment.mode).toBe('testing');
    expect(activeEnvironment.enableDemoAuth).toBe(true);
    expect(activeEnvironment.allowLocalFallback).toBe(false);
  });

  it('validates a compliant production configuration with demo auth disabled and HTTPS URLs', () => {
    expect(() => validateEnvironment(validProdCandidate)).not.toThrow();
  });

  it('validates development and testing environments separately', () => {
    expect(() => validateEnvironment(devEnvironment)).not.toThrow();
    expect(devEnvironment.mode).toBe('development');
    expect(devEnvironment.enableDemoAuth).toBe(true);

    expect(() => validateEnvironment(testEnvironment)).not.toThrow();
    expect(testEnvironment.mode).toBe('testing');
    expect(testEnvironment.enableDemoAuth).toBe(true);
  });

  it('rejects production configuration if demo authentication is enabled', () => {
    expect(() =>
      validateEnvironment({
        ...validProdCandidate,
        enableDemoAuth: true
      })
    ).toThrow(/enableDemoAuth/);
  });

  it('rejects production configuration if useApi is disabled or local fallback is enabled', () => {
    expect(() =>
      validateEnvironment({
        ...validProdCandidate,
        useApi: false
      })
    ).toThrow(/useApi/);

    expect(() =>
      validateEnvironment({
        ...validProdCandidate,
        allowLocalFallback: true
      })
    ).toThrow(/allowLocalFallback/);
  });

  it('rejects production configuration with non-HTTPS URLs or demo providers', () => {
    expect(() =>
      validateEnvironment({
        ...validProdCandidate,
        apiGatewayUrl: 'http://api.example.com/api/v1'
      })
    ).toThrow(/HTTPS/);

    expect(() =>
      validateEnvironment({
        ...validProdCandidate,
        demoProviders: [{ provide: 'TEST', useValue: true }]
      })
    ).toThrow(/demoProviders/);
  });
});
