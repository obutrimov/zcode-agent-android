package ru.obutrimov.zcodeagent.session

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkAdoptionTest {

    private val saved = "https://zcode.z.ai/remote/v4?app_version=4.0.0&sid=sid-one&mid=mid-one&name=name-one"
    private val newVersion = "https://zcode.z.ai/remote/v4?app_version=4.2.0&sid=sid-one&mid=mid-one&name=name-one"
    private val newSid = "https://zcode.z.ai/remote/v4?app_version=4.0.0&sid=sid-two&mid=mid-one&name=name-one"
    private val newMid = "https://zcode.z.ai/remote/v4?app_version=4.0.0&sid=sid-one&mid=mid-two&name=name-one"
    private val newName = "https://zcode.z.ai/remote/v4?app_version=4.0.0&sid=sid-one&mid=mid-one&name=name-two"
    private val newEverything =
        "https://zcode.z.ai/remote/v4?app_version=4.2.0&sid=sid-two&mid=mid-two&name=name-two"

    private fun decide(
        pageUrl: String,
        enabled: Boolean = true,
        savedLink: String? = saved,
        mainFrameFailed: Boolean = false,
    ): LinkAdoption = decideLinkAdoption(enabled, savedLink, pageUrl, mainFrameFailed)

    @Test
    fun disabledSettingIsNotAdopted() {
        assertEquals(LinkAdoption.NotAdopted, decide(newVersion, enabled = false))
    }

    @Test
    fun sameAddressIsNotAdopted() {
        assertEquals(LinkAdoption.NotAdopted, decide(saved))
    }

    @Test
    fun appVersionChangeIsAdopted() {
        assertEquals(
            "адрес с новой app_version заменяет сохранённую ссылку",
            LinkAdoption.Adopted(newVersion),
            decide(newVersion),
        )
    }

    @Test
    fun sidChangeIsAdopted() {
        assertEquals(
            "адрес с новым sid заменяет сохранённую ссылку",
            LinkAdoption.Adopted(newSid),
            decide(newSid),
        )
    }

    @Test
    fun foreignHostIsNotAdopted() {
        val foreign = "https://evil.com/remote/v4?app_version=4.2.0&sid=sid-two&mid=mid-two&name=name-two"
        assertEquals(LinkAdoption.NotAdopted, decide(foreign))
    }

    @Test
    fun httpSchemeIsNotAdopted() {
        val insecure = "http://zcode.z.ai/remote/v4?app_version=4.2.0&sid=sid-two&mid=mid-two&name=name-two"
        assertEquals(LinkAdoption.NotAdopted, decide(insecure))
    }

    @Test
    fun pathOutsideRemoteIsNotAdopted() {
        val query = "?app_version=4.2.0&sid=sid-two&mid=mid-two&name=name-two"
        val paths = listOf("/other", "/remote/v5", "/remote/v41", "/remote/v4/4.0.0/connect")
        for (path in paths) {
            val pageUrl = "https://zcode.z.ai$path$query"
            assertEquals("путь $path — не страница удалённого управления", LinkAdoption.NotAdopted, decide(pageUrl))
        }
    }

    @Test
    fun nonPageAddressIsNotAdopted() {
        assertEquals(LinkAdoption.NotAdopted, decide("about:blank"))
        assertEquals(LinkAdoption.NotAdopted, decide("https://zcode.z.ai/remote/v4?app_version=4.2.0&sid=abc def"))
    }

    @Test
    fun missingSidIsNotAdopted() {
        assertEquals(LinkAdoption.NotAdopted, decide("https://zcode.z.ai/remote/v4?app_version=4.2.0"))
        assertEquals(LinkAdoption.NotAdopted, decide("https://zcode.z.ai/remote/v4?app_version=4.2.0&sid="))
    }

    @Test
    fun fragmentIsDropped() {
        assertEquals(
            "фрагмент не попадает в сохранённую ссылку",
            LinkAdoption.Adopted(newVersion),
            decide("$newVersion#setup"),
        )
        assertEquals(
            "адрес, отличающийся только фрагментом, — та же сохранённая ссылка",
            LinkAdoption.NotAdopted,
            decide("$saved#setup"),
        )
    }

    @Test
    fun trailingSlashPathIsAdopted() {
        val slashed = "https://zcode.z.ai/remote/v4/?app_version=4.2.0&sid=sid-one&mid=mid-one&name=name-one"
        assertTrue(
            "путь с завершающим / — та же страница удалённого управления",
            decide(slashed) is LinkAdoption.Adopted,
        )
    }

    @Test
    fun mainFrameErrorIsNotAdopted() {
        assertEquals(LinkAdoption.NotAdopted, decide(newVersion, mainFrameFailed = true))
    }

    @Test
    fun missingSavedLinkIsNotAdopted() {
        assertEquals(LinkAdoption.NotAdopted, decide(newVersion, savedLink = null))
    }

    @Test
    fun changedListsAppVersion() {
        assertEquals("app_version", changedLinkParams(saved, newVersion))
    }

    @Test
    fun changedListsSid() {
        assertEquals("sid", changedLinkParams(saved, newSid))
    }

    @Test
    fun changedListsMid() {
        assertEquals("mid", changedLinkParams(saved, newMid))
    }

    @Test
    fun changedListsName() {
        assertEquals("name", changedLinkParams(saved, newName))
    }

    @Test
    fun changedListsKnownParamThatAppeared() {
        val bare = "https://zcode.z.ai/remote/v4?app_version=4.0.0&sid=sid-one"
        assertEquals("name", changedLinkParams(bare, "$bare&name=name-one"))
    }

    @Test
    fun changedListsEveryKnownParamTogether() {
        val changed = changedLinkParams(saved, newEverything).split(',').toSet()
        assertEquals(setOf("app_version", "sid", "mid", "name"), changed)
    }

    @Test
    fun changedReportsOtherForUnlistedParam() {
        assertEquals("other", changedLinkParams("$saved&hash=one", "$saved&hash=two"))
        assertEquals("other", changedLinkParams(saved, "$saved&hash=one"))
        assertEquals("other", changedLinkParams("$saved&hash=one", saved))
    }

    @Test
    fun changedReportsOtherWhenOnlyPathFormDiffers() {
        // Параметры совпадают, ссылки различаются завершающей косой чертой пути.
        val slashed = "https://zcode.z.ai/remote/v4/?app_version=4.0.0&sid=sid-one&mid=mid-one&name=name-one"
        assertEquals("other", changedLinkParams(saved, slashed))
    }
}
