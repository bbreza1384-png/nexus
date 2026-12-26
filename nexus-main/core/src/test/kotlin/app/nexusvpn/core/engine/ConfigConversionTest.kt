package app.nexusvpn.core.engine

import app.nexusvpn.core.config.AppSettings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ConfigConversionTest {
    private val conversion = ConfigConversion(listOf(SingBoxConfigConverter("app.test")))
    private val outbound = """{"type":"vless","server":"example.com","server_port":443,"future_field":"kept"}"""

    private fun input(engine: String = "sing-box", version: Int = 1, payload: String = outbound) =
        ConversionInput("vless", StoredEngineConfig(engine, version, payload), AppSettings(), "udp")

    @Test fun unknownFieldsReachTheEngine() {
        val result = conversion.convert(EngineType.SING_BOX, input())
        assertEquals(ConfigFormat.GENERATED, result.format)
        assertTrue("future_field" in result.content)
    }

    @Test fun anotherDialectOrSchemaIsNotReinterpreted() {
        assertFailsWith<EngineError.Unsupported> { conversion.convert(EngineType.SING_BOX, input(engine = "xray")) }
        assertFailsWith<EngineError.InvalidConfiguration> { conversion.convert(EngineType.SING_BOX, input(version = 2)) }
        assertFailsWith<EngineError.InvalidConfiguration> {
            conversion.convert(EngineType.SING_BOX, input(payload = "not json"))
        }
        assertFailsWith<EngineError.Unsupported> { conversion.convert(EngineType.XRAY, input()) }
    }

    @Test fun anUnknownStoredChoiceIsAnError() {
        assertFailsWith<EngineError.UnknownEngine> { EnginePreference.fromIds("later-engine", null) }
        assertEquals(EnginePreference(), EnginePreference.fromIds(null, ""))
        assertEquals(EnginePreference(profile = EngineType.SING_BOX), EnginePreference.fromIds("sing-box", "xray"))
    }

    @Test fun theAppWideChoiceSurvivesSaving() {
        assertEquals("sing-box", AppSettings.fromJson(AppSettings(engine = "sing-box").toJson()).engine)
        assertEquals("", AppSettings.fromJson("{}").engine)
    }
}
