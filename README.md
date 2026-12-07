![Recipe Box: your family's recipes, together](img/feature-graphic-1024x500.png)

# Recipe Box

A private recipe box for family and friends: shared boxes of recipes, importing from a link or pasted text,
scaling, printing, and a live shared shopping list. Android and web apps share one Compose Multiplatform UI;
a Ktor server with Postgres sits behind them.

* [`/app/shared`](./app/shared/src) is the app itself (screens, theme, API client), shared by Android and web.
  Platform bits (sharing, printing, picking files, passkey prompts, keeping the screen on, the back button and browser history) live in `androidMain` and `wasmJsMain`.
* [`/app/androidApp`](./app/androidApp) and [`/app/webApp`](./app/webApp) are the thin Android and web entry points.
* [`/core`](./core/src) is the data model and recipe scaling, shared by the apps and the server.
* [`/server`](./server/src/main/kotlin) is the Ktor server; it also serves the web app.

### Server API

Every endpoint, how sign-in works, and the limits: [docs/api.md](docs/api.md).

### Offline and sync

The apps work **offline first**: screens read only from a local database (Room; on the web, SQLite in the browser's
private file storage), and each change is saved there at once and queued. Syncing sends the queue, oldest first, then
downloads what changed since the app's last version and merges it in. If you save something new while it's downloading, it skips
that download and syncs again with your new change. The app gives everything it creates a unique id (a UUID), so if a change is sent twice, the server recognizes it and doesn't make a copy; when two people
edit the same thing, the last to reach the server wins.

Every server change takes the next number from a one-row `sync_clock` table and stamps it on the rows it writes;
deletions are kept in `deletions`. Taking a number locks that row until the change commits, so none is skipped.

Apps on screen listen to `/events` for new versions. Those events live in the server's memory, so they reach
everyone only with **one instance**, which is how production runs (Cloud Run max instances: 1). More instances
would still be safe, just not instant: apps would catch up on their next sync.

On the web, a service worker ([`sw.js`](./app/webApp/src/wasmJsMain/resources/sw.js)) keeps a copy of the page,
scripts and Wasm, so the app opens at once even while the server is asleep or the device is offline. It checks for a
new version in the background, so after a deploy the second visit shows it. A web app manifest lets people install it,
with its own icon and window.

### Recipe import

Set `GEMINI_API_KEY` in `.env` (and optionally `GEMINI_MODEL`, default `gemini-3.5-flash-lite`).
The same key sorts shopping-list items into store aisles with Gemini's Decisions API (`gemini-decision-1`), one
request per change; each item's aisle is remembered by what it is ("flour"), so only new things are asked about.
A link is cleaned (tracking parameters, `www.`, fragments removed), fetched (public addresses only),
and its schema.org Recipe JSON-LD — or, failing that, its main text — is sent to Gemini, which returns
JSON shaped like `RecipeContent`. Results are cached in `import_cache` under every URL the page was
reached by, so each page is parsed once. Bump `ImportService.PARSER_VERSION` after changing the prompt
to have pages re-read. Pasted text, a PDF, or photos of a recipe's pages (up to 10, 15 MB in all) go straight to
Gemini and aren't cached.

Tables are created on startup by Exposed (`SchemaUtils.create`), which never alters existing columns. Column
changes go in `DatabaseFactory.createSchema` as statements that are safe to run on every start, like
`ALTER TABLE … ADD COLUMN IF NOT EXISTS`, which is how the sync `version` columns were added.

### Running the apps

Use the run configurations provided by the run widget in your IDE's toolbar. You can also use these commands and options:

- Android app: `./gradlew :app:androidApp:assembleDebug`. It talks to the server on your Mac at `http://10.0.2.2:8080` (the emulator's name for localhost), so start the server first.
- Server: copy `.env.example` to `.env`, set `DATABASE_URL` to the JDBC connection string of a Neon dev branch, then run `ApplicationKt.main` from the IDE or `./gradlew :server:run`.
  On first start with an empty database the server logs an invite code; use it to register the first account. It stops working once anyone has signed up.
- Web app (Kotlin/Wasm, current browsers only): the server serves it. Run the server and open http://localhost:8080.
  Its production build is bundled into the server's resources (and image), so after changing the app, restart the server to see it.
  Content-hashed files (the `.wasm`) are sent with a one-year immutable cache; everything else with `no-cache` plus an
  ETag, so repeat visits get cheap `304`s. Behind Cloudflare, add one Cache Rule (Caching → Cache Rules):
  *URI path ends with `.wasm`* → **Eligible for cache**, Edge TTL **Use cache-control header**. Cloudflare already caches
  `.js`, `.css` and fonts by default, and never caches the API (no file extension, `Authorization` header).

### Running tests

Use the run button in your IDE's editor gutter, or run tests using Gradle tasks:

- Android tests: `./gradlew :app:shared:testAndroidHostTest`
- Server tests: `./gradlew :server:test` (runs a real embedded Postgres, no Docker or database setup needed)
- Web tests: `./gradlew :app:shared:wasmJsTest`


### CI

Merges to `main` publish the server image to Artifact Registry and deploy it to Cloud Run, and upload the
Android app to Play's internal testing track. One-time setup (Google Cloud, Play Console, keys): [docs/ci-setup.md](docs/ci-setup.md).

### Printing

The app builds a printer-friendly page for a recipe at the servings you're viewing (`printPage` in
`app/shared`), and on Android hands it to the system print dialog, where "Save as PDF" is one of the
printers. On the web it prints through a hidden frame and the browser's print dialog. It's all client-side; the server isn't involved.

### License

MIT; see [LICENSE](LICENSE).
