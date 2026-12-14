package app.webdrive.remote.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtocolTest {

    @Test
    fun encodeInput_sendsZerosWhenNothingIsTouched() {
        val body = Protocol.encodeInput(
            "12345678",
            ControlInput(enabled = false, gear = Gear.D, steering = 50, throttle = 80, brake = 20)
        )
        assertEquals("pin=12345678&enabled=0&gear=D&steering=0&throttle=0&brake=0&horn=0", body)
    }

    @Test
    fun encodeInput_includesAnalogValuesWhenEnabled() {
        val body = Protocol.encodeInput(
            "12345678",
            ControlInput(enabled = true, gear = Gear.R, steering = -40, throttle = 55, brake = 5, horn = true)
        )
        assertEquals("pin=12345678&enabled=1&gear=R&steering=-40&throttle=55&brake=5&horn=1", body)
    }

    @Test
    fun encodeAction_usesWireNames() {
        assertEquals(
            "pin=1&name=highbeam&value=1",
            Protocol.encodeAction("1", VehicleAction.HIGH_BEAM, 1)
        )
        assertEquals(
            "pin=1&name=lights&value=3",
            Protocol.encodeAction("1", VehicleAction.LIGHTS, 3)
        )
        assertEquals(
            "pin=1234&name=lock&value=1",
            Protocol.encodeAction("1234", VehicleAction.LOCK, 1)
        )
    }

    @Test
    fun parseState_readsEveryField() {
        val state = Protocol.parseState(
            "v=2&inCar=1&speed=45.2&gear=R&gearNum=3&pax=1&paxMax=4&active=1&engine=1&lock=1&lights=2&highbeam=1" +
                "&hazards=1&signal=2&belt=1&handbrake=1&wipers=1&cruise=1&cruiseSpeed=80&door=1"
        )
        assertNotNull(state)
        state!!
        assertTrue(state.inCar)
        assertEquals(45.2f, state.speedKmh, 0.001f)
        assertEquals(Gear.R, state.gear)
        assertEquals(3, state.gearNumber)
        assertEquals(1, state.passengers)
        assertEquals(4, state.passengerCapacity)
        assertTrue(state.active && state.engine && state.highBeam && state.hazards)
        assertTrue(state.locked)
        assertEquals(2, state.lights)
        assertEquals(2, state.signal)
        assertTrue(state.belt && state.handbrake && state.wipers && state.cruise && state.door)
        assertEquals(80, state.cruiseSpeedKmh)
    }

    @Test
    fun parseState_rejectsLegacyOrUnknownBodies() {
        assertNull(Protocol.parseState(""))
        assertNull(Protocol.parseState("v=1&inCar=1"))
        assertNull(Protocol.parseState("hola"))
    }

    @Test
    fun parseState_toleratesMissingAndOutOfRangeFields() {
        val state = Protocol.parseState("v=2&lights=9&signal=7&gear=X")!!
        assertEquals(3, state.lights)
        assertEquals(2, state.signal)
        assertEquals(Gear.N, state.gear)
        assertFalse(state.inCar)
    }

    @Test
    fun vehicleState_valueMatchesEachAction() {
        val state = VehicleState(engine = true, locked = true, lights = 2, signal = 1, cruise = true)
        assertEquals(1, state.value(VehicleAction.ENGINE))
        assertEquals(1, state.value(VehicleAction.LOCK))
        assertEquals(2, state.value(VehicleAction.LIGHTS))
        assertEquals(1, state.value(VehicleAction.SIGNAL))
        assertEquals(1, state.value(VehicleAction.CRUISE))
        assertEquals(0, state.value(VehicleAction.DOOR))
    }

    @Test
    fun httpErrors_areTranslated() {
        assertTrue(WebDriveClient.describeHttp(403, "PIN rejected").contains("PIN"))
        assertTrue(WebDriveClient.describeHttp(429, "Too many failed attempts").contains("Demasiados"))
        assertTrue(WebDriveClient.describeHttp(409, "Not in a vehicle").contains("vehículo"))
        assertTrue(WebDriveClient.describeHttp(409, "Cruise control needs gear D").contains("marcha D"))
    }
}
