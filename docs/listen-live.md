The directory row now uses a Play/Pause ImageButton in place of the arrow. Tapping the selected row or its button pauses/resumes; another row switches streams. Native end/error and embedded playing/paused/ended events update the icon. Embedded playback also supports the fragment's Pause/Resume button. The existing card layout and imageViewNext ID are retained.

# Existing directory UI integration

Listen Live now inflates the existing `fragment_stream_directory.xml` and uses `AdapterStreamDirectory` with the existing `adapter_stream_directory.xml` card rows. API names replace the placeholder titles; the subtitle identifies the selected stream. The existing directory adapter's legacy constructor and behavior remain available to the old directory flow.

The directory's green back arrow, centered heading, Rubik typography and card styling are reused. A status area, embedded-player container, and purple/orange playback controls are enabled only by Listen Live; they default to gone for the legacy directory screen. Native audio and embedded playback behavior are unchanged. `fragment_listen_live.xml` is no longer inflated; the user's edited file remains on disk.

# Embedded provider playback update

Listen Live now routes YouTube and Vimeo page URLs to a visible 220dp WebView player in the same fragment, adapted from Terminal's StreamFragment/EmbeddedStreamPlayer. Direct HTTP(S) media URLs retain audio-only ExoPlayer playback. The API endpoint is unchanged.

YouTube watch, short-link, live, shorts and embed URLs are supported. Vimeo video/player URLs preserve unlisted hashes; direct Vimeo media URLs remain native. Provider controls handle play/pause for embedded videos; the native Pause button is disabled for them. Stop, refresh, selection changes and leaving the fragment destroy the WebView. No hidden playback or stream extraction is used.

The embedded HTML enables visible controls and uses the Android package identity as its HTTPS base/referrer. Autoplay denial shows a prompt to tap the provider controls; it never silently retries muted. Network/provider errors and embed restrictions appear in the status area and debug ListenLivePlayer logs. Embedding availability still depends on the video owner's settings and Android System WebView.

Dailymotion is not integrated: its current embed endpoint requires a Dailymotion Studio Player ID, requested from the user. Documentation: https://developers.dailymotion.com/reference/migration-guide-new-embed-endpoint

Validation: four JUnit routing tests pass (YouTube forms, Vimeo unlisted hashes, direct media, invalid URLs/schemes). Embedded JavaScript passes node --check. Gradle --offline :app:compileDebugJavaWithJavac completed successfully. Device/provider playback still requires runtime verification.

---

## Earlier integration notes

# Listen Live API integration

The Listen Live production repository now calls:

`GET https://aiodctesting.org:3181/campaigns/api/live-streams?merchantId={NMC id}`

The selected merchant is read from `ATPreferences.MERCHANT_ID` on every refresh. The merchant ID must contain 20 characters. The Retrofit API supports an optional `locationId`; the current entry point omits it because it has no verified merchant-bound store selection. A future location resolver may return a positive numeric store ID. No check-in is required for the merchant-wide request. The numeric company ID alternative is not needed by this entry point.

The JSON array maps `id`, `name`, and `url` to list entries; numeric IDs are preserved as strings. An empty array displays “No live streams available”. Malformed responses and HTTP/network failures show retry messages. The backend alone determines schedule and campaign availability. No client schedule filtering or deduplication is applied.

Tapping Listen Live opens the returned stream list. Tapping a direct playback URL plays only audio within the same fragment, with Pause/Resume and Stop. All non-audio renderers are explicitly disabled. Switching streams releases the previous player; leaving the fragment stops playback. YouTube and Vimeo page URLs display an inline message requiring a direct audio URL and do not open another app. The sample YouTube watch URL therefore cannot provide this audio-only experience; the backend must supply a direct playable media URL with audio. Refresh and returning to the screen re-fetch availability.

The dedicated Retrofit client does not reuse the legacy advertising prefix, authorization interceptor, or body logging. QA must publish this endpoint before end-to-end verification. For local development, change the repository base URL; an Android emulator reaches the development host at `http://10.0.2.2:3181/`, whereas `localhost` refers to the Android device itself.

Validation: compiled the stream model with the cached Gson 2.13.1 dependency and ran a temporary Java harness covering the supplied sample, numeric ID conversion, an empty array, and malformed responses; all passed. No full Android build, device playback test, or deployed API request was performed for this update.

