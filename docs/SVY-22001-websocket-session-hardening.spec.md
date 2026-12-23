# Spec: SVY-22001 — Code audit (sablo): websocket and session hardening

## 1. Goal
Resolve the four findings of the GitHub code audit with the smallest safe change. Two get a code fix: the request path used by `SeparateSessionFilter` (CWE-436) and the exception text sent to the browser by `WebsocketEndpoint` (CWE-209). The other two (`GetHttpSessionConfigurator`, `ContentSecurityPolicyConfig`) are documented as by design and are not changed.

## 2. Background
Source: `docs/SVY-22001-triage.md` (approved approach 1). The audit tags findings 1, 2 and 4 as "unconfirmed".

### 2.1 SeparateSessionFilter (CWE-436)
`SeparateSessionRequestWrapper.getSession(boolean)` (`org.sablo.filter.SeparateSessionFilter`, line 242) does:

```java
String requestPath = getRequestURI().substring(getContextPath().length());
boolean isSeparateRequest = separateSessionFilter.isSeparateRequest(requestPath); // paths.stream().anyMatch(requestPath::startsWith)
```

`getRequestURI()` is raw: it is not decoded or normalized and may contain path parameters (`;jsessionid=...`), `//` or `%2e` sequences. The container routes on the decoded, normalized path. A request such as `/ctx/;x/separate/foo` or `/ctx//separate/foo` can reach the same servlet but fail the `startsWith` test, so it is attributed to the non-separate sub-application's session bookkeeping (`SeparateSessionData`). This is not an authentication boundary and needs a valid session. It is an inconsistency only. The filter is active only when the `paths` init-param is set. Line 242 comes from `b39dec0c` (SVY-15235, 2020).

### 2.2 WebsocketEndpoint (CWE-209)
In the service-call handler (`WebsocketEndpoint`, lines ~435-439):

```java
catch (Exception e)
{
    error = "Error: " + e.getMessage();
    log.error(error, e);
}
```

`error` is later sent to the client via `new ClientToServerCallReturnValue(errorMsg, false, msgId)` (line ~469). Arbitrary exception messages (SQL errors, file paths, internal state) reach the browser. Origin: `cf9e6c9c` (2014).

Client side (read-only, `servoy-eclipse/com.servoy.eclipse.ngclient.ui/node/src/sablo/websocket.service.ts`, ~line 536-543): when the response has `obj.exception`, the client runs a default type conversion on it and calls `deferredEvent.reject(obj.exception)`. It treats the value as an opaque payload and does not parse the text. Callers of the rejected promise (in servoy-eclipse and in components) may display or log it. Not verified: whether any caller parses the text. A generic string therefore needs no client change. Callers that show the text will show the generic text.

