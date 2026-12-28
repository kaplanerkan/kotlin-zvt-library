# Panda simulator roadmap

Make terminal tests repeatable for any ZVT client. The client sends payments over TCP. Test tools control the simulator and inspect the results. Keep checkout, receipt and device assertions in the consuming project.

The numbers below describe the proposed upstream PR order. Checkboxes track implementation and verification locally.

## PR 1 — Modernize the development environment

**Committed locally in `cf28806`.**

- [x] Java 25, Kotlin 2.4.10 and Gradle 9.7.1 with JVM 17 bytecode.
- [x] SDKMAN configuration.
- [x] Fix VS Code Gradle and Kotlin imports.
- [x] Update CI and documentation.
- [x] Verify all 277 existing tests.

## PR 2 — MCP support

**Our primary objective.** [Run the MCP example](simulator-mcp.md).

- [x] Optional MCP server over stdio with diagnostics on stderr.
- [x] Reuse existing simulator state and transaction storage.
- [x] Expose MCP tools.
  - [x] Terminal status.
  - [x] Transaction inspection without card data or credentials.
  - [x] Decline the next payment exactly once.
  - [x] Reset simulator state.
- [x] Integration tests using real ZVT TCP communication.
- [x] Documentation and runnable examples.
- [x] Preserve existing REST, ZVT and Android functionality.

Run one simulator process per test. Arm a decline through MCP, send a status enquiry over TCP, then send two ZVT authorizations. Only the first payment should fail. Verify exactly one approved payment with the second amount.

## PR 3 — Docker support

- [ ] Multi-stage Dockerfile and `.dockerignore`.
- [ ] Docker Compose configuration.
- [ ] REST, ZVT and MCP connectivity via HTTP 8080, TCP 20007 and attached stdio.
- [ ] Reproducible, isolated test environments with clean shutdown.

The existing Android demo runs separately and connects to the container over TCP.

## PR 4 — Web-based terminal GUI

- [ ] Browser-based virtual payment terminal.
- [ ] Manually approve or decline payments.
- [ ] Live transaction history.
- [ ] Terminal status and error controls.
- [ ] Serve directly from the existing Ktor server.

Share state with MCP and REST. Test competing decisions and timeout handling.

## PR 5 — Advanced failure scenarios

- [ ] Connection loss after payment approval.
- [ ] Configurable payment scenarios.
- [ ] Timeouts and recovery.
- [ ] Transaction monitoring and event notifications.

Test how clients reconcile a payment after a missing response without charging twice.
