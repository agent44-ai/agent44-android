# agent44 for Android

Add customer support to your Android app in a few minutes: a chat with your team and AI agent, a help center, "update your app" screens and What's New. You manage all of it from your [agent44](https://agent44.ai) dashboard.

Native Kotlin and Jetpack Compose, for apps built with Compose or Views. It's the Android counterpart of [agent44 for Flutter](https://github.com/agent44-ai/agent44-flutter): the same screens, talking to agent44 in the same way.

**Other platforms:** [Flutter](https://github.com/agent44-ai/agent44-flutter) · [iOS](https://github.com/agent44-ai/agent44-ios) · [React Native](https://github.com/agent44-ai/agent44-react-native)

**Guides:** [agent44 for Android](https://agent44.ai/platforms/android) · [Force an app update on Android](https://agent44.ai/blog/force-update-ios-android-react-native) · [Show a What's New screen](https://agent44.ai/blog/whats-new-screen) · [developer docs](https://agent44.ai/help-center/developers)

---

## Quick start

### 1. Get your SDK key

In agent44, open **Settings › Apps**, pick your Android app (or **Add app**) and click **Create SDK key**. Copy it: it starts with `a44_pub_` and is shown only once.

### 2. Add the dependency

The SDK is published with [JitPack](https://jitpack.io/#agent44-ai/agent44-android). Add the repository in `settings.gradle.kts`:

```kotlin
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven("https://jitpack.io")
    }
}
```

and the SDK in your app's `build.gradle.kts`:

```kotlin
dependencies {
    implementation("com.github.agent44-ai:agent44-android:v1.0.1")
}
```

It needs **minSdk 24** (Android 7.0), compileSdk 36, Java 17 and **Kotlin 2.2 or newer** (the Kotlin Gradle plugin your app builds with). It brings OkHttp, Kotlin coroutines, kotlinx.serialization and Jetpack Compose; the screens use their own theme, so nothing in your app's theme changes.

The SDK's manifest adds the `INTERNET` and `ACCESS_NETWORK_STATE` permissions (the second resends unsent messages as soon as the device is back online) and its two activities; you don't need to add anything.

### 3. Start the SDK

In your `Application`:

```kotlin
class MyApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Agent44.configure(this, publicKey = "a44_pub_YOUR_ANDROID_KEY")
    }
}
```

(Register it with `android:name=".MyApp"` on `<application>` if you don't have one yet.)

`configure` never waits on the disk or the network. Calls made while it's starting wait for it.

### 4. Add a chat button

In Compose, put the round chat button in a corner of any screen. It shows the unread count, and a tap opens the chat:

```kotlin
import ai.agent44.ui.Agent44Launcher
import ai.agent44.ui.launcherAlignment

Box(Modifier.fillMaxSize()) {
    // … your screen …
    Agent44Launcher(Modifier.align(Agent44.launcherAlignment).padding(16.dp)) // left or right, as set in agent44
}
```

With Views:

```xml
<ai.agent44.ui.Agent44LauncherView
    android:layout_width="wrap_content"
    android:layout_height="wrap_content"
    android:layout_gravity="bottom|end"
    android:layout_margin="16dp" />
```

Or open the chat from your own button:

```kotlin
Agent44.openChat(context)
```

**That's it.** Run your app, tap the button and send a message. It appears in your agent44 inbox, and the "Install the SDK" step in your dashboard's setup checklist ticks itself off.

**Check it worked.** Open the chat: you should see your workspace's name and greeting. If the key is wrong or missing, a setup screen says what's wrong with it instead, and the debug console logs `agent44: showing the key problem in place of a screen: …`.

Before you submit to Google Play, see [Data the SDK collects](#data-the-sdk-collects) for the Data safety form.

---

## Tell agent44 who your users are

Call this after your user signs in (from a coroutine), so your team knows who they're talking to and the user sees their conversations on every device:

```kotlin
lifecycleScope.launch {
    try {
        Agent44.identify(
            Agent44User(
                userId = user.id,          // your app's own user id
                email = user.email,        // everything else is optional
                name = user.name,
                phone = user.phone,
                avatarUrl = user.photoUrl,
                company = Agent44Company(
                    name = "Acme",
                    url = "https://acme.com",
                    employment = Agent44Employment(title = "CTO"),
                    geolocation = Agent44Geolocation(city = "London", country = "GB"),
                ),
                signature = user.agent44Hash, // see "Verify your users" below
            ),
        )
    } catch (e: Agent44Exception) {
        // agent44 couldn't be reached or refused it: the previous identity stays. Try again later.
    }
}
```

And when they sign out (also a suspend function):

```kotlin
lifecycleScope.launch { Agent44.logout() }
```

`identify` throws an `Agent44Exception` when agent44 can't be reached or refuses the sign-in; nothing is kept on the device until it works. `logout` never throws for network errors. From Java, use the overloads that take an `Agent44Callback`.

People can chat before they sign in too. Their conversations move to their account when you call `identify`.

### Verify your users

Without verification, agent44 trusts the id you send. Anyone with your app's key and a user's id could then read that user's conversations. Identity verification stops that, and **new workspaces start with it enforced**: until your server signs user ids, `identify` is refused (401) and signed-in screens show their error state, while people who haven't signed in chat as usual.

1. In agent44, open **Settings › Identity verification** and click **Generate secret**. The secret starts with `a44_idv_` and is shown only once: copy it into your server's configuration. It belongs on your server only. One secret covers every app in the workspace (iOS, Android and web).
2. When your app signs in, have your server compute the HMAC-SHA256 of the user's id, keyed with the whole secret (the `a44_idv_` included). Return it as lowercase hex.
3. Pass it as `signature` to `Agent44.identify`. The SDK sends it with every request (`X-A44-User-Hash`).
4. If Enforce is off in your workspace, click **Turn on Enforce** once your app version with signatures is live.

```js
// Node, on your server
crypto.createHmac('sha256', process.env.AGENT44_IDENTITY_SECRET).update(user.id).digest('hex');
```

While Enforce is off, a missing or wrong signature is ignored and the id is trusted as sent. While it's on, a user id with a missing or wrong signature gets a 401: `identify` throws an `Agent44Exception` with `statusCode` 401. Either way, use ids that can't be guessed: your database id or a UUID, not an email address or a number like `42`.

### Verify with your sign-in provider instead

If your app signs people in with Firebase Auth, Supabase Auth or an OpenID Connect provider (Auth0, Clerk, Cognito…), connect it in **Settings › Identity verification** and pass the user's sign-in token instead of a signature: no server code needed. The token's `sub` must be the `userId` you pass. Either a signature or a token proves the user; sending both is fine.

```kotlin
val user = Firebase.auth.currentUser!!
Agent44.identify(Agent44User(userId = user.uid, token = user.getIdToken(false).await().token))

// Keep it fresh: most requests then never meet an expired token.
Firebase.auth.addIdTokenListener { auth: FirebaseAuth ->
    auth.currentUser?.getIdToken(false)?.addOnSuccessListener { Agent44.updateUserToken(it.token, null) }
}
```

Tokens expire (an hour, for Firebase). When agent44 answers that the token has expired, the SDK calls `configure`'s `onTokenExpired` once for every request refused at that moment, stores what it returns and sends each request again, once:

```kotlin
Agent44.configure(this, publicKey = "a44_pub_…", onTokenExpired = {
    Firebase.auth.currentUser?.getIdToken(true)?.await()?.token
})
```

Returning null (nobody is signed in to your provider any more) leaves the request refused. The token is kept like the signature, so the advice below on backups applies to it too.

### Keep the signature out of backups (recommended with verification)

With your app's key, the user id and signature are enough to act as that user, and the signature doesn't expire until you rotate the secret. By default the SDK keeps its values in the SharedPreferences file `agent44.xml`, which Android's auto-backup copies to a new phone.

Keep the user id and signature encrypted with a key in the Android Keystore instead:

```kotlin
Agent44.configure(this, publicKey = "a44_pub_…", storage = Agent44Storage.secureIdentity(this))
```

- Only the user id, signature and sign-in token move to `agent44_secure.xml`, encrypted with AES-GCM under a Keystore key that never leaves the device. Everything else stays in `agent44.xml`.
- A user signed in before you switched stays signed in: their id moves to the secure file on the next launch.
- A backup restored on another phone can't be decrypted there (the Keystore key isn't backed up), so the SDK starts signed out instead of acting as the previous phone's user.
- `logout()` clears both.

Leave the secure file out of backups too. Add `res/xml/backup_rules.xml` (Android 11 and lower):

```xml
<full-backup-content>
    <exclude domain="sharedpref" path="agent44_secure.xml" />
</full-backup-content>
```

and `res/xml/data_extraction_rules.xml` (Android 12 and later):

```xml
<data-extraction-rules>
    <cloud-backup>
        <exclude domain="sharedpref" path="agent44_secure.xml" />
    </cloud-backup>
    <device-transfer>
        <exclude domain="sharedpref" path="agent44_secure.xml" />
    </device-transfer>
</data-extraction-rules>
```

then point your manifest at both: `<application android:fullBackupContent="@xml/backup_rules" android:dataExtractionRules="@xml/data_extraction_rules" …>`. Without the secure storage you can exclude `agent44.xml` the same way; your app's own preferences aren't affected, since the SDK uses its own file.

---

## Everything you can open

Each of these is one line, called from any button or menu:

| What | Code |
|---|---|
| The chat (latest open conversation, or a new one) | `Agent44.openChat(context)` |
| Messenger (home, messages, help and updates tabs) | `Agent44.showMessenger(context)` |
| Start a new message | `Agent44.showNewConversation(context)` |
| The user's conversations | `Agent44.showConversations(context)` |
| Help center | `Agent44.showHelpCenter(context)` |
| Search help | `Agent44.showHelpSearch(context)` |
| Ask AI a question | `Agent44.showAskAi(context)` |
| One help article | `Agent44.showArticle(context, "abc123def4")` |
| What's new (changelog) | `Agent44.showChangelog(context)` |

The article id is the 10 characters after `/articles/` in the article's web address. Screens slide up over your app in the SDK's own activity, so they work from Compose and View-based apps alike. Asking for the screen already on top (a double tap) does nothing.

---

## Common tasks

### Show an unread messages badge

```kotlin
val unread by Agent44.unreadCount.collectAsState()
BadgedBox(badge = { if (unread > 0) Badge { Text("$unread") } }) {
    IconButton(onClick = { Agent44.showMessenger(context) }) { Icon(Icons.Default.Email, null) }
}
```

### React to what happens in the chat

```kotlin
lifecycleScope.launch {
    Agent44.events.collect { event ->
        when (event) {
            is MessageReceived -> analytics.log("support_reply", event.message.id)
            is PickerAnswered -> analytics.log("picked", event.pickerId to event.value)
            is ChatClosed -> Agent44.refreshUnreadCount()
            else -> Unit
        }
    }
}
```

Events: `SessionLoaded`, `ChatOpened`, `ChatClosed`, `MessageSent` (once agent44 has the message), `MessageReceived`, `PushReceived`, `PickerAnswered`, `FieldSubmitted`. `Agent44.sessionId` is this device's session id; it changes on `logout`.

### Tag users and log what they do

```kotlin
Agent44.setSegments(listOf("vip", "beta"))                // adds (suspends)
Agent44.setSegments(listOf("free"), overwrite = true)     // replaces
Agent44.trackEvent("Checkout failed", mapOf("cart_items" to 3), Agent44EventColor.RED)
```

Segments are 1–64 of `a-z`, `0-9`, `-` and `_` (an `IllegalArgumentException` otherwise; past 50 per user, an `Agent44Exception` 422). They show as **SDK segments** on the user's profile, and saved segments that use them can target push campaigns and in-app messages. `trackEvent` is best effort: event names are 1–100 ASCII letters, digits, spaces and `_ . : -`, starting with a letter or digit.

### Show messages in the chat

`showMessage` adds a message from your team to the chat, on the user's device only. It can be text, a file, a GIF, audio, a picker, a field or a carousel; the answer to a picker or field is sent as the user's reply.

```kotlin
Agent44.showMessage(
    PickerContent(
        id = "topic",
        text = "What is it about?",
        choices = listOf(PickerChoice("billing", "Billing", icon = "💳"), PickerChoice("bug", "Something isn't working", icon = "🐞")),
    ),
)
```

To open every new chat with a greeting, pass `welcomeMessages = listOf(TextContent("Hi there 👋"))` to `configure`.

### Workflows

Workflows are scripted conversations built in agent44 (**AI agent › Workflows**). One whose trigger is "a new chat starts" greets every new chat by itself: its messages show before the user writes, and its question's choices sit as chips over the message box. A tap sends the choice; typing works too. Nothing to set up in the app.

Start one whose trigger is "started by your app" by its id:

```kotlin
lifecycleScope.launch { Agent44.runWorkflow("onboarding") } // opens the chat on it
```

An unknown or turned-off workflow throws an `Agent44Exception` with `statusCode` 404 (`isNotFound`); a conversation already in a workflow, 409.

Messages a workflow sends are drawn with an initials tile, never the AI agent's eyes or its AI label (`Message.senderKind` is `SenderKind.WORKFLOW`); the AI agent's own messages are `SenderKind.AI_AGENT`.

A workflow's Email question (a field whose `format` is `email`, `FieldContent.isEmail`) opens the email keyboard with autofill and checks the address before sending it. The address is saved on the user's profile, and agent44 emails it a link to confirm it.

### Reach users after they've left

When a conversation waits on your team and agent44 has no email address for the user, the chat shows a "Get the reply by email" card at the end of the conversation (`Conversation.askEmail`). The address the user leaves is saved with `client.conversations.saveEmail(conversationId, email)`, agent44 emails it a link to confirm it, and your team's reply reaches them by email too. "No thanks" hides the card in that conversation until the app restarts. Turn it off in agent44's Settings › Inbox › Email for chat visitors.

### Show your team useful details about the user

```kotlin
// From a coroutine (or pass an Agent44Callback)
Agent44.setAttributes(mapOf("plan" to "pro", "seats" to 3))
Agent44.setAttributes(mapOf("trial" to null)) // null removes an attribute
```

The SDK sends the platform, app version, build, OS version, device model and language itself. Using RevenueCat with an App User ID that isn't your user id? Send `"revenuecat_app_user_id"` so your team sees the user's subscriptions. Values must be JSON: strings, numbers, booleans, null, lists and maps (send a date as an ISO 8601 string).

### Start a message with some text already typed

```kotlin
Agent44.showNewConversation(context, message = "I have a problem with my order…")
```

### Match your app's look

The screens have their own theme, made from the brand colour in your agent44 settings, and follow the system's light or dark mode.

```kotlin
Agent44.configure(
    this,
    publicKey = "a44_pub_…",
    theme = Agent44Theme(
        brandColor = 0xFF2F6BFF.toInt(),
        fontFamily = FontFamily(Font(R.font.inter)),
        darkMode = Agent44DarkMode.SYSTEM,
        chatStyle = Agent44ChatStyle(bubbleRadius = 18f),
    ),
)
```

**Wording and translations:** every piece of text is a string resource named `a44_*` (see the SDK's `res/values/strings.xml`). Define the same names in your app's `res/values` (or `res/values-fr`, …) to reword or translate them.

### Links in messages and articles

The SDK opens a link only when it's `https://`, `http://`, `mailto:` or `tel:`, or a deep link with one of your own schemes: pass `deepLinkSchemes = listOf("myapp")` to `configure`. Anything else (`intent:`, `javascript:`, `file:`, another app's scheme) does nothing and is logged.

### Put a screen inside your own layout

```kotlin
import ai.agent44.ui.Agent44Screen
import ai.agent44.ui.Route

Agent44Screen(Route.HelpCenter(), Modifier.fillMaxSize()) // in a tab of your app
```

---

### Actions Ana asks the user to confirm

When a workspace lets Ana, the AI agent, take an action for a signed-in user (an AI data lookup marked "Changes something", such as cancelling a subscription), she never runs it by herself. She sends a confirm card in the chat, and the action runs only when the user taps Confirm. Typing "yes" never counts. The SDK's chat draws these cards for you and says it can, so there's nothing to do. Ana only offers actions to users proven by identity verification.

If you draw your own chat, declare the capability and answer the card yourself:

```kotlin
Agent44.client.conversations.capabilities += "confirm_card"
val card = Agent44.client.conversations.confirm(conversationId, messageId, confirm = true)
```

A 409 means the card was already answered, expired, or a teammate took over; `ConversationsApi.confirmRefusal(error)` gives you the card as it now stands.

### Start a chat from an in-app message

An in-app message's button (a modal, a banner or What's New) can be set to **Start a chat** in Engagement. Tapping it opens the chat on a new conversation, where Ana answers first while she's on for chat. The SDK handles it; there's nothing to set up.

## Update prompts and What's New

By default, `configure` checks for this launch's in-app message as soon as an activity is on screen and shows the most important one: a **force update** (full screen, can't be dismissed, with "Contact support" for people who can't update), a **recommended update**, **What's New** after an update, an announcement (**modal**, **sheet** or **banner**) or a **chat** message from a teammate. The check runs once per launch, and again when the app comes back if it didn't finish (offline).

- A force update is only shown with a store page to send people to: the link set in agent44 (`https://` only), else Google Play's page for your package name.
- The SDK sends the device's Android version and API level, so an update people can't install isn't shown to them.
- **Surveys** ask one question in a sheet: a 0 to 10 score (NPS), a star rating, a choice from your options or a written answer, with an optional comment. The SDK sends the answer and the results show on the campaign's page. A star rating can offer your Google Play page afterwards to people who rated 4 or 5 and up; lower ratings stay with your team.
- **Event triggers**: give a modal, banner or survey a trigger event in the dashboard and it waits for `Agent44.trackEvent("order_placed")` instead of showing at launch. Names are compared without case; each shows at most once per launch.
- **Deep link buttons**: a message's button can open a screen of your app (`myapp://sale/42`). agent44 only sends such a message to an app that lists the scheme in `deepLinkSchemes`.
- **"Turn on notifications" buttons** (Android 13 and up): the SDK shows the system's notification prompt when the button is tapped. It needs `POST_NOTIFICATIONS` in your app's manifest (Firebase Messaging adds it), and users who already allow notifications don't get the message.
- To show them yourself, pass `onInAppMessage = InAppMessageHandler { message -> myUi.show(message); true }` and report what happened with `Agent44.trackInAppMessage(message.id, InAppMessageEvent.CLICKED)`. To decide when to check, pass `showInAppMessages = false` and call `Agent44.checkInAppMessages()`.

---

## Push notifications (optional)

agent44 sends replies from your team and AI agent, and push campaigns, through Firebase Cloud Messaging. Upload your Firebase service account in **Settings › Apps** (your Android app's **Push notifications** tab). The SDK doesn't depend on Firebase: hand it the token and the messages.

```kotlin
class MyMessagingService : FirebaseMessagingService() {
    override fun onNewToken(token: String) = Agent44.registerPushToken(token)

    override fun onMessageReceived(message: RemoteMessage) {
        // Shows agent44's notifications (except a reply to the conversation on screen) and opens them when tapped.
        if (Agent44.handlePush(this, message.data, message.notification?.title, message.notification?.body)) return
        // … your own notifications …
    }
}
```

At start-up, register the current token (`FirebaseMessaging.getInstance().token.addOnSuccessListener { Agent44.registerPushToken(it) }`), and pass `enabled = false` when the user has turned notifications off. On Android 13 and later, ask for `POST_NOTIFICATIONS` as usual.

When the app is in the background, Android shows agent44's notifications itself and a tap opens your launcher activity with the notification's data. Hand that to the SDK:

```kotlin
override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    Agent44.handlePushIntent(this, intent)
}

override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    Agent44.handlePushIntent(this, intent)
}
```

- A **reply** opens its conversation (also when the tap launched the app and `configure` is still starting).
- A **campaign** counts as opened and opens its link: an `https://` link or a deep link with one of your `deepLinkSchemes`. Pass `onOpenUrl` to route it yourself.
- `logout()` removes the token from the user; it's registered again for the next person.
- A campaign's **image** is shown by Android itself when the notification comes through Firebase. Building your own notifications? `pushImageUrl(data)` gives the image's `https://` address (`a44_image`).
- The SDK registers the device's **time zone** with its token, so a campaign set to "9:00 in each person's time zone" arrives at their 9:00.

Their data carries `a44_type` (`reply` or `campaign`), `a44_conversation_id`, `a44_message_id`, `a44_url` and `a44_image`; `Agent44.isAgent44Push(data)` tells them from your own.

---

## Data the SDK collects

The SDK writes nothing to logcat in release builds; debuggable builds log failures under the tag `agent44`. To collect failures in release builds, pass `onError` to `configure`: it only calls your handler, and sends nothing anywhere itself.

Use this for Google Play's Data safety form. It covers what the SDK itself sends; add what your app passes to `identify`, `setAttributes` and `trackEvent`. This is a guide, not legal advice.

**Sent automatically**

- **An anonymous id:** random, made on the device the first time the SDK runs, sent with every request. `logout()` replaces it.
- **Device and app:** platform, app version and build, Android version, device model, the device's language and region (like `en-GB`), and the SDK's version, at each launch.
- **Android version and API level** with each check for in-app messages, so an update this device can't install can be left out.
- **What the user does in the SDK's screens:** help articles opened, taps on "Talk to the team", and in-app messages shown, tapped or dismissed.

The SDK doesn't read the advertising id, location, contacts or the camera, sends no crash or performance data, and doesn't track users across other companies' apps.

**Only when your app provides it:** your user id, signature and sign-in token, the profile you pass to `identify`, attributes, segments and timeline events, and the push token (with whether notifications are on, the app version and the language).

**What the user types or attaches:** chat messages, answers to pickers and fields, replies to in-app chat messages, attachments they pick (photos from the system photo picker and files from the file picker, sent as they are, up to 10 MB each), conversation ratings and comments, help searches and Ask AI questions, and an email address if they leave one on the chat's "Get the reply by email" card.

**Stored on the device** (SharedPreferences `agent44.xml`, and `agent44_secure.xml` with the secure storage): the anonymous id, the user id, signature and sign-in token until `logout()`, the app version of the last launch, the push token and who it was registered for, the ids of in-app messages seen or tapped, and messages not yet sent (their text and the ids of files already uploaded).

**Where it goes:** over HTTPS to agent44 (`api.agent44.ai`), into your workspace. Ids and tokens go in headers or the body, never in URLs. Help articles open your help center's public page (`<your subdomain>.agent44.ai/help-center/…`) in a web view, which gets no user id: to it, the reader is an anonymous visitor. agent44 processes the data on your behalf: see the [privacy policy](https://agent44.ai/privacy) and the [Data Processing Agreement](https://agent44.ai/dpa).

**Data safety form:** declare *Personal info* (name, email, user ids, phone, if you pass them), *Messages* (in-app messages), *Photos and files* (attachments), *App activity* (in-app interactions, in-app search history) and *Device or other ids*, collected for App functionality and encrypted in transit.

---

## Error handling

| Call | Throws |
|---|---|
| `identify`, `setAttributes`, `setSegments`, `runWorkflow` | `Agent44Exception` when agent44 can't be reached (`isNetworkError`) or refuses (`statusCode`, `code` when the server gave a reason, `isTokenExpired` for an expired sign-in token `onTokenExpired` couldn't replace; `message` is safe to show) |
| everything that takes arguments | `IllegalArgumentException` for a bad argument: a malformed profile, a value that isn't JSON, a bad segment or event name, a blank scenario id |
| `logout`, `trackEvent`, `registerPushToken`, `checkInAppMessages`, `refreshUnreadCount`, push handlers, screens | never for network errors: failures are logged and go to `onError`, and screens show their own error state |

`configure` with a missing, secret (`a44_sec_…`) or malformed key is logged, reported to `onError` (`Agent44ErrorContext.CONFIGURE`) and the SDK stays off for the launch: the launcher hides and calls do nothing, and opening a screen shows "agent44 isn't set up" with what's wrong and, in debuggable builds, how to get a key. A key agent44 refuses (401) at launch shows the same screen. Using the SDK before `configure` throws `Agent44NotConfiguredError` in debuggable builds.

### Reporting SDK errors

```kotlin
Agent44.configure(this, publicKey = "a44_pub_…", onError = { error, context ->
    if (error is Agent44Exception && error.isNetworkError) return@configure
    Firebase.crashlytics.recordException(error) // context.name: "push_token", "settings", …
})
```

It's never called with message contents, push tokens or signatures.

---

## Troubleshooting

**"Module was compiled with an incompatible version of Kotlin"**
Your app builds with a Kotlin older than the SDK supports, or another dependency needs a newer one. The SDK needs Kotlin 2.2 or newer: update the Kotlin Gradle plugin (`org.jetbrains.kotlin.android` and `org.jetbrains.kotlin.plugin.compose`).

**Gradle can't find `com.github.agent44-ai:agent44-android`**
Add `maven("https://jitpack.io")` to `dependencyResolutionManagement.repositories` in `settings.gradle.kts` (step 2). If your project declares repositories in the root `build.gradle.kts` instead, add it there. The first build of a new version on JitPack can take a few minutes.

**`identify` fails with 401**
Your workspace enforces identity verification: pass a `signature` (or a sign-in `token`), or generate the secret first. See [Verify your users](#verify-your-users).

**Compose UI tests time out waiting for idle on an SDK screen**
The SDK's typing dots, the AI agent's eyes and loading placeholders animate while they're on screen. Set `Agent44Motion.animate = false` in your test setup to still them; screens then appear without moving, as with "Remove animations".

## Advanced: build your own screens

`Agent44.client` is the headless client the screens use: `conversations` (settings, list, create, get with paging and `pollAfterMillis`, send with client ids, markRead, rate, upload), `outbox`, `help` (info, collections, articles, search, feedback, `ask` as a `Flow<AskEvent>`), `engagement` (changelog, posts, in-app messages, events, chat replies), `devices` and `users`. Its calls are main-safe suspend functions.

---

## Not yet in this version

Compared with [agent44 for Flutter](https://github.com/agent44-ai/agent44-flutter) 1.0.0, this version doesn't have these yet:

- **Embedding:** the screens open in their own activity; there's no composable to put the messenger, help center or changelog inside your own layout (Flutter's `Agent44.embed`, iOS's `Agent44.embedded`).
- **GIFs** in the chat show their first frame only, and **audio** messages open as a link.
- **Images in changelog updates and posts** can't be opened full screen.
- **Ask AI** answers render Flutter's subset only (`[n]` citations, **bold** and `inline code`); lists and headings show as plain text.
- **Wording** is changed through string resources (`a44_*`), not a strings object passed to `configure`.

---

## Try the sample app

```sh
./gradlew :sample:installDebug -Pagent44.key=a44_pub_YOUR_ANDROID_KEY
```

## Contributing

```sh
./gradlew :agent44:testDebugUnitTest :agent44:assembleRelease :sample:assembleDebug
```

See [CLAUDE.md](CLAUDE.md) for the layout and the rules this SDK follows.

## License

MIT, see [LICENSE](LICENSE).