### 2.3 Accepted as by design (no change)
- `GetHttpSessionConfigurator:85` (CWE-613): `setMaxInactiveInterval(0)` keeps the HTTP session alive while a websocket is attached. It was introduced in `0e0d3d3d` (SVY-13343), refined in `c63de6c8` and `b39dec0c`. Cleanup is done by `HttpSessionDisposeListener` and the websocket close logic. Removing or capping it would break long-lived sessions. Orphaned-session cleanup when the browser vanishes without a close was not verified (depends on the container's websocket idle timeout).
- `ContentSecurityPolicyConfig:34` (CWE-693): `script-src 'unsafe-eval' 'nonce-${nonce}' 'strict-dynamic'` has been unchanged since `31f5a192` (2019). The directives are overridable through `setDirective`. Removing `unsafe-eval` needs a full client regression test. Side note: `DEFAULT_DEFAULT_SRC_DIRECTIVE_VALUE` is defined but not part of `defaultDirectives`. That is a separate topic.

## 3. Design

### 3.1 Path derivation in SeparateSessionRequestWrapper
Replace the `getRequestURI()` based computation with a path built from the container-decoded, normalized parts:

```java
String requestPath = getServletPath() + (getPathInfo() != null ? getPathInfo() : "");
```

- `getServletPath()` and `getPathInfo()` exclude the context path and path parameters and are already decoded and normalized by the container.
- Put the logic in a small package-visible helper (for example `static String getRequestPath(HttpServletRequest)` on the wrapper or on `SeparateSessionFilter`) so it can be unit tested without a container.
- The `paths` init-param values keep their current meaning (prefix relative to the context path, starting with `/`). Behavior is unchanged for normal URLs. Only odd URLs (`;x`, `//`, encoded segments) now resolve like the container does.
- Null safety: treat a null `getServletPath()` as `""`.
- Check how `paths` values are parsed in `init` (leading slash, trailing slash) and keep them consistent with the new input. Do not change that parsing.

### 3.2 Generic error to the client in WebsocketEndpoint
- Keep the full exception and stack trace in the server log, now with a correlation id: generate a short id (for example `UUID.randomUUID().toString()`, or the first 8 characters of it) per failure, and log `"Error executing service call " + serviceName + "." + methodName + " [errorId=" + id + "]"` together with the exception `e`.
- Send `"Error executing service call <service>.<method> (error id: <id>)"` to the client instead of `"Error: " + e.getMessage()`. `serviceName` and `methodName` come from the request JSON, so they are client-controlled. They are already known to the caller. If included, they must not be reflected unescaped into a context that renders HTML. JSON encoding already covers the transport. To stay minimal, it is acceptable to send only `"Error executing service call (error id: <id>)"`.
- Do not change the `ClientToServerCallReturnValue` shape, the `success=false` flag or the `exception` JSON key.
- The other catch branches (`ParseException`, `IllegalChangeFromClientException`, `IllegalAccessException`) only log and are unchanged.
- No opt-in flag for the detailed message in this change (YAGNI). A developer wanting details reads the server log through the correlation id.

## 4. Implementation plan
1. `sablo/src/main/java/org/sablo/filter/SeparateSessionFilter.java`: add the request-path helper and use it in `SeparateSessionRequestWrapper.getSession(boolean)`, replacing line 242. Keep existing comments.
2. `sablo/src/main/java/org/sablo/websocket/WebsocketEndpoint.java`: change the `catch (Exception e)` block in the service-call runnable: generate an id, log with the exception, set `error` to the generic text with the id.
3. Add `sablo/src/test/java/org/sablo/filter/SeparateSessionFilterTest.java` (JUnit 4, Mockito 3.12.4 are available). Mock `HttpServletRequest` with `getServletPath()`/`getPathInfo()` and assert `isSeparateRequest` for these cases:
   - `/separate/foo` (plain match) and `/other/foo` (no match).
   - Request whose raw URI is `/ctx/;x/separate/foo` while servletPath/pathInfo give `/separate` + `/foo`: must match.
   - Raw URI `/ctx//separate/foo` with the same container values: must match.
   - Encoded variant (`/ctx/%73eparate/foo`) with the same decoded container values: must match.
   - `pathInfo == null` case.
   If the wrapper class is not reachable from the test (private nested class), expose the helper as package-private static and test that.
4. If feasible without a websocket container, add a small test for the error text. Otherwise cover it by review, since `WebsocketEndpoint` is hard to unit test.
5. Run `getCompilationErrors`, then `runJUnitTests` for `org.sablo.filter.SeparateSessionFilterTest` and the existing `SecurityFilterTest`.
6. Commit subject: `SVY-22001 harden separate session path matching and hide service error details from client [ai]`.
7. Jira: comment on SVY-22001 that findings #2 and #4 are by design (with the reasons from 2.3), and optionally open a follow-up for `unsafe-eval` removal and a `default-src` default.

## 5. Acceptance criteria
- [ ] `SeparateSessionRequestWrapper.getSession` no longer uses `getRequestURI()` for the separate-path decision.
- [ ] Requests with `;param`, `//` and encoded segments are classified the same as the clean URL.
- [ ] A service-call exception no longer sends `e.getMessage()` to the client. The client receives a generic message with an error id.
- [ ] The server log contains the full stack trace and the same error id.
- [ ] `ClientToServerCallReturnValue` structure and the `exception` key are unchanged, so the TiNG client needs no change.
- [ ] New unit tests pass, existing tests still pass, no compile errors, no new Spotbugs high severity findings.
- [ ] `GetHttpSessionConfigurator` and `ContentSecurityPolicyConfig` are unchanged.

## 6. Out of scope
- Changing session expiry (`setMaxInactiveInterval`), or adding a configurable idle timeout.
- Removing `unsafe-eval` from the CSP, adding a `default-src` default.
- Any change in `servoy-eclipse` or `servoy-client`.
- An opt-in flag to send detailed errors to the client.
- Other catch branches in the service-call handler.

## 7. Open questions
| Question | Owner | Status |
|----------|-------|--------|
| Does any caller of the rejected promise in servoy-eclipse or components parse or display the old `"Error: <message>"` text? A grep of `sablo/` found none that parses it. Other packages were not checked. | Developer (during review) | open |
| Should the message include service and method names, or only the error id? Spec default: include only the id if there is any doubt. | Developer | open |
| Backport to 2026.12, 2024.3.13, 2026.3.3 and 2025.3.8 LTS (fix versions on the ticket): both changes are small and expected to cherry-pick cleanly. | Release owner | open |
