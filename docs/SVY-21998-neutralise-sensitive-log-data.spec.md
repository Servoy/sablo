# Spec: SVY-21998 — Code audit (sablo): sensitive data and log injection in logging

## 1. Goal
Stop sablo from writing secrets to the log (CWE-532) and from writing unneutralised client or request data to the log (CWE-117), without changing behavior or the public API of exported packages. The change must backport cleanly to the LTS branches (2024.3.13, 2026.3.3, 2025.3.8) and master (2026.12).

## 2. Background
Triage: `docs/SVY-21998-triage.md`. Approved approach: Approach 1 (small sanitiser, no new exported API). Confirmed sinks (line numbers from the current source):

| # | Location | Problem |
|---|---|---|
| 1 | `org.sablo.specification.property.types.SecureStringPropertyType` `encryptString` (`log.error("Error encrypting string " + value, e)`, ~l.114) and `decryptString` (~l.131) | Logs the plaintext value (encrypt) and the client-supplied token (decrypt). |
| 2 | `org.sablo.websocket.HttpSessionDisposeListener` (~l.53), `org.sablo.websocket.WebsocketSessionManager` (~l.222) | Log `httpSession.getId()`, a bearer credential. |
| 3 | `org.sablo.services.server.ConsoleLoggerServiceHandler.executeMethod` (`log.error/warn/info/debug(message)`, and `"Method not implemented: '" + methodName + "'"`) | Browser-supplied `message` and `methodName` logged raw (log forging). |
| 4b | `org.sablo.websocket.GetHttpSessionConfigurator.checkOrigin` (~l.115) | Raw `Origin` header logged on parse failure. |
| 4c | `org.sablo.websocket.WebsocketEndpoint` (~l.362) | Raw websocket text `msg` logged when the window is already unbound. |

Skipped, confirmed false positives: 4a (`BaseWebsocketSession:518`, org.json escapes CR/LF) and 5 (`sablo_app.ts:129`, writes nothing to a log; real sink is item 3). The ticket should be commented accordingly.

Constraints:
- `org.sablo.util`, `org.sablo.websocket` and the other packages are exported. No new public or protected members. Helpers are package-private.
- `getInformationMessage` in `ConsoleLoggerServiceHandler` is a protected hook that servoy-client subclasses override. Its signature and call order stay; sanitise its result.
- `GetHttpSessionConfigurator.checkOrigin` is security sensitive: only log text changes; return values stay identical.
- Loggers are static (`SecureStringPropertyType.log` private, `ConsoleLoggerServiceHandler.log` public static, `GetHttpSessionConfigurator` lazy private, `WebsocketEndpoint.log`).

## 3. Design

### 3.1 Sanitiser (package-private, one per package)
Sablo has no existing shared log helper, and a helper in `org.sablo.util` would extend exported API. Use a package-private static method in each package that needs it:

```java
// neutralise CR/LF (and other control chars) so untrusted text cannot forge extra log lines
static String sanitizeForLog(String s)
```
Behavior:
- `null` returns `null`.
- `\r` becomes the two characters `\r`, `\n` becomes `\n`, other ISO control characters (except `\t`) become `\uXXXX`-style escape (`\\u` + 4 hex digits). All other text is unchanged, so normal and multi-line messages stay readable.

Needed in two packages:
- `org.sablo.services.server`: package-private static method in `ConsoleLoggerServiceHandler`.
- `org.sablo.websocket`: package-private static method (in a new package-private final class `LogSanitizer` in `org.sablo.websocket`) used by `GetHttpSessionConfigurator` and `WebsocketEndpoint`. A new package-private class does not change the exported API. Do not add it to `MANIFEST.MF` (the package is already exported).

A second overload `sanitizeForLog(String s, int maxLength)` in `org.sablo.websocket.LogSanitizer`: sanitises, then if longer than `maxLength` cuts and appends `"...(truncated, N chars total)"`. `null`/short input unchanged apart from escaping. Cap used for `msg` and the `Origin` header: 386 characters (constant `MAX_LOGGED_CLIENT_MESSAGE_LENGTH`).

