package com.example

import com.example.manager.DeviceControlAction
import com.example.manager.NearbyDevice
import com.example.manager.NearbyDeviceCategory
import com.example.manager.NearbyDevicesManager
import com.example.manager.NearbyTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NearbyDevicesManagerTest {

    @Test
    fun classifyServiceOrName_recognizesCategories() {
        assertEquals(
            NearbyDeviceCategory.PRINTER,
            NearbyDevicesManager.classifyServiceOrName("HP LaserJet Pro", "_ipp._tcp.")
        )
        assertEquals(
            NearbyDeviceCategory.TV,
            NearbyDevicesManager.classifyServiceOrName("LG WebOS TV Salon", "_googlecast._tcp.")
        )
        assertEquals(
            NearbyDeviceCategory.WATCH,
            NearbyDevicesManager.classifyServiceOrName("Galaxy Watch6 Classic")
        )
        assertEquals(
            NearbyDeviceCategory.PHONE,
            NearbyDevicesManager.classifyServiceOrName("Pixel 9 Pro")
        )
        assertEquals(
            NearbyDeviceCategory.AUDIO,
            NearbyDevicesManager.classifyServiceOrName("Sonos Beam Soundbar")
        )
        assertEquals(
            NearbyDeviceCategory.COMPUTER,
            NearbyDevicesManager.classifyServiceOrName("MacBook Pro", "_smb._tcp.")
        )
        assertEquals(
            NearbyDeviceCategory.IOT,
            NearbyDevicesManager.classifyServiceOrName("Sensor Salon 01")
        )
    }

    @Test
    fun parseSsdpResponse_andDeviceXml_extractControlUrls() {
        val rawSsdp = """
            HTTP/1.1 200 OK
            CACHE-CONTROL: max-age=1800
            LOCATION: http://192.168.1.45:8060/dial/dd.xml
            ST: urn:schemas-upnp-org:device:MediaRenderer:1
            SERVER: Linux/5.4 UPnP/1.0 TestTV/1.0
        """.trimIndent()

        val parsedHeaders = NearbyDevicesManager.parseSsdpResponse(rawSsdp)
        assertEquals("http://192.168.1.45:8060/dial/dd.xml", parsedHeaders["LOCATION"])
        assertEquals("urn:schemas-upnp-org:device:MediaRenderer:1", parsedHeaders["ST"])

        val xml = """
            <root xmlns="urn:schemas-upnp-org:device-1-0">
              <device>
                <deviceType>urn:schemas-upnp-org:device:MediaRenderer:1</deviceType>
                <friendlyName>Salón Smart TV</friendlyName>
                <manufacturer>Samsung</manufacturer>
                <modelName>QLED 65</modelName>
                <serviceList>
                  <service>
                    <serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType>
                    <controlURL>/upnp/control/AVTransport1</controlURL>
                  </service>
                  <service>
                    <serviceType>urn:schemas-upnp-org:service:RenderingControl:1</serviceType>
                    <controlURL>/upnp/control/RenderingControl1</controlURL>
                  </service>
                </serviceList>
              </device>
            </root>
        """.trimIndent()

        val details = NearbyDevicesManager.parseSsdpDeviceXml(xml, "http://192.168.1.45:8060/dial/dd.xml")
        assertEquals("Salón Smart TV", details.friendlyName)
        assertEquals("Samsung", details.manufacturer)
        assertEquals("QLED 65", details.modelName)
        assertEquals("http://192.168.1.45:8060/upnp/control/AVTransport1", details.avTransportControlUrl)
        assertEquals("http://192.168.1.45:8060/upnp/control/RenderingControl1", details.renderingControlUrl)
    }

    @Test
    fun buildWakeOnLanPacket_validAndInvalidMacs() {
        val packetColon = NearbyDevicesManager.buildWakeOnLanPacket("AA:BB:CC:DD:EE:FF")
        assertNotNull(packetColon)
        assertEquals(102, packetColon!!.size)
        for (i in 0 until 6) {
            assertEquals(0xFF.toByte(), packetColon[i])
        }
        assertEquals(0xAA.toByte(), packetColon[6])
        assertEquals(0xFF.toByte(), packetColon[11])
        assertEquals(0xAA.toByte(), packetColon[96])

        val packetDash = NearbyDevicesManager.buildWakeOnLanPacket("11-22-33-44-55-66")
        assertNotNull(packetDash)
        assertEquals(102, packetDash!!.size)

        assertNull(NearbyDevicesManager.buildWakeOnLanPacket("invalid-mac"))
        assertNull(NearbyDevicesManager.buildWakeOnLanPacket("AA:BB:CC"))
    }

    @Test
    fun filterByCategory_andDefaultCapabilities() {
        val devices = listOf(
            NearbyDevice("1", "HP Ink", NearbyDeviceCategory.PRINTER, NearbyTransport.WIFI_MDNS),
            NearbyDevice("2", "Sony Bravia", NearbyDeviceCategory.TV, NearbyTransport.WIFI_SSDP),
            NearbyDevice("3", "Pixel Watch", NearbyDeviceCategory.WATCH, NearbyTransport.BLUETOOTH_BLE)
        )

        assertEquals(3, NearbyDevicesManager.filterByCategory(devices, null).size)
        assertEquals(1, NearbyDevicesManager.filterByCategory(devices, NearbyDeviceCategory.TV).size)
        assertEquals("Sony Bravia", NearbyDevicesManager.filterByCategory(devices, NearbyDeviceCategory.TV).first().name)

        val watchCaps = NearbyDevicesManager.defaultCapabilitiesFor(NearbyDeviceCategory.WATCH, NearbyTransport.BLUETOOTH_BLE)
        assertTrue(watchCaps.contains(DeviceControlAction.BLE_READ_BATTERY))
        assertTrue(watchCaps.contains(DeviceControlAction.BLE_FIND_VIBRATE))

        val printerCaps = NearbyDevicesManager.defaultCapabilitiesFor(NearbyDeviceCategory.PRINTER, NearbyTransport.WIFI_MDNS)
        assertTrue(printerCaps.contains(DeviceControlAction.PRINT_TEXT))
        assertTrue(printerCaps.contains(DeviceControlAction.PRINT_SYSTEM_SPOOLER))
    }
}
