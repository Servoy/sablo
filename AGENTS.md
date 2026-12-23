# Agent Guidelines for the Sablo Codebase

Welcome, AI Agent! This repository contains **Sablo**, the websocket/web-component framework that the Servoy NG client is built on. To keep changes safe and consistent with the Eclipse workspace, follow these workflows.

---

## 1. Repository Analysis

| Project | Type | Role |
|---------|------|------|
| `sablo` | Eclipse plugin / OSGi bundle (Tycho `eclipse-plugin`) | Core library of the Servoy NG client: websocket communication and the base of `servoy_ngclient` |
| `sablo-examples` | Maven webapp | Out of scope for now: ignore it |

- Java sources: `sablo/src/main/java`. Tests: `sablo/src/test/java` (JUnit 4, plain unit tests).
- The TypeScript client of Sablo is **not in this repo**: it lives in `servoy-eclipse/com.servoy.eclipse.ngclient.ui/node/src/sablo/`. The `.ts`/`.js` files under `sablo/META-INF/resources/sablo` and `sablo/client_tests` are the legacy NG1 (AngularJS) client, not Servoy TiNG (which is Angular based); do not edit them for new work.
- Exported packages (see `sablo/META-INF/MANIFEST.MF`) are public API used by `servoy_ngclient` in servoy-client and by servoy-eclipse. Do not break them silently.
- Ignore generated folders: `sablo/bin`, `sablo/target`, `sablo/node`, `sablo/node_modules`, `sablo/test`.

Full details: `.opencode/sdd/project-context.md`.

---

## 2. Prioritize Eclipse MCP Tools Over Standard Tools

This is an Eclipse workspace project. **Prefer the Eclipse MCP/PDE tools** over generic command-line or filesystem tools, so the Eclipse index, builder and classpath stay in sync.

### Everything runs through Code Mode — READ THIS FIRST

The Eclipse MCP servers (`eclipse-coder`, `eclipse-ide`, `eclipse-git`, `eclipse-pde`, `eclipse-runner`, `eclipse-context`) and the other MCP tools (`memory`, `time`) are exposed **only through Code Mode**. There is no direct top-level tool for any of them.

- Call them with JavaScript inside the **`execute`** tool, using the exact catalog path in bracket notation:
  - `await tools["eclipse-coder"].replaceString({ ... })`
  - `await tools["eclipse-ide"].getCompilationErrors({ ... })`
  - `await tools["eclipse-git"].gitStatus({ ... })`
- **NEVER** call them as plain tools (`eclipse-coder_replaceString`, `tools.eclipse_ide...`). Those names do not exist. If a call fails with "No tool named ...", fix the call by wrapping it in `execute` with the bracket form; do not fall back to the built-in `edit`/`write`.
- The catalog is partial. Find a missing tool with `search(...)` inside `execute` (synchronous, no `await`), then call it by the returned `path`. Do not guess tool names.
- In the rest of this document, `eclipse-coder_replaceString` means `tools["eclipse-coder"].replaceString(...)` called via `execute`.
- Called directly (not through Code Mode): the built-in `read`, `grep`, `glob`, `shell`, only for the narrow cases below.

### File operations — MANDATORY

Every file inside an Eclipse project must be edited through `eclipse-coder`, never the built-in `edit`/`write`. The built-in tools write behind Eclipse's back, so open editors, the JDT model and incremental compilation drift out of sync.

- **Reading:** `eclipse-ide.readProjectResource`, `getSource`, `getFilteredSource`, `getMethodSource`, `getClassOutline` instead of `read`.
- **Creating / replacing:** `eclipse-coder.createFile`, `replaceFileContent` instead of `write`.
- **Editing:** `eclipse-coder.applyPatch`, `insertIntoFile`, `replaceString`, `applyTextEdits`, `deleteLinesInFile` instead of `edit`.
- **Searching:** `eclipse-ide.fileSearch`, `fileSearchRegExp`, `findFiles`, `findReferences` instead of `grep`/`glob` (use those only for non-code files or when Eclipse search finds nothing).
- **Git:** `eclipse-git` (`gitStatus`, `gitDiff`, `gitAdd`, `gitCommit`, `gitLog`, `gitShow`, ...) instead of shell `git`.
- **Testing:** `eclipse-ide.runJUnitTests` (discover with `findTestClasses`) instead of shell test commands. Sablo tests are plain JUnit, so `eclipse-pde.runJUnitPluginTests` is not needed.

