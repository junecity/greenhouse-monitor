"""Emulate the Shelly Plug US Gen4 RPC characteristics for PlugBluetoothRadioTest.

Pass the local Android emulator netsim hci.port. No real outlets are switched.
"""
import argparse
import asyncio
import json
import struct

from bumble.gatt import CharacteristicValue
from bumble.core import UUID
from bumble.device import Device
from bumble.gatt import Characteristic, Service
from bumble.hci import Address
from bumble.transport import open_transport

DEVICE_ID = "shellyplugusg4-c12100000048"


async def serve(port):
    async with await open_transport(f"tcp-client:127.0.0.1:{port}") as (source, sink):
        device = Device.with_hci("ShellyPlugUSG4-QA", Address("C1:21:00:00:00:48"), source, sink)
        frames = {}
        outlet = False

        def write_length(connection, data):
            frames[connection] = (struct.unpack(">I", data)[0], b"")

        def write_request(connection, data):
            nonlocal outlet
            size, _ = frames[connection]
            assert size == len(data)
            request = json.loads(data)
            method = request["method"]
            if method == "Shelly.GetDeviceInfo":
                result = {"id": DEVICE_ID, "model": "S4PL-00116US", "ver": "1.7.0"}
            elif method == "BLE.GetConfig":
                result = {"rpc": {"enable": True}}
            elif method == "Switch.Set":
                result = {"was_on": outlet}
                outlet = request["params"]["on"]
            elif method == "Shelly.GetStatus":
                result = {"switch:0": {"output": outlet, "apower": 125 if outlet else 0,
                                       "aenergy": {"total": 487.5}}}
            else:
                raise ValueError(method)
            payload = json.dumps({"id": request["id"], "src": DEVICE_ID, "result": result}).encode()
            frames[connection] = (len(payload), payload)

        def read_data(connection):
            size, payload = frames[connection]
            frames[connection] = (size, payload[16:])
            return payload[:16]

        def char(suffix, read=None, write=None):
            props, perms = Characteristic.Properties, Characteristic.Permissions
            return Characteristic(UUID("5f6d4f53-5f52-5043-" + suffix),
                (props.READ if read else 0) | (props.WRITE if write else 0),
                (perms.READABLE if read else 0) | (perms.WRITEABLE if write else 0),
                CharacteristicValue(read=read, write=write))

        device.add_service(Service(UUID("5f6d4f53-5f52-5043-5f53-56435f49445f"), [
            char("5f74-785f63746c5f", write=write_length),
            char("5f72-785f63746c5f", read=lambda conn: struct.pack(">I", frames[conn][0])),
            char("5f64-6174615f5f5f", read=read_data, write=write_request),
        ]))
        await device.power_on()
        name = b"ShellyPlugUSG4-QA"
        await device.start_advertising(advertising_data=b"\x02\x01\x06"+bytes([len(name)+1,9])+name, auto_restart=True)
        print("Plug fixture ready", flush=True)
        await asyncio.Event().wait()


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("port", type=int)
    asyncio.run(serve(parser.parse_args().port))
