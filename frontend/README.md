# Frontend

This project was generated using [Angular CLI](https://github.com/angular/angular-cli) version 22.1.2.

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

| Command | Uses | Output |
|---|---|---|
| `npm run build:prod` | `src/environments/environment.prod.ts` (optimised, hashed files, service worker) | `dist/frontend/browser/` |
| `npm run build:dev` | `src/environments/environment.ts` (source maps, no optimisation) | `dist/frontend/browser/` |
| `npm run start:prod` | serves the production build locally on port 4200 | - |

Before a server build set in `environment.prod.ts`:
- `apiUrl` - backend base URL: `''` when `/api` is on the same site (reverse proxy or `ROOT.war`), `'/campa-tpme'` for
  `campa-tpme.war` on the same host, or a full `https://...` URL (then add the site to `CORS_ORIGINS` on the backend).
- `chronicleUrl` - CAMPA Chronicle portal URL.

Deploy the contents of `dist/frontend/browser/` to the web server and route unknown paths to `index.html` (Angular routing).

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
