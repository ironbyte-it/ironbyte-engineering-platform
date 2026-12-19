import { AppEnvironment } from './environment.model';
import { createDemoAuthProvider } from '../app/core/auth/demo-auth.provider';

export const environment: AppEnvironment = {
  production: false,
  mode: 'testing',
  useApi: false,
  useAuthApi: false,
  enableDemoAuth: true,
  allowLocalFallback: false,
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
        id: 101,
        username: 'Test Admin',
        email: 'test-admin@portfolio.local',
        password: 'TestAdmin@123',
        role: 'admin'
      },
      {
        id: 102,
        username: 'Test User',
        email: 'test-user@portfolio.local',
        password: 'TestUser@123',
        role: 'user'
      }
    ])
  ]
};