### 3.2 Per-sink changes
- **Item 1.** `encryptString`: `log.error("Error encrypting string", e)`. `decryptString`: `log.error("Error decrypting string (token length " + value.length() + ")", e)`; log no part of the value. The exception `e` can contain the value in its message in rare cases (e.g. Base64 decode errors do not include input, `AEADBadTagException` does not). Keep logging `e`; do not add the value anywhere. Return values (`null`) unchanged.
- **Item 3.** In `executeMethod`, after `getInformationMessage(...)`, compute `String message = sanitizeForLog(getInformationMessage(args.optString("message")))`. The `msg` de-duplication field then stores the sanitised message (comparison semantics unchanged for equal inputs). Default branch: `"Method not implemented: '" + sanitizeForLog(methodName) + "'"`.
- **Item 4b.** `getLogger().warn("checkOrigin: Cannot parse origin header '" + LogSanitizer.sanitizeForLog(originHeaderValue, LogSanitizer.MAX_LOGGED_CLIENT_MESSAGE_LENGTH) + "'")`. Do not touch `originHost` log at l.126 (it is the parsed host, but if it can contain CR/LF it is cheap to sanitise too: apply the same call; this is log-only). Return values unchanged.
- **Item 4c.** `log.info("incomming message " + LogSanitizer.sanitizeForLog(msg, LogSanitizer.MAX_LOGGED_CLIENT_MESSAGE_LENGTH) + " but the window is already unbinded")`.
- **Item 2.** Revised after review: the session id is needed to trace these warnings. Both warnings log only the first 7 characters of the id, via `LogSanitizer.shortSessionId(String)`, the same prefix `WebsocketSessionKey#toString()` uses, so the line can be matched with the websocket session keys in the log. `HttpSessionDisposeListener` keeps `Session id: <prefix>` and the `RuntimeException`; `WebsocketSessionManager` logs `"No HttpSessionDisposeListener found on http session <prefix> when last websocket session disposed"`.

### 3.3 Git history
Local HEAD at triage time: `9634e79f`. `SecureStringPropertyType` has a recent fresh-IV AES-GCM change (comment at l.101); the log lines are older and untouched by it. No regression found. Before editing, a lightweight `git blame -L` on the changed lines is enough.

### 3.4 Compatibility
No protocol change, no change to the TiNG client (`servoy-eclipse`) and no `.ts` change. servoy-client subclasses of `ConsoleLoggerServiceHandler` keep working (the hook is untouched).

