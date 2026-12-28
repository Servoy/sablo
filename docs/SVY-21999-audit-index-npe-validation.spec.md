# Spec: SVY-21999 — Code audit (sablo): array index, NPE and input validation issues

## 1. Goal
Fix the six robustness findings of the code audit with minimal local guards, so that malformed input (from the browser or from a path string) is logged and handled instead of throwing, and so that two plain logic defects (`areJSONEqual`, `ConvertedList.listIterator`) return correct results. Valid input must behave exactly as before.

## 2. Background
Triage report: `docs/SVY-21999-triage.md` (verdict PROCEED, Approach 1). All six locations were re-verified against the current source:

| # | Location | Current code | Problem |
|---|----------|--------------|---------|
| 6 | `org.sablo.websocket.utils.JSONUtils.areJSONEqual(Object,Object,String)` L811 | `obj1Converted == null ? obj1Converted == null : obj1Converted.equals(obj2Converted)` | Returns `true` when json1 is null, whatever json2 is. |
| 3 | `org.sablo.specification.property.CustomJSONArrayType.fromJSON` L196-214 | `if (wrappedBaseListReadOnly.size() > idx)` with `idx = row.getInt(INDEX)` from client JSON | Negative `idx` passes the check; `get(idx)` / `setInBaseList` throw `IndexOutOfBoundsException`. |
| 5a | `types.FontPropertyType.fromJSON` L59-64 | `optString("fontSize")` then `Integer.parseInt` | `optString` returns `""` (never null), so absent `fontSize` gives `parseInt("")` -> `NumberFormatException`; also thrown for garbage. |
| 5b | `types.InsetsPropertyType.fromJSON` L59-66 | `Integer.parseInt(s.substring(0, s.length() - 2))` for 4 sides | Strings shorter than 2 chars give `StringIndexOutOfBoundsException`; non-numeric gives `NumberFormatException`. |
| 4 | `ConvertedList.listIterator()` / `listIterator(int)` L271-282 | `// TODO Auto-generated method stub; return null;` | NPE for any caller. Inner class `ConvertedListIterator` (L284) exists and is unused. |
| 1, 2 | `BaseWebObject.getRawPropertyValue` L711, L718 and the same pattern in the nested-path loop L757, L766 | `Integer.parseInt(...)` of the text between `[` `]`; `((List)oldValue).get(arrayIndex)` | `a[x]` gives `NumberFormatException`; index >= size gives `IndexOutOfBoundsException`. Negative index is not possible from the `>= 0` check, but a parsed `-1` is treated as "no index". |

Only 3, 5a and 5b are reachable from browser input. 1/2 are most likely internal-only but are fixed for consistency.

## 3. Design

### 3.1 Principle
No new API, no signature change, no new exceptions. Every guard logs with the class's existing `log` (slf4j) and falls back as defined below. Valid input takes the same path as today.

