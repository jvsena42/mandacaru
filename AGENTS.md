# AGENTS.md

This file provides guidance to coding agents (Claude Code, Codex, Cursor, Gemini CLI, and others) when working with code in this repository.

## Project Overview

Mandacaru is an Android application that runs a lightweight Bitcoin validation node powered by Utreexo and Floresta. It bridges Rust-based Bitcoin node implementation with a modern Kotlin/Compose Android UI.

## Build & Development Commands

### Building the Project
```bash
# Debug build
./gradlew assembleDebug

# Release build (minified with R8; keep rules in app/proguard-rules.pro,
# see CONTRIBUTING.md → "Release builds are minified")
./gradlew assembleRelease

# Install debug build on connected device
./gradlew installDebug
```

### Running Tests
```bash
# Run unit tests
./gradlew test

# Run instrumented tests (requires connected device/emulator)
./gradlew connectedAndroidTest

# Run specific test class
./gradlew test --tests "com.github.jvsena42.mandacaru.SpecificTestClass"
```

### Code Quality
```bash
# Run static analysis (must pass before opening a PR)
./gradlew detekt

# Run Android Lint on the debug variant (must pass before opening a PR)
./gradlew lintDebug

# Clean build
./gradlew clean

# Check for updates
./gradlew dependencyUpdates
```

Lint configuration lives at `app/lint.xml`; detekt configuration lives at `config/detekt/detekt.yml`. When a rule fires on generated code or on an intentional project decision (e.g. shipping only `arm64-v8a` + `x86_64`, no 32-bit ABIs), prefer tuning the config over disabling the rule globally.

### Kotlin Conventions

- Prefer `runCatching { ... }` over `try`/`catch` for error handling. When the original code only swallowed a specific exception type, preserve that by re-throwing others in `onFailure` (e.g. `.onFailure { if (it !is IllegalStateException) throw it }`). Reserve `try`/`finally` for guaranteed resource cleanup — that has no `runCatching` equivalent.
- Inside `suspend` functions or coroutine builders (`launch`/`withContext`/`flow`), use `runSuspendCatching { ... }` (in `com.github.jvsena42.mandacaru.common`) instead of `runCatching` or a generic `try`/`catch` — plain `runCatching` swallows `CancellationException` and breaks structured-concurrency cancellation. `runSuspendCatching` rethrows it.
- Import types and use the short name rather than fully-qualified names inline (e.g. import `androidx.annotation.OptIn` instead of writing `@androidx.annotation.OptIn(...)`). When the simple name collides with an auto-imported one (`androidx.annotation.OptIn` vs `kotlin.OptIn`), use an import alias (e.g. `import androidx.annotation.OptIn as AndroidXOptIn`).

### Development Setup
- Requires Android 10 (API 29) minimum
- ARM64 device (arm64-v8a) or x86_64 emulator - the Rust library ships for both `arm64-v8a` and `x86_64`; 32-bit ABIs are not built
- Java 11 language target
- Android Studio with Compose support recommended

## Architecture

### Layer Structure (Clean Architecture + MVVM)

```
common/                  # Coroutine dispatchers, runSuspendCatching

presentation/            # UI layer with Jetpack Compose
├── service/             # FlorestaService (foreground service) + sync notification
├── ui/screens/          # Screen-specific ViewModels and Composables
│   ├── main/            # MainActivity and navigation
│   ├── splash/          # Splash screen
│   ├── node/            # Node status screen (sync, peers, Utreexo, Tor cards)
│   ├── blockchain/      # Block explorer screen
│   ├── transaction/     # Wallet transactions, search, QR broadcast
│   ├── settings/        # Settings and configuration (tor/ sub-screen)
│   └── logs/            # Developer logs viewer
├── ui/components/       # Reusable Compose components
├── ui/theme/            # Material 3 theme
└── utils/               # UI utilities (EventFlow, notifications, permissions)

domain/                  # Business logic (no Android UI dependencies)
├── floresta/            # FlorestaDaemon interface, sync phase, rescan, Utreexo helpers
├── geoip/               # Peer country lookup
├── pubky/               # Pubky session and when Pubky may be used
├── scan/                # QR scanning and transaction decoding
├── settings/            # Setting rules (Electrum port, Tor proxy, advanced features)
├── update/              # App version comparison
└── model/               # Constants, domain models and RPC DTOs (florestaRPC/)

data/                    # Data layer
├── FlorestaRpc.kt, PreferencesDataSource.kt, *Repository.kt  # Interfaces
├── floresta/            # FlorestaDaemonImpl (Rust/FFI) and FlorestaRpcImpl (JSON-RPC)
├── geoip/               # DB-IP database download and lookup
├── network/             # Wi-Fi-only network policy
├── pubky/               # Pubky client (Rust/FFI) and the encrypted session
├── tor/                 # Tor proxy probe
├── update/              # GitHub release update check
└── wallet/              # WalletDescriptorRepositoryImpl
```

