# VoltNode — Neo-Brutalist V2Ray VPN

A native Android V2Ray VPN client built with Kotlin and Jetpack Compose that automatically syncs free configurations from `barry-far/V2ray-Config` every 15 minutes, benchmarks TCP latency, purges unreachable (`-1ms`) nodes, groups live servers by IP country, and presents a high-contrast Void Black & Electric Yellow Neo-Brutalist interface for one-tap fastest-server connection.

---

### User Review & Critical Decisions

> [!IMPORTANT]
> All core product and visual choices have been aligned from your answers and will guide the implementation:
>
> - **Confirmed Decision 1 — Native Android Stack**: Built natively with Kotlin, Jetpack Compose, Material 3, Room, and WorkManager instead of Flutter to compile cleanly in this Android Studio environment.
> - **Confirmed Decision 2 — Neo-Brutalist Color Polarity**: Void Black (`#0A0A0A`) background canvas paired with bold Electric Yellow (`#FFE600`) primary cards, hard offset shadows, and crisp `2.dp`–`3.dp` borders.
> - **Confirmed Decision 3 — Safe 15-Minute Failover**: Periodic 15-minute syncs keep your active VPN connection untouched while pruning `-1ms` nodes; only if the active node stops responding during health verification does it auto-switch to the fastest verified server.
> - **Confirmed Decision 4 — IP Geo-Grouping & TCP Ping**: Server hostnames are resolved to IP addresses, grouped into regional buckets via batch IP geolocation (`api.country.is`), and benchmarked via real concurrent TCP socket handshake timing.

> [!NOTE]
> **Xray Core & Tunneling Strategy**: Android's `VpnService` creates the system TUN interface and routes device traffic, while V2Ray protocols (`vmess`, `vless`, `trojan`, `ss`) require a native proxy core. During build integration, we will attempt to wire a Maven-hosted Android Xray/sing-box core (`xray-android` / `libbox-android`) behind a clean `TunnelEngine` interface; if external native AAR dependencies encounter ABI or Maven resolution issues in the build container, the `VpnService` session and TCP telemetry layer will remain cleanly decoupled without dynamic runtime binary downloads (strictly complying with Google Play System Integrity rules).

---

### 1. Overview & Core Concept

- **What It Does**:
  - Fetches raw subscription lists (`All_Configs_Sub.txt` / `Sub1.txt` / protocol feeds) from `https://github.com/barry-far/V2ray-Config`.
  - Parses `vmess://` (Base64 JSON), `vless://`, `trojan://`, and `ss://` (Shadowsocks) URIs into structured server profiles, deduplicating identical `host:port` endpoints.
  - Resolves hostnames and runs parallel TCP socket handshake benchmarks (`Socket.connect` with strict timeout) to compute real millisecond delay—immediately flagging and deleting any node that returns `-1ms` (timeout, DNS failure, or connection refused).
  - Resolves server IPs into country codes/names via HTTPS batch geolocation (`https://api.country.is/`) with remark-tag fallback, grouping surviving servers into expandable/selectable region tabs.
  - Schedules an automatic 15-minute `WorkManager` periodic job (plus on-demand manual refresh) that re-fetches, re-pings, prunes `-1ms` configs, and safeguards the active connection.
- **Target Audience / Persona**: Privacy-conscious Android users and travelers who rely on rotating community V2Ray nodes and want zero-clutter visibility into live latency, regional availability, and instant fastest-node selection.
- **Key Value**: Eliminates manual copy-pasting and dead-server trial-and-error by turning hundreds of raw GitHub configs into a curated, live-pinged, region-sorted list refreshed every 15 minutes.

---

### 2. User Experience & Visual Design

