package com.gamecaption.shared

import kotlinx.serialization.SerializationException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ProtocolTest {
    @Test
    fun messagesRoundTrip() {
        val messages = listOf(
            Hello("0123"), Paired, Ping, Clear, FontSize(40),
            CaptionMessage("id-1", "Let's go.", "Haydi gidelim.", 99L),
        )
        messages.forEach { assertEquals(it, Protocol.decode(Protocol.encode(it))) }
    }

    @Test
    fun futureFieldsAreIgnoredButUnknownMessagesFail() {
        assertEquals(Hello("0123"), Protocol.decode("""{"type":"hello","code":"0123","future":1}"""))
        assertFailsWith<SerializationException> { Protocol.decode("""{"type":"unknown"}""") }
    }

    @Test
    fun v1StillPairsAndV2CarriesStyleAndRegions() {
        assertEquals(1, (Protocol.decode("""{"type":"hello","code":"0001"}""") as Hello).version)
        assertEquals("""{"type":"paired"}""", Protocol.encode(Paired))
        assertEquals("""{"type":"font_size","size":40}""", Protocol.encode(FontSize(40)))
        val messages = listOf(Hello("0001", PROTOCOL_VERSION), StyleMessage(CaptionStyle.compact),
            TranslatedRegions(16f / 9f, listOf(TranslatedBox(RegionBounds(.1f, .2f, .4f, .5f), "Mesaj", -1, 0))))
        messages.forEach { assertEquals(it, Protocol.decode(Protocol.encode(it))) }
    }

    @Test
    fun lanUpdateOfferAndAcknowledgementsRoundTrip() {
        val update = AppUpdate(4, "0.4", "https://example.org/tv.apk", "a".repeat(64))
        val messages = listOf(TvUpdateSupport, TvUpdateOffer(update, 500_000), TvUpdateStatus("ready"), TvUpdateFinish)
        messages.forEach { assertEquals(it, Protocol.decode(Protocol.encode(it))) }
    }

    @Test
    fun tvUpdateTargetRoundTripsWithInstalledVersionAndAbis() {
        val target = TvUpdateTarget(listOf("armeabi-v7a"), 51)
        assertEquals(target, Protocol.decode(Protocol.encode(target)))
    }

    @Test
    fun tvRegionEditsKeepCoordinatesInBoundsAndRoundTrip() {
        val settings = TvRegions.initial.add("Oyun telefonu")
        val edited = settings.edit(checkNotNull(settings.current).adjust(dx = 1f, dh = -1f))
        assertEquals(true, edited.valid())
        assertEquals(1f, edited.current?.area?.right)
        assertEquals(edited, Protocol.decode(Protocol.encode(edited)))
        val reference = TvRegionReference(edited.selected)
        assertEquals(reference, Protocol.decode(Protocol.encode(reference)))
    }
}
