package com.jeffarese.rexmobile.model

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import com.jeffarese.rexmobile.AnswerReceiver
import com.jeffarese.rexmobile.terminal.PromptOption
import com.jeffarese.rexmobile.terminal.QuestionTab
import com.jeffarese.rexmobile.terminal.ScreenPrompt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/** The notifications' channels, how a pane's alerts are spaced out, and a prompt's buttons. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NotifierTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val system = context.getSystemService(NotificationManager::class.java)
    private var now = 1_000_000L

    private fun notifier() = Notifier(context) { now }

    private fun alert(block: String, kind: Alert.Kind) = Alert("h1", "s1", block, kind, "Fix the tests", null)

    private fun findPosted(block: String): Notification? = system.activeNotifications.singleOrNull {
        it.id == Notifier.ALERT_ID && shadowOf(it.notification.contentIntent).savedIntent.getStringExtra(Notifier.EXTRA_BLOCK) == block
    }?.notification

    private fun posted(block: String): Notification = checkNotNull(findPosted(block))

    /** Posted without a sound or pop-up of its own, as NotificationCompat silences one. */
    private val Notification.quiet get() = group == NotificationCompat.GROUP_KEY_SILENT

    @Before
    fun grantNotificationPermission() {
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
    }

    @Test
    fun notificationPostsAreSkippedUntilPermissionIsGranted() {
        val notifier = notifier()
        val alert = alert("b1", Alert.Kind.BLOCKED)
        shadowOf(context).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)

        notifier.post(alert, "mac")
        notifier.updated("1.2.3")
        notifier.updateWatching("1 host connected")
        assertEquals(0, shadowOf(system).size())

        grantNotificationPermission()
        notifier.post(alert, "mac")
        notifier.updated("1.2.3")
        notifier.updateWatching("1 host connected")
        assertEquals(3, shadowOf(system).size())
    }

    @Test
    fun eachKindHasAChannelOfItsOwn() {
        system.createNotificationChannel(NotificationChannel("alerts", "Agents and programs", NotificationManager.IMPORTANCE_HIGH))
        val notifier = notifier()
        assertNull("the one channel alerts went to before", system.getNotificationChannel("alerts"))
        assertEquals(NotificationManager.IMPORTANCE_HIGH, system.getNotificationChannel(Notifier.CHANNEL_NEEDS_YOU).importance)
        assertEquals(NotificationManager.IMPORTANCE_DEFAULT, system.getNotificationChannel(Notifier.CHANNEL_RESULTS).importance)
        assertEquals(NotificationManager.IMPORTANCE_DEFAULT, system.getNotificationChannel(Notifier.CHANNEL_PROGRAMS).importance)

        notifier.post(alert("b1", Alert.Kind.BLOCKED), "mac")
        notifier.post(alert("b2", Alert.Kind.DONE), "mac")
        notifier.post(alert("b3", Alert.Kind.ERROR), "mac")
        notifier.post(alert("b4", Alert.Kind.NOTIFICATION), "mac")
        assertEquals(Notifier.CHANNEL_NEEDS_YOU, posted("b1").channelId)
        assertEquals(Notifier.CHANNEL_RESULTS, posted("b2").channelId)
        assertEquals(Notifier.CHANNEL_RESULTS, posted("b3").channelId)
        assertEquals(Notifier.CHANNEL_PROGRAMS, posted("b4").channelId)
        assertEquals("Needs you · mac", posted("b1").extras.getString(Notification.EXTRA_SUB_TEXT))
    }

    @Test
    fun anAgentFlippingBetweenStatesAlertsOnceEveryThirtySeconds() {
        val notifier = notifier()
        notifier.post(alert("b1", Alert.Kind.BLOCKED), "mac")
        assertFalse(posted("b1").quiet)

        // An agent flipping states: each post replaces the last, quietly.
        now += 5_000
        notifier.post(alert("b1", Alert.Kind.DONE), "mac")
        assertEquals(1, shadowOf(system).size())
        assertEquals(Notifier.CHANNEL_RESULTS, posted("b1").channelId)
        assertTrue(posted("b1").quiet)
        now += 20_000
        notifier.post(alert("b1", Alert.Kind.BLOCKED), "mac")
        assertTrue(posted("b1").quiet)

        // Another pane alerts as ever.
        notifier.post(alert("b2", Alert.Kind.DONE), "mac")
        assertFalse(posted("b2").quiet)

        // Once the time has passed since the pane last alerted, it alerts again.
        now += 6_000
        notifier.post(alert("b1", Alert.Kind.ERROR), "mac")
        assertFalse(posted("b1").quiet)

        // As it does once the user has looked.
        now += 1_000
        notifier.cancel("h1", "s1", "b1")
        notifier.post(alert("b1", Alert.Kind.BLOCKED), "mac")
        assertFalse(posted("b1").quiet)
    }

    @Test
    fun moreUrgentNewsAlertsWithinTheThirtySeconds() {
        val notifier = notifier()
        // Claude finishes, then asks for permission soon after, as for a message queued meanwhile.
        notifier.post(alert("b1", Alert.Kind.DONE), "mac")
        assertFalse(posted("b1").quiet)
        now += 10_000
        notifier.post(alert("b1", Alert.Kind.BLOCKED), "mac")
        assertFalse(posted("b1").quiet)
        // Finishing or needing the user again so soon after is quiet.
        now += 10_000
        notifier.post(alert("b1", Alert.Kind.DONE), "mac")
        assertTrue(posted("b1").quiet)
        notifier.post(alert("b1", Alert.Kind.BLOCKED), "mac")
        assertTrue(posted("b1").quiet)

        // A program's own notification is the least of them: a result just after one alerts.
        notifier.post(alert("b2", Alert.Kind.NOTIFICATION), "mac")
        assertFalse(posted("b2").quiet)
        now += 1_000
        notifier.post(alert("b2", Alert.Kind.ERROR), "mac")
        assertFalse(posted("b2").quiet)
        notifier.post(alert("b2", Alert.Kind.NOTIFICATION), "mac")
        assertTrue(posted("b2").quiet)
    }

    @Test
    fun aPermissionPromptComesWithItsCommandAndAnswers() {
        val screen = PanePrompts.screenOf(vt("claude-permission-bash-staged"), 46, 30)
        val prompt = PanePrompt("h1", "s1", "b1", screen.prompt!!, seenAt = 42)
        notifier().post(alert("b1", Alert.Kind.BLOCKED), "mac", prompt)

        val n = posted("b1")
        assertEquals("Do you want to proceed?", n.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        assertEquals("Bash command\ndate > out2.txt\nDo you want to proceed?", n.extras.getCharSequence(Notification.EXTRA_BIG_TEXT).toString())
        assertEquals(3, n.actions.size)
        assertEquals("Yes", n.actions[0].title)
        assertTrue(n.actions[1].title.startsWith("Yes, and always allow"))
        assertEquals("No", n.actions[2].title)
        // Typed into a terminal: only once the phone is unlocked.
        assertTrue(n.actions.all { it.isAuthenticationRequired })

        // Each button carries the prompt as read, to check the screen against.
        val pending = shadowOf(n.actions[2].actionIntent)
        assertTrue(pending.isBroadcast)
        assertEquals(AnswerReceiver::class.java.name, pending.savedIntent.component?.className)
        val tap = Notifier.answerTap(pending.savedIntent)!!
        assertEquals("No", tap.option.label)
        assertEquals("Fix the tests", tap.title)
        assertEquals("mac", tap.hostLabel)
        assertEquals(PanePrompt("h1", "s1", "b1", tap.prompt.prompt, 42), tap.prompt)
        assertEquals(prompt.prompt.question, tap.prompt.prompt.question)
        assertEquals(prompt.prompt.context, tap.prompt.prompt.context)
        assertEquals(prompt.prompt.options.map { it.label }, tap.prompt.prompt.options.map { it.label })
        assertEquals(3, tap.prompt.prompt.options.indexOf(tap.option))
    }

    @Test
    fun aQuestionOffersEachOfItsAnswers() {
        val screen = PanePrompts.screenOf(vt("claude-ask-colour-staged"), 46, 30)
        notifier().post(alert("b1", Alert.Kind.BLOCKED), "mac", PanePrompt("h1", "s1", "b1", screen.prompt!!, seenAt = 1))
        assertEquals("Which of these three colours do you prefer?", posted("b1").extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        assertEquals(listOf("Red", "Green", "Blue"), posted("b1").actions.map { it.title.toString() })
    }

    @Test
    fun aLongQuestionOffersItsFirstTwoAnswers() {
        val options = listOf("Red", "Green", "Blue", "Purple").mapIndexed { i, label -> PromptOption(i + 1, label, selected = i == 0) } +
            PromptOption(5, "Type something.", role = PromptOption.Role.OWN)
        val question = ScreenPrompt(ScreenPrompt.Kind.MENU, "Which colour?", options, tabs = listOf(QuestionTab("Colour", QuestionTab.State.OPEN)))
        val prompt = PanePrompt("h1", "s1", "b1", question, seenAt = 1)
        assertEquals(listOf("Red", "Green"), Notifier.offered(prompt).map { it.label })
        notifier().post(alert("b1", Alert.Kind.BLOCKED), "mac", prompt)
        assertEquals(listOf("Red", "Green"), posted("b1").actions.map { it.title.toString() })
        assertEquals("Which colour?", posted("b1").extras.getCharSequence(Notification.EXTRA_TEXT).toString())
    }

    @Test
    fun anAnswerSaysHowItWentInItsNotification() {
        val notifier = notifier()
        val screen = PanePrompts.screenOf(vt("claude-permission-bash-staged"), 46, 30)
        val prompt = PanePrompt("h1", "s1", "b1", screen.prompt!!, seenAt = 42)
        notifier.post(alert("b1", Alert.Kind.BLOCKED), "mac", prompt)
        val tap = Notifier.answerTap(shadowOf(posted("b1").actions[0].actionIntent).savedIntent)!!

        notifier.answering(tap)
        assertEquals("Answering: Yes…", text("b1"))
        assertEquals(0, posted("b1").actions?.size ?: 0)
        assertTrue(posted("b1").quiet)
        notifier.answered(tap, PanePrompts.Answer.CHANGED)
        assertEquals("Not answered: the screen has changed since. Tap to open it.", text("b1"))
        notifier.answered(tap, PanePrompts.Answer.UNREACHABLE)
        assertEquals("Not answered: couldn't reach mac. Tap to open it.", text("b1"))

        // Taken, it says so for a moment, then goes.
        notifier.answered(tap, PanePrompts.Answer.ANSWERED)
        assertEquals("Answered: Yes", text("b1"))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(5))
        assertNull(findPosted("b1"))

        // Claude finishing meanwhile stays: its alert has taken the answer's place.
        notifier.post(alert("b1", Alert.Kind.BLOCKED), "mac", prompt)
        notifier.answered(tap, PanePrompts.Answer.ANSWERED)
        notifier.post(alert("b1", Alert.Kind.DONE), "mac")
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(5))
        assertEquals(Notifier.CHANNEL_RESULTS, posted("b1").channelId)
        assertEquals("Finished", text("b1"))
        // And how a late answer went leaves it be.
        notifier.answered(tap, PanePrompts.Answer.CHANGED)
        assertEquals("Finished", text("b1"))
    }

    @Test
    fun sharedBlockIdsHaveIndependentNotificationsAndIntents() {
        val notifier = notifier()
        val screen = PanePrompts.screenOf(vt("claude-permission-bash-staged"), 46, 30).prompt!!
        // Distinct hosts whose IDs hash alike, plus another session on the first host.
        val panes = listOf(PanePrompt("Aa", "s1", "b1", screen, 42), PanePrompt("BB", "s1", "b1", screen, 42), PanePrompt("Aa", "s2", "b1", screen, 42))
        fun post(p: PanePrompt, title: String, label: String): Notification {
            notifier.post(Alert(p.hostId, p.sessionId, p.blockId, Alert.Kind.BLOCKED, title, null), label, p)
            return checkNotNull(shadowOf(system).allNotifications.singleOrNull { it.extras.getString(Notification.EXTRA_TITLE) == title })
        }
        val posted = panes.mapIndexed { i, p -> post(p, "pane $i", "host $i") }
        assertEquals(3, shadowOf(system).size())
        assertTrue(posted.none { it.quiet })
        assertEquals(3, posted.map { it.contentIntent }.toSet().size)
        assertEquals(3, posted.map { it.actions.first().actionIntent }.toSet().size)

        val renamed = post(panes.first(), "renamed pane", "renamed host")
        assertTrue(renamed.quiet)
        assertEquals(posted.first().contentIntent, renamed.contentIntent)
        assertEquals(posted.first().actions.first().actionIntent, renamed.actions.first().actionIntent)
        val taps = posted.zip(panes).map { (n, p) ->
            val open = shadowOf(n.contentIntent).savedIntent
            assertEquals(p.hostId, open.getStringExtra(Notifier.EXTRA_HOST))
            assertEquals(p.sessionId, open.getStringExtra(Notifier.EXTRA_SESSION))
            assertEquals(p.blockId, open.getStringExtra(Notifier.EXTRA_BLOCK))
            val tap = Notifier.answerTap(shadowOf(n.actions.first().actionIntent).savedIntent)!!
            assertEquals(Triple(p.hostId, p.sessionId, p.blockId), Triple(tap.prompt.hostId, tap.prompt.sessionId, tap.prompt.blockId))
            tap
        }
        assertEquals("renamed host", taps.first().hostLabel)
        assertEquals("renamed pane", taps.first().title)

        // A fresh prompt must not rewrite an old button or be updated by its old answer.
        val fresh = post(panes.first().copy(seenAt = 43), "fresh prompt", "renamed host")
        assertEquals(42L, Notifier.answerTap(shadowOf(renamed.actions.first().actionIntent).savedIntent)!!.prompt.seenAt)
        notifier.answered(taps.first(), PanePrompts.Answer.CHANGED)
        assertEquals(fresh, shadowOf(system).allNotifications.single { it.extras.getString(Notification.EXTRA_TITLE) == "fresh prompt" })

        notifier.answering(taps[1])
        notifier.answered(taps[1], PanePrompts.Answer.ANSWERED)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(5))
        assertEquals(setOf("fresh prompt", "pane 2"), shadowOf(system).allNotifications.map { it.extras.getString(Notification.EXTRA_TITLE) }.toSet())
        assertTrue(post(panes[2], "pane 2", "host 2").quiet)
        assertFalse(post(panes[1], "pane 1", "host 1").quiet)

        notifier.cancel(panes[0].hostId, panes[0].sessionId, panes[0].blockId)
        assertEquals(setOf("pane 1", "pane 2"), shadowOf(system).allNotifications.map { it.extras.getString(Notification.EXTRA_TITLE) }.toSet())
        assertFalse(post(panes[0], "pane 0", "host 0").quiet)
        assertTrue(post(panes[1], "pane 1", "host 1").quiet)
    }

    @Test
    fun anAlertDoesNotOfferAnswersForAnotherPane() {
        val screen = PanePrompts.screenOf(vt("claude-permission-bash-staged"), 46, 30).prompt!!
        notifier().post(alert("b1", Alert.Kind.BLOCKED), "mac", PanePrompt("h2", "s1", "b1", screen, seenAt = 0))
        val posted = posted("b1")
        assertEquals(0, posted.actions?.size ?: 0)
        assertEquals("Needs you", text("b1"))
    }

    private fun text(block: String) = posted(block).extras.getCharSequence(Notification.EXTRA_TEXT).toString()

    private fun vt(name: String) = javaClass.classLoader!!.getResource("screens/$name.vt")!!.readText()
}
