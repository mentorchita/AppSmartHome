package com.example.smarthome

import com.example.smarthome.protocol.Command
import com.example.smarthome.protocol.DeviceEvent
import com.example.smarthome.protocol.IncomingParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CommandEncodeTest {
    @Test fun simpleLetters() {
        assertEquals("a", Command.LedOn.encode())
        assertEquals("b", Command.LedOff.encode())
        assertEquals("c", Command.RgbWhite.encode())
        assertEquals("d", Command.RgbOff.encode())
        assertEquals("m", Command.Arm.encode())
        assertEquals("n", Command.Disarm.encode())
        assertEquals("i", Command.QueryGas.encode())
        assertEquals("k", Command.QueryWater.encode())
        assertEquals("o", Command.QueryClimate.encode())
        assertEquals("e", Command.Melody1.encode())
        assertEquals("f", Command.Melody2.encode())
        assertEquals("g", Command.MelodyStop.encode())
        assertEquals("s", Command.FanStop.encode())
        assertEquals("x", Command.Snapshot.encode())
    }

    @Test fun valueCommands() {
        assertEquals("v128#", Command.LedBrightness(128).encode())
        assertEquals("w200#", Command.FanSpeed(200).encode())
        assertEquals("t90#", Command.Window(90).encode())
        assertEquals("u45#", Command.Door(45).encode())
        assertEquals("ptoken#", Command.Auth("token").encode())
    }

    @Test fun valuesAreClampedToFirmwareLimits() {
        assertEquals("v255#", Command.LedBrightness(999).encode())
        assertEquals("v0#", Command.LedBrightness(-5).encode())
        assertEquals("w255#", Command.FanSpeed(300).encode())
        assertEquals("t130#", Command.Window(500).encode())
        assertEquals("u165#", Command.Door(500).encode())
        assertEquals("t0#", Command.Window(-1).encode())
    }

    @Test fun rgbHexIsUpperCaseSixDigits() {
        assertEquals("rFF0000#", Command.RgbColor(0xFF0000).encode())
        assertEquals("r0064FF#", Command.RgbColor(0x0064FF).encode())
        assertEquals("r000000#", Command.RgbColor(0).encode())
        assertEquals("rC86400#", Command.RgbColor(0xC86400).encode())
    }

    @Test fun noForbiddenCommands() {
        // h, j, l — датчика світла і ґрунту немає; ці літери не мають кодуватися жодною командою.
        val all = listOf(
            Command.LedOn, Command.LedOff, Command.RgbWhite, Command.RgbOff, Command.Arm, Command.Disarm,
            Command.QueryGas, Command.QueryWater, Command.QueryClimate, Command.Melody1, Command.Melody2,
            Command.MelodyStop, Command.FanStop, Command.Snapshot,
        )
        assertTrue(all.none { it.encode() in setOf("h", "j", "l") })
    }
}

class IncomingParserTest {
    private fun parse(vararg chunks: String): List<DeviceEvent> {
        val p = IncomingParser()
        return chunks.flatMap { p.feed(it) }
    }

    @Test fun singleMessage() {
        assertEquals(listOf<DeviceEvent>(DeviceEvent.LedState(true)), parse("LED_ON#"))
    }

    @Test fun severalMessagesInOnePacket() {
        assertEquals(
            listOf(DeviceEvent.LedState(true), DeviceEvent.Pwm(255)),
            parse("LED_ON# PWM_255#"),
        )
    }

    @Test fun messageSplitAcrossChunks() {
        val p = IncomingParser()
        assertTrue(p.feed("PWM_1").isEmpty())
        assertTrue(p.feed("2").isEmpty())
        assertEquals(listOf<DeviceEvent>(DeviceEvent.Pwm(128)), p.feed("8#"))
    }

    @Test fun tailOfNextMessageStaysInBuffer() {
        val p = IncomingParser()
        assertEquals(listOf<DeviceEvent>(DeviceEvent.Pwm(10)), p.feed("PWM_10#FAN_"))
        assertEquals(listOf<DeviceEvent>(DeviceEvent.Fan(50)), p.feed("50#"))
    }

