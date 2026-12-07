package com.danielagapov.spawn.core.model

import com.danielagapov.spawn.core.network.SpawnJson
import kotlinx.serialization.builtins.ListSerializer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MutualFriendsDtoTest {
    private val preview = """[{"id":"a","username":"alex","name":"Alex Sample","profilePicture":null},{"id":"b","username":"bo","name":null,"profilePicture":"https://example.com/b.jpg"}]"""

    @Test
    fun recommendedFriendReadsThePreview() {
        val dto = SpawnJson.decodeFromString(
            RecommendedFriendUserDTO.serializer(),
            """{"id":"x","username":"xan","mutualFriendCount":5,"mutualFriends":$preview}""",
        )
        assertEquals(5, dto.mutualFriendCount)
        assertEquals(listOf("a", "b"), dto.mutualFriends.map { it.id })
        assertEquals("https://example.com/b.jpg", dto.mutualFriends[1].profilePicture)
    }

    @Test
    fun serversWithoutThePreviewStillDecode() {
        val recommended = SpawnJson.decodeFromString(RecommendedFriendUserDTO.serializer(), """{"id":"x","mutualFriendCount":2}""")
        val request = SpawnJson.decodeFromString(
            FetchFriendRequestDTO.serializer(),
            """{"id":"r","senderUser":{"id":"x"},"mutualFriendCount":2}""",
        )
        val search = SpawnJson.decodeFromString(
            SearchResultUserDTO.serializer(),
            """{"user":{"id":"x"},"relationshipType":"RECOMMENDED_FRIEND","mutualFriendCount":2}""",
        )
        assertTrue(recommended.mutualFriends.isEmpty())
        assertTrue(request.mutualFriends.isEmpty())
        assertTrue(search.mutualFriends.isEmpty())
    }

    @Test
    fun aNullPreviewBecomesEmpty() {
        val search = SpawnJson.decodeFromString(
            SearchResultUserDTO.serializer(),
            """{"user":{"id":"x"},"relationshipType":"FRIEND","mutualFriendCount":null,"mutualFriends":null}""",
        )
        assertTrue(search.mutualFriends.isEmpty())
    }

    @Test
    fun searchResultAndFriendRequestReadThePreview() {
        val search = SpawnJson.decodeFromString(
            SearchResultUserDTO.serializer(),
            """{"user":{"id":"x"},"relationshipType":"RECOMMENDED_FRIEND","mutualFriendCount":2,"mutualFriends":$preview}""",
        )
        val request = SpawnJson.decodeFromString(
            FetchFriendRequestDTO.serializer(),
            """{"id":"r","senderUser":{"id":"x"},"mutualFriendCount":2,"mutualFriends":$preview}""",
        )
        assertEquals(2, search.mutualFriends.size)
        assertEquals(2, request.mutualFriends.size)
    }

    @Test
    fun mutualFriendsEndpointIsABareArray() {
        val all = SpawnJson.decodeFromString(ListSerializer(MinimalFriendDTO.serializer()), preview)
        assertEquals(listOf("alex", "bo"), all.map { it.username })
    }

    @Test
    fun opensAsABaseUser() {
        val user = MinimalFriendDTO(id = "a", username = "alex", name = "Alex Sample", profilePicture = "p").toBase()
        assertEquals("a", user.id)
        assertEquals("Alex", user.firstName)
        assertEquals("@alex", user.handle)
        assertEquals("p", user.profilePicture)
    }
}
