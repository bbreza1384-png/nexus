package app.nexusvpn.core.config

import kotlin.test.Test
import kotlin.test.assertTrue

class ImportValidationTest {
    private fun single(text: String) = ImportReader.read(text).single()

    @Test
    fun incompleteJsonIsNotSaved() {
        assertTrue(single("{}") !is ImportItem.FullConfig)
        assertTrue(single("""{"outbounds":[]}""") !is ImportItem.FullConfig)
    }

    @Test
    fun portOutOfRangeIsRejected() {
        assertTrue(single("trojan://pw@a.example.com:70000#x") is ImportItem.Failed)
        assertTrue(single("trojan://pw@a.example.com:0#x") is ImportItem.Failed)
    }

    @Test
    fun validLinkStillImports() {
        assertTrue(single("trojan://pw@a.example.com:443#x") is ImportItem.Ok)
    }
}
