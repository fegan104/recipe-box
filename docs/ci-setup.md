# CI setup

Two GitHub Actions run on every merge to `main`:

| Workflow | What it does | Runs when these change |
| --- | --- | --- |
| [`server-image.yml`](../.github/workflows/server-image.yml) | Tests the server, builds its image with Jib, pushes it to Google Artifact Registry as `:<short sha>` and `:latest`, and deploys it to Cloud Run | `server/`, `core/`, `app/shared/`, `app/webApp/`, Gradle files |
| [`android-internal.yml`](../.github/workflows/android-internal.yml) | Tests the app, builds a signed release bundle (`.aab`), uploads it to Play's **internal testing** track | `app/`, `core/`, Gradle files |

Both can also be run by hand from the Actions tab (**Run workflow**).

Play only accepts app bundles (`.aab`), not APKs, for new apps, so the Android workflow builds a bundle.
Play turns it into APKs for each tester's phone.

Everything below is one-time setup. Values go into the GitHub repo under
**Settings → Secrets and variables → Actions**: *variables* for non-secret IDs, *secrets* for passwords and keys.

---

## 0. Push the repo to GitHub

```bash
gh repo create recipe-box --private --source . --push
```

Note the `OWNER/REPO` name (e.g. `yourname/recipe-box`); step 1 uses it.

---

## 1. Server image → Google Artifact Registry

GitHub signs in to Google Cloud with **Workload Identity Federation**: no service-account key is stored anywhere.
GitHub proves which repo a run comes from, and Google lets only that repo act as one narrow service account.

