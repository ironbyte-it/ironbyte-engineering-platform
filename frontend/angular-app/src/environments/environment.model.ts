import { EnvironmentProviders, Provider } from '@angular/core';

export type EnvironmentMode = 'development' | 'testing' | 'production';

export interface EnvironmentEndpoints {
  auth: string;
  portfolio: string;
  projects: string;
  blog: string;
  contact: string;
  analytics: string;
  media: string;
  community: string;
  graphql: string;
}

export interface AppEnvironment {
  production: boolean;
  mode: EnvironmentMode;
  useApi: boolean;
  useAuthApi: boolean;
  enableDemoAuth: boolean;
  allowLocalFallback: boolean;
  apiGatewayUrl: string;
  authApiUrl: string;
  endpoints: EnvironmentEndpoints;
  demoProviders: Array<Provider | EnvironmentProviders>;
}
