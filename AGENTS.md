# DSL DevKit agent guide

DSL DevKit is an Xtext toolkit built with Java 21, Maven and Tycho.
After cloning or pulling changes to `.agents/skills/`, run
`./.agents/sync.sh` to refresh Claude Code's local skills.

## Editing bundles

- Declare OSGi dependencies in `META-INF/MANIFEST.MF`.
- Never edit generated files under `src-gen/` or `src-model/` by hand.
- Name new bundles `com.avaloq.tools.ddk.<component>`, because CI looks for
  tests and logs by that prefix. Register them in
  [the parent POM](ddk-parent/pom.xml) and include a manifest and
  `build.properties`.
- Published bundles are those listed in the two `feature.xml` files,
  including `test.core`, `test.ui` and `xtext.test.core`. CI fails with "Only
  qualifier changed" if one changes but keeps its released version. Before
  changing or reviewing one, check the
  [versioning rules](docs/development.md#versioning). Use the strongest
  change since the last release. A bump may already cover this PR.

## Build Commands

Run the Maven Wrapper from the repository root (`./mvnw` or `mvnw.cmd` on
Windows). Prefer the [Docker environment](docker/README.md) for tests.
Use native builds to investigate platform-specific problems.

```bash
# Linux or Docker, including UI tests
xvfb-run ./mvnw clean verify checkstyle:check spotbugs:check -f ./ddk-parent/pom.xml --batch-mode --fail-at-end

# PMD and duplicate code checks need a compiled classpath
./mvnw compile pmd:check pmd:cpd-check -f ./ddk-parent/pom.xml --batch-mode --fail-at-end

# Quick build without tests
./mvnw clean verify -f ./ddk-parent/pom.xml -DskipTests
```

See [development commands](docs/development.md#builds-and-quality-checks)
for individual modules and [the verification workflow](.github/workflows/verify.yml)
for the exact CI checks.

## Tests

- Tycho Surefire runs JUnit Jupiter separately for each test bundle.
  Use `eclipse-test-plugin` packaging and register the bundle in the parent POM.
- Name test classes `*Test`, `*Tests`, `Test*` or `*TestCase`. No suite
  registration is needed. Keep tests independent of execution order.
- Declare runtime dependencies in the test bundle's manifest. Tests run
  headless by default. For workbench tests, set `tycho.surefire.useUIHarness`
  to `true` and `test.reactorConcurrencyLevel` to `1` in the module POM.
- For failures, check `<module>/target/work/data/.metadata/.log` and the
  [test troubleshooting notes](docs/development.md#running-tests).

## GitHub contributions

Before creating or editing commits, pull requests, issues, reviews or
comments, read and follow the
[contribution conventions](docs/contribution-conventions.md).

Use Conventional Commits for commit messages and pull request titles.
End each AI-assisted contribution, including individual review comments, with
`Assisted-by: <agent>:<model-version>`, for example
`Assisted-by: Claude:claude-opus-5-5`.

PRs merge through the merge queue on `master`. For release preparation,
follow the [release instructions](docs/development.md#releases).
