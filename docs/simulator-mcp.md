# Control Panda from an MCP client

Use a fresh simulator process per test. The MCP client controls the terminal over stdio. The till sends its payment requests over ZVT TCP, so the test exercises the till’s actual protocol implementation.

## Run the integration example

From the repository root on Linux or macOS with Python 3 installed, run

```sh
./gradlew :panda-zvt-simulator:installDist
python3 panda-zvt-simulator/examples/test_mcp.py
```

[The example](../panda-zvt-simulator/examples/test_mcp.py) starts the built simulator on two temporary ports. It arms one decline, sends a status enquiry and attempts two payments. The €12.34 payment returns insufficient credit (`0x71`). The €56.78 payment succeeds. The test checks the amount and count through MCP, checks the count through REST, resets the simulator and closes stdin.

## Connect a client

Build with `installDist` as above. For clients that accept an `mcpServers` configuration, use the installed launcher. Replace the example path with your checkout location.

```json
{
  "mcpServers": {
    "panda": {
      "command": "/path/to/kotlin-zvt-library/panda-zvt-simulator/build/install/panda-zvt-simulator/bin/panda-zvt-simulator",
      "args": ["--mcp", "--zvt-port", "20007", "--api-port", "8080"]
    }
  }
}
```

Connect the till to `127.0.0.1:20007` on the same host. The existing HTTP API remains available at `http://127.0.0.1:8080/api/status`. Both network servers listen on all interfaces. Run in an isolated test environment with synthetic data. Select different ports for concurrent processes.

The launcher speaks the [MCP 2025-06-18 tools protocol](https://modelcontextprotocol.io/specification/2025-06-18/server/tools) over [stdio](https://modelcontextprotocol.io/specification/2025-06-18/basic/transports). Follow the [initialization handshake](https://modelcontextprotocol.io/specification/2025-06-18/basic/lifecycle) before calling tools. Each reply occupies one line on stdout. Logs go to stderr. Closing stdin stops the process. Omit `--mcp` to run the ordinary standalone simulator.

## Tools

All tools take an empty argument object. Each result includes structured JSON and the same JSON as text.

| Tool | Effect |
| --- | --- |
| `terminal_status` | Read registration, busy flag, active TCP session count, current batch count and pending decline. |
| `decline_next_payment` | Arm one insufficient-credit result for the next ZVT authorization (`06 01`) across all sessions. Repeating the call keeps one decline pending. |
| `transaction_summary` | Return the batch count, approved payment count and up to 20 recent transactions in chronological order. Each entry contains type, amount in cents, trace, receipt and success. |
| `reset_simulator` | Clear history, counters, registration, busy flag and pending decline. Keep configuration and connections. Call between operations. |

Status enquiries, pre-authorizations and direct REST payments leave the decline armed. The one-shot result takes precedence over persistent error settings for that authorization. Existing error settings still apply to later payments. Declined payments do not enter the transaction store. End of day clears the current batch.
