package app.chatra.core.model

/**
 * Wynik „Osoby” w wyszukiwarce: rozmowa (także grupowa) albo kontakt bez rozmowy.
 * Uwaga właściciela 3.12.2026: wpisanie nazwy osoby musi ją znaleźć, nawet gdy nazwa nie występuje w treści.
 */
data class PersonHit(
    val title: String,
    val subtitle: String,
    val conversation: ConversationSummary? = null,
    val contact: Participant? = null,
)

private val Digits = Regex("[^0-9]")

/**
 * Każde słowo zapytania musi być początkiem słowa w nazwie lub numerze (bez polskich znaków i wielkości liter,
 * więc „mysz” znajdzie „Myszka”). Cyfry porównujemy jako ciąg w numerze: „601 234” znajdzie „+48 601 234 567”.
 */
fun matchPeople(query: String, conversations: List<ConversationSummary>, contacts: List<Participant>, limit: Int = 8): List<PersonHit> {
    val terms = searchTerms(query)
    if (terms.isEmpty()) return emptyList()
    val digits = query.replace(Digits, "")
    fun matches(names: List<String>, numbers: List<String>): Boolean {
        val words = names.flatMap { searchTerms(it) }
        val numberText = numbers.joinToString(" ") { it.replace(Digits, "") }
        return terms.all { term ->
            words.any { it.startsWith(term) } || (term.all(Char::isDigit) && digits.length >= 3 && digits in numberText)
        }
    }
    val threads = conversations.filterNot { it.trashed || it.blocked }
        .filter { row -> matches(listOf(row.title) + row.participants.mapNotNull { it.displayName }, row.participants.map { it.address.raw }) }
        .sortedByDescending { it.lastActivity }
        .map { row ->
            val subtitle = if (row.participants.size > 1) "${row.participants.size} osoby · rozmowa grupowa"
                else row.participants.firstOrNull()?.address?.raw?.takeIf { it != row.title } ?: "Rozmowa"
            PersonHit(row.title, subtitle, conversation = row)
        }
    // Kontakt z jedną rozmową już jest na liście; pokazujemy tylko tych, z którymi rozmowy jeszcze nie ma.
    val known = conversations.filter { it.participants.size == 1 }.map { recipientKey(it.participants.single().address.raw) }.toSet()
    val people = contacts.distinctBy { recipientKey(it.address.raw) }
        .filter { recipientKey(it.address.raw) !in known && matches(listOfNotNull(it.displayName), listOf(it.address.raw)) }
        .sortedBy { searchFold(it.label) }
        .map { PersonHit(it.label, if (it.displayName != null) it.address.raw else "Nowa rozmowa", contact = it) }
    return (threads + people).take(limit)
}