### Key Architectural Patterns

- **MVVM**: ViewModels expose `StateFlow<UiState>` consumed by Compose UI
- **Repository Pattern**: `FlorestaRpc` interface abstracts RPC communication
- **Dependency Injection**: Koin manages singleton instances (configured in `MandacaruApplication.kt`)
- **Coroutines + Flow**: All async operations use `suspend` functions and `Flow<Result<T>>`
- **Foreground Service**: `FlorestaService` keeps the Bitcoin node alive in background

## Rust/Floresta Integration

### FFI Bridge (UniFFI)

The app communicates with Rust code via UniFFI-generated bindings. Both come from one library, `io.github.jvsena42:floresta-mandacaru-ffi`, built in CI by [floresta-mandacaru-ffi](https://github.com/jvsena42/floresta-mandacaru-ffi) and served from its GitHub Pages Maven repository:

- **Native Library**: `libflorestad_ffi.so` (`arm64-v8a` and `x86_64`), never committed here
- **Kotlin Bindings**: package `com.florestad`, compiled into the library
- **Pinning**: the version is `florestaFfi` in `gradle/libs.versions.toml`; the `.aar`/`.module`/`.pom` hashes are in `gradle/verification-metadata.xml` (Gradle dependency verification, this group only); the hash of each `.so` inside is in `gradle/floresta-ffi.sha256`, checked by `:app:verifyFlorestaFfi` against the packaged AAR. Bump all three together (CONTRIBUTING.md → "Updating the native node library").
- **Main Classes**:
  - `Florestad`: Rust daemon wrapper with `start()`/`stop()` methods
  - `Config`: Configuration object passed to Rust (network, dataDir, etc.)
  - `Network`: Enum for Bitcoin/Testnet/Testnet4/Signet/Regtest

### Pubky library

`libpubkycore.so` and its bindings (package `uniffi.pubkycore`) come from [pubky-core-ffi-fork](https://github.com/jvsena42/pubky-core-ffi-fork) at `pubkyCoreFfi`, pinned the same way (`gradle/pubky-core-ffi.sha256`, `:app:verifyPubkyCoreFfi`; CONTRIBUTING.md → "Updating the Pubky library"). Only `UniffiPubkyClient` may call it: it refuses every call while Tor is on, because the library cannot use a proxy, and on networks other than mainnet. Its background work ends only with the process, so changing Tor or the network must keep restarting the app.

### Daemon Lifecycle

1. `FlorestaService.onStartCommand()` (`presentation/service/`) triggers `FlorestaDaemon.start()`
2. `FlorestaDaemonImpl.start()` reads network preference, creates `Config`, calls FFI
3. Rust daemon initializes Bitcoin node with Utreexo, binds RPC server to `127.0.0.1:<port>`
4. Android app communicates via JSON-RPC over HTTP, authenticating with the `user:password` cookie the node writes to `<datadir>/.cookie` on every start (`FlorestaRpcImpl` re-reads it per request; without it the server answers 401)

### Configuration by Network

Network preferences stored in DataStore (`PreferenceKeys`):
- **CURRENT_NETWORK**: the `Network` enum name (`BITCOIN`, `TESTNET`, `TESTNET4`, `SIGNET` or `REGTEST`)
- **CURRENT_RPC_PORT**: Automatically set based on network (see `Constants.kt`)

Port mappings (defined in `domain/model/Constants.kt`):
- Bitcoin: 8332
- Testnet: 18332
- Testnet4: 48332
- Signet: 38332
- Regtest: 18443

## RPC System

### JSON-RPC 2.0 Implementation

The app uses OkHttp3 to make HTTP POST requests to the Rust daemon's localhost RPC server.

**Request Format**:
```json
{
  "jsonrpc": "2.0",
  "method": "getblockchaininfo",
  "params": [],
  "id": 1
}
```

### Available RPC Methods (see `domain/model/florestaRPC/RpcMethods.kt`)

- `getblockchaininfo`: Blockchain sync status, height, Utreexo forest state
- `getpeerinfo`: Connected peer list
- `gettransaction`: Transaction lookup by txid
- `loaddescriptor`: Add wallet descriptor for address tracking
- `listdescriptors`: List loaded descriptors
- `addnode`: Connect to specific Bitcoin node
- `rescan`: Rescan blockchain for wallet transactions
- `stop`: Gracefully stop the node

### RPC Response Models

Located in `domain/model/florestaRPC/response/`:
- `GetBlockchainInfoResponse`: Contains Utreexo-specific fields (`leafCount`, `rootCount`, `rootHashes`)
- `GetTransactionResponse`: Full transaction details with inputs/outputs
- `GetPeerInfoResponse`: Peer connection info
- `AddNodeResponse`: Node connection status

### Error Handling

RPC methods return `Flow<Result<T>>`. Check for `Result.isFailure` to handle errors:
```kotlin
florestaRpc.getTransaction(txId).collect { result ->
    result.onSuccess { tx -> /* handle success */ }
    result.onFailure { error -> /* handle error */ }
}
```

## State Management

### ViewModel Pattern

Each screen has a ViewModel with:
- `private val _uiState = MutableStateFlow(UiState())`
- `val uiState = _uiState.asStateFlow()` (read-only exposure)
- Action handlers that update state via `_uiState.update { ... }`

### UI Observation

Compose screens observe state:
```kotlin
val state by viewModel.uiState.collectAsState()
```

### Background Polling

`NodeViewModel` implements a 10-second polling loop (`getInLoop()`) to refresh blockchain info while the screen is active.

## Important Implementation Notes

### Network Changes Require App Restart

When the user changes network in Settings:
1. New network is saved to DataStore
2. `SettingsEvents.OnNetworkChanged` is broadcast
3. `MainActivity` receives event and calls `restartApplication()`
4. App restarts with new `Config` passed to Rust daemon

### Foreground Service Notifications

- Service notification is mandatory (Android O+)
- Channel: "floresta_service_channel"
- Notification actions: Open app, Stop service
- POST_NOTIFICATIONS permission required for Android 13+

### Transaction Search Validation

The search field validates txid format (64-character hex string) before making RPC calls. Debouncing (500ms) prevents excessive API requests.

### Descriptor Format

When loading wallet descriptors via Settings, use standard Bitcoin descriptor format (e.g., `wpkh([fingerprint/path]xpub...)`). The Rust daemon validates and derives addresses.

## Testing Considerations

### Unit Tests
- Test ViewModels with fake repositories
- Mock `FlorestaRpc` interface for predictable responses
- Use Koin test utilities to inject test dependencies

### Instrumented Tests
- Requires Android emulator or physical device
- Service tests need proper permission setup
- RPC tests require running Rust daemon

### Agentic UI Tests (android-cli journeys)
- Journey tests live in `journeys/` — natural-language XML steps an AI agent runs via the `android-cli` skill (`android layout`, `adb shell input`) against an installed debug build on an ARM64 device or x86_64 emulator.
- `journeys/README.md` is the canonical **testTag contract**: it lists every `testTag` and what it maps to. Keep it in sync when adding/renaming a tag.
- Compose `testTag`s surface under the `resource-id` key in `android layout` because the root composable (`MainActivity.MandacaruRoot`) sets `testTagsAsResourceId = true`. Prefer targeting these stable ids over localized text or bounds. Two caveats learned from real runs: (1) a `testTag` only surfaces on a node that already emits semantics (interactive controls, text, nav items) — a plain container `Box` with only a `testTag` does not appear, so identify the active screen by the selected nav item's `"state":["selected"]`; (2) dropdowns/dialogs/bottom sheets render in a separate window outside the root subtree, so their `testTag`s do not surface — target items inside them by text.
- Tags are **inline string literals** at each call site (no shared constants file) to avoid cross-branch merge conflicts. When adding UI an agent must drive, tag it and document it in `journeys/README.md`.

## Common Development Scenarios

### Adding a New RPC Method

1. Add enum to `RpcMethods.kt`
2. Create response model in `domain/model/florestaRPC/response/`
3. Add method to `FlorestaRpc` interface
4. Implement in `FlorestaRpcImpl.sendJsonRpcRequest()`
5. Call from ViewModel, update UI state

### Adding a New Screen

1. Create package under `presentation/ui/screens/`
2. Create ViewModel with `UiState` data class
3. Create Composable screen function
4. Add route to `MainActivity` NavHost
5. Register ViewModel in Koin `presentationModule`

### Modifying Rust Configuration

1. Change the Rust `Config` in floresta-mandacaru-ffi and publish it locally (`scripts/docker-build.sh`, then `./gradlew publishToMavenLocal -PffiVersion=0.0.0-local` in its `android/`)
2. Build the app against it: `./gradlew assembleDebug -PflorestaFfiLocal=true -PflorestaFfiVersion=0.0.0-local --dependency-verification=off`
3. Update `FlorestaDaemonImpl.kt` (`Config` construction, `start()`)
4. Once the library is released, bump `florestaFfi` and both pin files

## Dependencies

Key libraries (versions live in `gradle/libs.versions.toml`):
- **Compose BOM** (Material Design 3)
- **Navigation Compose**
- **Koin BOM** (DI framework)
- **OkHttp** (HTTP client)
- **Gson** (JSON serialization)
- **JNA** (FFI bridge)

## Pull request policy

When publishing changes that touch the Mandacaru build chain — `Floresta-mandacaru`, `floresta-mandacaru-ffi`, or `mandacaru` — open PRs **against the fork's own default branch** (`jvsena42/<repo>:master` or `:main`). Never open PRs against an upstream maintainer repo (e.g. `vinteumorg/Floresta`) without explicit per-task authorization from the user — "if necessary" or similar conditional phrasing does not count as authorization.

The personal forks carry Mandacaru-specific patches and the user reviews/lands changes there first; upstream PRs are a separate, deliberate decision.

## Agent entry points

This file is the single source of guidance. Each tool that does not read `AGENTS.md` natively gets an entry point that is a **symlink** to it, so there is only ever one file to edit:

| Entry point | Tool |
| --- | --- |
| `CLAUDE.md` | Claude Code |
| `GEMINI.md` | Gemini CLI |
| `QWEN.md` | Qwen Code |
| `.clinerules` | Cline |
| `.github/copilot-instructions.md` | Copilot in-IDE |

Codex, Cursor, opencode, Zed, Aider, goose, Windsurf, Amp, Jules and GitHub's Copilot coding agent read `AGENTS.md` directly and need no entry point. `.cursor/rules/agents.mdc` is the one deliberate exception to the symlink rule: it is a real file because Cursor needs its own YAML frontmatter (`alwaysApply: true`) to auto-apply the rule, and a symlink would serve this file's frontmatter-less content instead.

**On Windows**, a clone without symlink support (needs Developer Mode or an elevated shell, plus `git config core.symlinks true`) materializes each symlink as a one-line text file containing the path `AGENTS.md` rather than the guidance itself. If an entry point above looks like a single stray filename, that is why — read `AGENTS.md` directly.

## Related Resources

- [Floresta Core](https://github.com/vinteumorg/Floresta) - Underlying Rust implementation
- [Utreexo](https://dci.mit.edu/utreexo) - Accumulator design
- [UniFFI](https://mozilla.github.io/uniffi-rs/) - Rust FFI bindings generator