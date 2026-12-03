package app.chatra.core.model

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PeopleSearchTest {
    private fun thread(id: String, title: String, vararg people: Participant, at: Long = 0) = ConversationSummary(
        ConversationId(id), people.toList(), title, Instant.ofEpochSecond(at), ConversationSummary.Preview.Text(""), 0, false,
    )
    private val myszka = Participant(Address("+48601234567"), "Myszka 🐭")
    private val tomek = Participant(Address("+48600111222"), "Tomek Wiśniewski")
    private val ania = Participant(Address("+48500999888"), "Ania Łęcka")

    @Test fun nameWithoutPolishCharactersOrCaseFindsConversation() {
        val hits = matchPeople("myszka", listOf(thread("1", "Myszka 🐭", myszka), thread("2", "Tomek Wiśniewski", tomek)), emptyList())
        assertEquals(listOf("Myszka 🐭"), hits.map { it.title })
        assertEquals("1", hits.single().conversation!!.id.value)
        assertEquals(listOf("Tomek Wiśniewski"), matchPeople("wisniew", listOf(thread("2", "Tomek Wiśniewski", tomek)), emptyList()).map { it.title })
        assertEquals(listOf("Ania Łęcka"), matchPeople("LECK", emptyList(), listOf(ania)).map { it.title })
    }

    @Test fun everyTermMustStartAWordAndDigitsMatchNumbers() {
        val threads = listOf(thread("1", "Myszka 🐭", myszka), thread("2", "Tomek Wiśniewski", tomek))
        assertTrue(matchPeople("szka", threads, emptyList()).isEmpty())
        assertEquals(listOf("Tomek Wiśniewski"), matchPeople("tomek wis", threads, emptyList()).map { it.title })
        assertEquals(listOf("Myszka 🐭"), matchPeople("601 234", threads, emptyList()).map { it.title })
        assertTrue(matchPeople("", threads, emptyList()).isEmpty())
    }

    @Test fun contactsWithoutConversationAreOfferedOnceAndGroupsMatchMemberNames() {
        val group = thread("g", "Brygada", tomek, ania, at = 5)
        val hits = matchPeople("ania", listOf(group, thread("1", "Myszka 🐭", myszka)), listOf(ania, ania.copy(displayName = "Ania Ł."), myszka))
        assertEquals(listOf("Brygada", "Ania Łęcka"), hits.map { it.title })
        assertEquals("2 osoby · rozmowa grupowa", hits.first().subtitle)
        assertEquals(ania.address, hits.last().contact!!.address)
        // Kontakt, z którym rozmowa już istnieje, nie dubluje się jako „Nowa rozmowa”.
        assertEquals(listOf("Myszka 🐭"), matchPeople("myszka", listOf(thread("1", "Myszka 🐭", myszka)), listOf(myszka)).map { it.title })
    }
}
