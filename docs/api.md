# Server API

Requests and answers are JSON, except `/health` (plain text `ok`) and the event streams. "Bearer" means the session token from sign-in, sent as `Authorization: Bearer …`.

| Method | Path | Auth | Purpose |
| --- | --- | --- | --- |
| `POST` | `/auth/passkey/sign-up/start`, `…/finish` | none | Create an account from an invite with a new passkey; returns a session token |
| `POST` | `/auth/passkey/sign-in/start`, `…/finish` | none | Sign in with a passkey; returns a session token |
| `POST` | `/auth/passkey/add/start`, `…/finish` | Bearer | Add another passkey to your account |
| `POST` | `/auth/logout` | Bearer | Revoke the current session |
| `GET` | `/me` | Bearer | The signed-in user |
| `GET` | `/health` | none | Liveness check |
| `GET` | `/.well-known/assetlinks.json` | none | Lets the Android app use the site's passkeys (see Sign-in) |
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
| `POST` | `/invites` | Bearer | Make an invite to the app: it creates an account without joining a box (valid 7 days, reusable) |
| `POST` | `/invites/join` | Bearer | Join a box with a code (`{"code": …}`) |
| `GET` | `/boxes/{id}/members` | Bearer | Who's in a box |
| `DELETE` | `/boxes/{id}/members/{userId}` | Bearer | Leave (your own id) or, as owner, remove someone |
| `POST` | `/boxes/{id}/import` | Bearer | Turn a link or pasted recipe text into a draft (`{"input": …, "fresh": false}`) |
| `POST` | `/boxes/{id}/import/files` | Bearer | Turn one PDF, or up to 10 photos of a recipe's pages in order, into a draft (`{"files": [{"name": …, "mimeType": …, "data": base64}]}`) |
| `GET` / `POST` | `/boxes/{id}/shopping` | Bearer | The box's shopping list / add items (`{"texts": […], "recipeId": …, "ids": […]}`) |
| `PUT` | `/boxes/{id}/shopping/order` | Bearer | Reorder (`{"itemIds": […]}`, top to bottom) |
| `DELETE` | `/boxes/{id}/shopping` | Bearer | Clear the list (`?checked=true` clears only checked items) |
| `PATCH` / `DELETE` | `/shopping/{itemId}` | Bearer | Check, uncheck, rename or move an item (`{"checked": …, "text": …, "aisle": …}`; a new aisle is remembered for items like it) / remove it |
| `GET` | `/boxes/{id}/shopping/events` | Bearer | Server-sent events for one box (for older apps; newer ones use `/events`) |

## Sign-in

Sign-in is passkeys only. Each `start` returns WebAuthn options for the device's prompt; `finish` takes the device's
answer. Passkeys belong to the site in `PUBLIC_URL` (`https://recipes.frankegan.com`), and Android may use them because
`/.well-known/assetlinks.json` lists the certificates that sign the app (`ANDROID_CERT_SHA256`, comma-separated: Play's app signing key, the upload key, and any keys Play rotated to).

## Access and limits

Anything in a box you're not a member of answers 404. Sign-in, sign-up and joining a box share a limit of
10 tries a minute per address (429 after that), and request bodies are capped at 1 MB, except `/import/files`, which allows 21 MB (15 MB of files plus base64's extra third).
