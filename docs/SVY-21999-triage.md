# Triage Report — SVY-21999

**Subject:** Code audit (sablo): array index, NPE and input validation issues

**Verdict:** PROCEED

## Reported problem
A GitHub code-audit run (master, commit d659daa) flagged six spots as robustness/input-validation issues. There is no reproduction, no stack trace and no customer impact. Four of the six are marked "unconfirmed" by the scanner. The ticket proposes no specific fix, only the list of locations.

## Root-cause assessment
Each finding was checked against the current source (line numbers match the ticket).

| # | Location | Verdict | Evidence |
|---|----------|---------|----------|
| 1 | `BaseWebObject.getRawPropertyValue` L718 (CWE-129) | Real, low severity | `((List)oldValue).get(arrayIndex)` has no upper-bound check, so an index >= size throws `IndexOutOfBoundsException`. A negative index is already excluded by `arrayIndex >= 0`. The method's own non-list branch is handled gracefully (logged, returns null), which is inconsistent. |
| 2 | `BaseWebObject` L711 (CWE-20) | Real, low severity | `Integer.parseInt` on the text between `[` and `]` throws `NumberFormatException` for a path like `a[x]`. The path comes from `propertyName`. Callers are mostly internal (`getProperty`, `setProperty`, `markPropertyAsChangedByRef`, L564/617/638/655/878/1263). Whether any client-controlled string reaches it is not proven. |
| 3 | `CustomJSONArrayType.fromJSON` L199 (CWE-129) | Real, and the only client-reachable one | `idx` comes from client JSON (`row.getInt(INDEX)`). The check is `size() > idx`, so a negative `idx` passes and `get(idx)` / `setInBaseList(idx, ...)` throw `IndexOutOfBoundsException`. An index >= size is handled by the `else` branch that logs the error. |
| 4 | `ConvertedList` L274 (CWE-476) | Real, unfinished code | `listIterator()` and `listIterator(int)` are `// TODO Auto-generated method stub` and `return null`. Any caller that does `list.listIterator()` gets an NPE. A `ConvertedListIterator` inner class already exists (L284) and is the obvious implementation. I did not check which callers use `listIterator` on a `ConvertedList`. |
| 5 | `FontPropertyType` L63 and `InsetsPropertyType` L60 (CWE-20) | Real, client-reachable | These are `fromJSON` implementations, so the input comes from the browser. `Integer.parseInt(fontSize)` and `parseInt(padding.substring(0, len-2))` throw `NumberFormatException` for non-numeric or too-short input (for example `"5"`, which gives a negative substring end, so `StringIndexOutOfBoundsException`). Note `FontPropertyType` L60: `optString("fontSize")` never returns null (it returns `""`), so the null check is dead and `parseInt("")` throws when `fontSize` is absent. That makes the Font failure reachable even with a well-formed client message that omits `fontSize`. |
| 6 | `JSONUtils.areJSONEqual` L811 (CWE-697) | Real bug | `obj1Converted == null ? obj1Converted == null : ...` is always `true` when the first value is null, even if the second is non-null. The intended expression is `obj2Converted == null`. |

## Ticket premise check
- The problem is in this project's code. All six locations exist and match the scanner's description, so none is a false positive. Severity is overstated: nothing here is exploitable beyond a thrown exception on the event-dispatch thread (no memory safety issue in Java), and the scanner's severity guess is not backed by a reproduction.
- Items 3 and 5 are the ones a (possibly malicious or buggy) browser can trigger. Items 1 and 2 are likely internal-only. Item 4 is a latent NPE. Item 6 is a plain logic bug that returns a wrong answer.
- The ticket proposes no solution, so there is nothing to challenge there. Fixing all six in one change is reasonable because each fix is a one-line guard.

## Approaches considered
1. **Fix all six with minimal local guards** (pros: small, behavior-preserving for valid input, each trivially unit-testable; cons: touches several files, three of them in property-type conversion where error handling policy should be consistent).
   - 1/3: add bounds checks (`idx >= 0 && idx < size`), reuse the existing "index out of bounds" log branch.
   - 2: catch `NumberFormatException`, log, and treat it like a non-array path.
   - 5: use `optInt`-style parsing with a helper that strips an optional `px` suffix and falls back to the previous/default value on bad input, with a log line.
   - 4: implement `listIterator()` as `new ConvertedListIterator(baseList.listIterator())` and the indexed variant likewise (or throw `UnsupportedOperationException` if the inner iterator does not support everything).
   - 6: change to `obj2Converted == null`.
2. **Fix only the client-reachable and wrong-result items (3, 5, 6)** and leave 1, 2, 4 (pros: smallest change; cons: leaves a null-returning `listIterator` and inconsistent index handling).
3. **No code change** (pros: nothing breaks; cons: not acceptable for item 6, which is a definite wrong result, and for 3/5, where client input can cause unhandled exceptions). Honest evaluation: only valid for items 1 and 2 if the path strings are provably internal, which I did not establish.

## Recommendation
Approach 1. Priority order: 6 (wrong result), 3 and 5 (client input), 4 (NPE), then 1 and 2. Add unit tests in the same packages: `JSONUtilsTest` (null vs non-null), `CustomJSONArrayTypeTest` (negative index), `FontPropertyTypeTest` / `InsetsPropertyTypeTest` (missing/garbage values), `ConvertedListTest` (iterator), and extend `BaseWebObjectTest` (the existing tests already cover the non-list path at L236-237). No client-side or protocol change is needed, so no matching TiNG change; for 5, decide the fallback behaviour (keep previous value vs default) since it is a visible behaviour choice.

## Git history findings
- `HEAD` is `350731b2` and the most recent commit, `88db3aaf SVY-22000 fix output encoding and escaping [ai]`, is a sibling audit ticket, so this follows the same pattern.
- I did not run `git blame` on the flagged lines. The `ConvertedList` stubs are generator-created TODOs and the `JSONUtils` ternary reads like a copy/paste slip, so none of them looks like an intentional decision that a fix would revert. No prior spec for this key exists in `docs/`.
- Reproduction and the caller check for `ConvertedList.listIterator` were not done; they belong in the implementation phase.
