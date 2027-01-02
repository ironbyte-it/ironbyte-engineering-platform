# EngineeringPortfolio

This project was generated using [Angular CLI](https://github.com/angular/angular-cli) version 21.2.27.

## Development server

To start a local development server, run:

```bash
ng serve
```

Once the server is running, open your browser and navigate to `http://localhost:4200/`. The application will automatically reload whenever you modify any of the source files.

## Code scaffolding

Angular CLI includes powerful code scaffolding tools. To generate a new component, run:

```bash
ng generate component component-name
```

For a complete list of available schematics (such as `components`, `directives`, or `pipes`), run:

```bash
ng generate --help
```

## Building

To build the project run:

```bash
ng build
```

This will compile your project and store the build artifacts in the `dist/` directory. By default, the production build optimizes your application for performance and speed.

## SSR server security configuration

The Express SSR server (`src/server.ts`) reads these optional environment variables at startup:

| Variable | Default | Description |
| :--- | :--- | :--- |
| `TRUST_PROXY` | `1` | Number of trusted reverse-proxy hops (1–10), or `false`/`0` when directly internet-facing. Values such as `true`, CIDRs or hostnames are rejected at startup. |
| `CSP_CONNECT_SRC` | `'self' https://api.othmanechaikhi.cv https://cloud.umami.is https://api-gateway.umami.dev` | Space/comma-separated override for `connect-src`. Only `'self'`, `'none'`, `https://`, `wss://` and `http://localhost` origins are accepted. |
| `CSP_SCRIPT_SRC` | `'self' 'unsafe-inline' https://cloud.umami.is` | Override for `script-src`. Only `'self'`, `'unsafe-inline'`, `'strict-dynamic'`, `'none'` and `https://` origins are accepted (`'unsafe-eval'`, `http:` and wildcards are rejected). |

The CSP is still shipped as `Content-Security-Policy-Report-Only` until the Angular SSR/hydration inline scripts can be moved to nonces.

SSR host validation uses Angular's `allowedHosts`: the default build-time list is in `angular.json` (`localhost`, `othmanechaikhi.cv`, `www.othmanechaikhi.cv`), and Angular SSR also accepts additional hosts through its `NG_ALLOWED_HOSTS` environment variable at runtime. Production API URLs are still build-time values in `src/environments/environment.ts`; see `docs/security/SECOND_LEVEL_ENGINEERING_AUDIT.md` for the recommended externalization.

## Running unit tests

To execute unit tests with the [Vitest](https://vitest.dev/) test runner, use the following command:

```bash
ng test
```

## Running end-to-end tests

For end-to-end (e2e) testing, run:

```bash
ng e2e
```

Angular CLI does not come with an end-to-end testing framework by default. You can choose one that suits your needs.

## Additional Resources

For more information on using the Angular CLI, including detailed command references, visit the [Angular CLI Overview and Command Reference](https://angular.dev/tools/cli) page.
