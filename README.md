# Recipe Box

A private recipe box for family and friends: shared boxes of recipes, importing from a link or pasted text,
scaling, printing, and a live shared shopping list. Android and web apps share one Compose Multiplatform UI;
a Ktor server with Postgres sits behind them.

* [`/app/shared`](./app/shared/src) is the app itself (screens, theme, API client), shared by Android and web.
  Platform bits (sharing, printing, keeping the screen on, browser history) live in `androidMain` and `wasmJsMain`.
* [`/app/androidApp`](./app/androidApp) and [`/app/webApp`](./app/webApp) are the thin Android and web entry points.
* [`/core`](./core/src) is the data model and recipe scaling, shared by the apps and the server.
* [`/server`](./server/src/main/kotlin) is the Ktor server; it also serves the web app.

### Server API

| Method | Path | Auth | Purpose |
| --- | --- | --- | --- |
| `POST` | `/auth/passkey/sign-up/start`, `…/finish` | none | Create an account from an invite with a new passkey; returns a session token |
| `POST` | `/auth/passkey/sign-in/start`, `…/finish` | none | Sign in with a passkey; returns a session token |
| `POST` | `/auth/passkey/add/start`, `…/finish` | Bearer | Add another passkey to your account |
| `POST` | `/auth/logout` | Bearer | Revoke the current session |
| `GET` | `/me` | Bearer | The signed-in user |
| `GET` | `/health` | none | Liveness check |
| `GET` | `/changes?since=` | Bearer | What changed in your boxes since a version (`0`: everything), for the app's offline copy |
| `GET` | `/events` | Bearer | Server-sent events: `changed`, with the new version, whenever anything in your boxes changes |
| `GET` | `/sync` | Bearer | Everything you can see at once (for older apps; newer ones use `/changes`) |
| `GET` / `POST` | `/boxes` | Bearer | Your boxes / create one (`{"name": …, "id": …}`) |
| `PUT` / `DELETE` | `/boxes/{id}` | Bearer | Rename (any member) / delete (owner only) |
| `GET` / `POST` | `/boxes/{id}/recipes` | Bearer | A box's recipes / add one (`?id=` to choose its id) |
| `GET` / `PUT` / `DELETE` | `/recipes/{id}` | Bearer | Read, edit or delete a recipe |
| `GET` | `/search?q=…&boxId=…` | Bearer | Recipes in your boxes (or one box) matching every word, in title, description, ingredients or steps |
| `POST` | `/recipes/{id}/copy` | Bearer | Copy into another of your boxes (`{"boxId": …, "id": …}`) |
| `POST` | `/boxes/{id}/invites` | Bearer | Make an invite code for a box (any member; valid 7 days, reusable) |
| `POST` | `/invites/join` | Bearer | Join a box with a code (`{"code": …}`) |
| `GET` | `/boxes/{id}/members` | Bearer | Who's in a box |
| `DELETE` | `/boxes/{id}/members/{userId}` | Bearer | Leave (your own id) or, as owner, remove someone |
| `POST` | `/boxes/{id}/import` | Bearer | Turn a link or pasted recipe text into a draft (`{"input": …, "fresh": false}`) |
| `GET` / `POST` | `/boxes/{id}/shopping` | Bearer | The box's shopping list / add items (`{"texts": […], "recipeId": …, "ids": […]}`) |
| `PUT` | `/boxes/{id}/shopping/order` | Bearer | Reorder (`{"itemIds": […]}`, top to bottom) |
| `DELETE` | `/boxes/{id}/shopping` | Bearer | Clear the list (`?checked=true` clears only checked items) |
| `PATCH` / `DELETE` | `/shopping/{itemId}` | Bearer | Check, uncheck or rename an item (`{"checked": …, "text": …}`) / remove it |
| `GET` | `/boxes/{id}/shopping/events` | Bearer | Server-sent events for one box (for older apps; newer ones use `/events`) |

Sign-in is passkeys only. Each `start` returns WebAuthn options for the device's prompt; `finish` takes the device's
answer. Passkeys belong to the site in `PUBLIC_URL` (`https://recipes.frankegan.com`), and Android may use them because
`/.well-known/assetlinks.json` lists the app's signing certificate (`ANDROID_CERT_SHA256`).

The apps are **offline first**: they keep a copy of everything in a local database (Room; on the web, SQLite in the
browser's private file storage) and show only that, so nothing waits on the network. Each change is saved there at once
and queued; syncing sends the queue in order, then downloads what changed since the version it has and merges it in,
if nothing new was queued meanwhile. Things the app creates carry ids it made, and creating something again with the same id returns what's
there, so a resent change never makes a duplicate. If two people change the same thing, the last to reach the server wins.

Change events are kept in the server's memory, so live updates reach everyone only when the server runs as
**one instance** (Cloud Run `--max-instances=1`, plenty for a family). Apps listen only while they're on screen,
so an idle phone doesn't keep the server awake.

Every change on the server takes the next number from a one-row `sync_clock` table and stamps the rows it writes
(a `version` column); deleted recipes and list items are kept in `deletions`. `/changes?since=N` returns what's newer
than N, every box you joined since in full, and the ids of the boxes you can still see, so the app drops any others.
Bumping that one row locks it until the change commits, so changes commit in order and none is skipped.

### Recipe import

Set `GEMINI_API_KEY` in `.env` (and optionally `GEMINI_MODEL`, default `gemini-3.5-flash-lite`).
The same key sorts shopping-list items into store aisles with Gemini's Decisions API (`gemini-decision-1`), one
request per change; each item's aisle is remembered by what it is ("flour"), so only new things are asked about.
A link is cleaned (tracking parameters, `www.`, fragments removed), fetched (public addresses only),
and its schema.org Recipe JSON-LD — or, failing that, its main text — is sent to Gemini, which returns
JSON shaped like `RecipeContent`. Results are cached in `import_cache` under every URL the page was
reached by, so each page is parsed once. Bump `ImportService.PARSER_VERSION` after changing the prompt
to have pages re-read. Pasted text goes straight to Gemini and isn't cached.

Anything in a box you're not a member of answers 404. Sign-in, sign-up and joining a box share a limit of
10 tries a minute per address (429 after that), and request bodies are capped at 1 MB.

Tables are created on startup by Exposed (`SchemaUtils.create`). That never alters existing columns,
so column changes need a migration once there's real data.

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

Merges to `main` publish the server image to Artifact Registry and upload the Android app to Play's
internal testing track. One-time setup (Google Cloud, Play Console, keys): [docs/ci-setup.md](docs/ci-setup.md).

### Printing

The app builds a printer-friendly page for a recipe at the servings you're viewing (`printPage` in
`app/shared`), and on Android hands it to the system print dialog, where "Save as PDF" is one of the
printers. On the web it prints through a hidden frame and the browser's print dialog. It's all client-side; the server isn't involved.
