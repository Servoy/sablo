# Project Context — Sablo (sablo)

Sablo is the core library of the Servoy NG client: it sets up the websocket communication
between server and browser and is the base that `servoy_ngclient` (servoy-client repo) builds on
("a wicket alike websocket/webcomponent framework").

**Scope: only the `sablo/` project (the Java library).** The `sablo-examples/` project is out of
scope for now: ignore it.

**The client side (TypeScript) does NOT live in this repo.** The active Angular/TypeScript source of
the Sablo client is in the servoy-eclipse repo:
`..\servoy-eclipse\com.servoy.eclipse.ngclient.ui\node\src\sablo\`
(relative to this repo's root, i.e. `D:\git\servoy_2026.03\servoy-eclipse\...`).
The `.ts`/`.js` files under `sablo/META-INF/resources/sablo` and `sablo/client_tests` in this repo are
the legacy NG1 (AngularJS) client, not Servoy TiNG (which is Angular based). Do not change them for new
work, and do not assume they match the real client.
When a task touches the protocol or a property type, the client counterpart must be checked and
changed in servoy-eclipse (a separate repo and a separate change).

## Technology stack

| Aspect | Value |
|--------|-------|
| Java version | 21 (`Bundle-RequiredExecutionEnvironment: JavaSE-21`) |
| Build system | Maven with Eclipse Tycho 5.0.3 (`eclipse-plugin` packaging), Maven >= 3.9.3 |
| Version | 2026.3.4-SNAPSHOT (lts_2026 line) |
| Module system | OSGi (bundle `sablo`, singleton, `Automatic-Module-Name: sablo`) |
| Server APIs | `jakarta.servlet` 6.1+, `jakarta.websocket` 2.2+ |
| JSON | `org.json` (provided by jabsorb 1.3.3.s1 in the Maven build) |
| Logging | SLF4J (log4j2 binding in tests) |
| Java tests | JUnit 4.13.2, Mockito 3.12.4, JSONassert 1.5.3 (plain unit tests, no OSGi runtime) |
| Client side | Not in this repo: `servoy-eclipse/com.servoy.eclipse.ngclient.ui/node/src/sablo/`. This repo still has a legacy NG1 (AngularJS) TS/Karma setup, run by the Maven build (`frontend-maven-plugin`, node v24.11.1) |
| CI | `Jenkinsfile` in the repo root (`clean install` with Tycho, JDK 21) |

## Project structure

| Path | Purpose |
|------|---------|
| `sablo/` | The `sablo` OSGi bundle (Tycho `eclipse-plugin`) |
| `sablo/src/main/java/org/sablo/...` | Java sources |
| `sablo/src/test/java/org/sablo/...` | JUnit tests (and test `.spec` / `.manifest` resources) |
| `sablo/META-INF/MANIFEST.MF` | Bundle manifest, exported packages, `Web-Service` spec entries |
| `sablo/META-INF/resources/sablo/` | `.spec` files (listed as `Web-Service` in the manifest, part of the API) plus legacy NG1 (AngularJS) TypeScript |
| `sablo/client_tests/` | Legacy NG1 (AngularJS) Karma/JavaScript client tests |
| `sablo/pom.xml`, `sablo/build.properties` | Build configuration |
| `sablo-examples/` | Out of scope, ignore |

Generated or ignored folders inside `sablo/`: `bin/`, `target/`, `node/`, `node_modules/`, `test/`. Never edit them.

## Java packages (all exported, version 2026.3.4)

`org.sablo`, `org.sablo.eventthread`, `org.sablo.filter`, `org.sablo.security`,
`org.sablo.services.client`, `org.sablo.services.server`, `org.sablo.specification`,
`org.sablo.specification.property`, `org.sablo.specification.property.types`,
`org.sablo.util`, `org.sablo.websocket`, `org.sablo.websocket.impl`, `org.sablo.websocket.utils`.

Sablo is a **lower-level library for the Servoy runtime**. Other repositories (servoy-client
`servoy_ngclient`, servoy-eclipse) depend on these exported packages. Treat every exported
package, public class and `.spec` format as public API: do not change signatures or
serialization formats without checking downstream usage and saying so in the spec.

## Eclipse plugin development essentials

You are writing an **OSGi bundle**:

- Dependencies are declared in `META-INF/MANIFEST.MF` (`Import-Package`; this bundle uses
  `Import-Package` only, with version ranges). Use `eclipse-pde_getActiveTarget` to see what the
  target platform provides.
- New exported packages go in `Export-Package` with `version="2026.3.4"`. Keep internal packages
  unexported and never reference another plugin's internal packages.
- `pom.xml` dependencies exist for the Maven/Tycho build and tests (`pomDependencies=consider`).
  A new third-party jar must be added to `pom.xml` **and** the matching manifest `Import-Package`.
  The pom comments say to update `pom_only_dep.xml` too when dependencies change.
- `build.properties`: new source/resource folders must be in `source..` or `bin.includes`
  or they are not in the JAR.

## Code conventions

- Follow the patterns of neighboring files; consistency over personal preference.
- Tabs for indentation, Eclipse-formatter style braces on their own line (check the file you edit).
- Use try-with-resources for `Closeable` resources.
- Use `volatile` or proper synchronization for shared mutable state. Websocket and event-thread
  code is multi-threaded; check how `org.sablo.eventthread` and `org.sablo.websocket` handle locking.
- Log with SLF4J (`LoggerFactory.getLogger(...)`). No `System.out.println`.
- Prefer existing helpers in `org.sablo.util`.
- Keep comments that explain intent or expected behavior.
- Security-sensitive types (`org.sablo.security`, secure string/property types, `filter`) must keep
  their existing behavior unless the spec says otherwise.

## Testing

- How to run one test: `eclipse-ide_runJUnitTests` (via Code Mode) with the test class name,
  e.g. `org.sablo.WebComponentTest`. Use `eclipse-ide_findTestClasses` to discover tests.
  These are plain JUnit unit tests (no OSGi runtime, seconds). Fallback from a shell in `sablo/`:
  `mvn -o test -Dtest=WebComponentTest` (needs the Maven repos configured; may be slow the first time).
- Integration tests: none. The legacy JavaScript/Karma tests (`npm run test`) are started by the full
  Maven build; they are slow (minutes) and need node. Ignore them for Java-only changes.
- Test location: `sablo/src/test/java/<same package as the class under test>/<ClassName>Test.java`,
  JUnit 4 (`org.junit.Test`). Test spec fixtures (`*.spec`, `*.manifest`) go next to the tests
  in `src/test/java` and are copied to the test classpath by the pom.
- Surefire only runs classes whose name matches `**/*Test.java`, so a new test class MUST end in `Test`.
- Existing tests worth knowing: `WebComponentTest`, `WebComponentPropertiesTest`, `SpecTest`,
  `CustomArrayAndCustomObjectTypeTest`, `TypesTest`, `SecurityFilterTest`, `WebComponentSecurity*Test`.

## Build

- Full build (what CI runs), from `sablo/`: `mvn clean install` (Tycho; also runs npm install/build and
  Karma, so it needs network access and node download). Maven repositories come from the Servoy
  settings (`master_mvn_repo` in Jenkins).
- Faster: `mvn -o test` or `-Dmaven.test.skip=true` to skip tests incl. Karma.
- Eclipse incremental compile (`eclipse-ide_getCompilationErrors`) is the usual per-change check.

## AGENTS.md

Always read `AGENTS.md` at the repo root at the start of your work. It holds the tool usage policy
(Eclipse MCP through Code Mode), the commit message rules and the post-edit compile loop.

## Gotchas

- **MANIFEST.MF formatting:** strict 72-byte line limit, continuation lines start with one space.
  Edit it through the eclipse-coder tools.
- **Client counterpart is in another repo:** changing the websocket protocol, message format or a
  property type's JSON serialization usually needs a matching change in
  `servoy-eclipse/com.servoy.eclipse.ngclient.ui/node/src/sablo/`. Read that code (read-only) to check
  compatibility, and list the required client change in the spec instead of editing it here.
- **`.spec` files are an API:** `Web-Service: True` entries in the manifest point at `.spec` files.
  Spec parsing lives in `org.sablo.specification`; spec changes affect all components built on Sablo.
- **Generated folders:** `bin/`, `target/`, `node/`, `node_modules/` and the `test/` folder under `sablo/`
  are build output, not source.
- **Version strings:** `2026.3.4` appears in the manifest `Export-Package` entries and in the pom.
  Do not bump versions as part of a normal change.
- **Not a Servoy-specific layer:** do not add dependencies on Servoy runtime classes (`com.servoy.*`).
  Sablo must stay usable without them.
- **Commit messages:** subject line must contain the Jira key and end with ` [ai]`.