The built-in `edit`/`write` are acceptable only for files outside any Eclipse project: repo-root docs (`AGENTS.md`, `README.md`), `Jenkinsfile`, `opencode.json`, and files under `.opencode/`. When in doubt, use `eclipse-coder`.

> **Long-running operations:** builds, tests and refactors run asynchronously. Every Eclipse server exposes `listOperations`, `getOperationStatus` and `cancelOperation`. When a tool returns an `operationId`, poll `getOperationStatus` until it finishes.

### Refactoring

- `eclipse-coder.refactorRenameJavaType`: rename classes, interfaces, enums, records.
- `eclipse-coder.refactorRenamePackage`: rename packages.
- `eclipse-coder.refactorMoveJavaType`: move types between packages.
- `eclipse-coder.refactorRenameJavaElement`: rename methods, fields, local variables. If you must rename by hand, run `eclipse-ide.findReferences` first.

### Navigation and discovery

- `eclipse-ide.searchTypes` / `searchMethods`: find types and methods by name pattern.
- `eclipse-ide.getPackageSummary`: table of contents of a package.
- `eclipse-ide.getWorkspaceOverview`: first step in unfamiliar code.
- `eclipse-ide.getMethodCallHierarchy`, `getTypeHierarchy`, `findReferences`: exact, live answers for callers, subtypes and usages.

---

## 3. Commit Message Convention `[ai]`

- The commit subject line must end with ` [ai]` (space, then bracketed `ai`, case-insensitive). Example: `Fix AES-GCM IV reuse in SecureStringPropertyType by generating a fresh IV per call [ai]`.
- When the commit relates to a Jira case, the case key (`SVY-123`, `SVYX-456`, `SERVOY-293`) must be in the subject. Example: `SVY-123 fix NPE in websocket close handling [ai]`.
- Never amend a commit that is already pushed; create a new commit instead.

---

## 4. Post-Modification Compilation and Quick-Fix Loop

After every code change:

1. Call `eclipse-ide.getCompilationErrors(...)` immediately.
2. If there are errors, look at the returned quick fixes.
3. Apply safe quick fixes with `eclipse-ide.executeQuickFix` (`markerId`, `proposalIndex`).
4. Check again until the workspace is clean.

Only Java code is built and tested here; there is no npm step for normal changes.

---

## 5. Sablo-Specific Rules

- **Public API:** exported packages, `.spec` formats and the websocket JSON protocol are used by other repositories. Keep changes backward compatible, or call out the break explicitly.
- **Java and the TypeScript client stay in sync:** a protocol or property-type change usually needs a matching change in `servoy-eclipse/com.servoy.eclipse.ngclient.ui/node/src/sablo/`. Read it to verify compatibility and mention the required client change; do not edit the other repo unless asked.
- **No Servoy runtime dependencies:** do not reference `com.servoy.*` from Sablo.
- **MANIFEST.MF:** 72-byte line limit; add `Import-Package` entries with version ranges and keep `Export-Package` versions at the bundle version. New third-party jars go in both `pom.xml` and the manifest.
- **Tests:** JUnit 4, class name ends in `Test` (Surefire pattern), placed in the same package under `sablo/src/test/java`.
- **Security-related code** (`org.sablo.security`, secure property types, `org.sablo.filter`): do not weaken validation, and do not change cryptographic behavior without an explicit spec.
- **Spotbugs:** errors of the two highest severity levels are blocking. Fix them in code you add or modify.

---

## 6. Jira API

For anything Jira (read, create, update, comment, link, search, transition), load the **`servoy-jira`** skill first and follow it. Do not hand-roll the REST calls.

---

## 7. Spec-Driven Development

The `/sdd <ISSUE_KEY> [extra context]` command (`.opencode/commands/sdd.md`) runs the `sdd-java-eclipse` pipeline. It reads `.opencode/sdd/project-context.md` for project facts. Keep that file current when the structure, build or test setup changes.