## 4. Implementation plan
1. `sablo/src/main/java/org/sablo/websocket/LogSanitizer.java`: new package-private final class with `sanitizeForLog(String)` and `sanitizeForLog(String, int)`, private constructor.
2. `ConsoleLoggerServiceHandler`: add package-private static `sanitizeForLog(String)` and apply per 3.2. (Same behavior as the websocket helper; duplication is intentional to keep the API stable.)
3. `GetHttpSessionConfigurator`: sanitise `originHeaderValue` (and `originHost` in the mismatch warning).
4. `WebsocketEndpoint`: sanitise and cap `msg` (386 chars) at ~l.362.
5. `SecureStringPropertyType`: remove the value from both error logs.
6. `HttpSessionDisposeListener`, `WebsocketSessionManager`: log only the first 7 characters of the session id in the two warnings (`LogSanitizer.shortSessionId`).
7. Tests (JUnit 6, same package as class under test, no `Thread.sleep`, no reflection):
   - `org/sablo/websocket/LogSanitizerTest`: null, plain text unchanged, CR/LF/CRLF escaped, other control chars escaped, tab kept, length cap and truncation suffix, text exactly at cap unchanged.
   - `org/sablo/services/server/ConsoleLoggerServiceHandlerTest`: `sanitizeForLog` cases; `executeMethod` with CR/LF in `message` and in an unknown `methodName` produces a log event without CR/LF (capture via a log4j-core `ListAppender`/custom appender attached to logger `org.sablo.BrowserConsole`, removed in `@AfterEach`); normal single-line text unchanged; a subclass overriding `getInformationMessage` has its (CR/LF-containing) result sanitised; warn de-duplication still suppresses a repeated identical message.
   - `org/sablo/websocket/GetHttpSessionConfiguratorTest` (exists; add tests): an unparsable origin containing CR/LF with checking enabled returns `false` (unchanged) and the warn event contains no CR/LF; valid/invalid origin return values unchanged.
   - `org/sablo/websocket/WebsocketEndpointTest` (exists; add test): incoming text with CR/LF and over 386 chars while the window is unbound logs one line, capped.
   - `org/sablo/specification/property/types/SecureStringPropertyTypeTest` (new): force an encrypt failure and a decrypt failure (e.g. non-Base64 token with a key set; for encrypt, an unusable key/subclass seam if needed) and assert that no captured log event message contains the value, and that `null` is returned. If forcing the encrypt failure needs a seam, add a package-private one (approved by the user), behavior-preserving, with a short comment.
   - `HttpSessionDisposeListener` / `WebsocketSessionManager` warnings: assert, with a mocked `HttpSession` whose `getId()` returns a marker string, that the captured warn message contains the first 7 characters but not the full marker (add to `WebsocketSessionManagerTest`; a small new `HttpSessionDisposeListenerTest` for the listener).
8. Run `getCompilationErrors`, then the new and touched tests with `runJUnitTests` (`junitVersion: "6"`), then the full `mvn -B -f sablo/pom.xml clean install` (80% JaCoCo gate).
9. Logging facts (verified): all sablo classes log through `org.slf4j.Logger` (`LoggerFactory`), with log4j2 only as backend (`log4j-slf4j2-impl`, `log4j-core` 2.24.0 in `pom.xml` and `.classpath`; `Log4JToConsoleTest` already configures it). New code keeps using slf4j only. Tests capture events with a log4j-core appender attached to the logger by name (the slf4j logger name is the log4j logger name).

## 5. Acceptance criteria
- [ ] No log statement in `SecureStringPropertyType` contains the encrypted or decrypted value or token.
- [ ] `ConsoleLoggerServiceHandler` logs `message` (after `getInformationMessage`) and `methodName` with CR/LF escaped; ordinary and multi-line text stays readable.
- [ ] The `Origin` header in `GetHttpSessionConfigurator` and `msg` in `WebsocketEndpoint` are neutralised in the log; `msg` and the `Origin` value are capped at 386 characters.
- [ ] `HttpSessionDisposeListener` and `WebsocketSessionManager` log only the first 7 characters of the HTTP session id, never the full id.
- [ ] `GetHttpSessionConfigurator.checkOrigin` returns exactly the same values as before.
- [ ] No new public/protected API; no `MANIFEST.MF`, `pom.xml`, `.classpath` or `pom_only_dep.xml` change.
- [ ] New tests pass; whole suite and the 80% coverage gate pass; no new compile errors or SpotBugs high-severity findings.
- [ ] Jira comment states that 4a and 5 were reviewed and skipped as false positives.

## 6. Out of scope
- `BaseWebsocketSession:518` (4a) and `sablo_app.ts:129` (5).
- Configuring the logging backend to escape newlines (owned by servoy-client / the app server).
- Logging in other sablo classes not named in the ticket, and any TiNG client change in `servoy-eclipse`.
- Changing `SecureStringPropertyType` crypto, key handling, or the `checkOrigin` logic.

## 7. Open questions
| Question | Owner | Status |
|---|---|---|
| Cap for logged `Origin`/`msg` | Developer | Resolved: 386 characters |
| Is a package-private test seam allowed in `SecureStringPropertyType` if needed? | Developer | Resolved: yes |
| Is logging on slf4j with log4j2 as backend, and is log4j-core on the test classpath? | Developer | Resolved: yes, verified |