### 3.2 `JSONUtils.areJSONEqual` (finding 6)
Replace the expression by `obj1Converted == null ? obj2Converted == null : obj1Converted.equals(obj2Converted)`.
Result: (null,null) -> true; (null,x) -> false; (x,null) -> false (already so); (x,x') by `equals`.

### 3.3 `CustomJSONArrayType.fromJSON` (finding 3)
Change the condition to `idx >= 0 && idx < wrappedBaseListReadOnly.size()`. Malformed (negative or too large) index: the existing `else` branch logs "Index out of bounds" (adjust the message to print the real `idx`, which currently prints the size twice by mistake: `idx (<size>)`), the row is skipped, the other rows are still processed, and the method still returns `previousChangeAwareList`. No exception and no `markAllChanged`. A non-int `INDEX` (`row.getInt` throws `JSONException`) is out of scope: it is existing behaviour of the JSON library handling for the whole update message.

### 3.4 `FontPropertyType.fromJSON` (finding 5a)
- Read the size with `((JSONObject)newValue).has("fontSize")`; only when present, take the string value, strip an optional `px` suffix, `trim()`, and `Integer.parseInt` inside `try/catch (NumberFormatException)`.
- Fallback: `size` keeps its initial value, which is already the previous font size or 12 when there is no previous font. On NumberFormatException, log a warning (`log.warn`, include the offending value) and keep that value. Missing `fontSize`: no log, keep it.
- A new static `Logger` is added to the class (it has none today).
- Non-positive parsed sizes are not specially handled (out of scope; `deriveFont` accepts them as before).
- The rest of the method (family, style, `deriveFont`) is unchanged.

### 3.5 `InsetsPropertyType.fromJSON` (finding 5b)
- Add a `private static int parsePadding(String value, int fallback)` helper: strip an optional `px` suffix (the old code stripped any last two characters; it only worked for `px`), `trim()`, `Integer.parseInt`; on `NumberFormatException` log a warning and return `fallback`.
- Fallback per side: the corresponding side of `previousValue` if non-null, else `0`. Absent key keeps the existing default `"0px"` (so absent still yields 0, as today, not the previous value; keep that behaviour). Only malformed values use the previous-value fallback.
- Behaviour for well-formed `"12px"` and for `"0px"` default is unchanged. A bare number like `"5"` was a crash before and now parses to 5.
- Add a static `Logger`.

### 3.6 `ConvertedList.listIterator` (finding 4)
- `listIterator()` returns `listIterator(0)`.
- `listIterator(int index)` returns `new ConvertedListIterator(baseList.listIterator(index))`, with the iterator's `i` counter initialised to `index - 1` so that `convertFromBase(i, ...)` / `convertToBase(i, ...)` receive the real element index. Do this with a new `protected` constructor overload `ConvertedListIterator(ListIterator<BaseT> it, int startIndex)`; the existing public constructor stays and delegates with `-1`.
- Index bounds errors come from the base list's `listIterator(int)` (`IndexOutOfBoundsException`, the standard `List` contract). That is intended.
- Caller check (to do in implementation, step 1): `findReferences` on `List.listIterator` is not meaningful; instead grep the workspace (sablo, servoy-client) for `.listIterator(` on `ConvertedList`/`ChangeAwareList` subtypes. `ChangeAwareList` extends `ConvertedList`; check that it does not override or rely on the `null` return. If a subclass needs change tracking via the iterator (`set`, `add`, `remove` marking changes), do **not** extend scope: in that case make `ChangeAwareList` keep the behaviour of the underlying methods and record it in section 7. Pre-existing bug in the iterator to note, not to fix unless a test shows it matters: `previous()` decrements `i` before converting, while `next()` increments before converting; the counter is only used as a conversion hint.

### 3.7 `BaseWebObject.getRawPropertyValue` (findings 1, 2)
Both the first-property block (L707-725) and the nested loop (L753-775) have the same pattern; fix both with one private helper to avoid duplication:
- `private int parseArrayIndex(String part, String propertyName)`: returns the index, or `-1` when the text is not a valid non-negative int. On `NumberFormatException` it logs `log.error("Invalid array index in property path: property=..., component=..., part=...")` and returns `-1`. Pre-existing semantic: `-1` already means "no array access", so the element access is skipped and the property name before `[` is used.
  - Decision: for malformed index the whole method returns `null` (a path that cannot be resolved) rather than silently returning the whole list. Implement this by returning a sentinel (`Integer.MIN_VALUE`) from the helper, checked by the callers, or by making the helper return `OptionalInt`. Pick the simplest variant when coding; the observable behaviour is "log + return null".
- Bounds: replace `if (oldValue instanceof List) oldValue = ((List)oldValue).get(arrayIndex)` by: if it is a `List` and `arrayIndex < list.size()` get the element; if it is a `List` and index >= size, log (`log.error`, same style as the existing "not an array" message, no exception stack needed) and `return null`; the non-List non-null branch stays as is.
- The helper is `private`, no API change.

### 3.8 Git history
From the triage: HEAD `350731b2`; latest commit `88db3aaf SVY-22000 fix output encoding and escaping [ai]` is a sibling audit ticket. The `ConvertedList` stubs are generator TODOs and the `JSONUtils` ternary is a copy/paste slip, so none of the fixes reverts an intentional decision. No `git blame` was needed beyond that; do a lightweight `git blame -L` on the changed lines before editing.

### 3.9 Protocol / TiNG
No wire-format change: all fixes are server-side input validation and a comparison bug. The JSON accepted and produced for valid input is unchanged, so **no matching change is needed in the TiNG client** (`servoy-eclipse/.../ngclient.ui/node/src/sablo`) or in the NG1 TypeScript. Exported API (packages `org.sablo`, `org.sablo.specification.property`, `.types`, `org.sablo.websocket.utils`) stays stable: only private helpers, one protected constructor overload and a filled-in public method body are added. No `MANIFEST.MF`, `pom.xml` or `.classpath` change. No security-sensitive class is touched.

## 4. Implementation plan
Order follows the triage priority. After each step call `getCompilationErrors`, and edit through the `eclipse-coder` tools.

1. `JSONUtils.areJSONEqual`: fix the ternary. Test: `org.sablo.websocket.utils.JSONUtilsTest` (create or extend): `(null,null)` true, `(null, "x")` false, `("x", null)` false, `(null, JSONObject)` false, equal `JSONObject`s with different key order true, differing nested values false, `keysToIgnoreRegex` still ignores keys.
2. `CustomJSONArrayType.fromJSON`: bounds check and message. Test: `org.sablo.specification.property.CustomJSONArrayTypeTest` (JUnit 6 + Mockito for `IBrowserConverterContext`/web object as needed): update message with `idx = -1` and `idx = size` does not throw, leaves the list unchanged and returns the same list; a mixed message (one bad index, one valid) still applies the valid row; valid index unchanged. Use an existing test in that package as the template for building a change-aware list with `pushToServer` allow.
3. `FontPropertyType.fromJSON`: guarded parse. Test `org.sablo.specification.property.types.FontPropertyTypeTest`: `{fontSize:"14px"}` -> 14; `"14"` -> 14; missing `fontSize` with null previous -> 12; missing with previous size 20 -> 20; `"abc"`, `""` -> previous size (or 12); bold/italic flags still applied together with a bad size.
4. `InsetsPropertyType.fromJSON`: helper. Test `InsetsPropertyTypeTest` (same package): all four `"Npx"` values map to the right sides; missing keys -> 0; `"5"` -> 5; `""`, `"x"`, `"px"` -> previous side value, or 0 with null previous; other sides still parsed when one is bad; non-`JSONObject` input -> `Insets(0,0,0,0)` as today.
5. `ConvertedList.listIterator`: implement both methods and the `startIndex` constructor. Test `org.sablo.specification.property.ConvertedListTest`: forward iteration returns converted elements; `listIterator(1)` starts at the second element and `nextIndex()==1`; `hasPrevious/previous`; `set` writes the converted value to the base list; `remove` removes from the base; `listIterator(size+1)` throws `IndexOutOfBoundsException`; result of both methods is never null. Use a small anonymous `ConvertedList` subclass with trivial String<->Integer conversions.
6. `BaseWebObject.getRawPropertyValue`: helper and both bounds checks (first-property and nested loop). Test: extend `org.sablo.BaseWebObjectTest` (it already covers the non-list branch around L236-237): `a[x]` -> null, no exception; `a[5]` on a 2-element list -> null; `a[1]` valid; nested `obj.arr[9]` -> null; nested `obj.arr[x]` -> null; `a[-1]` -> null (no exception). Keep these through the public `getRawPropertyValue`.
7. Run all tests in the touched packages and then the whole suite (`runJUnitTests`, `junitVersion: "6"`); confirm the JaCoCo 80% gate is not at risk (only additive tests). Run the Eclipse compile/quick-fix loop. Migrate any touched JUnit 4 test to JUnit 6.
8. Mention in the summary: the new `protected` constructor overload and `private` helpers; no package-private visibility changes are expected.

## 5. Acceptance criteria
- [ ] `JSONUtils.areJSONEqual(null, x, ...)` returns false for non-null `x` and true only for two nulls.
- [ ] A browser update with a negative or too-large array index logs an error, is skipped and does not throw; other rows in the same update are applied.
- [ ] `FontPropertyType.fromJSON` never throws for missing, empty or non-numeric `fontSize`; it keeps the previous size (or 12).
- [ ] `InsetsPropertyType.fromJSON` never throws for short, empty or non-numeric paddings; a bad side keeps the previous value (or 0); `"5"` and `"5px"` both give 5.
- [ ] `ConvertedList.listIterator()` and `listIterator(int)` return a working, converting iterator and never null.
- [ ] `getRawPropertyValue` returns null (and logs) for a non-numeric or out-of-range array index, in both the first segment and nested segments; valid paths are unchanged.
- [ ] New tests exist in the same package as each class under test, in JUnit 6 (Mockito where needed), and pass; the full suite passes; the 80% coverage gate still passes.
- [ ] No exported API signature changed; no TiNG, NG1 TypeScript, `MANIFEST.MF`, `pom.xml` or `.classpath` change.

## 6. Out of scope
- Any change in the TiNG or NG1 clients and in the JSON protocol.
- Handling a non-integer `INDEX` value (`JSONException`) in `CustomJSONArrayType`.
- Range validation of font sizes or insets (negative or huge values).
- Fixing the `previous()` counter semantics in `ConvertedListIterator`, or change tracking through `ChangeAwareList` iterators, unless the caller check shows it is required.
- Broader hardening of other `Integer.parseInt` uses not named in the ticket.

## 7. Open questions
| Question | Owner | Status |
|----------|-------|--------|
| Fallback for malformed Font/Insets input: keep previous/default value and log (assumed, as approved in triage) rather than throw | Triage / approved approach | Resolved: keep previous, else default |
| Does any caller (servoy-client, `ChangeAwareList`) call `listIterator` on a `ConvertedList` and need change tracking? | Implementer | Open: check in step 5 |
| Does any client-controlled string reach `getRawPropertyValue` paths? | Implementer | Open: not required for the fix, guards are added either way |
| Log level for malformed Font/Insets values (`warn` assumed) | Reviewer | Open |
