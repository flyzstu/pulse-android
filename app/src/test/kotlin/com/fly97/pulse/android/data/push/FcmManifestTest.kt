package com.fly97.pulse.android.data.push

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

class FcmManifestTest {

    @Test
    fun `PulseFcmService registers com_google_firebase_MESSAGING_EVENT`() {
        val manifest = listOf(
            File("src/main/AndroidManifest.xml"),
            File("app/src/main/AndroidManifest.xml"),
        ).firstOrNull { it.isFile }
        assertNotNull("AndroidManifest.xml not found", manifest)

        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val doc = factory.newDocumentBuilder().parse(manifest!!)
        val androidNs = "http://schemas.android.com/apk/res/android"

        val services = doc.getElementsByTagName("service")
        var fcmService: Element? = null
        for (i in 0 until services.length) {
            val el = services.item(i) as Element
            if (el.getAttributeNS(androidNs, "name") == ".data.push.PulseFcmService") {
                fcmService = el
                break
            }
        }
        assertNotNull("PulseFcmService must be declared in AndroidManifest.xml", fcmService)
        assertEquals("false", fcmService!!.getAttributeNS(androidNs, "exported"))

        val actions = fcmService.getElementsByTagName("action")
        val actionNames = (0 until actions.length).map { i ->
            (actions.item(i) as Element).getAttributeNS(androidNs, "name")
        }
        assertTrue(
            "PulseFcmService must handle com.google.firebase.MESSAGING_EVENT, got: $actionNames",
            actionNames.contains("com.google.firebase.MESSAGING_EVENT"),
        )
    }
}
