# SmartChat web app

Angular 22 frontend for SmartChat. See the [main README](../README.md) for the full project.

## Run

The backend must be running on `http://localhost:8080` (see the main README).

```bash
npm install
npm start          # http://localhost:4200
npm test           # unit tests (Vitest), add -- --watch=false for a single run
npm run build      # production build in dist/
```

The API address is set in `src/environments/`.

## Structure

```
src/app/
  core/
    api/        HTTP clients and TypeScript models of the backend DTOs
    auth/       AuthService (signals + localStorage), interceptor, guards
    http/       error interceptor, ProblemDetail helpers
    ui/         snackbar notifier, avatar helpers
  features/
    auth/       login and register pages
    shell/      logged-in layout with the rooms sidebar
    rooms/      room store, room page, create/browse dialogs, invite links
```
