## Unreleased

### Added

- **Get the reply by email.** When a conversation waits on your team and agent44 has no email address for the user, the chat shows a card asking for one, so the team's reply reaches them after they've left (`Conversation.askEmail`, set by agent44; turned off in Settings › Inbox › Email for chat visitors). The address is saved with the new `ConversationsApi.saveEmail`, which returns a `SavedEmail`, and agent44 emails it a link to confirm it. "No thanks" hides the card in that conversation until the app restarts. New strings: `a44_email_capture_title`, `a44_email_capture_body`, `a44_email_capture_label`, `a44_email_capture_hint`, `a44_email_capture_save`, `a44_email_capture_dismiss`, `a44_email_capture_invalid`, `a44_email_capture_saved`, `a44_email_capture_saved_confirmed`.
- **Workflow Email questions.** A field with `format: "email"` (`FieldContent.format`, `isEmail`) opens the email keyboard with autofill, checks the address before sending it, and shows `a44_email_capture_hint` when it has no placeholder of its own.

## 1.0.1

### Fixed

- After a signed-in user's sign-in token expired, the launch ping (`/v1/identify`) failed even when `onTokenExpired` returned a fresh token: the retry sent the old token in the request body, which agent44 reads before the `X-A44-User-Token` header, so it was refused again with a 401 "This user couldn't be verified". The stored token now travels only in the header, which the retry rebuilds.

## 1.0.0

### Release

- The first stable release, together with the Flutter, React Native, Android and iOS SDKs at the same version. From 1.0 the public API follows semantic versioning: minor and patch releases never break your code.

### Fixed

- Phones: the chat's header has the buttons on one row and the team card on its own row below, so the name and reply time are no longer squeezed. Held sideways with the keyboard up, the chat and Ask AI drop their header so the message box and Send fit above the keyboard.
- Messages that failed for want of a connection go out again as soon as the device is back online, instead of at the chat's next poll (up to a minute later). The SDK's manifest now also declares `ACCESS_NETWORK_STATE` for this.
- The status and navigation bar icons follow the screens' light or dark look, also when the device switches to dark mode with a screen up.
- The phone home shows the workspace's name beside its logo, as Flutter and the web do.
- Tablets: every messenger tab has the home's column, as in the Flutter SDK, so the close button stays in one place and titles line up with what's under them. Banners sit in the middle, and a carousel's cards use the chat's whole column.
- Pushed screens (the conversation list opened from a chat, help search, Ask AI) have back at the start, like a help collection's page.
- The home's newest update has the changelog's label colours: "New" in the brand colour, the others grey.

## 0.8.0

### Added

