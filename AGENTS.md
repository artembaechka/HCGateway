# AGENTS.md — HCGateway

Developer guide for agentic coding assistants working in this repository.

---

## Repository Layout

```
HCGateway/
├── app_new/          # Native Android app (Kotlin + Jetpack Compose)
│   ├── app/src/main/java/dev/baechka/hcgateway/
│   │   ├── data/         # Repositories, API service, interceptors
│   │   ├── domain/       # Use cases
│   │   ├── ui/           # Screens, ViewModels, theme
│   │   ├── navigation/   # NavGraph, ViewModelFactories, Screen sealed class
│   │   ├── di/           # AppModule (manual DI)
│   │   └── workers/      # WorkManager workers
│   └── gradle/libs.versions.toml   # Version catalog
└── api/              # Python Flask backend
    ├── main.py
    ├── routes/
    └── requirements.txt
```

---

## Build, Lint & Test Commands

All Gradle commands must be run from `app_new/`.

```bash
# Assemble debug APK
./gradlew assembleDebug

# Assemble release APK  (change API URL in app/build.gradle.kts:20 first)
./gradlew assembleRelease

# JVM unit tests (fast, no device required)
./gradlew test

# Run a single unit test class
./gradlew test --tests "dev.baechka.hcgateway.ExampleUnitTest"

# Instrumented tests (requires connected device or emulator)
./gradlew connectedAndroidTest

# Run a single instrumented test class
./gradlew connectedAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=dev.baechka.hcgateway.ExampleInstrumentedTest

# Lint
./gradlew lint

# Clean
./gradlew clean
```

Python API (from `api/`):
```bash
pip install -r requirements.txt
python3 main.py          # runs on http://localhost:6644
docker-compose up -d     # full stack with MongoDB
```

---

## Architecture

Clean Architecture with **manual dependency injection** (no Hilt/Dagger/Koin):

```
ui (Screen + ViewModel)
    ↓ calls
domain (UseCase)
    ↓ calls
data (Repository → ApiService / SharedPreferences)
    ↑ wired by
di/AppModule
```

- **`AppModule`** is a Kotlin `object` with nullable backing fields and lazy `provide*()` methods.
- Call `AppModule.resetApiService()` on logout and when the server URL changes.
- **ViewModels** are instantiated via custom `ViewModelProvider.Factory` subclasses, all located in `navigation/ViewModelFactories.kt`. Every new ViewModel needs a corresponding factory there.
- **Use cases** expose `operator fun invoke(...)` so call sites read as plain function calls.
- **Persistence**: `EncryptedSharedPreferences` for tokens, plain `SharedPreferences` for sync settings. No Room database — do not introduce it unless explicitly required.
- **Background sync**: `WorkManager` via `SyncScheduler` + `SleepSyncWorker`. `SleepSyncForegroundService` exists but is no longer the active sync path.

---

## Dependency Management

All dependencies must go through the version catalog:

1. Add the version + library alias to `gradle/libs.versions.toml`.
2. Reference it as `libs.<alias>` in `app/build.gradle.kts`.
3. Never hardcode version strings directly in `build.gradle.kts`.

---

## Code Style — Kotlin / Android

### Naming Conventions

| Element | Convention | Example |
|---|---|---|
| Classes, objects, interfaces | `PascalCase` | `SleepRepository`, `AppModule` |
| Functions, properties, variables | `camelCase` | `syncRecent()`, `isLoggedIn` |
| Constants / companion `val` | `UPPER_SNAKE_CASE` | `TOKEN_KEY` |
| Private backing fields | `_camelCase` | `_uiState` |
| Packages | `lowercase` | `dev.baechka.hcgateway.data` |
| Test classes | `XxxTest` | `LoginUseCaseTest` |

### Imports

- No wildcard imports.
- Group: stdlib → Android/Compose → third-party → project-local, separated by blank lines.
- Unused imports must be removed.

### Types & Nullability

- Always annotate **public** function return types explicitly.
- Use Kotlin type inference for local `val`/`var`.
- Express nullability with `?`; avoid platform types from Java APIs.
- Use `StateFlow<UiState>` with a private `MutableStateFlow<UiState>` backing field; expose via `.asStateFlow()`.

