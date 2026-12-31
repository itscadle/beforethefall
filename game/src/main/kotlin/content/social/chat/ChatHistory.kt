package content.social.chat

import world.gregs.voidps.engine.data.Settings
import world.gregs.voidps.engine.entity.character.player.Player
import world.gregs.voidps.engine.entity.character.player.name
import java.time.DateTimeException
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

/**
 * Recent chat evidence from each player's perspective. Only accessed on the game thread.
 */
object ChatHistory {

    data class Entry(
        val time: Long,
        val sequence: Long,
        val type: String,
        val speaker: String,
        val speakerName: String,
        val text: String,
        val recipientName: String? = null,
    ) {
        fun format(formatter: DateTimeFormatter = FORMAT): String {
            val names = if (recipientName == null) speakerName else "$speakerName -> $recipientName"
            return "[" + formatter.format(Instant.ofEpochMilli(time)) + "] $type: $names: $text"
        }
    }

    private class History {
        val sent = ArrayDeque<Entry>()
        val publicMessages = linkedMapOf<String, ArrayDeque<Entry>>()
        val privateMessages = linkedMapOf<String, ArrayDeque<Entry>>()
    }

    private const val MAX_ENTRIES = 20
    private const val MAX_CONTEXT = 200
    private const val MAX_PEERS = 128
    private val MAX_AGE = TimeUnit.MINUTES.toMillis(5)
    private val FORMAT = DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneOffset.UTC)
    private val EVIDENCE_FORMAT = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss XXX")

    internal fun evidenceFormatter(): DateTimeFormatter {
        val zone = try {
            ZoneId.of(Settings["storage.reports.timeZone", "UTC"])
        } catch (_: DateTimeException) {
            ZoneOffset.UTC
        }
        return EVIDENCE_FORMAT.withZone(zone)
    }

    private val history = mutableMapOf<String, History>()
    private var sequence = 0L

    private fun entry(player: Player, type: String, text: String, recipient: Player? = null) = Entry(System.currentTimeMillis(), sequence++, type, player.accountName, player.name, text, recipient?.name)

    private fun account(name: String) = history.getOrPut(name) { History() }

    fun add(player: Player, type: String, text: String) {
        append(account(player.accountName).sent, entry(player, type, text))
    }

    /** Sent chat from a remote world is available for moderation, not as unseen report context. */
    fun add(account: String, type: String, text: String) {
        append(account(account).sent, Entry(System.currentTimeMillis(), sequence++, type, account, account, text))
    }

    /** Record only the direct private line actually delivered to this local recipient. */
    fun remotePrivate(speaker: String, speakerName: String, recipient: Player, text: String) {
        val entry = Entry(System.currentTimeMillis(), sequence++, "private", speaker, speakerName, text, recipient.name)
        append(account(speaker).sent, entry)
        append(account(recipient.accountName).privateMessages, speaker, entry)
    }

    /** Record the sender once, even for a bot with no network client. */
    fun publicMessage(player: Player, text: String): Entry {
        val entry = entry(player, "public", text)
        append(account(player.accountName).sent, entry)
        observePublic(player, entry)
        return entry
    }

    /** Record only recipients eligible to receive the public packet. */
    fun observePublic(observer: Player, entry: Entry) {
        append(account(observer.accountName).publicMessages, entry.speaker, entry)
    }

    fun privateMessage(player: Player, target: Player, text: String) {
        val entry = entry(player, "private", text, target)
        append(account(player.accountName).sent, entry)
        append(account(player.accountName).privateMessages, target.accountName, entry)
        if (player != target) {
            append(account(target.accountName).privateMessages, player.accountName, entry)
        }
    }

    /** Recent messages sent by [account], not messages they merely received. */
    fun recent(account: String): List<String> {
        val entries = history[account]?.sent ?: return emptyList()
        trim(entries)
        return entries.map { it.format() }
    }

    /**
     * The last 20 public lines from the two participants, recent nearby public context
     * separately, and up to 20 direct private lines exchanged between them.
     * Never read the accused's unseen public or unrelated private/clan conversations.
     */
    fun evidence(reporter: String, reported: String): List<String> {
        val observer = history[reporter] ?: return emptyList()
        val public = observer.publicMessages.values.flatMap { entries ->
            trim(entries)
            entries.toList()
        }.sortedBy { it.sequence }
        val participants = public.filter { it.speaker == reporter || it.speaker == reported }.takeLast(MAX_ENTRIES)
        val context = public.filter { it.speaker != reporter && it.speaker != reported }.takeLast(MAX_CONTEXT)
        val direct = observer.privateMessages[reported]?.let {
            trim(it)
            it.toList()
        }.orEmpty()
        val formatter = evidenceFormatter()
        return (participants + context + direct).sortedBy { it.sequence }.map { it.format(formatter) }
    }

    fun clear(account: String) {
        history.remove(account)
    }

    private fun append(peers: MutableMap<String, ArrayDeque<Entry>>, peer: String, entry: Entry) {
        val entries = peers.remove(peer) ?: ArrayDeque()
        append(entries, entry)
        peers[peer] = entries
        if (peers.size > MAX_PEERS) {
            peers.remove(peers.keys.first())
        }
    }

    private fun append(entries: ArrayDeque<Entry>, entry: Entry) {
        entries.addLast(entry)
        trim(entries)
    }

    private fun trim(entries: ArrayDeque<Entry>) {
        val expired = System.currentTimeMillis() - MAX_AGE
        while (entries.isNotEmpty() && (entries.size > MAX_ENTRIES || entries.first().time < expired)) {
            entries.removeFirst()
        }
    }
}