---

## Historical notes (before the confirmed endpoint integration)

# Listen Live integration status

HomeActivity's existing Listen Live button now opens FragmentListenLive through displayView and the normal fragment back stack. The old Nearby check-in/player screens and placeholder stream directory are unchanged. No Terminal TV changes.

## Inspection and discoveries

Inspected HomeActivity, Operations, Client, RetrofitClient, Constants, ATPreferences, LoginManager, MerchantStoresManager, MerchantManager, HomeManager, SearchItemsManager, FragmentStoreFront, FragmentCheckIn, FragmentStreamDirectory, FragmentStreamDetail, AdapterStreamDirectory, BaseFragment, existing ExoPlayer usages and app dependencies.

- Consumer ID: ATPreferences KEY_USERID, populated by login from `_53`.
- Selected merchant: ATPreferences MERCHANT_ID; HomeActivity/storefront reuse it.
- Session: KEY_USER_DEFAULT in legacy request field `192`; TOKEN separately stored by login. RetrofitClient has a separate token setter and Bearer interceptor. Neither contract is assumed valid for the proposed service. Its BODY logging is also unsuitable for sensitive new requests.
- 030400683: merchant-level check-in with merchant `114.179` and consumer `53`, included in makeJsonForStoreFrontItems. makeJsonGetMerchantDetail constructs it but does NOT add it to the request.
- 010100368: merchant locations, merchant in `53`; a location listing is not proof of check-in.
- 010100020: business details. 010200517: consumer ads. 010400677: merchant-filtered ads. 010101034: active player information for merchant/date, used by the Nearby TV flow. None establishes a live audio URL contract.
- LOCATION_ID is cleared by HomeActivity; no active successful check-in writer was found. No verified merchant/location pair can safely be inferred from that preference.
- Existing stream directory always returns six placeholder rows. Listen Live does not use those as active streams.

## Implementation

Added model/live/LiveStream, LiveStreamRepository, RetrofitLiveStreamRepository; views/fragments/checkinTv/FragmentListenLive; layout/fragment_listen_live.xml; debug-only DemoLiveStreamRepository. Modified only the Listen Live branch in HomeActivity.

Reuses existing ExoPlayer 2.14.0 dependencies (core, HLS, DASH) and Retrofit. No dependency changes. One foreground player, audio focus handling, noisy-output handling, switch/release, pause/resume, buffering/errors, selected indicator, refresh/retry and empty state. Back/pause releases playback. Returning fetches again; manual refresh stops playback immediately, so a removed stream never continues while availability is unknown. No cached list or polling. YouTube/Vimeo hosts are rejected with an authorized-player/direct-URL explanation. Direct formats still depend on server encoding and device support.

Production factory deliberately reports unavailable. Retrofit adapter implements the proposed GET route, cancellation, validation, error handling and response closing but requires a supplied confirmed Api and Contract. It does not invent a JSON decoder or reuse unknown authentication. TODO: confirm deployed base URL/path, auth/session renewal and authorization, JSON success/empty/error schema, location ID semantics and successful check-in persistence, playback headers/URL expiration, redirects and supported formats. Backend remains authoritative for schedule, package status, assignment and showOnline. Once confirmed, wire the factory to the adapter and a merchant-bound location resolver; retain no-body-logging policy.

## Debug and verification

DemoLiveStreamRepository exists only under src/debug. A debug test subclass can override FragmentListenLive.createRepository() and return a retained demo instance. Populate LiveStream domain objects with authorized test URLs; set error for failures, empty streams for empty state, or mutate the list before refresh to test removal. No production route or hardcoded URL enables this harness. It is scaffolding, not an executed UI test or an exposed demo menu.

Per the latest instruction, no Gradle compilation, tests, installation or app launch was performed. Static source/diff review only; compilation and runtime behavior remain unverified.

Manual test matrix still pending: one/multiple/zero streams; missing or wrong merchant check-in; switch and pause/resume/stop; malformed, unreachable and page URLs; network loss; background/return; active stream removal; merchant/location change; back navigation; login/storefront/catalog/ads regression. The production API cannot be exercised until the contract and verified check-in flow are supplied. A location change must be read on every request by Contract.checkedInLocation, never from a cached selection.