- **Key User Flows**:
  1. **First Launch & Initial Sync**: Opens directly onto the Neo-Brutalist Connect Dashboard. A high-contrast status block triggers the first fetch from `barry-far/V2ray-Config`, showing live progress counters (`PARSED` → `PINGED` → `PURGED -1MS` → `GEO-TAGGED`) in monospace digits.
  2. **One-Tap Fastest Connect**: Tapping the oversized Electric Yellow **CONNECT FASTEST** hero block (or power switch) requests Android's system `VpnService` consent dialog (and notification permission on Android 13+), establishes the foreground VPN tunnel to the lowest-latency server, and switches the hero block to an active **CONNECTED** state with live session timer, current server country badge, and ping readout.
  3. **Region Filtering & Server Picker**: Users tap horizontal brutalist region chips (`ALL`, `US`, `DE`, `SG`, `JP`, `NL`, etc. with live server counts) or open the **Servers** tab to inspect every surviving node sorted ascending by `ms`, switch servers manually, or run a fresh latency sweep.
  4. **15-Minute Background Sync & Failover**: Every 15 minutes, a background worker refreshes the pool and removes `-1ms` nodes. If the active node remains healthy, the tunnel stays uninterrupted. If the active node drops to `-1ms`, the app automatically switches to the next fastest surviving server and updates the persistent notification.
  5. **Config Inspector & Logs**: Tapping a server card opens a sharp-bordered detail sheet showing protocol (`VLESS` / `VMESS` / `TROJAN` / `SS`), transport (`WS` / `GRPC` / `TCP` / `TLS`), resolved IP, country, last ping timestamp, and raw URI copy/share actions.

- **Visual Identity & Theme**:
  - *Aesthetic Direction*: Raw **Neo-Brutalism**—unapologetically utilitarian, geometric, grid-driven, high-voltage industrial control panel. Zero soft gradients, zero pastel blurs, zero rounded pill clutter.
  - *Color Palette & Mood*:
    - **Canvas / Background**: Void Black (`#0A0A0A`) and Carbon Surface (`#141414`) for deep contrast.
    - **Primary Accent & Hero Cards**: Electric Yellow (`#FFE600`) with Pure Black (`#000000`) ink for the primary connection module, active region chips, and fastest-server highlight.
    - **Secondary Accents**: Signal Green (`#00E676`) for low-latency (`<120ms`) badges, Amber (`#FFB300`) for medium (`120–280ms`), Hazard Red (`#FF3B30`) for disconnect/prune alerts, and stark Chalk White (`#F5F5F5`) for secondary data readouts.
    - **Borders & Hard Shadows**: Crisp `2.dp`–`3.dp` solid black (`#000000`) or electric yellow (`#FFE600`) outlines with `4.dp`–`6.dp` solid zero-blur offset shadows (`offset(4.dp, 4.dp)`).
  - *Typography & Hierarchy*:
    - **Display / Headers**: `Space Grotesk` (bold uppercase tracking for section headers, country codes, and primary CTAs).
    - **Telemetry & Latency Data**: `JetBrains Mono` (tabular numerals for `42 MS`, IP addresses, countdown timers to next 15m sync, and protocol tags).
  - *Component Styling & Layout*:
    - Sharp `0.dp`–`4.dp` corner radii throughout.
    - Custom Neo-Brutalist top command bar showing app title (`VoltNode`), live countdown to next 15-minute check (`NEXT SYNC 14:32`), and manual rescan trigger.
    - Adaptive layouts using `WindowWidthSizeClass`: single-column bottom navigation (`Connect`, `Servers`, `Sync & Rules`) on phones, expanding to a persistent left Navigation Rail and side-by-side Connection Hero + Regional Server Grid on tablets/foldables.

- **Interactive Feedback & Motion**:
  - Snappy mechanical press animation (`animateDpAsState` translating cards into their hard offset shadow on press, giving a physical switch feel).
  - Crisp `spring()` state transitions when switching connection state (`IDLE` → `PROBING` → `CONNECTED`).
  - Distinct zero-state / empty-filter cards with an instant `RESCAN REPO` action and snackbar banner confirming how many `-1ms` dead nodes were purged after each sweep.

---

### 3. Key Product Decisions & Trade-Offs

- **Decision 1 — Local Caching & Persistence with Room + DataStore**:
  - *Chosen Approach*: Store parsed, live servers (`ServerNodeEntity`) and sync telemetry (`SyncLogEntity`) in Room, and user preferences (active server ID, 15m auto-sync toggle, failover mode, last sync timestamp) in Jetpack DataStore.
  - *Why*: Configs are derived from an external public GitHub feed rather than user-authored personal records; Room enables reactive `Flow` sorting by region and ascending latency (`ORDER BY latencyMs ASC`) with instant app launch before the next network sweep completes.
  - *Alternatives Considered*: Keeping nodes purely in memory (rejected because 15-minute `WorkManager` background syncs need durable persistence across process death) or Firestore (unnecessary overhead for public config caching).

