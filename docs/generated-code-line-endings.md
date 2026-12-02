# Line endings of generated code

DDK generators write LF on every platform in headless builds. In the Eclipse IDE, the line endings of a generated file follow Eclipse's line delimiter settings. This page explains when that matters and how to get LF everywhere.

## Headless and Maven builds

The DDK languages (Check, CheckCfg, Export, Expression, Format and Scope) bind their generated-file line separator to LF. A headless or Maven build therefore writes LF on Windows, macOS and Linux alike.

For code generated from your own grammars by an MWE2 workflow, including the EMF model code of DDK's `EcoreGeneratorFragment2`, the line delimiter comes from the workflow's code configuration. Set it explicitly, as DDK's own workflows do:

```
configuration = {
  code = {
    encoding = "UTF-8"
    lineDelimiter = "\n"
  }
}
```

## The Eclipse IDE

When the Eclipse builder writes a generated file, it chooses the line delimiter in this order:

1. the line delimiter of the existing file, if the file already exists;
2. the project's *New text file line delimiter* setting;
3. the workspace's *New text file line delimiter* setting;
4. the default of the platform: CRLF on Windows, LF on macOS and Linux.

So in a Windows workspace with default settings, a newly generated file gets CRLF, and a file that was checked out with CRLF keeps it when it is regenerated. The same holds for `META-INF/MANIFEST.MF` when the Check builder adds the bundles a catalog requires: it keeps its line endings.

## Getting LF everywhere

Normalising line endings in Git is the only measure that covers every file; the other two help in the IDE and keep your working copy LF.

- **Normalise line endings in Git.** With

  ```
  * text=auto eol=lf
  ```

  in `.gitattributes`, Git checks files out with LF and converts CRLF to LF when you stage them. Regenerated files keep LF because their existing line delimiter is LF, and new files with CRLF are committed with LF.

- **Set the line delimiter of each project that contains generated code.** In *Project > Properties > Resource*, set *New text file line delimiter* to *Unix*. Eclipse stores this in `.settings/org.eclipse.core.runtime.prefs` as

  ```
  eclipse.preferences.version=1
  line.separator=\n
  ```

  Commit that file so that everyone who imports the project gets the setting.

- **Set the workspace default.** In *Window > Preferences > General > Workspace*, set *New text file line delimiter* to *Unix*. This only affects your own workspace.
