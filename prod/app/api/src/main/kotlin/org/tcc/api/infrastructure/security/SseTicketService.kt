package org.tcc.api.infrastructure.security

import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Service
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class SseTicketEntry(
    val userId: UUID,
    val householdId: UUID,
    val expiresAt: Instant
)

@Service
class SseTicketService {

    private val tickets = ConcurrentHashMap<String, SseTicketEntry>()

    fun issueTicket(user: AuthenticatedUser, now: Instant = Instant.now()): Pair<String, Long> {
        val ticket = UUID.randomUUID().toString()
        tickets[ticket] = SseTicketEntry(
            userId = user.userId,
            householdId = user.householdId,
            expiresAt = now.plusSeconds(TICKET_TTL_SECONDS)
        )
        return ticket to TICKET_TTL_SECONDS
    }

    fun consumeTicket(ticket: String?, now: Instant = Instant.now()): SseTicketEntry? {
        if (ticket.isNullOrBlank()) return null
        val entry = tickets.remove(ticket.trim()) ?: return null
        return if (entry.expiresAt.isAfter(now)) entry else null
    }

    @Scheduled(fixedRate = 60_000L)
    fun purgeExpiredTickets() {
        val now = Instant.now()
        tickets.entries.removeIf { !it.value.expiresAt.isAfter(now) }
    }

    companion object {
        const val TICKET_TTL_SECONDS = 30L
    }
}
