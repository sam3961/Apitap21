# Android aTap chat update — 2026-10-13 client document

## Section 2 confirmation (code inspection, not a device test)

- Android opens only `https://ai.atapai.com/embed` for chat: **yes**. It does not bundle the widget or host custom chat HTML. The separate print WebView renders only the HTML supplied to the print bridge.
- Android requests a fresh aTap token for each opening: **no**. The existing implementation has no aTap token request or screen/ID parameters. The app's existing login token must not be substituted for the single-use aTap token.
- iOS: not inspected; this repository is Android only.

## Implemented

- The existing draggable floating icon opens the translucent chat activity over the current app screen. Removed the extra native sheet, header, border, and dim layer; the hosted widget supplies its own card and dimming.
- Transparent WebView with JavaScript, DOM storage, and inline media playback enabled. Both WebView navigation callbacks allow only HTTPS on ai.atapai.com (default HTTPS port).
- `AtapNative.close`, `AtapNative.print`, and `AtapNative.openUrl`, each taking one JSON string. Printing renders the supplied HTML in a separate WebView with no JavaScript or native bridge. External URLs must use HTTPS.
- Ordinary closing destroys the view without clearing persistent storage. Changes/removal of the persisted customer ID and clearing preferences delete WebStorage and cookies. New chat loads wait for cookie deletion to finish.
- Each opening creates a new view and loads /embed; the former cached-page reopening path was removed.

## Required before completion

Obtain the version 4 WebView contract and backend token API: endpoint, authentication, request/response fields, guest detection, and supported `screen` values. Then wire a newly issued token on every opening and current screen/product/merchant/order context. No token or screen names have been invented. Until this is supplied, chat retains the existing guest behavior even when the app customer is signed in.

Run all 13 client checklist rows on a real Android phone with signed-in and guest test customers; record yes/no per row and screenshots for failures. Compilation does not verify the hosted widget, printing UI, external video apps, persistence after process death, or account isolation on a real device. Rotation is currently locked by the existing activity manifest.

Do not report signed-in identity, product-specific answers, or token freshness as complete until the missing integration and device checks pass.

## Local validation

`./gradlew :app:compileDebugJavaWithJavac --offline` passed after the final changes. `git diff --check` passed. Real-phone checklist results are pending.

## Follow-up: input spacing and opening feedback

- Added a 12 CSS-pixel horizontal margin before Send, 12px horizontal input-row padding, and `min-width: 0` for the text input. This small Android presentation override targets the live widget's verified open shadow root; the widget itself still loads from aTap. It depends on the hosted element IDs remaining stable.
- The chat now starts loading without waiting for camera, microphone, or location permissions. Those permissions are requested only when the page uses the feature; permission results do not reload the chat.
- A native progress indicator appears while the hosted widget loads, then disappears when the input is visible. Main-page errors or a 20-second timeout display a message to go back and try again. No extra dim layer or native card is added.
- The injected spacing script passed Node checks for a missing widget, a ready widget, idempotent style installation, and the gap/input-width rules. Visual spacing and loading timing still need device verification.