    @Test fun crLfAndSpacesAreStripped() {
        assertEquals(
            listOf(DeviceEvent.Gas(false), DeviceEvent.Water(512)),
            parse("i0#\r\nk512#\r\n"),
        )
        assertEquals(listOf<DeviceEvent>(DeviceEvent.Pwm(7)), parse("  PWM_ 7 \r\n#"))
    }

    @Test fun tempAndHumPrefixes() {
        assertEquals(
            listOf(DeviceEvent.Temperature(23), DeviceEvent.Humidity(45)),
            parse("temp23# hum45#"),
        )
    }

    @Test fun sensorsGasAndWater() {
        assertEquals(
            listOf(DeviceEvent.Gas(false), DeviceEvent.Gas(true), DeviceEvent.Water(0), DeviceEvent.Water(1023)),
            parse("i0#i1#k0#k1023#"),
        )
    }

    @Test fun hexColors() {
        assertEquals(listOf<DeviceEvent>(DeviceEvent.Rgb(0xFF8000)), parse("RGB_FF8000#"))
        assertEquals(listOf<DeviceEvent>(DeviceEvent.Rgb(0)), parse("RGB_000000#"))
        assertEquals(listOf<DeviceEvent>(DeviceEvent.Rgb(0xFFFFFF)), parse("RGB_FFFFFF#"))
        assertEquals(listOf<DeviceEvent>(DeviceEvent.Rgb(0x0064FF)), parse("rgb_0064ff#"))
    }

    @Test fun actuatorConfirmations() {
        assertEquals(
            listOf(
                DeviceEvent.Fan(0), DeviceEvent.Window(130), DeviceEvent.Door(165),
                DeviceEvent.Music(1), DeviceEvent.Music(2), DeviceEvent.Music(0),
                DeviceEvent.LedState(false), DeviceEvent.Pwm(0),
            ),
            parse("FAN_0# WINDOW_130# DOOR_165# MUSIC_1# MUSIC_2# MUSIC_OFF# LED_OFF# PWM_0#"),
        )
    }

    @Test fun alarmAndEvents() {
        assertEquals(
            listOf(
                DeviceEvent.AlarmState(true), DeviceEvent.AlarmState(false),
                DeviceEvent.Danger, DeviceEvent.Rain, DeviceEvent.Motion, DeviceEvent.MotionOk,
            ),
            parse("armed# disarmed# danger# rain# motion# motion_ok#"),
        )
    }

    @Test fun authMessages() {
        assertEquals(
            listOf(DeviceEvent.AuthOk, DeviceEvent.AuthFail, DeviceEvent.AuthRequired),
            parse("auth_ok#auth_fail#auth_required#"),
        )
    }

    @Test fun caseInsensitive() {
        assertEquals(listOf<DeviceEvent>(DeviceEvent.LedState(true)), parse("led_on#"))
    }

    @Test fun garbageIsIgnoredWithoutCrash() {
        val events = parse("@@@#xyz#k#kabc#RGB_12#PWM_x#temp#")
        assertEquals(7, events.size)
        assertTrue(events.all { it is DeviceEvent.Unknown })
        assertEquals(DeviceEvent.Unknown("@@@"), events.first())
    }

    @Test fun emptyMessagesAreSkipped() {
        assertEquals(listOf<DeviceEvent>(DeviceEvent.Motion), parse("##  #motion#"))
    }

    @Test fun overlongGarbageWithoutDelimiterIsDropped() {
        val p = IncomingParser(maxBuffer = 64)
        assertTrue(p.feed("x".repeat(100)).isEmpty())
        assertEquals(listOf<DeviceEvent>(DeviceEvent.LedState(true)), p.feed("LED_ON#"))
    }

    @Test fun fullSnapshotFromFirmware() {
        val snapshot = "armed#LED_OFF#PWM_0#RGB_000000#FAN_0#WINDOW_0#DOOR_0#i0#k123#temp22#hum41#"
        val events = parse(snapshot)
        assertEquals(11, events.size)
        assertTrue(events.none { it is DeviceEvent.Unknown })
        assertEquals(DeviceEvent.Water(123), events[8])
    }
}
