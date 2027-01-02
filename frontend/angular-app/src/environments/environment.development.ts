import { AppEnvironment } from './environment.model';
import { createDemoAuthProvider } from '../app/core/auth/demo-auth.provider';

export const environment: AppEnvironment = {
  production: false,
  mode: 'development',
  useApi: false,
  useAuthApi: false,
  enableDemoAuth: true,
  allowLocalFallback: true,
  apiGatewayUrl: 'http://localhost:8080/api/v1',
  authApiUrl: 'http://localhost:8081/api/v1',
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
  demoProviders: [
    createDemoAuthProvider([
      {
        id: 1,
        username: 'Othmane Admin',
        email: 'admin@portfolio.local',
        // Local disposable demo credential only. Never reuse outside a disposable local dev session.
        password: 'local-demo-only-change-me',
        role: 'admin'
      }
    ])
  ]
};