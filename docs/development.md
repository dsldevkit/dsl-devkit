# Developing DSL DevKit

## Builds and quality checks

Run the Maven Wrapper from the repository root to use the Maven version
pinned for Tycho. The [parent POM](../ddk-parent/pom.xml) defines the reactor
and plugin configuration. [ddk-target](../ddk-target/) defines the Eclipse
target platform and [ddk-repository](../ddk-repository/) builds the p2 site.

See the [build commands](../AGENTS.md#build-commands) for the full build.
For a focused build, select a module by artifact ID. Include `-am` to build
its reactor dependencies when needed.

```bash
# Compile and verify a single bundle
./mvnw clean verify -f ./ddk-parent/pom.xml -pl :com.avaloq.tools.ddk.xtext

# Run one test bundle in a Linux environment with a virtual display
xvfb-run ./mvnw verify -f ./ddk-parent/pom.xml -pl :com.avaloq.tools.ddk.xtext.test

# Native Windows build
mvnw.cmd clean verify -f ./ddk-parent/pom.xml

# Run the quality checks without the test phase
./mvnw compile checkstyle:check pmd:check pmd:cpd-check spotbugs:check -f ./ddk-parent/pom.xml
```

[Checkstyle](../ddk-configuration/checkstyle/avaloq.xml) checks `src/`.
[PMD](../ddk-configuration/pmd/ruleset.xml) excludes `src-gen/` and
`src-model/`. For SpotBugs, see the
[exclusion filter](../ddk-configuration/findbugs/exclusion-filter.xml).
The [CI workflow](../.github/workflows/verify.yml) also checks for missing
analysis and test reports.

## Running tests

Prefer the [Docker build environment](../docker/README.md) for local tests.
It provides GTK and Xvfb without opening windows on the host.

Each test bundle starts its own Eclipse runtime. Fragment tests run with
their host. The parent POM selects the JUnit 6 provider and sets a 30-minute
timeout per module. Check `target/surefire-reports/` in the module to confirm
which tests ran. CI checks discovery with the
[Surefire report script](../.github/scripts/check-surefire-reports.sh).

A headless runtime has no `IWorkbench`. If a test or its injector requires
one, follow the [test bundle configuration](../AGENTS.md#tests). With
Maven's `-T` option, headless modules can run in parallel while workbench
modules run one at a time. If a UI test such as `CheckQuickfixTest` fails
intermittently on macOS, retry without `-T` before debugging.

For an Eclipse launch, use the bundle's launch configuration, such as
[CheckUiTests.launch](../com.avaloq.tools.ddk.check.ui.test/CheckUiTests.launch).
On macOS, SWT needs `-XstartOnFirstThread`. Maven adds it through the
`macosx` profile. For Eclipse launches, add it to the JDK's default VM
arguments under **Preferences → Java → Installed JREs → Edit**. Keep the
flag out of shared launch files because other platforms reject it.

## Versioning

Before changing or reviewing a published bundle, determine its version in
the latest release. A changed bundle that differs only in its qualifier
fails the CI baseline comparison against `p2/releases/latest`. CI does not
check whether the size of the bump matches the API change.

1. Check the latest release tag reachable from an up-to-date `master`
   with `git tag --list 'v*' --merged master --sort=-version:refname`.
   Inspect the highest release with
   `git show <tag>:<bundle>/META-INF/MANIFEST.MF`.
2. Check feature membership. Published bundles include `test.core`,
   `test.ui` and `xtext.test.core`. Changes confined to workflows,
   `ddk-parent` or unpublished test bundles require no bump.
3. Apply the strongest change since release to the **released** version.
   Reset lower components to zero as shown below.
4. Keep a current version that already meets or exceeds the target.
   Otherwise update both `META-INF/MANIFEST.MF` (`x.y.z.qualifier`) and
   `pom.xml` (`x.y.z-SNAPSHOT`). Recheck after rebasing across a release.

| Change since release | Level | Target from 17.4.9 |
| --- | --- | --- |
| Remove or incompatibly change public API or an extension point | Major | 18.0.0 |
| Add public API, an exported package or an extension point | Minor | 17.5.0 |
| Other changes including fixes, performance improvements and comments | Micro | 17.4.10 |

Public API includes public and protected members of exported, non-internal
packages. For example, if a fix already bumped 17.4.9 to 17.4.10, a second
fix keeps 17.4.10 and a new API requires 17.5.0.

If a published bundle changes and both features still use the released
version, bump both to the next patch in `feature.xml` and `pom.xml` under
`com.avaloq.tools.ddk.feature` and `com.avaloq.tools.ddk.runtime.feature`.
Update both entries in [category.xml](../ddk-repository/category.xml).

Verify the features and repository together.

```bash
./mvnw -f ./ddk-parent/pom.xml -pl :ddk-target,:com.avaloq.tools.ddk.runtime.feature,:com.avaloq.tools.ddk.feature,:ddk-repository -am -T 3C -DskipTests verify
```

## Releases

The [snapshot workflow](../.github/workflows/snapshot.yml) publishes pushes
to `master`. For a release, choose a `version_bump` of `patch`, `minor` or
`major`. If the features do not yet match the intended version, run
[prepare-release](../.github/workflows/prepare-release.yml) first. It opens
a PR updating the features, their POMs and the category entries. A maintainer
may need to approve CI for the bot's PR.

Once the feature versions match on `master`, run
[release](../.github/workflows/release.yml) with the same inputs to tag
and publish the release.
