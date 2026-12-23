# Triage Report — SVY-22001

**Subject:** Code audit (sablo): websocket and session hardening

**Verdict:** PROCEED

The ticket lists four scanner findings. Two are not worth a code change (session expiry, CSP). One is a small, safe fix (request path in the session filter). One is a real but low-severity information leak that needs a decision on client behavior (error message to client). The ticket proposes no solutions, only the findings. Priority is Minor.

## Reported problem
A GitHub code audit run (master, commit d659daa) flagged four places. Three are marked "unconfirmed" by the scanner:

1. `SeparateSessionFilter:242` (CWE-436): interpretation conflict in the session filter.
2. `GetHttpSessionConfigurator:85` (CWE-613): insufficient session expiration.
3. `WebsocketEndpoint:437` (CWE-209): error message containing sensitive information.
4. `ContentSecurityPolicyConfig:34` (CWE-693): protection mechanism failure in the CSP configuration.

## Root-cause assessment

### 1. SeparateSessionFilter:242 (CWE-436). Valid but low impact
`SeparateSessionRequestWrapper.getSession(boolean)` computes:

```java
String requestPath = getRequestURI().substring(getContextPath().length());
boolean isSeparateRequest = separateSessionFilter.isSeparateRequest(requestPath); // paths.stream().anyMatch(requestPath::startsWith)
```

`getRequestURI()` is the raw, undecoded URI. It is not normalized and can include path parameters such as `;jsessionid=...`, `%2e` sequences or `//`. The container matches servlets on the decoded and normalized path. A request such as `/ctx/;x/separate/foo` or `/ctx//separate/foo` can therefore be served by the same servlet but fail the `startsWith` check. It would then be treated as a "non-separate" request.

The only effect is which of the two logical sub-applications' attribute and expiry bookkeeping the request is attributed to (`SeparateSessionData`). This is not an authentication or authorization boundary, and the attacker needs a valid session already. It is still a real inconsistency.

The filter is only active when the `paths` init-param is configured.

Fix: build the path from `getServletPath()` plus `getPathInfo()`, which the container has already decoded and normalized, with path parameters stripped. This is a small change. The filter is not exported API, but the matching semantics change slightly for odd URLs only.

### 2. GetHttpSessionConfigurator:85 (CWE-613). By design, no change
`getHttpSession()` calls `httpSession.setMaxInactiveInterval(0)` ("make sure it never expires") once the websocket is attached. A websocket-backed session must not be expired by the servlet container while the client is connected. The lifetime is handled by `HttpSessionDisposeListener` (put on the session in the lines right below) and by the websocket close and cleanup logic.

Git history:
- The never-expire behavior was introduced by `0e0d3d3d` (SVY-13343, 2019-04-05).
- `c63de6c8` (2019-07-15) added handling so the interval is not reset back to 60 once set to never expire.
- `b39dec0c` (SVY-15235, 2020) added the `SeparateSessionFilter` interplay: the effective interval is the max of both sub-apps, and `<=0` means never.
- `git blame` shows `29390bde` (2026-06-06) for the line, but that is only the end-of-line normalization commit.

Removing or capping the interval would break long-lived websocket sessions. I did not verify how orphaned sessions are cleaned up when the browser disappears without a websocket close. That depends on the websocket idle timeout of the container, which is outside sablo. If wanted, it can be raised as a separate, configurable item (for example a configurable idle timeout). It does not belong in this fix.

### 3. WebsocketEndpoint:437 (CWE-209). Valid, low severity
In the service-call handler:

```java
catch (Exception e)
{
    error = "Error: " + e.getMessage();
    log.error(error, e);
}
```

`error` is later sent to the client as the return value of the call with success=false (`new ClientToServerCallReturnValue(errorMsg, false, msgId)`). Arbitrary exception messages from server-side services (SQL errors, file paths, internal state) therefore reach the browser. The code dates from 2014 (`cf9e6c9c`), so the behavior is long established.

Risk: the client may display or log this text, and changing it alters visible behavior. Check the TiNG client in `servoy-eclipse/com.servoy.eclipse.ngclient.ui/node/src/sablo/` (not edited here) to see whether it uses the message text. Only the generic marker is probably needed.

Fix: keep the full message and stack trace in the server log. Send a generic message to the client, for example "Error executing service call &lt;service&gt;.&lt;method&gt;", optionally with a correlation id also written to the log. A developer-mode or opt-in flag can keep the detailed message.

### 4. ContentSecurityPolicyConfig:34 (CWE-693). No change
The default `script-src` is `'unsafe-eval' 'nonce-${nonce}' 'strict-dynamic'`. The existing comment ("can we get rid of unsafe-eval?") shows this is a known, deliberate trade-off. The Angular and web component client probably needs it, and I did not verify that. The nonce plus `strict-dynamic` is already the strong part of the policy.

The directives are overridable through `setDirective`, so deployments can tighten them. The line has been unchanged since `31f5a192` (2019-12-20). Dropping `unsafe-eval` without testing the whole client would risk breaking it. This is a hardening wish, not a defect in sablo. Side note: `DEFAULT_DEFAULT_SRC_DIRECTIVE_VALUE` is defined but not added in `defaultDirectives`, so there is no `default-src` fallback. That is worth a separate look but was not flagged by the audit.

## Ticket premise check
The ticket proposes no fix. Its "unconfirmed" tags are accurate for #1, #2 and #4. Of the four findings, #2 and #4 describe intentional design, #1 is a minor inconsistency and #3 is a real information disclosure of limited severity.

## Approaches considered
1. Fix #1 and #3, document #2 and #4 as accepted:
   - Pros: small, targeted, matches the actual risk.
   - Cons: #3 changes the error text the client receives.
2. Fix all four as the scanner suggests:
   - Pros: clears the audit.
   - Cons: #2 would break long-lived websocket sessions. #4 needs a full client regression test.
3. Only fix #3:
   - Pros: the only finding with a data-disclosure element.
   - Cons: leaves the path inconsistency.
4. No code change:
   - Pros: no regression risk.
   - Cons: leaves #3 (information leak) and #1 (inconsistency) in place. This is defensible for #2 and #4 only.

## Recommendation
PROCEED with approach 1:
- #1: derive the path from `getServletPath()` + `getPathInfo()` in `SeparateSessionRequestWrapper.getSession`. Add a unit test with `;param`, `//` and encoded-path variants.
- #3: log the full exception server-side, send a generic message (optionally with a correlation id) to the client. Check the TiNG client handling of this message first and mention any required client change.
- #2: no change. Close as by design.
- #4: no change. Optionally open a separate task to evaluate removing `unsafe-eval` and adding a `default-src` default.

The fix versions on the ticket (2026.12, 2024.3.13 LTS, 2026.3.3 LTS, 2025.3.8 LTS) suggest backports. Both changes are small and should backport cleanly.

## Git history findings
- Line 242 of `SeparateSessionFilter` is from `b39dec0c` (SVY-15235, Rob Gansevles, 2020-08-09).
- `GetHttpSessionConfigurator` never-expire logic: `0e0d3d3d` (SVY-13343, 2019), refined by `c63de6c8` (2019) and `b39dec0c` (2020). Blame at line 85 points to the EOL-normalization commit `29390bde` (2026-06-06), which is not the real origin.
- `WebsocketEndpoint:437`: `cf9e6c9c` (2014-09-17).
- `ContentSecurityPolicyConfig:34`: `31f5a192` (Rob Gansevles, 2019-12-20).
- No dependency or version changes are involved. This is not a regression.
