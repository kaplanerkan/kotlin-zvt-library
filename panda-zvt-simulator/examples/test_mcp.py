"""Run after ./gradlew :panda-zvt-simulator:installDist. Uses only Python's standard library."""

import json
import selectors
import socket
import subprocess
import unittest
from pathlib import Path
from urllib.request import urlopen


SIMULATOR = Path(__file__).resolve().parents[1] / "build/install/panda-zvt-simulator/bin/panda-zvt-simulator"
HOST = "127.0.0.1"


def ports():
    with socket.socket() as tcp, socket.socket() as http:
        tcp.bind((HOST, 0))
        http.bind((HOST, 0))
        return tcp.getsockname()[1], http.getsockname()[1]


def exchange(stream, command):
    """Send an APDU, acknowledge each intermediate frame and read through completion."""
    stream.write(bytes.fromhex(command))
    stream.flush()
    result = None
    while True:
        header = stream.read(3)
        if len(header) != 3:
            raise EOFError("Incomplete ZVT header")
        size = header[2]
        if size == 255:
            size = int.from_bytes(stream.read(2), "little")
        data = stream.read(size)
        if header[:2] == bytes.fromhex("06 0F"):
            return result
        if header[:2] == bytes.fromhex("04 0F"):
            if data[:1] != b"\x27":
                raise ValueError("Missing ZVT result code")
            result = data[1]
        stream.write(bytes.fromhex("80 00 00"))
        stream.flush()


class PaymentTest(unittest.TestCase):
    def send(self, **fields):
        self.server.stdin.write(json.dumps({"jsonrpc": "2.0", **fields}) + "\n")
        self.server.stdin.flush()

    def request(self, method, **params):
        self.seq += 1
        self.send(id=self.seq, method=method, params=params)
        with selectors.DefaultSelector() as selector:
            selector.register(self.server.stdout, selectors.EVENT_READ)
            self.assertTrue(selector.select(timeout=15), f"No MCP response to {method}")
        reply = json.loads(self.server.stdout.readline())
        self.assertEqual(reply["id"], self.seq)
        self.assertNotIn("error", reply)
        return reply["result"]

    def tool(self, name):
        return self.request("tools/call", name=name, arguments={})["structuredContent"]

    def stop(self):
        self.server.stdin.close()
        try:
            self.assertEqual(self.server.wait(timeout=10), 0)
        finally:
            if self.server.poll() is None:
                self.server.kill()
                self.server.wait()
            self.server.stdout.close()

    def test_one_decline(self):
        tcp, http = ports()
        self.server = subprocess.Popen(
            [str(SIMULATOR), "--mcp", "--zvt-port", str(tcp), "--api-port", str(http)],
            stdin=subprocess.PIPE, stdout=subprocess.PIPE, encoding="utf-8",
        )
        self.addCleanup(self.stop)
        self.seq = 0
        self.request("initialize", protocolVersion="2025-06-18", capabilities={},
                     clientInfo={"name": "payment-test", "version": "1"})
        self.send(method="notifications/initialized")
        self.assertEqual({t["name"] for t in self.request("tools/list")["tools"]},
                         {"terminal_status", "decline_next_payment", "transaction_summary", "reset_simulator"})
        self.tool("decline_next_payment")
        with socket.create_connection((HOST, tcp), timeout=5) as conn, conn.makefile("rwb") as stream:
            self.assertEqual(exchange(stream, "05 01 00"), 0)
            self.assertTrue(self.tool("terminal_status")["declinePending"])
            self.assertEqual(exchange(stream, "06 01 07 04 00 00 00 00 12 34"), 0x71)
            self.assertEqual(exchange(stream, "06 01 07 04 00 00 00 00 56 78"), 0)
        summary = self.tool("transaction_summary")
        self.assertEqual(summary["count"], 1)
        self.assertEqual(summary["approvedPayments"], 1)
        self.assertEqual(summary["transactions"], [
            {"type": "Payment", "amountCents": 5678, "success": True, "trace": 1, "receipt": 1}
        ])
        with urlopen(f"http://{HOST}:{http}/api/status", timeout=5) as response:
            self.assertEqual(json.load(response)["transactionCount"], 1)
        self.tool("decline_next_payment")
        self.tool("reset_simulator")
        status = self.tool("terminal_status")
        self.assertFalse(status["declinePending"])
        self.assertEqual(status["transactionCount"], 0)


if __name__ == "__main__":
    unittest.main()
