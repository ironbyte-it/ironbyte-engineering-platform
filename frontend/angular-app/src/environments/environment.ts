import { AppEnvironment } from './environment.model';

export const environment: AppEnvironment = {
  production: true,
  mode: 'production',
  useApi: true,
  useAuthApi: true,
  enableDemoAuth: false,
  allowLocalFallback: false,
  apiGatewayUrl: 'https://api.othmanechaikhi.cv/api/v1',
  authApiUrl: 'https://api.othmanechaikhi.cv/api/v1',
  endpoints: {
    auth: '/auth',
    portfolio: '/portfolio',
    projects: '/projects',
    blog: '/blog',
    contact: '/contact',
    analytics: '/analytics',
    media: '/media',
    community: '/community',
    graphql: '/graphql'
  },
  demoProviders: []
};