### Error Handling

- All repository and use-case functions return `Result<T>`; never throw across layer boundaries.
- Callers use `.fold(onSuccess = { ... }, onFailure = { ... })` or `getOrNull()` / `getOrElse { }`.
- `WorkManager` workers return `Result.retry()` on network/transient errors, `Result.failure()` only on permanent failure.
- **Logout always succeeds**: clear tokens locally even when the revoke API call fails; return `Result.success(Unit)` regardless.
- Use `catch (_: Exception)` (blank identifier, Kotlin 2.0+) when the exception object is not needed. Do not change it to `catch (e: Exception)` unless you use `e`.

### Coroutines

- All ViewModel → domain → data calls are `suspend` functions.
- Launch work from ViewModels with `viewModelScope.launch { }`.
- **`runBlocking`** inside OkHttp `Interceptor`/`Authenticator` is intentional — OkHttp runs these on its thread pool, not the main thread. Do not refactor them.

### Jetpack Compose

- Mark experimental API usage with `@OptIn(ExperimentalMaterial3Api::class)`.
- Collect `StateFlow` with `val state by viewModel.uiState.collectAsState()`.
- Use `LaunchedEffect(key)` for one-shot side effects triggered by state changes.
- Show user feedback through `SnackbarHostState`; call `viewModel.clearError()` after display.
- Prefer `remember { }` for stable references that survive recomposition.
- Use method references (`viewModel::onUsernameChange`) over anonymous lambdas for event handlers.
- Spacing: base unit 8 dp, standard content padding 16 dp, form outer padding 24 dp. Prefer `Arrangement.spacedBy(16.dp)` over manual `Spacer` in `Column`/`Row`.
- All interactive controls use `shape = MaterialTheme.shapes.medium`.
- Navigation routes are defined in the `sealed class Screen(val route: String)` hierarchy.

### OkHttp / Retrofit

- All Retrofit methods return `Response<T>`; callers must check `response.isSuccessful` manually.
- `TokenAuthenticator` uses `synchronized(this)` + double-check locking to serialize concurrent refresh attempts.
- A separate `simpleClient` (no interceptors) is used inside the authenticator to avoid infinite recursion.
- HTTP logging: `Level.BODY` when `BuildConfig.DEBUG`, `Level.NONE` in release.
- Timeouts: 30 s connect / read / write on every `OkHttpClient` instance.

---

## Code Style — Python (api/)

- Flask Blueprint pattern, URL prefix `/api/v2/`.
- Auth middleware via `@blueprint.before_request`; skip login and refresh endpoints explicitly.
- Validate request fields manually: `if not request.json or 'field' not in request.json`.
- Error responses: `jsonify({'error': 'message'}), HTTP_STATUS_CODE`.
- Pass user identity via Flask's `g.user` from middleware to route handlers.
- MongoDB: use `find_one`, `insert_one`, `update_one`, `delete_one` with plain dict literals.
- Token expiry: 12 hours from issue/refresh.

---

## Hard Constraints

- **`minSdk = 26`** — do not raise it. Guard any higher-API call with `if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.X)`.
- **Always `context.applicationContext`** — never pass an `Activity` context to long-lived objects (repositories, `AppModule`, managers).
- **No Hilt/Koin/Dagger** — all DI is manual through `AppModule`.
- **No Room** — persistence is `SharedPreferences` / `EncryptedSharedPreferences`.
- **No breaking API or database schema changes** — keep features additive.
- **One feature per PR** — keep changes small and focused.
- **`build.yml`** references Expo/EAS/Yarn — this is a leftover from a previous React Native version. Ignore it entirely; the app is pure native Kotlin.

---

## Comments & Language

- **Inline implementation comments** in Kotlin are written in **Russian** — follow this convention.
- KDoc (`/** ... */`) is used for architectural explanations on interceptor/authenticator classes.
- English comments appear only in Android Studio-generated boilerplate (theme files, etc.).
- Python API comments are in English and kept minimal.
- UI strings (labels, error messages, notifications) are in **Russian**.

---

## Security

Report vulnerabilities by email to `hcgateway@shuchir.dev` — do **not** open a public GitHub issue.
