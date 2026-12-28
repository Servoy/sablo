# Triage Report — SVY-21998

**Subject:** Code audit (sablo): sensitive data and log injection in logging

**Verdict:** PROCEED

## Reported problem
A GitHub code-audit run (master, d659daa) flagged logging issues in sablo:
1. `SecureStringPropertyType` `encryptString`/`decryptString` log the value (CWE-532).
2. `HttpSessionDisposeListener:53` and `WebsocketSessionManager:222` log the HTTP session id (CWE-532, unconfirmed).
3. `ConsoleLoggerServiceHandler:50` and `:75` log client text without CR/LF neutralisation (CWE-117, unconfirmed).
4. `BaseWebsocketSession:518`, `GetHttpSessionConfigurator:112` and `WebsocketEndpoint:361` log request or client data without CR/LF neutralisation (CWE-117, unconfirmed).
5. `sablo_app.ts:129` client side log of untrusted data (CWE-117, unconfirmed).

The ticket proposes no solution beyond "do not log the value" for item 1. Priority is Minor. There are no comments or attachments.

## Root-cause assessment
Each finding was checked against the current source. The line numbers in the ticket are close but slightly off. I give the current lines.

| # | Location (current) | Real? | Notes |
|---|---|---|---|
| 1 | `SecureStringPropertyType.java:114` (encrypt), `:131` (decrypt) | **Yes** | `log.error("Error encrypting string " + value, e)` writes the plaintext secret to the log. The decrypt path logs the incoming ciphertext token, which is client-supplied. A client can put CR/LF in it, and the token is not meant for the log. Both lines should log no value. |
| 2 | `HttpSessionDisposeListener.java:53`, `WebsocketSessionManager.java:222` | **Weak** | They log `httpSession.getId()`. The session id is a bearer credential, so anyone who can read the log could hijack a live session (low severity, depends on log access). Both are warnings about abnormal situations. The id is not needed to diagnose them. Drop it, or log a truncated or hashed form. |
| 3 | `ConsoleLoggerServiceHandler.java:50` (`log.error(message)`), also `:59`, `:66`, `:71`, and `:75` (`methodName`) | **Yes** | `message` is `args.optString("message")` straight from the browser, and `methodName` is client-chosen. Both are logged raw. This is real log forging. The handler exists to relay browser console output, and stack traces are multi-line. Neutralising must not destroy legitimate multi-line messages. Escaping CR/LF (for example to `\r` and `\n` literals) keeps the content readable. `getInformationMessage` is a `protected` hook that subclasses in servoy-client may override. Sanitise after calling it, in `executeMethod`. |
| 4a | `BaseWebsocketSession.java:518` | **No (false positive)** | It logs `obj.toString()` of a `JSONObject`. org.json escapes CR/LF inside string values, so the output is a single line. The only concern is the full message being logged, and the level is info. No change is needed for CWE-117. |
| 4b | `GetHttpSessionConfigurator.java:115` | **Yes** | The `Origin` header is attacker controlled. It is logged in a `warn` when parsing fails, which is exactly when it is malformed. CR/LF in it would forge log lines. |
| 4c | `WebsocketEndpoint.java:362` | **Yes** | `msg` is the raw websocket text and is logged at info when the window is already unbound. The raw text can contain CR/LF. Truncating or neutralising it also avoids dumping a large payload to the log. |
| 5 | `sablo_app.ts:129` | **No** | This is `window.onerror`. It builds a string from the browser's own error details and sends it to the server through the `consoleLogger` service. It writes nothing to a log on the client. The real sink is item 3 on the server. The NG1 client is deprecated, so no change is needed. The TiNG client lives in servoy-eclipse and is not part of this repo. |

## Ticket premise check
- The premise holds for items 1, 3, 4b and 4c. They are real, small and cheap to fix.
- Item 2 is a judgement call. The session id in a warning is low risk, but dropping it costs nothing.
- Items 4a and 5 are scanner false positives. The ticket should not drive changes there.
- The "unconfirmed" flag in the ticket is accurate. Severity is low. Only item 1 leaks something secret (a plaintext value), which makes it the one that matters.

## Approaches considered
1. **Fix the confirmed sinks with a small sanitiser** (recommended). Add one helper, for example a static `sanitizeForLog(String)` in `org.sablo.util` (or a package-private helper per class if keeping the exported API stable matters). The helper replaces `\r` and `\n` with escaped literals, and may cap the length. Apply it in `ConsoleLoggerServiceHandler`, `GetHttpSessionConfigurator`, `WebsocketEndpoint:362`. Remove the value from the `SecureStringPropertyType` logs. Remove or shorten the session id in the two session warnings.
   - Pros: small, behavior-preserving, directly addresses the findings, easy to unit test.
   - Cons: a new utility in `org.sablo.util` extends the public API of an exported package. A package-private helper in each package avoids that, at the cost of some duplication.
2. **Fix only item 1 (secret leak) and close the rest as won't-fix.**
   - Pros: minimal change.
   - Cons: leaves real log forging in `ConsoleLoggerServiceHandler` and the `Origin` handling.
3. **Configure the logging backend to escape newlines** (for example `%replace` or an encoder in the logback config).
   - Pros: covers every sink at once.
   - Cons: sablo does not own the logging configuration (the servoy-client / application server does), so this is not enforceable from this repo.
4. **No code change.**
   - Pros: the exposure is mostly low severity and requires log access.
   - Cons: item 1 writes plaintext secrets to the log whenever encryption fails, and item 3 lets any client forge log lines. Not acceptable to leave as is.

## Recommendation
Go with approach 1.
- Item 1: log only a fixed message and the exception (without the value). In the decrypt path, optionally log the length of the token.
- Item 3: sanitise `message` after `getInformationMessage` in all branches, and sanitise `methodName` in the default branch.
- Items 4b and 4c: sanitise `originHeaderValue` and `msg`. For `msg`, cap the length.
- Item 2: do not log the session id, or log only a shortened form.
- Skip 4a and 5, and say so in the ticket.
- Tests (JUnit 6 + Mockito, same package as the class under test): `ConsoleLoggerServiceHandlerTest` (CR/LF in message and method name are neutralised, normal text is unchanged), `GetHttpSessionConfiguratorTest` for the unparsable origin, and `SecureStringPropertyTypeTest` for the error paths (the log output must not contain the value; use a logger appender or a small seam).
- No protocol change and no change to the TiNG client is needed. Nothing here touches `SecurityFilter` or the CSP, but `GetHttpSessionConfigurator.checkOrigin` is security sensitive. Only the log text changes, and the return value must stay the same.

## Git history findings
- Local HEAD is `9634e79f`. The audit ran on `d659daa`, which was not examined here.
- `SecureStringPropertyType` already carries a fresh-IV AES-GCM change (comment at `:101`). The log lines are older and were not touched by that change. I did not run `git blame` on the individual log lines, and nothing found suggests a regression.
- No prior spec or triage in `docs/` for SVY-21998.
- The fix versions on the ticket (2026.12, 2024.3.13 LTS, 2026.3.3 LTS, 2025.3.8 LTS) mean the change must backport cleanly. Keep it small and free of new API for that reason.
