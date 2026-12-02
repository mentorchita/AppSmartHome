package com.example.smarthome

import com.example.smarthome.data.parseHostPort
import com.example.smarthome.domain.MorsePassword
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MorsePasswordTest {
    @Test fun correctPassword() {
        var input = ""
        ".--.-.".forEach { input = MorsePassword.append(input, it) }
        assertTrue(MorsePassword.isCorrect(input))
    }

    @Test fun wrongPasswords() {
        assertFalse(MorsePassword.isCorrect(""))
        assertFalse(MorsePassword.isCorrect(".--.-"))
        assertFalse(MorsePassword.isCorrect(".--.-.."))
        assertFalse(MorsePassword.isCorrect("-..-.-"))
    }

    @Test fun ignoresForeignSymbolsAndLimitsLength() {
        assertEquals("", MorsePassword.append("", 'x'))
        val full = ".".repeat(MorsePassword.MAX_LENGTH)
        assertEquals(full, MorsePassword.append(full, '-'))
    }

    @Test fun displayUsesEmDash() {
        assertEquals(".—.", MorsePassword.display(".-."))
    }
}

class AddressParserTest {
    @Test fun hostWithPort() {
        assertEquals("192.168.4.1" to 8080, parseHostPort("192.168.4.1:8080"))
        assertEquals("smarthome.local" to 9000, parseHostPort(" smarthome.local:9000 "))
    }

    @Test fun hostWithoutPortUsesDefault() {
        assertEquals("192.168.1.50" to 8080, parseHostPort("192.168.1.50"))
    }

    @Test fun invalidInput() {
        assertNull(parseHostPort(""))
        assertNull(parseHostPort("   "))
        assertNull(parseHostPort(":8080"))
        assertNull(parseHostPort("host:abc"))
        assertNull(parseHostPort("host:70000"))
        assertNull(parseHostPort("a b:80"))
        assertNull(parseHostPort("a:1:2"))
    }
}