- Motion, on the same timings as every agent44 messenger (agent44's `docs/sdk/motion.md`, tokens in `ui/Motion.kt`): new messages rise in (yours from below and shown at 70% until sent, the team's and Ana's with a slight fade and scale, a burst 40 ms apart) and keep their place when the stored copy arrives, the typing dots now fade and lift in turn, Ana's eyes scan on a smoother curve, the typing row pops in, quick replies rise in one after another and dip when pressed, the Send button and launcher press and spring back, the launcher's eyes blink three times after it appears and its badges pop in, each tab's page rises in, pushed screens and the messenger's open and close use the contract's curves (and come from the left in right-to-left layouts), and first loads show placeholder rows after 300 ms instead of a spinner. With "Remove animations" nothing moves or scales. `Agent44Motion.animate = false` stills it all for your UI tests.

### Fixed

- Tapping a quick reply greyed out every chip; now the tapped one stays and the others fade out.
- Opening a chat from the messenger's home showed the home through it for a moment; the home now fades out before the chat fades in.

# Changelog

## 0.7.1

### Release

- Releases are tagged `vX.Y.Z` only (no plain `X.Y.Z` tag any more): the JitPack version is `v0.7.1`.

### Added

- Every request names the SDK, its version and the OS in `X-A44-SDK` (`android`), `X-A44-SDK-Version` and `X-A44-Platform` (`android`), the same three headers every agent44 SDK sends. agent44 shows them as the app's "SDK versions in use" and stores them on the contact (`sdk`, `sdk_version`, `platform`).
- Sign-in tokens: `Agent44User.token` proves the user with the workspace's sign-in provider (Firebase Auth, Supabase Auth, OpenID Connect), sent as `X-A44-User-Token` and `user_token` in `/v1/identify`; either it or `signature` is enough. `Agent44.updateUserToken` replaces it when the provider refreshes it. `configure`'s `onTokenExpired` is asked for a fresh token when agent44 answers 401 `identity_token_expired`: requests refused at the same time share one call, and each is sent again once (a message keeps its `client_id`). The token is kept with the signature (`agent44_secure.xml` with the secure storage).
- Confirm cards: the AI agent can ask the user to confirm an action it would take for them (cancel a subscription, change a booking). `ConfirmContent` draws as a card with Confirm and Cancel, then how it went (`a44_confirm_*` strings); nothing happens until the user taps. `ConversationsApi.confirm` answers one (`confirmRefusal` reads the card back from a 409), and `ConversationsApi.capabilities` declares `confirm_card`, which `Agent44.configure` sets for the SDK's own chat. Needs agent44 with AI actions.
- `Agent44Exception.code` and `.body`: the server's reason and whole JSON error, when it sent them. `Agent44ErrorContext.USER_TOKEN` reports an `onTokenExpired` that threw.
- Tablets: from 600dp wide the messenger has a navigation rail at the side (the workspace's logo, then each tab) instead of the bar at the bottom, and the home has two columns (conversations and news, then help and updates), like the Flutter SDK's tablet layout.
- Pull to refresh on the messenger's home, Messages, Help and Updates, and on a help collection.
- The messenger keeps what its home, Messages and Help last loaded for the session: going back to them shows that at once and refreshes in the background, instead of a spinner every time.
- The chat's header has a help search button (when the workspace has a help center) next to History, as in the Flutter SDK.
- Banners can be swiped away, sideways or up, when they can be dismissed; TalkBack offers "Dismiss" as an action.
- Ask AI shows the help center's intro before the first question, the question as the reader's bubble, and renders `inline code` in answers (with **bold** and `[n]` citations).
- New string resources: `a44_support_unavailable`, `a44_key_setup_*`, `a44_step_number`, `a44_badge_overflow`, `a44_dismiss`, `a44_message_label`, `a44_sent_at`. The key setup screen's words were hard-coded English; apps can now translate them like the rest.

### Changed

- Times in the chat: next to a speaker's name over their messages, and under the user's last message of a group ("Sent · 10:42" under the newest), as in the Flutter SDK.
- The chat's header shows an "Online" pill while the team or the AI agent answers now, instead of a dot on the logo; the line under the name says when the team replies.
- The message box is a card with the text on top and, under it, the attach buttons and a "Send" button with its label and a paper plane, like the Flutter SDK's. Removing an attachment is a 48dp touch target (it looks the same).
- Unread badges (the launcher, the Messages tab) grow with the count and the font size instead of being cut off, and cap at "99+" as on iOS (was "9+").
- The messenger's tab icons are outlined, like the Flutter SDK's.
- A help collection's page has back at the start, the collection's name as a small title that wraps instead of being cut off, and its description at the top. `Route.Collection` takes an optional `description`. Pushed screens' titles wrap to two lines.
- The changelog on a screen of its own (`showChangelog`) is titled "What's new" (`a44_changelog_title`), as on iOS; the messenger's Updates tab keeps "Latest updates".
- Error screens show a cloud with a line through it when the device is offline, and "Try again" is a filled button.
- Ask AI: "Talk to the team" is a filled button like the Help tab's, the question box empties once it's asked, and the sources list each article once.
- TalkBack reads out a confirm card's new status (working on it, done, failed) when it changes.
- The backdrop's twinkling dots read the system's "Remove animations" again when the app comes back, so turning it on stops them without reopening the screen.

### Fixed

- Apps on Kotlin 2.2 can use the SDK. It was built as Kotlin 2.4 (and pulled in kotlin-stdlib 2.4 and kotlinx-serialization 1.13), so apps on Kotlin 2.2 failed to compile with "compiled with an incompatible version of Kotlin". It's now built with language and API version 2.2, asks for kotlin-stdlib 2.2.21, and uses kotlinx-serialization 1.9.0.

## 0.7.0

### Added

- Workflows (agent44's scripted conversations, AI agent › Workflows), which replaced bot scenarios. `Agent44.runWorkflow` and `Agent44Client.runWorkflow` start one whose trigger is "started by your app" (`POST /v1/workflows/<id>/run`).
- The messenger's starter (`MessengerSettings.starter`, `WorkflowStarter`): a new chat opens with the workspace's greeting and a question before the user writes. Its choices sit as chips over the message box; a tap, or the user's first typed message, opens the conversation with `starter` (`StarterAnswer`) and agent44 writes the greeting, the answer and what comes next.
- Quick replies (`PickerStyle.QUICK_REPLIES`): a question's choices drawn as chips over the message box for the newest message only, gone once it's answered. The bubble shows the question alone.
- `Message.senderKind` (`AI_AGENT` or `WORKFLOW`, from `sender_kind`) and `Message.isFromAiAgent`: a workflow's messages are drawn with an initials tile and no AI label; only the AI agent's get the Horizon eyes and the "AI" pill, and TalkBack says "AI" only for those.

### Removed

- `runBotScenario`: bot scenarios are gone from agent44 (`/v1/bot-scenarios` answers 404). Use `runWorkflow` with the workflow's id.

## 0.6.0

### Added

- In-app messages whose button starts a chat (`open_chat`, `InAppMessageAction.OPEN_CHAT`): the button opens a new conversation, where the workspace's AI agent answers first when it's on. The SDK declares the `open_chat` capability, so released SDKs never get these messages.
- `MessengerSettings.showUpdates`: the messenger leaves out its Updates tab when the workspace switches it off in Design studio › Messenger (`show_updates` in `/v1/messenger`). The newest update still shows on the home.

### Changed

- The AI agent is drawn as agent44's Horizon character, as on the web: its messages show a small planet in the brand colour with two white eyes instead of an initial, the typing indicator shows the eyes scanning side to side while the AI agent is answering (still when animations are off; people keep the three dots), and the launcher shows the two eyes instead of a chat bubble. Teammates keep their photo or initial: eyes always mean the AI agent.
- The messenger's Updates tab leads with the newest update, large (its main image, labels and date, title and a two-line summary, with no card around it), then lists the earlier ones under "Earlier" as a title and date on one line.
- The help center's home is laid out like the web messenger's Help tab: a pill-shaped search field, the help center's tabs as pills (near-black when selected), then the tab's collections (name, description, article count) and loose articles as rows on the page instead of inside cards. A collection's screen lists its sub-collections and articles the same way.
- "Powered by agent44" shows at the bottom of the help center's home and the Updates tab too, as in the Flutter SDK, and on each screen it's a link: it opens `https://agent44.ai/?utm_source=android_sdk&utm_medium=referral&utm_campaign=powered_by` in the browser (`POWERED_BY_URL`), the same link (with each SDK's own `utm_source`) as the web messenger and the other SDKs.
- Changelog labels: "New" is in the brand colour and the others are grey on every SDK.
- The Updates list has no "Load more" button: the next page loads by itself as you scroll near the end, with a small spinner until it arrives.
- Screens that are still loading their first content (Updates, Help, Messages) show only a spinner, without the title bar.
- The help center's tab pills are smaller (36dp high, still a 44dp touch target).

### Fixed

- TalkBack reads out a reply that arrives while the chat is open (who wrote it, then its text). New strings: `a44_incoming_message`, `a44_sent_a_file`.
- In-app modals and sheets stay inside the status bar, cutout and gesture areas, and a long message scrolls inside the card.
- A message waiting for an event (`trigger`) is no longer lost when the app tracks the event before the launch check has its messages, or while another message is on screen: the event waits (up to a minute, the last 10 events) and its message shows once the check lands or the message on screen closes.

## 0.5.0

### Added

- Surveys: an in-app message can ask a 0 to 10 score, a star rating, a choice or a written answer (`InAppMessageKind.SURVEY`, `InAppMessage.survey`, `engagement.respondToSurvey()`). A star rating at or above the survey's threshold offers the store page afterwards.
- Event triggers: a message with `triggerEvent` waits for `Agent44.trackEvent` with that name instead of showing at launch (`InAppMessageCoordinator.onEvent`).
- Two button actions: `DEEP_LINK` (the app's own scheme, opened only when it's in `deepLinkSchemes`) and `REQUEST_PUSH`, which shows the system's notification prompt on Android 13 and up.
- `/v1/prompts` is sent `caps` (`engagement.capabilities`) so agent44 only returns messages this app can show, and `push=granted` once notifications are allowed.
- Push registration sends `timezone` and `utc_offset_minutes`, for campaigns sent at each user's local time.
- `pushImageUrl(data)` reads a campaign's image (`a44_image`).
- A changelog update's and a post's main image (`image` on `ChangelogEntry` and `Post`): above the title on its screen, and as the picture on its card (before, the first image in the text).
- Views for the dashboard's Engagement analytics: `engagement.trackChangelog()` and `trackPost()` report an update or post as shown (listed, or on the home) and clicked (opened), once each per session. The screens call them.

### Changed

- The home no longer shows the workspace's intro under the greeting, as in Flutter: when it mentioned the reply time, that showed twice.
- "Talk to the team" in the help center is a full-width button, not a text link.
- The reply-time note in a chat has a clock icon.

### Fixed

- On tablets, the help center's tab chips sat at the screen's edge instead of in the centred column with everything else.
- Text and icons on a brand-coloured button (Ask AI, the launcher) are now white whenever white reaches 3:1 on the brand colour, and black only on light colours such as yellow or orange. Before, white needed 4.5:1, so a saturated colour like pure red got black text that was hard to read.

## 0.2.0

### Added

- The home's greeting ends in "!" ("Hi there!") with a waving hand drawn by the SDK itself (wave.svg, bundled), instead of the 👋 emoji, which didn't draw on devices without an emoji font. The greeting, screen titles and the selected tab's label are a step lighter.
- Every SDK screen (home, messages, chat, help center, collections, articles, search, Ask AI, the changelog and posts) now sits on the messenger home's backdrop: a soft wash of the brand colour from the top end corner with twinkling brand-coloured dots. It is one shared component, still when animations are off. The glow is now radial from the corner, as in Flutter, instead of a flat band.
- A missing, malformed or refused public SDK key no longer leaves the app stuck or the screens empty. The SDK's screens show "agent44 isn't set up", what's wrong with the key and, in debug builds, the steps to get one from Settings › Apps. Release builds say only that support isn't available.
- `configure` with a missing or malformed key no longer throws in debuggable builds.

## 0.1.0

The first release of agent44 for Android: a native port of the Flutter SDK (agent44-flutter 0.3.0), talking to the same API in the same way.

- **Chat:** the messenger (home, messages, help and updates tabs), conversations with grouped bubbles, the AI agent's answers with their sources and an "AI" label, typing indicators, older messages loaded as you scroll up, ratings for closed conversations, and attachments (photos and files up to 10 MB).
- **Sending that doesn't lose messages:** a message shows the moment Send is pressed and goes out in the background, one at a time per conversation, each with a client id. Unsent messages are kept on the device, shown as "Not sent" with Try again and Delete, and retried by themselves once agent44 says a repeat can't send twice.
- **Bot scenarios and rich messages:** `runBotScenario`, `showMessage` and `welcomeMessages`, with pickers, fields, carousels, files, GIFs and audio.
- **Help center:** tabs, collections, search, articles in a web view (loaded with `?a44_embed=sdk`, file and content access off) with "Talk to the team", and Ask AI streamed with its sources.
- **In-app messages:** force updates (only with a store page to send people to), recommended updates, What's New, modals, sheets, banners and chat messages, checked once per launch with the device's OS version and API level.
- **Changelog and posts.**
- **Users:** `identify` with profile, company and identity-verification signature (sent as the new user, kept only once agent44 accepts it), `setAttributes`, `setSegments`, `trackEvent`, `logout`.
- **Push notifications** with FCM, without a Firebase dependency: `registerPushToken`, `handlePush`, `handlePushTap`, `handlePushIntent`, `handleForegroundPush`.
- **Storage:** SharedPreferences (`agent44.xml`) by default, or `Agent44Storage.secureIdentity(context)` to keep the user id and signature encrypted with an Android Keystore key.
- **Look:** the SDK's own theme from your brand colour, light and dark, large text, TalkBack labels and right-to-left layouts. Every string is an `a44_*` resource you can override or translate.

Not yet in this version (the README's "Not yet in this version" lists them): the tablet navigation rail, animated GIFs and in-chat audio playback, full-screen images in changelog updates and posts, and formatted Ask AI answers.
