package studio.junecity.greenhouse.power

import android.annotation.SuppressLint
import android.bluetooth.*
import android.content.Context
import android.os.Build
import android.os.SystemClock
import org.json.JSONObject
import studio.junecity.greenhouse.sensors.SensorBluetooth
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.util.UUID
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.ThreadLocalRandom

private val serviceUuid = UUID.fromString("5f6d4f53-5f52-5043-5f53-56435f49445f")
private val dataUuid = UUID.fromString("5f6d4f53-5f52-5043-5f64-6174615f5f5f")
private val txUuid = UUID.fromString("5f6d4f53-5f52-5043-5f74-785f63746c5f")
private val rxUuid = UUID.fromString("5f6d4f53-5f52-5043-5f72-785f63746c5f")

internal fun isBluetoothPlug(address: String) = address.matches(Regex("(?i)([0-9a-f]{2}:){5}[0-9a-f]{2}"))

@SuppressLint("MissingPermission")
internal fun nearbyBluetoothPlugs(context: Context) =
    SensorBluetooth.scan(context, emptyList(), discovery = true) { result ->
        val record = result.scanRecord
        val name = record?.deviceName ?: result.device.name.orEmpty()
        if (name.startsWith("ShellyPlugUSG4", true) || record?.serviceUuids?.any { it.uuid == serviceUuid } == true) {
            val address = result.device.address
            (name.ifBlank { "Shelly · ${address.takeLast(5)}" }) to address
        } else null
    }

// A Shelly RPC frame has a big-endian byte count on the control characteristic.
// The device can return unsolicited frames before the response to our request.
internal fun exchangePlugFrame(request: JSONObject, write: (UUID, ByteArray) -> Unit,
                               read: (UUID) -> ByteArray, waitForData: () -> Unit): JSONObject {
    val bytes = request.toString().toByteArray(Charsets.UTF_8)
    require(bytes.size <= 512) { "Plug request is too large." }
    write(txUuid, ByteBuffer.allocate(4).putInt(bytes.size).array())
    write(dataUuid, bytes)
    while (true) {
        val header = read(rxUuid)
        if (header.size != 4) throw IOException("Incomplete Bluetooth frame header.")
        val length = ByteBuffer.wrap(header).int
        if (length == 0) { waitForData(); continue }
        if (length !in 1..131072) throw IOException("Invalid Bluetooth frame size.")
        val frame = ByteArrayOutputStream(length)
        while (frame.size() < length) {
            val chunk = read(dataUuid)
            if (chunk.isEmpty() || chunk.size > length - frame.size()) throw IOException("Incomplete Bluetooth response.")
            frame.write(chunk)
        }
        val response = JSONObject(frame.toString("UTF-8"))
        if (response.optInt("id", -1) == request.getInt("id")) return response
    }
}

private data class GattEvent(val kind: String, val status: Int, val uuid: UUID? = null, val bytes: ByteArray = byteArrayOf())

/** All callers perform RPC on their IO dispatcher. Serialize GATT operations per exchange. */
@SuppressLint("MissingPermission")
@Suppress("DEPRECATION")
internal class PlugBluetooth(private val context: Context, private val address: String) {
    private fun device(): BluetoothDevice {
        check(SensorBluetooth.allowed(context)) { "Allow Nearby devices access to use the plug." }
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
        check(adapter?.isEnabled == true) { "Turn on Bluetooth on this phone." }
        return adapter.getRemoteDevice(address)
    }

    fun bond() {
        val plug = device()
        if (plug.bondState == BluetoothDevice.BOND_BONDED) return
        check(plug.bondState == BluetoothDevice.BOND_BONDING || plug.createBond()) { "Couldn’t start Bluetooth pairing." }
        val deadline = SystemClock.elapsedRealtime() + 45_000
        while (SystemClock.elapsedRealtime() < deadline) {
            when (plug.bondState) {
                BluetoothDevice.BOND_BONDED -> return
                BluetoothDevice.BOND_NONE -> if (SystemClock.elapsedRealtime() > deadline - 43_000) break
            }
            Thread.sleep(150)
        }
        throw IOException("Pairing did not finish. Allow pairing on this phone and try again.")
    }

    fun bonded() = device().bondState == BluetoothDevice.BOND_BONDED