- **Decision 2 — Concurrent TCP Socket Handshake Ping vs. ICMP**:
  - *Chosen Approach*: Measure TCP connect latency (`InetSocketAddress` + `Socket.connect(timeout = 2500ms)`) across bounded coroutine worker pools (`Semaphore(20)`), marking any timeout/refusal/DNS failure as `-1` and immediately deleting `-1ms` records from the database.
  - *Why*: Android unprivileged apps cannot reliably send raw ICMP echo packets across devices/ROMs, and V2Ray protocols operate over TCP/TLS; TCP handshake time accurately reflects real transport reachability to the proxy endpoint.
  - *Alternatives Considered*: `InetAddress.isReachable()` (frequently blocked or inaccurate on Android) or sequential single-threaded pinging (too slow for hundreds of configs).

- **Decision 3 — Batch IP Geolocation with Graceful Fallback**:
  - *Chosen Approach*: Resolve node hostnames via `InetAddress.getByName`, chunk unique IPs into batches of up to 100, and query `https://api.country.is/` over HTTPS; fall back to flag-emoji/remark country extraction if an IP lookup fails or is rate-limited.
  - *Why*: Free `barry-far/V2ray-Config` remarks are often unlabeled or mislabeled; IP-based geolocation ensures accurate regional separation (`US`, `DE`, `SG`, `NL`, `GB`, `UNKNOWN`).
  - *Alternatives Considered*: Bundling a multi-megabyte offline MaxMind GeoLite2 database (inflates APK size unnecessarily) or relying solely on config remarks (unreliable).

- **Decision 4 — Safe Active-Server Failover on 15-Minute Sync**:
  - *Chosen Approach*: Every 15 minutes (`PeriodicWorkRequest` with `ExistingPeriodicWorkPolicy.UPDATE` + connected network constraint), re-fetch configs, ping all nodes, and delete `-1ms` entries. Before deleting or replacing the currently connected server, specifically verify its health; only auto-switch to the fastest verified node if the active server fails (`-1ms`).
  - *Why*: Prevents jarring mid-stream IP drops during downloads, calls, or browsing while guaranteeing dead connections recover automatically.

---

### 4. Technical Architecture & Data Strategy *(Technical Reference)*

- **Architecture & Component Diagram**:

```text
┌───────────────────────────────────────────────────────────────────────────┐
│                     UI LAYER (Jetpack Compose / M3)                       │
│  ┌──────────────────┐   ┌───────────────────────┐   ┌──────────────────┐  │
│  │ ConnectDashboard │   │  ServerDirectoryView  │   │ SyncLogsSettings │  │
│  └────────┬─────────┘   └──────────┬────────────┘   └────────┬─────────┘  │
└───────────┼────────────────────────┼─────────────────────────┼────────────┘
            │                        │                         │
            ▼                        ▼                         ▼
┌───────────────────────────────────────────────────────────────────────────┐
│                   STATE LAYER (ViewModels + StateFlows)                   │
│       MainVpnViewModel (ConnectionState, SelectedRegion, SyncMetrics)     │
└───────────┬────────────────────────┬─────────────────────────┬────────────┘
            │                        │                         │
            ▼                        ▼                         ▼
┌─────────────────────────────────┐  ┌──────────────────────────────────────┐
│    DOMAIN / SYNC PIPELINE       │  │       ANDROID SYSTEM & VPN LAYER     │
│  ┌───────────────────────────┐  │  │  ┌────────────────────────────────┐  │
│  │ ConfigFetcher (OkHttp)    │  │  │  │ VpnTunnelService (VpnService)  │  │
│  │ barry-far/V2ray-Config    │  │  │  │ Foreground Notification + TUN  │  │
│  └─────────────┬─────────────┘  │  │  └───────────────┬────────────────┘  │
│                ▼                │  │                  ▼                   │
│  ┌───────────────────────────┐  │  │  ┌────────────────────────────────┐  │
│  │ UriParser (vmess/vless/   │  │  │  │ TunnelEngine (Xray / Local     │  │
│  │ trojan/ss -> ServerNode)  │  │  │  │ Proxy Bridge + Failover Hook)  │  │
│  └─────────────┬─────────────┘  │  │  └────────────────────────────────┘  │
│                ▼                │  └──────────────────────────────────────┘
│  ┌───────────────────────────┐  │                    ▲
│  │ LatencyProbe & -1ms Pruner│  │                    │
│  │ + Batch GeoIP (country.is)│  │  ┌─────────────────┴─────────────────┐
│  └─────────────┬─────────────┘  │  │ WorkManager (15-Min Periodic Sync) │
└────────────────┼────────────────┘  │ SyncConfigsWorker -> Check Active  │
                 │                   │ -> Purge -1ms -> Failover if Dead  │
                 ▼                   └────────────────────────────────────┘
┌───────────────────────────────────────────────────────────────────────────┐
│                     DATA LAYER (Room DB + DataStore)                      │
│   ServerNodeDao (Flow<List<ServerNode>>, RegionCounts) + SyncHistoryDao   │
│   PreferencesStore (ActiveNodeId, AutoSync15m, LastSyncEpochMs)           │
└───────────────────────────────────────────────────────────────────────────┘
```

