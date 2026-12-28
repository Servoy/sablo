# Spec: SVY-22000 — Code audit (sablo): output encoding and escaping

## 1. Goal
Close the three output-encoding findings of the GitHub code audit (CWE-116 twice, CWE-74 once) without breaking existing callers. The JS-string escaper `TextUtils.escapeForDoubleQuotedJavascript` is hardened, an HTML-escape helper is added, `IndexPageEnhancer` HTML-escapes the values it substitutes into the page (it wrongly used the JS escaper), and `websocket.ts` `generateURL` encodes query keys and values. The exported API only grows; no signature changes.

## 2. Background
Source: triage report `docs/SVY-22000-triage.md` (verdict PROCEED, approach 1 approved). The findings are real but low impact: HTML-context values are either encoded, server-generated or developer-controlled, and the CSP nonce is a second barrier.

### 2.1 `TextUtils.escapeForDoubleQuotedJavascript`
`sablo/src/main/java/org/sablo/util/TextUtils.java`. It escapes only `"` and `\`. It leaves `\n`, `\r`, U+2028, U+2029, `<`, `>`, `&` and `'` unchanged. A line break breaks a JS string literal, and `</script>` or `<!--` inside an inline script are not neutralised. The existing `TextUtilsTest` (lines 50-51) asserts that `'` stays unchanged. Callers (searched in the whole workspace):
- `IndexPageEnhancer.enhance` line 98
- `servoy-client` `JSTemplateGenerator` line 64, which uses it for values inside JS strings

### 2.2 `IndexPageEnhancer.enhance`
Lines 87-103. Each non-null, non-Number value of `variableSubstitution` goes through the JS escaper, then `Matcher.quoteReplacement`, then `replaceAll("##key##", value)`. The template belongs to the caller. The NGClient `index.html` (servoy-client) places the values in HTML contexts (`lang='##lang##'`, `<title>##solutionTitle##</title>`, `<base href="##contextPath##">`, `src="solutions/##solution##/..."`, `nonce='##nonce##'`). A JS escaper is the wrong tool there.

Because all of these are HTML contexts, the fix is to use an HTML escaper here. See 3.3.

### 2.3 `websocket.ts` `generateURL`
`sablo/META-INF/resources/sablo/js/websocket.ts` line 685: `new_uri += a+"="+queryArgs[a]+"&";` without encoding. The only known caller (servoy-client `servoy_app.js:195`) passes `{ solution: solutionName }`. A name containing `&` or `=` alters the websocket URL parameters. This is NG1 (deprecated) code.

### 2.4 Git history
From the triage report: the `IndexPageEnhancer` substitution comes from 7de85fd2 (SVY-11273, 2017); line 98 from ad9e703f (2019). `TextUtils` has had the same escape logic since 2017. `websocket.ts` lines 682-687 date from 2016 (17197212) and were converted to TS in 3f39d043 (2019). No regression, old behaviour.

## 3. Design

### 3.1 Hardened JS escaper
`TextUtils.escapeForDoubleQuotedJavascript(String)` keeps its signature. The result must stay valid inside a double-quoted JS string and inside an inline `<script>`:
- `"` and `\` get a backslash (unchanged).
- `\n`, `\r` become `\\n`, `\\r`. U+2028 and U+2029 become `\\u2028`, `\\u2029`.
- `<`, `>`, `&` become `\\u003C`, `\\u003E`, `\\u0026`. This also neutralises `</script>` and `<!--`.
- `'` becomes `\\u0027`.
- Other control characters below U+0020 become `\\uXXXX`.
- `null` returns `null`. The fast path (nothing to escape returns the same instance) is kept.

### 3.2 HTML escaper
New `public static String escapeForHtml(String)` in `TextUtils`. It escapes `&`, `<`, `>`, `"`, `'` as `&amp;`, `&lt;`, `&gt;`, `&quot;`, `&#39;`. It is safe for HTML text and for single- or double-quoted attribute values. `null` returns `null`. It is not for URL attributes (`href`, `src`): a value there still needs URL validation or encoding by the caller.

### 3.3 `IndexPageEnhancer`: HTML-escape every substituted value
All known `##key##` placeholders (servoy-client `index.html`, servoy-eclipse `editor-content.html`) sit in HTML text or attribute values, never in a JS string. The values are plain strings (title, language, context path, nonce, solution name, ...). So `enhance` replaces the JS escaper call at line 98 with `TextUtils.escapeForHtml(value.toString())`, still followed by `Matcher.quoteReplacement`. No marker, no second code path, no signature change.
- Number values and null keep today's handling (`String.valueOf`, no escaping needed).
- Visible effect: a `"` in a value is now `&quot;` instead of `\"` (the old output was wrong in HTML), and `<`, `>`, `&`, `'` are now escaped. Values made of letters, digits, `/`, `-`, `.`, `_` are unchanged. `querystring` (`a=b&c=d`) becomes `a=b&amp;c=d`, which is the correct HTML form of that attribute and is decoded by the browser to the same URL.
- `escapeForHtml` does not validate URLs: `<base href>` and `src` values are still the caller's responsibility (section 6).
- `escapeForDoubleQuotedJavascript` (3.1) is no longer used by `IndexPageEnhancer`; it stays for `JSTemplateGenerator`.

### 3.4 `websocket.ts`
In `generateURL`, change the line to `new_uri += encodeURIComponent(a)+"="+encodeURIComponent(queryArgs[a])+"&";`. Edit the `.ts` only. The builder regenerates `websocket.js`; never hand-edit the `.js`. Add or extend a karma test in `sablo/client_tests` if `generateURL` is reachable there; otherwise note it in the summary.