You need the [gcloud CLI](https://cloud.google.com/sdk/docs/install) signed in (`gcloud auth login`).
Fill in the first four lines, then run the rest as-is:

```bash
PROJECT_ID=your-project-id          # an existing project, or create one: gcloud projects create your-project-id
REGION=us-central1                  # pick one close to you; use the same one for Cloud Run later
REPO=recipe-box                     # the Artifact Registry repository name
GITHUB_REPO=yourname/recipe-box     # OWNER/REPO from step 0

gcloud config set project "$PROJECT_ID"
PROJECT_NUMBER=$(gcloud projects describe "$PROJECT_ID" --format='value(projectNumber)')

# Turn on the APIs we use.
gcloud services enable artifactregistry.googleapis.com iamcredentials.googleapis.com sts.googleapis.com

# A Docker repository for the image.
gcloud artifacts repositories create "$REPO" --repository-format=docker --location="$REGION"

# Keep only the 5 newest images (the one running, plus a few to roll back to). Every deploy
# pushes a new ~50 MB of layers, so without this the repository grows past the free 0.5 GB.
gcloud artifacts repositories set-cleanup-policies "$REPO" --location="$REGION" \
  --policy=docs/registry-cleanup-policy.json --no-dry-run

# A service account that can only push to that repository.
gcloud iam service-accounts create github-publisher --display-name="GitHub Actions publisher"
SA="github-publisher@$PROJECT_ID.iam.gserviceaccount.com"
gcloud artifacts repositories add-iam-policy-binding "$REPO" --location="$REGION" \
  --member="serviceAccount:$SA" --role=roles/artifactregistry.writer

# Trust GitHub's sign-in, but only for workflows on this repository's main branch.
gcloud iam workload-identity-pools create github --location=global --display-name="GitHub"
gcloud iam workload-identity-pools providers create-oidc github --location=global \
  --workload-identity-pool=github --issuer-uri="https://token.actions.githubusercontent.com" \
  --attribute-mapping="google.subject=assertion.sub,attribute.repository=assertion.repository" \
  --attribute-condition="assertion.repository=='$GITHUB_REPO' && assertion.ref=='refs/heads/main'"
gcloud iam service-accounts add-iam-policy-binding "$SA" --role=roles/iam.workloadIdentityUser \
  --member="principalSet://iam.googleapis.com/projects/$PROJECT_NUMBER/locations/global/workloadIdentityPools/github/attribute.repository/$GITHUB_REPO"

# Print the values for GitHub.
echo "GCP_PROJECT_ID=$PROJECT_ID"
echo "GCP_REGION=$REGION"
echo "GCP_ARTIFACT_REPO=$REPO"
echo "GCP_SERVICE_ACCOUNT=$SA"
echo "GCP_WORKLOAD_IDENTITY_PROVIDER=projects/$PROJECT_NUMBER/locations/global/workloadIdentityPools/github/providers/github"
```

Add those five as **repository variables** (not secrets; none of them are sensitive).

### Deploying from CI

Once the Cloud Run service exists (the first deploy is by hand), let the publisher deploy it, and only it:

```bash
SERVICE=recipe-box
RUNTIME_SA="recipe-box-runtime@$PROJECT_ID.iam.gserviceaccount.com"   # the account the service runs as
gcloud run services add-iam-policy-binding "$SERVICE" --region="$REGION" \
  --member="serviceAccount:$SA" --role=roles/run.developer
gcloud iam service-accounts add-iam-policy-binding "$RUNTIME_SA" \
  --member="serviceAccount:$SA" --role=roles/iam.serviceAccountUser
```

Then set the repository variable `GCP_RUN_SERVICE` to `recipe-box`. Each merge deploys the commit's image and
checks `/health`; the service's other settings (secrets, max instances, CPU boost) stay as they are.

---

## 2. Android app → Play internal testing

### 2a. Decide the app ID first

The app's ID is `com.frankegan.recipe_box` (in [`app/androidApp/build.gradle.kts`](../app/androidApp/build.gradle.kts)).
Once it's uploaded to Play it can never change, so change it now if you want something else, and update
`packageName` in `android-internal.yml` to match.

### 2b. Play Console

1. Sign up for a [Play Console developer account](https://play.google.com/console/signup) (one-time $25 fee).
2. **Create app** → name "Recipe Box", app, free.
3. Under **Testing → Internal testing → Testers**, create an email list with your family and friends.
   Internal testing allows up to 100 testers and needs no review.

### 2c. Upload key

This key signs the bundles CI uploads. Play re-signs the app for users with its own key (Play App Signing,
on by default), so if this key is ever lost, Play support can reset it.

```bash
keytool -genkeypair -keystore upload.jks -alias upload -keyalg RSA -keysize 2048 -validity 10000
```

Keep `upload.jks` and its passwords in your password manager. **Don't commit it** (`*.jks` is ignored).

### 2d. First upload by hand

Play's API can't create an app's first release, so upload one bundle yourself.
Use your deployed server's address for `RECIPE_BOX_SERVER_URL` (see "Server URL" below):

```bash
ANDROID_KEYSTORE_PATH=$PWD/upload.jks ANDROID_KEY_ALIAS=upload \
ANDROID_KEYSTORE_PASSWORD='…' ANDROID_KEY_PASSWORD='…' \
RECIPE_BOX_SERVER_URL=https://your-server/ VERSION_CODE=1 \
./gradlew :app:androidApp:bundleRelease
```

Then in Play Console: **Internal testing → Create new release**, upload
`app/androidApp/build/outputs/bundle/release/androidApp-release.aab`, and roll it out.
Play will also ask you to fill in the app's content questionnaires and privacy policy before testers can install it.

CI's version codes start at 101 (run number + 100), so they'll always be higher than this first upload.

### 2e. A service account for uploads

1. In Google Cloud (the same project as step 1 is fine), enable the
   [Google Play Android Developer API](https://console.cloud.google.com/apis/library/androidpublisher.googleapis.com).
2. Create a service account and a JSON key for it:
   ```bash
   gcloud iam service-accounts create play-publisher --display-name="Play uploads"
   gcloud iam service-accounts keys create play-publisher.json \
     --iam-account="play-publisher@$PROJECT_ID.iam.gserviceaccount.com"
   ```
   (Play's upload action needs a key file; there's no keyless option for it.)
3. In Play Console: **Users and permissions → Invite new users** → the service account's email
   (`play-publisher@…iam.gserviceaccount.com`) → **App permissions** → add Recipe Box →
   allow **Release to testing tracks**. No account-wide permissions are needed.

### 2f. GitHub secrets and variables

| Name | Kind | Value |
| --- | --- | --- |
| `ANDROID_KEYSTORE_BASE64` | secret | `base64 -i upload.jks \| pbcopy`, then paste |
| `ANDROID_KEYSTORE_PASSWORD` | secret | the keystore password |
| `ANDROID_KEY_ALIAS` | variable | `upload` (a name, not a secret; as a secret, GitHub would hide every "upload" in the logs) |
| `ANDROID_KEY_PASSWORD` | secret | the key password (same as the keystore's unless you set a different one) |
| `PLAY_SERVICE_ACCOUNT_JSON` | secret | the contents of `play-publisher.json`, then delete that file |
| `RECIPE_BOX_SERVER_URL` | variable | your server's address, ending in `/` |

---

## Server URL

Release builds talk to `RECIPE_BOX_SERVER_URL`. Debug builds keep using `http://10.0.2.2:8080/` (your Mac, from the emulator).
Set it to the HTTPS address the server is deployed at (the image workflow deploys it to Cloud Run; see "Deploying from CI").
