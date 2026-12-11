package com.loopharbor.music

import com.loopharbor.music.data.remote.AndroidSigningCertHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class AndroidSigningCertHelperTest {

    @Test
    fun sha1HexFormatsUppercaseWithoutColons() {
        val hex = AndroidSigningCertHelper.sha1Hex("mixpocket-test".toByteArray())
        assertEquals(40, hex.length)
        assertFalse(hex.contains(":"))
        assertEquals(hex, hex.uppercase())
        assertEquals("43F68C5BCB72F756C3C5617FC4C0B5C5AF2B01DC", hex)
    }
}
