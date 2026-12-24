# Project Context — Sablo

**Sablo** is the core component/transport library under the Servoy NGClient: the websocket connection and the
protocol on top of it, the `.spec` model of web components/services/layouts, and the property type system with
server/browser conversion and granular change tracking. The real project is the `sablo/` subdirectory of this
repository (Eclipse plugin / OSGi bundle `sablo`). `sablo-examples/` is a sample webapp and is not part of the work:
ignore it.

## SDD variant

This repo uses the **sdd-java-plain** shared skill. The module is packaged as `eclipse-plugin` (Tycho, manifest-first)
but it is also a plain Maven build, and its Java tests run with the plain `maven-surefire-plugin` on the classpath,
**not** `tycho-surefire`: no OSGi runtime, no target platform, no workbench in a test. The production code is edited
with ordinary file edits or the Eclipse MCP tools (see `AGENTS.md` section 2); the `sablo` project is open in the
Eclipse workspace.

## Technology stack

| Aspect | Value |
|--------|-------|
| Java version | 21 (`JavaSE-21`) |
| Build system | Maven (`sablo/pom.xml`), Tycho 5.0.3 for packaging; one run also builds the TypeScript client and runs its karma tests |
| Packaging | `eclipse-plugin` (OSGi bundle), manifest-first |
| Testing | JUnit 6 (Jupiter) 6.1.3 + Mockito 5.25 (`mockito-junit-jupiter`), surefire 3.6.1 |
| Coverage | JaCoCo; the `check` goal fails the build below 80% line coverage |
| Client side | TypeScript/JS for the deprecated NG1 client (`sablo/META-INF/resources/sablo`), karma tests in `sablo/client_tests` |

## Module structure

```
sablo/                          # repo root
├── Jenkinsfile                 # mvn -B -f sablo/pom.xml clean install, JUnit + JaCoCo publishing
├── AGENTS.md                   # read this first: layout, tool policy, testing rules
├── sablo/                      # the real project (pom.xml, MANIFEST.MF, .classpath, pom_only_dep.xml)
│   ├── src/main/java/org/sablo/...   # websocket, eventthread, specification, services, filter, security, util
│   ├── src/test/java/org/sablo/...   # unit tests (JUnit 6 + Mockito) and their test resources
│   └── META-INF/resources/sablo/     # NG1 TypeScript client (edit .ts, never the generated .js)
└── sablo-examples/             # sample webapp, ignore
```

Main packages: `org.sablo.websocket` (transport/protocol), `org.sablo.eventthread` (event dispatcher),
`org.sablo.specification` and `.property` / `.property.types` (spec model and property types), `org.sablo.services`,
`org.sablo.filter`, `org.sablo.security`, `org.sablo.util`; `org.sablo` holds `BaseWebObject`, `WebComponent`,
`IndexPageEnhancer`, `WebEntry`.

## Development essentials

- Dependencies: `pom.xml`, `.classpath` and `pom_only_dep.xml` must all be changed together; the OSGi side is
  `MANIFEST.MF` `Import-Package` (jakarta.servlet, jakarta.websocket, org.json, slf4j, commons-io). A new package or
  built-in `.spec` also goes into the manifest.
- Keep the public API of the exported packages stable: servoy-client (NGClient) and servoy-eclipse depend on it.
- The TypeScript client here is for the deprecated NG1 client; the TiNG client code is in the sibling repo
  `servoy-eclipse` (`com.servoy.eclipse.ngclient.ui/node/src/sablo/`). A protocol or property-type change usually
  needs a matching change there: call that out.
- Never hand-edit a `.js` that has a `.ts` sibling.
- Security-sensitive: `SecurityFilter`, `ContentSecurityPolicyConfig`, websocket origin/session handling. Do not
  weaken them; flag any change there.

## Build & test commands

- Full build (what Jenkins runs): `mvn -B -f sablo/pom.xml clean install`. In order: Tycho setup, JaCoCo agent,
  frontend plugin (node install, `npm install`, `npm run build`, karma JS tests), compile, surefire, packaging,
  JaCoCo report and the 80% check. Minutes. A failing karma test fails the build before the Java tests run. Use Maven
  3.9.x (3.10 breaks Tycho) and a `~/.m2/toolchains.xml` with a `JavaSE-21` JDK entry.
