# trzosik frontend

Angular PWA (standalone components, signals). See the root `CLAUDE.md`.

- `npm ci` then `npx ng test --watch=false` and `npx ng build`.
- `nginx.conf` serves the build in the `web` container and proxies `/api` to the backend.
- App icons in `public/icons` are rendered from `brand/trzosik-app-icon.svg`.
