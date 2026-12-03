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
