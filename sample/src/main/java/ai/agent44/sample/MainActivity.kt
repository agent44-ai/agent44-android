package ai.agent44.sample

import android.content.Intent
import android.os.Bundle
import ai.agent44.Agent44
import ai.agent44.model.Agent44EventColor
import ai.agent44.model.Agent44User
import ai.agent44.model.PickerChoice
import ai.agent44.model.PickerContent
import ai.agent44.ui.Agent44Launcher
import ai.agent44.ui.Agent44Screen
import ai.agent44.ui.Route
import ai.agent44.ui.launcherAlignment
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // Opened by tapping one of agent44's notifications while the app was in the background.
        Agent44.handlePushIntent(this, intent)
        setContent {
            MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
                Surface(Modifier.fillMaxSize()) { Sample() }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        Agent44.handlePushIntent(this, intent)
    }
}

/**
 * Every part of the SDK to try, in sections like the iOS example app: screens, the chat,
 * the user (with their id and email), in-app messages, and a screen embedded in the app.
 */
@Composable
private fun Sample() {
    val context = LocalContext.current
    val coroutines = rememberCoroutineScope()
    val unread by Agent44.unreadCount.collectAsState()
    var status by remember {
        mutableStateOf(if (Agent44.isConfigured || BuildConfig.AGENT44_KEY.isNotBlank()) "" else "Build with -Pagent44.key=a44_pub_… to try the SDK.")
    }
    var userId by rememberSaveable { mutableStateOf("sample-user-1") }
    var email by rememberSaveable { mutableStateOf("sample@example.com") }
    var embedded by rememberSaveable { mutableStateOf(false) }

    /** Runs [work] and says how it went in the status line. */
    fun run(done: String, work: suspend () -> Unit) {
        coroutines.launch {
            status = try {
                work()
                done
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                "Failed: ${e.message}"
            }
        }
    }

    if (embedded) {
        // A screen of the SDK inside the app's own layout, as in a tab.
        BackHandler { embedded = false }
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            TextButton({ embedded = false }, Modifier.padding(8.dp)) { Text("‹ Back to the sample") }
            Agent44Screen(Route.HelpCenter(), Modifier.weight(1f).fillMaxWidth())
        }
        return
    }

    Box(Modifier.fillMaxSize().safeDrawingPadding()) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.widthIn(max = 640.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                Column {
                    Text("agent44", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() })
                    Text(
                        if (unread > 0) "Sample app · $unread unread" else "Sample app",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (status.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Text(status, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                    }
                }

                Section("Screens") {
                    Item("Open the chat", "The user's newest open conversation, or a new one") { Agent44.openChat(context) }
                    Item("Messenger", "Home, messages, help and updates") { Agent44.showMessenger(context) }
                    Item("New conversation", "Starts with a message already written") { Agent44.showNewConversation(context, "I have a question about…") }
                    Item("Conversations", "Everything the user has written") { Agent44.showConversations(context) }
                    Item("Help center") { Agent44.showHelpCenter(context) }
                    Item("Search help") { Agent44.showHelpSearch(context) }
                    Item("Ask AI", "An answer from the help center's articles") { Agent44.showAskAi(context) }
                    Item("What's new", "The changelog") { Agent44.showChangelog(context) }
                }

                Section("Chat") {
                    Item("Show a picker in the chat", "A question with buttons, then the chat opens") {
                        Agent44.showMessage(
                            PickerContent(
                                id = "topic", text = "What is it about?",
                                choices = listOf(PickerChoice("billing", "Billing", icon = "💳"), PickerChoice("bug", "Something isn't working", icon = "🐞")),
                            ),
                        )
                        Agent44.openChat(context)
                    }
                    Item("Run the onboarding workflow", "A workflow whose trigger is \"started by your app\"") {
                        run("Workflow started") { Agent44.runWorkflow("onboarding", context) }
                    }
                }

                Section("User") {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(userId, { userId = it }, Modifier.fillMaxWidth(), label = { Text("User id") }, singleLine = true)
                        OutlinedTextField(
                            email, { email = it }, Modifier.fillMaxWidth(), label = { Text("Email") }, singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        )
                        Text(
                            "In a real app, the identity signature or sign-in token comes from your server.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    HorizontalDivider()
                    Item("Identify") {
                        val id = userId.trim()
                        if (id.isEmpty()) {
                            status = "Enter a user id first"
                        } else {
                            run("Signed in as $id") { Agent44.identify(Agent44User(userId = id, email = email.trim().ifEmpty { null })) }
                        }
                    }
                    Item("Tag as beta", "Adds the SDK segment \"beta\"") { run("Tagged as beta") { Agent44.setSegments(listOf("beta")) } }
                    Item("Log an event", "Shows on the user's timeline in the dashboard") {
                        Agent44.trackEvent("Opened the sample", color = Agent44EventColor.GREEN)
                        status = "Event logged"
                    }
                    Item("Log out") { run("Signed out") { Agent44.logout() } }
                }

                Section("In-app messages") {
                    Item("Check in-app messages again", "Shows one now if any is waiting") {
                        run("Checked in-app messages") { Agent44.checkInAppMessages(force = true) }
                    }
                }

                Section("Embedded") {
                    Item("Help center in a tab", "Agent44Screen inside the app's own layout") { embedded = true }
                }
            }
        }
        Agent44Launcher(Modifier.align(Agent44.launcherAlignment).padding(16.dp))
    }
}

/** A titled group of rows on a card. */
@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Text(
            title.uppercase(),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 16.dp, bottom = 6.dp).semantics { heading() },
        )
        Card(Modifier.fillMaxWidth()) { Column { content() } }
    }
}

/** One row: a title, an optional line under it, and a tap. */
@Composable
private fun Item(title: String, subtitle: String? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).defaultMinSize(minHeight = 52.dp).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
