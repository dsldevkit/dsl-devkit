# Contribution conventions

## Commit messages and pull request titles

Follow [Conventional Commits](https://www.conventionalcommits.org/en/v1.0.0/).
Write `type(scope): description` or `type: description`. Use a lowercase type
and scope. Start the description with an imperative verb, describe the effect
of the change and omit the final period.

Choose the type that best describes the change.

| Type | Use for |
| --- | --- |
| `feat` | New functionality |
| `fix` | Correcting behaviour |
| `perf` | Performance improvements |
| `refactor` | Restructuring code while preserving behaviour |
| `test` | Tests and test infrastructure |
| `docs` | Documentation and agent instructions |
| `build` | Maven, Tycho, the target platform and releases |
| `ci` | GitHub Actions and CI configuration |
| `style` | Formatting-only changes |
| `chore` | Other repository maintenance, with `chore(deps)` for routine dependency updates |
| `revert` | Reverting a previous change |

Use a scope when it helps readers identify the affected component. Look at
recent changes to the same files for established names. Examples include
`builder`, `xtext`, `check`, `format`, `export`, `typesystem`, `generator`,
`workflow`, `ui`, `pmd`, `checkstyle`, `spotbugs`, `tycho`, `release` and
`agents`. Omit the scope for repository-wide or cross-cutting changes.

### Examples

- `fix(builder): record the deletion of a resource that fails to load once`
- `perf(check): ask the global type scope once per name and resource`
- `refactor(builder): remove the unused workspace builder override`
- `docs(agents): document GitHub attribution`
- `build: upgrade to Xtext 2.45`
- `ci: cache the Maven distribution`

## Pull request descriptions

Explain what changes, why it matters and how you verified it. Describe the
observable behaviour and any design decisions a reviewer needs to understand.
If there is an associated issue, link it with `Fixes #<number>`.
[CONTRIBUTING.md](../CONTRIBUTING.md) says when an issue is required.
Mention dependencies on other pull requests and relevant version changes.
Report only checks you ran and flag any gaps in verification. The examples
below leave out the [attribution footer](#ai-attribution).

### Small change

A few sentences usually suffice. For example, a description for
`docs: explain the line endings of generated code` could read as follows.

> The new guide explains how the generator chooses line endings in Eclipse
> and in headless builds. It shows where to set the delimiter so a Windows
> checkout produces the same files as CI.
>
> Checked that the README link opens the guide.

### Change with a regression test

For a more involved fix, use headings to help reviewers follow the
failure, its cause and the evidence for the fix. This example describes
`fix(check): record names looked up through the type scope cache`.

> ## Problem
>
> When the first lookup happens outside linking, later lookups can miss
> entries in the resource's imported names.
>
> ## Cause
>
> The cached scope retains the first lookup's wrapper configuration.
>
> ## Solution
>
> Cache the underlying scope and apply the imported-names wrapper for
> each lookup.
>
> ## Tests
>
> Three tests cover the lookup order. Two fail without the fix.

## AI attribution

End every AI-assisted contribution with a plain-text footer in the form
`Assisted-by: <agent>:<model-version>`. This format follows the
[Linux kernel 7.2 attribution convention](https://docs.kernel.org/7.2/process/coding-assistants.html#attribution).

In this repository, include the footer in commit messages, issue and pull
request descriptions, review summaries, individual inline comments, discussion
posts and replies. Give each comment its own footer even when submitting
several comments in one review.

The following examples show the agent names for Codex, Claude Code and
GitHub Copilot, respectively.

```text
Assisted-by: Codex:gpt-6.3-astra
Assisted-by: Claude:claude-opus-5-5
Assisted-by: Copilot:claude-opus-5-5
```

Use the actual agent and model identifier. If the model is unknown, omit
the second colon and the model identifier, e.g. `Assisted-by: Copilot`.

Leave one blank line before the footer. Use no Markdown styling, code fences,
separator or trailing punctuation in the posted text. When editing an existing
contribution, preserve its attribution and avoid duplicate footers.
