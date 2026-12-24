---
name: ios-messages-progress
description: Progress log for the Ios-messages Android SMS app (app.ios.messages). Read before continuing any task on this project.
---

# Ios-messages progress

## Done
- Recently Deleted: "Recover All" and "Delete All" actions (with confirmation) via TrashStore.purgeAll/restoreAll, MessagesViewModel, ConversationsScreen.
- Drawing tool in chat: DrawingSheet.kt, "Draw" entry in the plus menu, result attached as PNG through the existing attach flow.
- Auto-resend of failed SMS (last 24h) when cell service returns: data/AutoResend.kt, started in MessagesApp, toggle in notifications settings (Prefs.autoResend).
- Conversation search now matches phone numbers by digits.

## Not applicable / skipped
- No voice-recording button exists in the composer, so the hide option is not needed.
- SMS has no Tapbacks, so notification grouping of reactions does not apply.
- Not done: background MMS sending, image thumbnails after offloading, nickname search in conversation list.
- Not compiled in the sandbox: build in CI and fix any compile errors first.

## iOS 26/27 redesign batch (latest)
- Home screen: centred small title + round filter button (FilterIcon) in the top bar; compose button moved to a round glass button next to the bottom search pill; the pill got a mic (voice search via system speech recogniser, `rememberVoiceInput`). Large title row removed.
- Quick replies (SmartReplyBar) are now a row of the chat LazyColumn, placed directly under the newest incoming message (no longer floating over it). Gray capsule chips with blue text.
- Input bar: 44dp glass plus circle + glass pill field, waveform icon when empty (dictation through `rememberVoiceInput`), blue send circle when there is text. Emoji panel is reached from the plus menu.
- Message long-press (ui/Ios27.kt + ContextOverlay `header`): reaction bar (sent as SMS text `emoji “quote”`, default SMS app only), Reply (quotes into the composer), Copy, Translate (ACTION_PROCESS_TEXT chooser), Select (selectable text dialog), More… (code/number/share/mute), Delete. No "Ask Siri" on Android.
- Conversation long-press: preview card opens on the next frame (no 250 ms DB wait), fixed 230dp card, icon rows (PinIcon, BellIcon, BubbleIcon, TrashIcon) with group gap before Delete. Menu corner radius 32dp.
- Smoothness: MainActivity no longer blurs the live screen at 4 radii while a menu springs open. It freezes a downscaled snapshot (BackdropCache / captureBackdrop), blurs that once and fades it in (GlassBackdrop). Old live blur remains only as a fallback if the snapshot fails.
- Not compiled in the sandbox: build in CI and fix any compile errors first.

- Audit round (data layer, smoothness, navigation between the three apps):
  - Shared core (identical in all three apps, keep it so): ContactCache sets PRAGMA synchronous=NORMAL (WAL), full comparison runs at most every 120 s (30 s on resume, 20 s after a provider change) instead of every 3-30 s, guard tick 12 s; SuiteBridge.ACTION_WARM + warmPeers() starts the other suite apps' processes (throttled to once per 90 s, from ContactCache's resume hook) so hopping between Phone, Messages and Contacts hits a warm process; SplashGate holds the splash at most 600 ms when the app was opened by a peer (hero/push extras).
  - Messages back: when the chat was opened by another suite app (returnToCaller) the system back is a plain BackHandler and the in-app edge swipe is off, so the conversation list is never revealed before the hand-back to the caller.
- Messages data: TrashStore moved from one sealed trash.json to SQLite (trash.db: id, at, count, sealed meta, sealed messages blob). The list reads only the short sealed headers; messages are decrypted only on restore. trash.json is imported once and deleted after a successful import (an unreadable file is left alone). A partly failed restore now keeps the messages the provider refused instead of purging the whole entry.
  - Messages data: per-thread SIM lookups (withSubIds, one query per thread) are skipped on single-SIM phones (SIM count cached 30 s; unknown without READ_PHONE_STATE = still tag). PendingInbox is sealed at rest like drafts and the trash; an unreadable file is renamed to pending_inbox.json.bad instead of being overwritten. syncContacts() runs only the delta sync (the deep comparison is scheduled by the cache).

- Full scan round (all three apps, by pattern): no runBlocking / commit() / GlobalScope; lazy lists are keyed; list transforms are remembered; receivers use goAsync; contact/call queries run off the main thread. Fixed what the scan did find: SuiteBridge.warmPeers runs its signature checks on a background thread (it is called from the main-thread resume hook).
- Messages: PhotoCache decodes avatars at <= ~256 px (was the full-size photo, tens of MB for a 12 MP picture); gradle.properties gains build caching and parallel builds.