    fun exchange(request: JSONObject): JSONObject = synchronized(radio) {
        val events = LinkedBlockingQueue<GattEvent>()
        val callback = object : BluetoothGattCallback() {
            override fun onConnectionStateChange(g: BluetoothGatt, status: Int, state: Int) {
                events.offer(GattEvent(if (state == BluetoothProfile.STATE_CONNECTED) "connected" else "closed", status))
            }
            override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) { events.offer(GattEvent("mtu", status)) }
            override fun onServicesDiscovered(g: BluetoothGatt, status: Int) { events.offer(GattEvent("services", status)) }
            override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
                events.offer(GattEvent("write", status, c.uuid))
            }
            override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
                events.offer(GattEvent("read", status, c.uuid, c.value?.clone() ?: byteArrayOf()))
            }
            override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray, status: Int) {
                events.offer(GattEvent("read", status, c.uuid, value.clone()))
            }
        }
        val deadline = SystemClock.elapsedRealtime() + 22_000
        fun await(kind: String, uuid: UUID? = null): ByteArray {
            while (true) {
                val remaining = deadline - SystemClock.elapsedRealtime()
                val event = if (remaining > 0) events.poll(remaining, TimeUnit.MILLISECONDS) else null
                if (event?.kind == "mtu" && kind != "mtu") continue
                if (event == null || event.kind != kind || event.status != BluetoothGatt.GATT_SUCCESS || event.uuid != uuid)
                    throw IOException("Couldn’t reach the plug. Keep this phone nearby and check Bluetooth pairing.")
                return event.bytes
            }
        }

        val gatt = device().connectGatt(context.applicationContext, false, callback, BluetoothDevice.TRANSPORT_LE)
            ?: throw IOException("Couldn’t connect to the plug.")
        try {
            await("connected")
            if (gatt.requestMtu(517)) await("mtu")
            check(gatt.discoverServices()) { "Bluetooth service discovery failed." }
            await("services")
            val service = gatt.getService(serviceUuid) ?: throw IOException("This device is not offering Shelly Bluetooth control. Enable pairing on the plug and try again.")
            fun characteristic(uuid: UUID) = service.getCharacteristic(uuid) ?: throw IOException("Missing Shelly Bluetooth characteristic.")
            exchangePlugFrame(request, { uuid, data ->
                val c = characteristic(uuid)
                val accepted = if (Build.VERSION.SDK_INT >= 33) {
                    gatt.writeCharacteristic(c, data, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) == BluetoothStatusCodes.SUCCESS
                } else {
                    c.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                    c.value = data
                    gatt.writeCharacteristic(c)
                }
                check(accepted) { "Bluetooth write failed." }
                await("write", uuid)
            }, { uuid ->
                check(gatt.readCharacteristic(characteristic(uuid))) { "Bluetooth read failed." }
                await("read", uuid)
            }, { Thread.sleep(100) })
        } finally {
            try { gatt.disconnect() } finally { gatt.close() }
        }
    }

    companion object { private val radio = Any() }
}

internal fun bluetoothPlugCall(method: String, params: JSONObject, id: String, key: String?,
                              exchange: (JSONObject) -> JSONObject): JSONObject {
    val request = JSONObject().put("id", ThreadLocalRandom.current().nextInt(1, Int.MAX_VALUE))
        .put("method", method).put("params", params)
    repeat(2) { attempt ->
        val response = exchange(request)
        if (id.isNotEmpty()) require(id.equals(response.optString("src"), true)) { "Different device at this Bluetooth address." }
        val error = response.optJSONObject("error")
        if (error == null) return response.optJSONObject("result") ?: JSONObject()
        if (error.optInt("code") != 401) throw IOException(error.optString("message", "Plug declined the request.").take(160))
        if (attempt != 0 || key == null) throw PlugLoginRequired()
        val challenge = JSONObject(error.getString("message"))
        if (challenge.optString("realm") != id || !challenge.optString("algorithm").equals("SHA-256", true)) throw PlugLoginRequired()
        val nonce = challenge.get("nonce")
        val cn = ThreadLocalRandom.current().nextInt(1, Int.MAX_VALUE)
        val digest = hash("$key:$nonce:00000001:$cn:auth:" + hash("dummy_method:dummy_uri"))
        request.put("auth", JSONObject().put("realm",id).put("username","admin").put("nonce",nonce)
            .put("cnonce",cn).put("nc","00000001").put("response",digest).put("algorithm","SHA-256"))
    }
    throw PlugLoginRequired()
}
