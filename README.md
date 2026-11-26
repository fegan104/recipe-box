This is a Kotlin Multiplatform project targeting Android, Web, Server.

* [/app/shared](./app/shared/src) is for code that will be shared across your Compose Multiplatform applications.
  It contains several subfolders:
  - [commonMain](./app/shared/src/commonMain/kotlin) is for code that’s common for all targets.
  - Other folders are for Kotlin code that will be compiled for only the platform indicated in the folder name.
    For example, if you want to use Apple’s CoreCrypto for the iOS part of your Kotlin app,
    the [iosMain](./app/shared/src/iosMain/kotlin) folder would be the right place for such calls.
    Similarly, if you want to edit the Desktop (JVM) specific part, the [jvmMain](./app/shared/src/jvmMain/kotlin)
    folder is the appropriate location.

* [/core](./core/src) is for the code that will be shared between all targets in the project.
  The most important subfolder is [commonMain](./core/src/commonMain/kotlin). If preferred, you
  can add code to the platform-specific folders here too.

* [/server](./server/src/main/kotlin) is for the Ktor server application.

### Server API

| Method | Path | Auth | Purpose |
| --- | --- | --- | --- |
| `POST` | `/auth/register` | none (invite code in body) | Create an account and join the code's box; returns a session token |
| `POST` | `/auth/login` | HTTP Basic | Trade username + password for a session token |
| `POST` | `/auth/logout` | Bearer | Revoke the current session |
| `GET` | `/me` | Bearer | The signed-in user |
| `GET` | `/health` | none | Liveness check |
| `GET` / `POST` | `/boxes` | Bearer | Your boxes / create one |
| `PUT` / `DELETE` | `/boxes/{id}` | Bearer | Rename (any member) / delete (owner only) |
| `GET` / `POST` | `/boxes/{id}/recipes` | Bearer | A box's recipes / add one |
| `GET` / `PUT` / `DELETE` | `/recipes/{id}` | Bearer | Read, edit or delete a recipe |
| `POST` | `/recipes/{id}/copy` | Bearer | Copy into another of your boxes (`{"boxId": …}`) |
| `POST` | `/boxes/{id}/invites` | Bearer | Make an invite code for a box (any member; valid 7 days, reusable) |
| `POST` | `/invites/join` | Bearer | Join a box with a code (`{"code": …}`) |
| `GET` | `/boxes/{id}/members` | Bearer | Who's in a box |
| `DELETE` | `/boxes/{id}/members/{userId}` | Bearer | Leave (your own id) or, as owner, remove someone |
| `POST` | `/boxes/{id}/import` | Bearer | Turn a link or pasted recipe text into a draft (`{"input": …, "fresh": false}`) |
| `GET` / `POST` | `/boxes/{id}/shopping` | Bearer | The box's shopping list / add items (`{"texts": […], "recipeId": …}`) |
| `PUT` | `/boxes/{id}/shopping/order` | Bearer | Reorder (`{"itemIds": […]}`, top to bottom) |
| `DELETE` | `/boxes/{id}/shopping` | Bearer | Clear the list (`?checked=true` clears only checked items) |
| `PATCH` / `DELETE` | `/shopping/{itemId}` | Bearer | Check, uncheck or rename an item (`{"checked": …, "text": …}`) / remove it |
| `GET` | `/boxes/{id}/shopping/events` | Bearer | Server-sent events: `changed` whenever anyone changes the list |

Shopping-list change events are kept in the server's memory, so live updates reach everyone only when the server runs
as **one instance** (Cloud Run `--max-instances=1`, plenty for a family). Apps listen only while the list is on screen,
so an idle phone doesn't keep the server awake.

### Recipe import

Set `GEMINI_API_KEY` in `.env` (and optionally `GEMINI_MODEL`, default `gemini-3.5-flash-lite`).
A link is cleaned (tracking parameters, `www.`, fragments removed), fetched (public addresses only),
and its schema.org Recipe JSON-LD — or, failing that, its main text — is sent to Gemini, which returns
JSON shaped like `RecipeContent`. Results are cached in `import_cache` under every URL the page was
reached by, so each page is parsed once. Bump `ImportService.PARSER_VERSION` after changing the prompt
to have pages re-read. Pasted text goes straight to Gemini and isn't cached.

Anything in a box you're not a member of answers 404.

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

---

Learn more about [Kotlin Multiplatform](https://www.jetbrains.com/help/kotlin-multiplatform-dev/get-started.html),
[Compose Multiplatform](https://kotlinlang.org/compose-multiplatform/),
[Kotlin/Wasm](https://kotl.in/wasm/)…

We would appreciate your feedback on Compose/Web and Kotlin/Wasm in the public Slack channel [#compose-web](https://slack-chats.kotlinlang.org/c/compose-web).
If you face any issues, please report them on [YouTrack](https://youtrack.jetbrains.com/newIssue?project=CMP).

### CI

Merges to `main` publish the server image to Artifact Registry and upload the Android app to Play's
internal testing track. One-time setup (Google Cloud, Play Console, keys): [docs/ci-setup.md](docs/ci-setup.md).

### Printing

The app builds a printer-friendly page for a recipe at the servings you're viewing (`printPage` in
`app/shared`), and on Android hands it to the system print dialog, where "Save as PDF" is one of the
printers. On the web it prints through a hidden frame and the browser's print dialog. It's all client-side; the server isn't involved.
