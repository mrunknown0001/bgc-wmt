package com.wmt.app.ui.messages

import com.squareup.moshi.Moshi
import com.wmt.app.data.remote.dto.ImConversationDto
import com.wmt.app.data.remote.dto.ImConversationPageDto
import com.wmt.app.data.remote.dto.ImMeDto
import com.wmt.app.data.repository.ImRepository
import com.wmt.app.domain.im.ConversationType
import com.wmt.app.domain.im.ImFixtures.conversation
import com.wmt.app.testing.FakeImApi
import com.wmt.app.util.Resource
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.inject.Provider

class GroupInfoTest {

    private val group = conversation(id = 20, type = ConversationType.GROUP, name = "Site team")

    @Test
    fun `a member who is not an admin gets no admin controls, picture ones included`() {
        val controls = GroupControls.of(group.copy(canManage = false, avatarUrl = "https://wmt.test/g.webp"), 100)

        assertFalse(controls.rename)
        assertFalse(controls.changePicture)
        assertFalse(controls.removePicture)
        assertFalse(controls.addPeople)
        assertFalse(controls.manageMembers)
        assertTrue(controls.leave)
    }

    @Test
    fun `an admin gets them all, remove picture only when there is one`() {
        val withPicture = GroupControls.of(group.copy(canManage = true, avatarUrl = "https://wmt.test/g.webp"), 100)
        assertTrue(withPicture.rename && withPicture.changePicture && withPicture.removePicture)
        assertTrue(withPicture.addPeople && withPicture.manageMembers)

        assertFalse(GroupControls.of(group.copy(canManage = true, avatarUrl = null), 100).removePicture)
    }

    @Test
    fun `a full group offers no Add people`() {
        assertFalse(GroupControls.of(group.copy(canManage = true), groupMaxMembers = group.memberCount).addPeople)
    }

    @Test
    fun `a direct conversation has no group controls`() {
        val controls = GroupControls.of(conversation(type = ConversationType.DIRECT).copy(canManage = true), 100)
        assertFalse(controls.rename || controls.changePicture || controls.addPeople || controls.manageMembers || controls.leave)
    }

    @Test
    fun `a group with a picture shows it, one without shows its initials`() {
        assertEquals(AvatarContent.Picture("https://wmt.test/g.webp"), avatarContent("Site team", "https://wmt.test/g.webp"))
        assertEquals(AvatarContent.Initials("ST"), avatarContent("Site team", null))
        assertEquals(AvatarContent.Initials("ST"), avatarContent("Site team", " "))
    }

    // --- Through the store ----------------------------------------------------

    private fun repository(api: FakeImApi, scope: TestScope) = ImRepository(
        api = api,
        moshi = Moshi.Builder().build(),
        partFactory = Provider { error("no files in this test") },
        scope = scope,
    )

    private suspend fun signedInWithGroup(api: FakeImApi, repo: ImRepository) {
        api.meResponse = { ImMeDto(id = 3, name = "Ana Cruz") }
        api.conversationsResponse = {
            ImConversationPageDto(data = listOf(ImConversationDto(id = 20, type = "group", name = "Site team", canManage = true)))
        }
        repo.refreshMe()
        repo.refreshConversations()
        assertNotNull(repo.state.value.conversation(20))
    }

    @Test
    fun `leaving removes the conversation from the store`() = runTest {
        val api = FakeImApi()
        val repo = repository(api, this)
        signedInWithGroup(api, repo)

        val result = repo.leave(20)

        assertTrue(result is Resource.Success)
        assertTrue("leave 20" in api.calls)
        assertNull(repo.state.value.conversation(20))
    }

    @Test
    fun `removing myself also removes the conversation`() = runTest {
        val api = FakeImApi()
        val repo = repository(api, this)
        signedInWithGroup(api, repo)
        api.removeMemberResponse = { """{"success":true}""" }

        val result = repo.removeMember(20, 3)

        assertEquals(Resource.Success(true), result)
        assertNull(repo.state.value.conversation(20))
    }

    @Test
    fun `removing someone else replaces the conversation with the one returned`() = runTest {
        val api = FakeImApi()
        val repo = repository(api, this)
        signedInWithGroup(api, repo)
        api.removeMemberResponse = { """{"id":20,"type":"group","name":"Site team","member_count":2,"can_manage":true}""" }

        val result = repo.removeMember(20, 9)

        assertEquals(Resource.Success(false), result)
        assertEquals(2, repo.state.value.conversation(20)?.memberCount)
    }
}
