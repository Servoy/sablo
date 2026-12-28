# Triage Report — SVY-22000

**Subject:** Code audit (sablo): output encoding and escaping

**Verdict:** PROCEED

## Reported problem
A GitHub code audit (master, commit d659daa) flagged three unconfirmed output-encoding findings. The scanner did not validate any of them:

1. `IndexPageEnhancer:98` (CWE-116): values are written into the index page without proper encoding.
2. `TextUtils:31` and `:33` (CWE-116): the escaping helper does not cover all cases.
3. `websocket.ts:685` (CWE-74): injection through data handled on the client.

The ticket proposes no solution.

## Root-cause assessment
All three findings are real but low impact. The first two share one cause: a JS-string escaper is used for values that end up in HTML.

**1 and 2: `TextUtils.escapeForDoubleQuotedJavascript` and its use in `IndexPageEnhancer.enhance`**
- The helper (`sablo/src/main/java/org/sablo/util/TextUtils.java`) only escapes `"` and `\`. It leaves these unescaped:
  - `\n`, `\r`, U+2028 and U+2029. A value containing one of them breaks a JS string literal.
  - `<`, `>` and `&`. The sequences `</script>` and `<!--` are therefore not neutralised either.
  - `'`. The existing test `TextUtilsTest` asserts that `'` stays unchanged.
- `IndexPageEnhancer.enhance` (lines 87-103) runs every non-Number substitution value through this helper and then does a plain textual `##key##` replacement. The substitution sites are in the template, which belongs to the caller. The NGClient template `servoy-client/servoy_ngclient/src/com/servoy/j2db/server/ngclient/index.html` puts the values into HTML contexts, not JS strings:
  - `lang='##lang##'` (single-quoted attribute)
  - `<title>##solutionTitle##</title>` (HTML text)
  - `<base href="##contextPath##">`
  - `nonce='##nonce##'` and `src="solutions/##solution##/..."`
  - `startup.js?##querystring##`
- Reachability, from `NGClientEntryFilter.getSubstitutions`:
  - `querystring` is built by `HTTPUtils.generateQueryString` with `URLEncoder`, so it is safe.
  - `nonce` is generated server-side, and `lang` is a locale language code.
  - `solutionTitle` is the title text of the solution. A developer controls it, not a request. A `</title><script>...` value would be injectable, but the CSP nonce blocks an inline script without the nonce.
  - `contextPath` comes from a setting or the servlet context path, not from the request body.
  - `solution` is the solution name from the URL. I did not verify how strictly it is validated before it reaches the template.
- `escapeForDoubleQuotedJavascript` is also used by `servoy-client` `JSTemplateGenerator` (line 64) with `String.valueOf(value)`. A newline in a value would break the generated JS there.
- Net: the helper really is incomplete (CWE-116 holds). The exploitable surface is small because the HTML-context values are either encoded or not request-controlled.

**3: `websocket.ts:685` (`generateURL`)**
- `new_uri += a+"="+queryArgs[a]+"&"` appends keys and values without `encodeURIComponent`.
- The only caller found in servoy-client is `servoy_app.js:195`, which passes `{ solution: $solutionSettings.solutionName }`. A solution name containing `&` or `=` would add or alter query parameters on the websocket URL.
- This is parameter injection into a URL the same page builds, not script injection. `getQueryString()` (line 173) already appends the raw page query string, so the client does not treat the query string as untrusted elsewhere either.
- This is NG1 client code (deprecated). I did not check whether the TiNG client in `servoy-eclipse` (`com.servoy.eclipse.ngclient.ui/node/src/sablo/`) has the same pattern. The implementer should check it.

## Ticket premise check
The ticket has no proposed fix. The scanner marks all findings as unconfirmed, and severity and reachability are the scanner's estimate. After the code review:
- Finding 1 is a misuse of a JS escaper for HTML contexts, with limited reachability today.
- Finding 2 is a valid gap in the helper.
- Finding 3 is valid but minor.

## Approaches considered
1. Harden the helper and the page substitution (recommended).
   - `TextUtils`: also escape `\n`, `\r`, U+2028 and U+2029, `'`, and `<`, `>` and `&` as `\uXXXX` (or `<\/`). The output stays valid inside a double-quoted JS string.
   - Add an HTML-escaping helper and use it in `IndexPageEnhancer` for substitutions that sit in HTML contexts.
   - Pros: closes CWE-116 at the source, and `JSTemplateGenerator` benefits too.
   - Cons: `IndexPageEnhancer` cannot know the context of each `##var##` in an arbitrary template.
     - Options: a per-variable marker such as `##html:title##`, or HTML-escape in the caller (`NGClientEntryFilter`, `servoy-client`) for the known HTML-context variables.
     - A blanket HTML escape inside `enhance` could break existing templates that expect JS escaping.
     - Behaviour changes need a check against the `servoy-client` and `servoy-eclipse` (`EditorContentFilter`) callers.
2. Minimal: extend only `TextUtils` (control characters, `<`, `>`, `&`, `'`), and fix `websocket.ts` with `encodeURIComponent`. Skip the HTML-context work.
   - Pros: small, behaviour-compatible, easy to unit test.
   - Cons: `solutionTitle` in `<title>` stays unescaped for HTML, so finding 1 is only partly addressed.
3. Fix `websocket.ts` only (`encodeURIComponent` on key and value), plus the matching check in TiNG.
   - Pros: tiny.
   - Cons: leaves findings 1 and 2.
4. No code change needed.
   - Pros: nothing is currently exploitable by a remote attacker (HTML-context values are encoded or developer-controlled, and the CSP nonce is a second barrier).
   - Cons: the helper is incomplete and can break generated JS. The websocket URL building is wrong for special characters.

## Recommendation
Do approach 1, split into two parts:
- **In sablo:**
  - Harden `TextUtils.escapeForDoubleQuotedJavascript` and add unit tests in `TextUtilsTest`. The existing assertion that `'` is unchanged has to be updated, so check it is not relied on elsewhere.
  - Add an HTML-escape helper with tests.
  - Change `IndexPageEnhancer` so HTML-context variables can be escaped for HTML. This is a behaviour change visible to `servoy-client` and `servoy-eclipse` callers. Confirm the mechanism with the human before implementing.
  - Fix `websocket.ts` with `encodeURIComponent` (edit the `.ts`, let the builder regenerate the `.js`, and run the karma tests).
- **Outside sablo:** check the TiNG client for the same URL-building pattern, and check the `servoy-client` `index.html` / `NGClientEntryFilter` for the `solutionTitle` and `solution` variables.

This touches the index page output only. It does not touch `SecurityFilter` or `ContentSecurityPolicyConfig`. The public API of the exported package `org.sablo.util` must stay stable: only add methods and do not change signatures.

## Git history findings
- `IndexPageEnhancer` lines 91-101 come from 7de85fd2 ("SVY-11273 Support URL Rewrite filters for NGClient", 2017-07-16). Line 98 (the call to `TextUtils.escapeForDoubleQuotedJavascript`) was introduced in ad9e703f (2019-02-20, Johan Compagner).
- `TextUtils.java` was created in 2017 (7de85fd2). It was later touched only by 75d9a2f8 (2024-03-14, SVY-18502 / SVY-18841) and 4db6e56a (2024-08-16, docs). The escape logic itself has not changed since 2017.
- `websocket.ts` lines 682-687 date from 2016-04-28 (17197212, `websocket.js`). 3f39d043 (2019-03-18) is the TS conversion. The code has not changed in substance.
- No regression: this is old behaviour. No dependency or JDK bump is involved.