## Motion pass (shared core, identical in all three apps)
- core Motion: pushF()/pushOffset() are critically damped springs (stiffness 400, thresholds 0.0015 / 1px) so pushes and gesture releases keep the finger velocity; PushMs 380 (XML window anims too); BackVelocity tracks predictive-back / edge-swipe speed; Tier.low(context) flags weak devices (low RAM, memoryClass <= 128, <= 4 cores).
- Weak devices: no full-screen blur behind menus (dim only), no tab cross-fade, no backdrop cross-fade in calls, animated call backdrop frozen.
- Phone/Contacts Nav: spring slides, no full-page fade on parallax, release uses gesture velocity. Shells: pushed parallax uses the same spring, blur steps of 10, bottom bar slides with the push spring.
- CallBackdrop: gradient brushes cached per size (drawWithCache), blobs drawn as translated circles instead of 3 full-screen rects per frame.
- Messages: edge swipe uses VelocityTracker (fling closes), no coroutine dispatch per drag event, menus open after 1 frame instead of 2, chat open waits at most 240 ms, per-row coordinates via onPlaced, core Hero.kt synced.
- Not compiled in the sandbox: build in CI and fix any compile errors first.

## Navigation and swipe pass
- Phone/Contacts RouteLayer: one Animatable (nav.progress) drives the first page slide, the base parallax and the dim for button back, edge back and push; AnimatedContent only animates depth 1 <-> 2+ page swaps. No skip flag, no timed reset.
- Swipe actions on call rows (Phone) and conversation rows (Messages) removed on purpose (too sensitive); the same actions stay in the long-press menus and edit mode.
- Contacts editor uses the detail screen palette (gradient backdrop, translucent cards, glass buttons, DetailAvatar).

## Glass pass
- liquidEdge ported from the phone app: specular rim, inner sheen and hairline now on liquidGlass and menuSurface.
- liquidGlass takes an optional interaction source: swell to 1.1 with a spring and a white highlight while pressed.
- glassFill matches the phone app values.

## Shared glass setting
- core/SuiteGlass holds the Liquid Glass clarity value; changing it in one app saves it and sends it to the other two through SuiteBridge (ACTION_GLASS), debounced while the slider moves.
- Messages settings (Display) has the same Liquid Glass slider, and glassFill follows the shared value.


## Round: avatar blur-up, scroll lag, shared design, baseline profile
- Photo drawn twice (initials/thumbnail first, real photo after): fixed in core/AvatarPhotos.kt, one loader for all three apps (Avatar.kt in Phone and Contacts, Avatar in Messages Components.kt now call it). Cache keyed by contact (thumbnail and display photo share an entry), so the list thumbnail is the blurred placeholder of the detail photo, which comes into focus (AvatarPhotoImage) instead of popping in. A cached photo is on screen in the first frame (no initials flash). Hero hop: Hero carries a ~4 KB JPEG preview (heroOf fills it, HeroHost.accept seeds the cache) so the Contacts / Messages landing screen draws the photo blurred on its first frame, in both the flying overlay and the real avatar. ContactCache.notifyChanged marks only the changed contacts stale (old image stays until the new one is decoded).
- Decode pool: 3 threads, requests nobody waits for any more are dropped before decoding, one provider stream per photo (was two). Detail screens use photoUri (display photo) with thumbUri as fallback; Phone sends photoUri ?: thumbUri in the hero.
- Phone Recents scroll: VectorPainters hoisted once per list (RowIcons), row text styles remembered, SimMenu/QuickMenu only called while open, animateItem only while editing, iOS fling (core IosScroll, UIScrollView 0.998/ms). CallDetailScreen: spam heuristic moved off the main thread (it ran during the push animation).
- Contacts list: rememberCaller() (ActivityResultLauncher registration) and 3 stringResource calls were per row; now once per screen. animateItem only while selecting, QuickMenu only while open, iOS fling. Messages conversation list uses the iOS fling.
- Design/motion (core, identical in all three apps): Motion has Apple springs (apple/smooth/snappy/bouncy/interactive, stiffness = (2*pi/response)^2) and press/menuIn/pop/layout/bubble/knob are expressed with them; LiquidGlass.kt holds IosDesign tokens (CardRadius 26 dp for grouped cards, menu/sheet/tile radii, glass fills, shadows) and the single liquidRim implementation (adds an inner shade for thickness); Phone/Contacts liquidEdge and Messages liquidEdge delegate to it; pressable / springPress use Motion.press() and 0.95 / 0.94 scale. Grouped cards in Phone, Contacts and Messages settings/detail screens use IosDesign.CardRadius.
- iOS 27 reference (checked on the web): no redesign, refined Liquid Glass (readability, translucency slider clear..tinted, sharper icon layers). The slider already exists (SuiteGlass).
- Baseline profile: new :baselineprofile module per app (BaselineProfileGenerator: cold start, fling both ways, tabs, push/pop), androidx.baselineprofile 1.3.4 (root plugins, app consumer block with dexLayoutOptimization, saveInSrc), BENCH=true only in the plugin's nonMinifiedRelease variant, workflow .github/workflows/baseline-profile.yml (manual, Gradle managed device pixel6Api34). Run it once, commit app/src/**/generated/baselineProfiles. Macrobenchmark: scrollNoProfile vs scrollWithProfile added to :benchmark.
- Not compiled in the sandbox (no Gradle / network): run the Build workflow first and fix any compile error; then run Baseline profile.