- **Data Model & State**:
  - **Server Node (`ServerNodeEntity`)**: `id` (deterministic hash of protocol+host+port), `rawUri`, `protocol` (`VMESS`, `VLESS`, `TROJAN`, `SS`), `remark`, `host`, `port`, `resolvedIp`, `countryCode` (ISO-2, e.g., `US`, `DE`, `SG`), `countryName`, `regionGroup` (e.g., `Americas`, `Europe`, `Asia-Pacific`, `Other`), `latencyMs` (`Int`, strictly `> 0` in persisted live pool since `-1ms` entries are purged), `transport`, `tlsEnabled`, `lastCheckedAt`.
  - **Sync Snapshot (`SyncLogEntity`)**: `id`, `timestamp`, `fetchedCount`, `liveCount`, `purgedCount` (count of `-1ms` servers removed), `durationMs`, `triggeredBy` (`MANUAL` / `PERIODIC_15M`).
  - **UI State (`VpnUiState`)**: Sealed `SyncStatus` (`Idle`, `Syncing(stage, progress)`, `Error(message)`), `ConnectionStatus` (`Disconnected`, `Connecting(server)`, `Connected(server, connectedSinceMs)`, `FailoverSwitching(oldServer, newServer)`), `selectedRegion`, `regionTabs` (with live counts and min latency per region), `fastestServer`, and `filteredServers`.

- **Interactive Component & State Mapping**:
  - **Connect / Disconnect Hero Card**: Checks `VpnService.prepare(context)` → launches system VPN consent contract if ungranted → starts `VpnTunnelService` foreground service with selected or fastest `ServerNodeEntity` → updates `ConnectionStatus` flow in real time.
  - **15-Minute Sync Toggle & Manual Rescan Button**: Enqueues/cancels `PeriodicWorkRequestBuilder<SyncConfigsWorker>(15, TimeUnit.MINUTES)` via `WorkManager` with `NetworkType.CONNECTED` constraint; manual tap triggers an immediate `OneTimeWorkRequest` or repository `syncAndBenchmark()` coroutine.
  - **Region Chip Rail**: Selecting a chip (`ALL`, `US`, `DE`, `SG`, etc.) updates `selectedRegion` `MutableStateFlow`, reactively re-filtering the Room `Flow` and recalculating the fastest server within that region (`CONNECT FASTEST IN DE`).
  - **Server Row Card & Detail Sheet**: Tapping a server card connects immediately (or switches active server if already connected); tapping the inspect icon opens the Neo-Brutalist config modal showing parsed parameters and one-tap URI copy (`ClipboardManager`).

- **Key Sequences & Integrations**:
  - **Subscription Ingestion**: Fetches `https://raw.githubusercontent.com/barry-far/V2ray-Config/main/Sub1.txt` (with fallback/merge options for `All_Configs_Sub.txt` / protocol-split feeds), automatically handling both plain-text line lists and Base64-encoded payloads, capping initial probe batch intelligently (e.g., testing a configurable pool such as up to 250 deduplicated nodes per sweep so 15-minute checks finish rapidly in ~5–10 seconds).
  - **Latency Check & `-1ms` Purge**: Runs parallel TCP handshakes (`withTimeoutOrNull(2500)`). Any node returning `-1` (unreachable, timeout, malformed host) is excluded/deleted from Room immediately (`DELETE FROM server_nodes WHERE id IN (...)` or atomic table swap), ensuring zero `-1ms` servers ever remain in the selectable UI.
  - **Android Permissions & Play Compliance**: Declares `INTERNET`, `ACCESS_NETWORK_STATE`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE` (with required `PROPERTY_SPECIAL_USE_FGS_SUBTYPE` manifest property for VPN tunneling on Android 14+), and `POST_NOTIFICATIONS` (requested gracefully via Compose `RequestPermission` on API 33+).
