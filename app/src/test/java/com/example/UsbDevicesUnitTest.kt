package com.example

import android.hardware.usb.UsbConstants
import com.example.manager.DeviceControlAction
import com.example.manager.NearbyDevice
import com.example.manager.NearbyDeviceCategory
import com.example.manager.NearbyDevicesManager
import com.example.manager.NearbyTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UsbDevicesUnitTest {

    @Test
    fun classifyUsbHardware_detectsStorageMacWindowsAndMobileDevices() {
        val usbStick = NearbyDevicesManager.classifyUsbHardware(
            vendorId = 0x0781,
            productId = 0x5581,
            interfaceClasses = listOf(UsbConstants.USB_CLASS_MASS_STORAGE),
            manufacturer = "SanDisk",
            productName = "Ultra USB 3.0"
        )
        assertEquals(NearbyDeviceCategory.STORAGE, usbStick.first)

        val macHost = NearbyDevicesManager.classifyUsbHardware(
            vendorId = 0x05AC,
            productId = 0x1234,
            interfaceClasses = emptyList(),
            manufacturer = "Apple Inc.",
            productName = "MacBook Pro USB"
        )
        assertEquals(NearbyDeviceCategory.COMPUTER, macHost.first)

        val iphone = NearbyDevicesManager.classifyUsbHardware(
            vendorId = 0x05AC,
            productId = 0x12A8,
            interfaceClasses = listOf(UsbConstants.USB_CLASS_STILL_IMAGE),
            manufacturer = "Apple Inc.",
            productName = "iPhone"
        )
        assertEquals(NearbyDeviceCategory.PHONE, iphone.first)

        val windowsPc = NearbyDevicesManager.classifyUsbHardware(
            vendorId = 0x045E,
            productId = 0x0900,
            interfaceClasses = listOf(UsbConstants.USB_CLASS_COMM),
            manufacturer = "Microsoft",
            productName = "Windows PC USB"
        )
        assertEquals(NearbyDeviceCategory.COMPUTER, windowsPc.first)

        val androidMobile = NearbyDevicesManager.classifyUsbHardware(
            vendorId = 0x04E8,
            productId = 0x6860,
            interfaceClasses = listOf(UsbConstants.USB_CLASS_STILL_IMAGE),
            manufacturer = "Samsung",
            productName = "Galaxy S24"
        )
        assertEquals(NearbyDeviceCategory.PHONE, androidMobile.first)
    }

    @Test
    fun deduplicateByHost_keepsMultipleDistinctUsbDevicesSeparate() {
        val usb1 = NearbyDevice(
            id = "usb_1921_21889_1001",
            name = "SanDisk Ultra USB",
            category = NearbyDeviceCategory.STORAGE,
            transport = NearbyTransport.USB,
            usbVendorId = 0x0781,
            usbProductId = 0x5581
        )
        val usb2 = NearbyDevice(
            id = "usb_host_pc",
            name = "Mac / Equipo Host (USB NCM)",
            category = NearbyDeviceCategory.COMPUTER,
            transport = NearbyTransport.USB
        )
        val wifiHost = NearbyDevice(
            id = "host_192.168.1.14",
            name = "TV Salón",
            category = NearbyDeviceCategory.TV,
            transport = NearbyTransport.WIFI_MDNS,
            host = "192.168.1.14",
            port = 8008
        )

        val result = NearbyDevicesManager.deduplicateByHost(listOf(usb1, usb2, wifiHost))
        assertEquals(3, result.size)
        assertTrue(result.any { it.id == "usb_1921_21889_1001" })
        assertTrue(result.any { it.id == "usb_host_pc" })
    }

    @Test
    fun defaultCapabilitiesFor_usbStorageIncludesExploreAndSettings() {
        val storageCaps = NearbyDevicesManager.defaultCapabilitiesFor(
            NearbyDeviceCategory.STORAGE,
            NearbyTransport.USB
        )
        assertTrue(storageCaps.contains(DeviceControlAction.CONNECT))
        assertTrue(storageCaps.contains(DeviceControlAction.USB_OPEN_STORAGE))
        assertTrue(storageCaps.contains(DeviceControlAction.USB_SETTINGS))
    }
}