## Direct chat from peers, direct call
- core synced with Phone/Contacts (ContactPrefs, SuiteBridge.stamp/verified).
- MainActivity: a chat opened by Contacts/Phone (returnToCaller) is composed already open (no list flash, no slide); back hands over to the caller.
- PhoneLink.call: the chat header Call tile starts the Phone app's QuickCallActivity (stamped intent) and the call is placed at once; falls back to the keypad.
- Not compiled in the sandbox: build in CI and fix any compile error first.

## Round 2: names, drawing bar, glass avatar
- Negative letter-spacing removed; Avatar is translucent glass.
- DrawingSheet takes topInset/bottomInset measured in the activity window (Dialog insets are unreliable), so the colour bar sits above the navigation bar.
- core Hero flight and Motion.push are springs (core identical to Phone and Contacts).
- Not compiled in the sandbox: build in CI and fix any compile error first.

## Round 3
- core LiquidGlass.liquidRim: inner lensing band, zero-size guard (same file as Phone and Contacts).

## Round 4: elastic press
- core ElasticPress.kt: Modifier.elasticPress swells under the finger, stretches and shifts toward it, and springs back with a small overshoot (Motion.apple response .22/.6 in, .42/.5 out); it only observes pointers, never consumes.
- Used by PadKey (Phone keypad and in-call pad) and by the glass buttons in all three apps.
- Not compiled in the sandbox: build in CI and fix any compile error first.

## Round 5: liquid glass lens, spring switch
- core/glass: original Kotlin GlassView/GlassSource/Glass (live blur, 1.5x saturation, refraction lens API 33+, specular rim). Only the AGSL shaders are third-party: Kyant backdrop, Apache-2.0 (glass/NOTICE.txt). No GPL code. Default quality Light; Glass.setQuality(QUALITY_FULL) for the seven-band lens.
- Phone and Contacts: the activity content sits in a GlassSource and GlassBox draws a GlassView over it instead of BlurView (call backdrop in Phone still uses BlurView). Messages has no source/chrome split yet, so it keeps its own snapshot glass.
- core SpringSwitch: knob stretches on touch, follows the finger, settles with a spring; used by IosSwitch in all three apps.
- PadKey digit uses a fixed line height so every digit sits on the same line.
- Not compiled in the sandbox: build in CI and fix any compile error first.

## Live glass layers and context menu (Messages)
- Root: GlassSource(content ComposeView) + bars ComposeView + top ComposeView (menu dim, ContextOverlay, HeroLayer). Views carry fixed ids for saved state.
- ui/Chrome.kt: ChromePortal moves a composable into the bars or menu layer while its state stays in the screen. Each ChromeLayer supplies shift/covered so bars slide and clip with their screen.
- A new floating bar must be wrapped in ChromePortal, otherwise GlassBox falls back to a flat fill. A new composition local read inside a bar must be forwarded in ChromePortal.
- Full-screen UI drawn inside App must set covered = 1 for the bar layers (see setupShown).
- Menu blur is a live RenderEffect on content and bars; the PixelCopy snapshot path is removed.
- core unchanged. Not compiled: build in CI first.
- Check on device: long press with keyboard open, predictive back from chat, rotation/theme change, scroll smoothness with a menu open.

## iOS 27 pass
- Alerts, menus, popovers and the long press preview render in the menu layer with live GlassBox; no Popup or Dialog for them.
- Menus do not blur the screen; alerts and the long press overlay do.
- Alert: 300dp, 34dp corners, leading text, 48dp capsule buttons, settle from 1.125.
- Glass: lighter and denser dark tint, hairline edge, smaller shadow. Bar actions use the label colour.
- Selection bar is a floating Read All capsule and a trash circle.

## Drawing sheet
- DrawingSheet renders in the menu layer, not a Dialog: the Dialog window was shifted and cut the colour bar. It uses system bar paddings and flat glass.

## Contact info screen
- Tapping the sender name/avatar opens ui/ContactInfoScreen.kt (full-screen, always dark); replaces the old ContactSheet popover.
- Not compiled in the sandbox: build in CI.