### 3.5 Compatibility and security
- Exported package `org.sablo.util`: only methods are added.
- `SecurityFilter`, `ContentSecurityPolicyConfig` and websocket origin handling are not touched.
- Protocol: the server parses websocket query parameters with standard decoding, so encoded values stay compatible. Confirm with the TiNG client check (section 6).

## 4. Implementation plan
1. `TextUtils.java`: harden `escapeForDoubleQuotedJavascript` (3.1); add `escapeForHtml` (3.2).
2. `TextUtilsTest.java` (JUnit 6, same package): change the `'` assertions at lines 50-51 to expect `\u0027`; add tests for `\n`, `\r`, U+2028/2029, `<`, `>`, `&`, `</script>`, `<!--`, other control characters, `null`, an unchanged plain string, and the same instance returned when nothing needs escaping. Add tests for `escapeForHtml`. If the file still uses JUnit 4, migrate it.
3. `IndexPageEnhancer.java`: line 98 uses `TextUtils.escapeForHtml` instead of the JS escaper (3.3). Keep the comments.
4. Extend the existing `IndexPageEnhancerTest` in `org.sablo` (it already exists; check its current JUnit version and assertions): assert that `<`, `>`, `&`, `"`, `'` in a value are HTML-escaped, that plain values are unchanged, that values with `$` and `\` survive, and Number and null values. Do not start a server.
5. `websocket.ts`: apply 3.4; let the builder regenerate `websocket.js`; run the karma tests.
6. Run `getCompilationErrors`, then the `org.sablo.util` and `org.sablo` JUnit tests, then the full suite (about 625 tests). Check that JaCoCo line coverage stays above 80%.
7. Before finishing, grep servoy-client and servoy-eclipse for other users of the changed methods (`EditorContentFilter` calls `IndexPageEnhancer.enhance`). The only direct user of the JS escaper found is `JSTemplateGenerator`.
8. **servoy-eclipse (TiNG), included in this change:** in `D:\git\servoy_master\servoy-eclipse\com.servoy.eclipse.ngclient.ui\node\src\sablo\websocket.service.ts` `generateURL` (line ~166) use `encodeURIComponent(a) + '=' + encodeURIComponent(queryArgs[a])`. Check `websocket.service.spec.ts` (`generateURL` tests, lines ~104-143) still passes and add a test for special characters. Run the Angular tests for that file if feasible. Separate commit in that repo.
9. **servoy-client, included in this change:** in `D:\git\servoy_master\servoy-client\servoy_ngclient\src\com\servoy\j2db\server\ngclient\NGClientEntryFilter.java` `getSubstitutions` (line 628) put `fs.getSolution().getName()` in `"solution"` instead of the URL-derived `solutionName`. Check that the other use of `solutionName` in that method's callers is unaffected, and that the name is equal for the normal case (the solution is loaded by that name). Separate commit in that repo. Do not change any other behaviour there.

## 5. Acceptance criteria
- [ ] `escapeForDoubleQuotedJavascript` escapes `"`, `\`, `'`, `\n`, `\r`, U+2028, U+2029, `<`, `>`, `&` and other control characters as specified, with unit tests.
- [ ] `TextUtilsTest` `'` assertions updated; no other caller depends on the old `'` behaviour.
- [ ] `TextUtils.escapeForHtml` exists, is tested, and handles `null`.
- [ ] `IndexPageEnhancer.enhance` HTML-escapes substituted string values, and leaves plain values unchanged (test).
- [ ] `generateURL` uses `encodeURIComponent` on key and value; the `.js` is regenerated by the builder, and the karma tests pass.
- [ ] Only additive changes to `org.sablo.util` and `org.sablo`; no signature change.
- [ ] Compilation is clean, all unit tests pass, coverage is at least 80%, and there are no new SpotBugs high-severity errors.

## 6. Cross-repo background and out of scope
Cross-repo findings (the changes are plan steps 8 and 9):
- TiNG `websocket.service.ts` line 166 has the same unencoded pattern as `websocket.ts`.
- `servoy-client` `NGClientEntryFilter.getSubstitutions`: the `solution` value is NOT a pure server-side value. It is `getSolutionNameFromURI(uri)`, the text taken from the request URL. When no websocket session matches, the name must exist in the repository (`solutionMissing` check). When a websocket session matches (`clientnr` plus HTTP session), `fs` comes from the session and the URL name is not compared with it.

Out of scope:
- No caller passes a value meant to be raw HTML (`index.html` and `editor-content.html` checked).
- Validating URL-type attributes (`<base href>`, `src`).
- `sablo-examples/`, and new features in the deprecated NG1 client.

## 7. Open questions
| Question | Owner | Status |
|----------|-------|--------|
| `IndexPageEnhancer` HTML-escapes all substituted string values, no marker. Templates are only `index.html` and `editor-content.html`, both under our control. | Human | decided |
| `TextUtilsTest` `'` assertion changes to `\u0027`. Eclipse `findReferences` shows the only production caller of `escapeForDoubleQuotedJavascript` besides `IndexPageEnhancer` is `JSTemplateGenerator`. Its `.ftl` templates put values in double-quoted JS strings, and `browsercheck_js.ftl` in a single-quoted string (where a raw `'` was a bug). `\u0026`, `\u003C` and `\n` decode to the same text in JS. Safe. | Human | decided |
| TiNG client has the same `generateURL` pattern (see section 6). | Implementer | confirmed, follow-up in servoy-eclipse |
| `solution` is derived from the request URL, not a server property (see section 6). | servoy-client owner | confirmed, follow-up in servoy-client |