- **How to run one test:** with the Eclipse MCP (the `sablo` project is open), through `execute`:
  `tools["eclipse-ide"].runJUnitTests({ projectName: "sablo", junitVersion: "6", className: "org.sablo.specification.PropertyDescriptionTest" })`
  (or `packageName` for a whole package). Plain unit test, seconds; the whole suite is ~625 tests in under 10 s.
  Without Eclipse: `mvn -B -f sablo/pom.xml test -Dtest=PropertyDescriptionTest`, which pays the Tycho and npm setup.
- **Test location:** `sablo/src/test/java/<package of the class under test>/<ClassName>Test.java`.
- There are no integration tests and no `.integration.tests` project: everything is a unit test with mocks.

## Code conventions

- Follow the style of neighbouring files (tabs, Allman braces, `@SuppressWarnings("nls")` where the class uses it).
- Client calls are handled on the `EventDispatcher` thread: no blocking work or extra locks in websocket endpoint
  code.
- Never remove comments that explain behavior or intent.
- SpotBugs errors of the two highest severity levels are blocking in new or modified code.

## Testing

- **Framework:** JUnit 6 (Jupiter) + Mockito (`@ExtendWith(MockitoExtension.class)`) only. No JUnit 4 (`org.junit.Test`,
  `@RunWith`, `@Rule`); migrate one when you touch it.
- **Location:** in the **same package as the class under test**, so package-private and protected members are
  reachable. A class can have several test classes by theme (e.g. `WebComponentTest`, `WebComponentPropertiesTest`,
  `WebComponentSecurityPropertiesTest` all test `WebComponent`); a test that drives one class through the public API
  of another stays in the package of the class it is about.
- **How the build finds a test:** surefire hands every class to JUnit (`<include>**/*.java</include>` in
  `sablo/pom.xml`), which runs the methods that carry `@Test` / `@ParameterizedTest`; the class name selects nothing.
  Do not add includes or excludes to the surefire configuration for a test. A base class or helper
  (`Log4JToConsoleTest`, `TestBaseWebsocketSession`) carries no test annotation.
- **Test resources** (`*.spec`, `*.manifest`) sit next to the tests in `src/test/java` and are loaded with
  `Class.getResourceAsStream("name")`, which is relative to the package of the test class. When a test moves to
  another package, move the resource with it or use an absolute path (`"/org/sablo/name"`); a resource shared by tests
  of two packages (`lib.manifest`, `lib1.spec`, `lib2.spec`) is why `WebComponentLibTest` stays in `org.sablo`.
- **Reflection only as the last resort:** test through the public API, or make the member package-private (visibility
  only, with a short comment) and call it from the test in the same package, only when the public API cannot reach it.
  Example: `BaseWebObject.getRawPropertiesWithoutDefaults` (the raw stored value, which `getProperty` unwraps), while
  `PropertyDescriptionDependencySortTest` reaches the private `dependencySort` through the builder and
  `getProperties()`. No test that only checks that a class implements an interface or a member exists.
- **Real unit tests with mocks:** mock the boundaries (`IWebsocketSession`, `IWebsocketEndpoint`, `IWindow`, servlet and
  `jakarta.websocket` types); do not start a server, a container or an OSGi runtime. Clean up static state
  (`CurrentWindow`, `WebsocketSessionManager`, `WebComponentSpecProvider`) in `@AfterEach` / `@AfterAll`. No
  `Thread.sleep` for synchronization: use latches or joins with a timeout.
- Behavior-preserving production changes for testability are allowed, and only these: a new package-private
  constructor or factory taking the collaborators, a new package-private (or `protected`) method wrapping a static
  call, a `private` member made package-private when the test cannot reach the code through the public method.
  Anything else: stop and ask. Keep the exported API stable and mention them in the summary.
- Coverage is a by-product: the 80% JaCoCo gate must still pass, but assert on behavior, not on lines.

## AGENTS.md

Read `AGENTS.md` at the project root at the start of your work: it has the Eclipse MCP tool policy (Code Mode),
the post-edit checklist, the Jenkins skill and the Jira skill.

## Gotchas

- **Manifest-first, not a pure Maven library:** a dependency or package change touches `pom.xml`, `.classpath`,
  `pom_only_dep.xml` and `MANIFEST.MF`; forgetting one breaks either Eclipse or Maven.
- **Karma runs in the same Maven build:** a Java-only change still waits for npm and the JS tests in a full build.
- **The surefire run is not OSGi:** code that needs the OSGi `Activator` or bundle resources cannot be exercised here;
  mock that dependency.
- **Moving a test breaks its resources:** see Testing; the failure is a `NullPointerException` on
  `getResourceAsStream(...)` at runtime, not a compile error.
