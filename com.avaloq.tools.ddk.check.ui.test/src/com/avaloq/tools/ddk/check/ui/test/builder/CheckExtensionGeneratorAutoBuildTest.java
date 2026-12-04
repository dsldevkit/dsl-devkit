/*******************************************************************************
 * Copyright (c) 2026 Avaloq Group AG and others.
 * All rights reserved. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v1.0
 * which accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v10.html
 *
 * Contributors:
 *     Avaloq Group AG - initial API and implementation
 *******************************************************************************/
package com.avaloq.tools.ddk.check.ui.test.builder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.jar.Manifest;
import java.util.stream.Collectors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IFolder;
import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.core.runtime.jobs.IJobChangeEvent;
import org.eclipse.core.runtime.jobs.IJobChangeListener;
import org.eclipse.core.runtime.jobs.Job;
import org.eclipse.core.runtime.jobs.JobChangeAdapter;
import org.eclipse.jface.text.BadLocationException;
import org.eclipse.jface.text.IDocument;
import org.eclipse.pde.core.plugin.IPluginExtension;
import org.eclipse.pde.core.plugin.IPluginModelBase;
import org.eclipse.pde.internal.ui.editor.PDEFormEditor;
import org.eclipse.swt.widgets.Display;
import org.eclipse.ui.IEditorPart;
import org.eclipse.ui.PartInitException;
import org.eclipse.ui.PlatformUI;
import org.eclipse.ui.ide.IDE;
import org.eclipse.ui.texteditor.ITextEditor;
import org.eclipse.xtext.testing.InjectWith;
import org.eclipse.xtext.testing.extensions.InjectionExtension;
import org.eclipse.xtext.ui.testing.util.IResourcesSetupUtil;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import com.avaloq.tools.ddk.check.CheckUiInjectorProvider;
import com.avaloq.tools.ddk.check.ui.test.AbstractCheckTestCase;
import com.avaloq.tools.ddk.xtext.test.PluginTestProjectManager;


/**
 * Tests that the Check builder participant edits the {@code plugin.xml} of the built project inside the auto-build, and that this does not make the
 * auto-build run again and again.
 */
@SuppressWarnings({"PMD.SignatureDeclareThrowsException", "nls", "restriction"})
@InjectWith(CheckUiInjectorProvider.class)
@ExtendWith(InjectionExtension.class)
public class CheckExtensionGeneratorAutoBuildTest extends AbstractCheckTestCase {

  private static final long TIMEOUT_MILLIS = 60_000;
  private static final long QUIET_MILLIS = 1_000;
  private static final long POLL_MILLIS = 50;
  /** Runs of the auto-build job allowed for one change, however many catalogs it has: the run that edits {@code plugin.xml}, and one to spare. */
  private static final int MAX_AUTO_BUILDS = 2;

  private static final String ADDED_CATALOG = "AddOne";
  private static final String CHANGED_CATALOG = "ChangeExisting";
  private static final String PLUGIN_XML = "plugin.xml";
  private static final String LANGUAGE_ATTRIBUTE = "language=";
  private static final String PLUGIN_END_TAG = "</plugin>";
  private static final String LOSES_LANGUAGE = "the validator extension loses its language:\n";
  private static final String TEXT_EDITOR = "org.eclipse.ui.DefaultTextEditor";
  private static final String MANIFEST_EDITOR = "org.eclipse.pde.ui.manifestEditor";
  private static final String LF = "\n";
  private static final String BYTE_ORDER_MARK = "\uFEFF";
  private static final String CRLF = "\r\n";
  private static final String REQUIRE_BUNDLE = "Require-Bundle";
  /** A bundle the Check grammar requires, through its Ecore import. */
  private static final String ECORE_BUNDLE = "org.eclipse.emf.ecore";
  private static final String UNSAVED = "<!-- not saved -->";
  private static final String HAND_WRITTEN = """
         <!-- written by hand -->
         <extension    point="org.eclipse.core.runtime.adapters"
               id="byHand">
         </extension>
      """;
  private static final String CHECK = """

        live error %s "%s"
        message "%s." {
          for Check elem {
            issue on elem
          }
        }
      """;
  private static final String FOR_GRAMMAR = "\nfor grammar com.avaloq.tools.ddk.check.Check";
  private static final String PACKAGE = "autobuild";
  private static final String MOVED_PACKAGE = "autobuildmoved";
  private static final String CATALOG = """
      package autobuild

      import com.avaloq.tools.ddk.check.check.Check

      catalog %s%s {
      %s}
      """;

  private final AtomicInteger autoBuilds = new AtomicInteger();
  private final IJobChangeListener autoBuildCounter = new JobChangeAdapter() {
    @Override
    public void aboutToRun(final IJobChangeEvent event) {
      if (event.getJob().belongsTo(ResourcesPlugin.FAMILY_AUTO_BUILD)) {
        autoBuilds.incrementAndGet();
      }
    }
  };

  @AfterEach
  public void stopCounting() {
    Job.getJobManager().removeJobChangeListener(autoBuildCounter);
  }

  /**
   * A catalog added to a project that already has a {@code plugin.xml} gets its extensions.
   */
  @Test
  public void testAddCatalog() throws Exception {
    prepareProject("AddExisting");

    writeCatalogs(List.of(ADDED_CATALOG), true);

    assertAutoBuildSettles();
    assertHasExtensions(ADDED_CATALOG);
  }

  /**
   * A catalog that no longer names a grammar gets its existing validator extension updated.
   */
  @Test
  public void testChangeCatalog() throws Exception {
    prepareProject(CHANGED_CATALOG);
    final String before = getContents(pluginXml());

    writeCatalogs(List.of(CHANGED_CATALOG), false);

    assertAutoBuildSettles();
    String after = getContents(pluginXml());
    assertHasExtensions(CHANGED_CATALOG);
    assertEquals(count(before, LANGUAGE_ATTRIBUTE) - 1, count(after, LANGUAGE_ATTRIBUTE), LOSES_LANGUAGE + after);
  }

  /**
   * A catalog's extension is updated also when the extensions are not in their sorted order, so that the update and the sorting touch the same extension.
   */
  @Test
  public void testChangeCatalogWithUnsortedExtensions() throws Exception {
    String catalog = "UnsortedExisting";
    prepareProject(catalog);
    String sorted = getContents(pluginXml());
    Matcher validator = Pattern.compile("[ \\t]*<extension\\s+id=\"autobuild\\.unsortedexisting\\.validator\".*?</extension>\\R", Pattern.DOTALL).matcher(sorted);
    assertTrue(validator.find(), "precondition: plugin.xml has the validator extension of the catalog:\n" + sorted);
    String unsorted = sorted.replace(validator.group(), "").replace(PLUGIN_END_TAG, validator.group() + PLUGIN_END_TAG);
    assertNotEquals(sorted, unsorted, "precondition: the validator extension moved to the end");
    setContents(pluginXml(), unsorted);
    assertTrue(waitForAutoBuild(), "precondition: auto-build settles after the extension was moved");
    autoBuilds.set(0);

    writeCatalogs(List.of(catalog), false);

    assertAutoBuildSettles();
    String after = getContents(pluginXml());
    assertHasExtensions(catalog);
    assertEquals(count(unsorted, LANGUAGE_ATTRIBUTE) - 1, count(after, LANGUAGE_ATTRIBUTE), LOSES_LANGUAGE + after);
  }

  /**
   * Catalogs added together all get their extensions.
   */
  @Test
  public void testAddCatalogsTogether() throws Exception {
    prepareProject("TogetherExisting");
    List<String> catalogs = List.of("TogetherOne", "TogetherTwo", "TogetherThree");

    writeCatalogs(catalogs, true);

    assertAutoBuildSettles();
    for (String catalog : catalogs) {
      assertHasExtensions(catalog);
    }
  }

  /**
   * Comments and extensions written by hand keep their text when a catalog is added.
   */
  @Test
  public void testKeepHandWrittenContent() throws Exception {
    prepareProject("KeepExisting");
    String original = getContents(pluginXml());
    assertTrue(original.contains(PLUGIN_END_TAG), "precondition: plugin.xml has a plugin element:\n" + original);
    setContents(pluginXml(), original.replace(PLUGIN_END_TAG, HAND_WRITTEN + PLUGIN_END_TAG));
    assertTrue(waitForAutoBuild(), "precondition: auto-build settles after the edit by hand");
    autoBuilds.set(0);

    String added = "KeepOne";
    writeCatalogs(List.of(added), true);

    assertAutoBuildSettles();
    assertHasExtensions(added);
    String after = getContents(pluginXml());
    assertTrue(after.contains(HAND_WRITTEN), "plugin.xml keeps the comment and the extension written by hand as they are:\n" + after);
  }

  /**
   * A catalog whose extensions do not change leaves {@code plugin.xml} alone.
   */
  @Test
  public void testUnchangedExtensions() throws Exception {
    String catalog = "UnchangedExisting";
    prepareProject(catalog);
    final long stamp = pluginXml().getModificationStamp();
    IFile page = project().getFile("docs/content/" + catalog + ".html");
    long pageStamp = page.getModificationStamp();

    setContents(project().getFile(catalogPath(catalog)), catalogSource(catalog, true).replace(".\" {", " again.\" {"));

    assertAutoBuildSettles();
    assertNotEquals(pageStamp, page.getModificationStamp(), "precondition: the builder participant processed the catalog");
    assertEquals(stamp, pluginXml().getModificationStamp(), "plugin.xml is not written");
  }

  /**
   * A {@code plugin.xml} with Windows line endings keeps them.
   */
  @Test
  public void testWindowsLineEndings() throws Exception {
    prepareProject("WindowsExisting");
    setContents(pluginXml(), getContents(pluginXml()).replace(CRLF, LF).replace(LF, CRLF));
    assertTrue(waitForAutoBuild(), "precondition: auto-build settles after the line endings changed");
    autoBuilds.set(0);

    try {
      String added = "WindowsOne";
      writeCatalogs(List.of(added), true);

      assertAutoBuildSettles();
      assertHasExtensions(added);
      String after = getContents(pluginXml());
      assertFalse(after.replace(CRLF, "").contains(LF), "plugin.xml has Windows line endings only:\n" + after);
    } finally {
      setContents(pluginXml(), getContents(pluginXml()).replace(CRLF, LF)); // the tests share the project
      waitForAutoBuild();
    }
  }

  /**
   * A {@code MANIFEST.MF} with Windows line endings keeps them when the build adds the bundles a catalog requires.
   */
  @Test
  public void testManifestWindowsLineEndings() throws Exception {
    prepareProject("WindowsManifestExisting");
    String original = getContents(manifest());
    assertTrue(requiredBundles(original).contains(ECORE_BUNDLE), "precondition: the project requires the bundle:\n" + original);
    setContents(manifest(), withoutRequiredBundle(original, ECORE_BUNDLE));
    assertTrue(waitForAutoBuild(), "precondition: auto-build settles after the manifest changed");
    autoBuilds.set(0);

    try {
      writeCatalogs(List.of("WindowsManifestOne"), true);

      assertAutoBuildSettles();
      String after = getContents(manifest());
      assertTrue(requiredBundles(after).contains(ECORE_BUNDLE), "the build adds the bundle back to the manifest:\n" + after);
      assertFalse(after.replace(CRLF, "").contains(LF), "MANIFEST.MF has Windows line endings only:\n" + after);
    } finally {
      setContents(manifest(), original); // the tests share the project
      waitForAutoBuild();
    }
  }

  /**
   * A {@code plugin.xml} that starts with a byte order mark keeps it.
   */
  @Test
  public void testByteOrderMark() throws Exception {
    prepareProject("MarkExisting");
    String before = getContents(pluginXml());
    setContents(pluginXml(), BYTE_ORDER_MARK + before);
    assertTrue(waitForAutoBuild(), "precondition: auto-build settles after the byte order mark was added");
    autoBuilds.set(0);
    try {
      String added = "MarkOne";
      writeCatalogs(List.of(added), true);

      assertAutoBuildSettles();
      assertHasExtensions(added);
      String after = getContents(pluginXml());
      assertTrue(after.startsWith(BYTE_ORDER_MARK + before.substring(0, before.indexOf("<plugin>"))), "plugin.xml keeps its byte order mark and its prolog:\n" + after);
      assertEquals(1, count(after, BYTE_ORDER_MARK), "plugin.xml has one byte order mark:\n" + after);
    } finally {
      setContents(pluginXml(), getContents(pluginXml()).replace(BYTE_ORDER_MARK, "")); // the tests share the project
      waitForAutoBuild();
    }
  }

  /**
   * A plug-in manifest editor without unsaved changes stays that way when the build writes the extensions to the file.
   */
  @Test
  public void testManifestEditorWithoutChanges() throws Exception {
    prepareProject("ManifestEditorExisting");
    IEditorPart editor = openEditor(MANIFEST_EDITOR);
    try {
      assertFalse(onUiThread(editor::isDirty), "precondition: the editor has no unsaved changes");
      String added = "ManifestEditorOne";
      writeCatalogs(List.of(added), true);

      assertAutoBuildSettles();
      assertHasExtensions(added);
      assertFalse(onUiThread(editor::isDirty), "the manifest editor still has no unsaved changes");
    } finally {
      close(editor);
    }
  }

  /**
   * A plug-in manifest editor with unsaved changes gets the extensions in its model, so that saving it writes them together with the user's changes. Saving
   * the manifest editor overwrites the file without asking, so extensions written to the file would be lost.
   */
  @Test
  public void testManifestEditorWithUnsavedChanges() throws Exception {
    prepareProject("DirtyManifestExisting");
    IEditorPart editor = openEditor(MANIFEST_EDITOR);
    try {
      String unsaved = "unsavedByHand";
      onUiThread(() -> {
        IPluginModelBase model = (IPluginModelBase) ((PDEFormEditor) editor).getAggregateModel();
        try {
          IPluginExtension extension = model.getPluginFactory().createExtension();
          extension.setPoint("org.eclipse.core.runtime.adapters");
          extension.setId(unsaved);
          model.getPluginBase().add(extension);
        } catch (CoreException e) {
          throw new IllegalStateException(e);
        }
        return null;
      });
      assertTrue(onUiThread(editor::isDirty), "precondition: the manifest editor has unsaved changes");

      String added = "DirtyManifestOne";
      writeCatalogs(List.of(added), true);

      assertAutoBuildSettles();
      assertTrue(onUiThread(editor::isDirty), "the manifest editor keeps its unsaved changes");
      assertFalse(getContents(pluginXml()).contains(unsaved), "the build does not save the manifest editor");

      onUiThread(() -> {
        editor.doSave(new NullProgressMonitor());
        return null;
      });
      assertTrue(waitForAutoBuild(), "auto-build settles after the manifest editor was saved");
      String afterSave = getContents(pluginXml());
      assertTrue(afterSave.contains(unsaved), "saving the manifest editor writes the user's changes:\n" + afterSave);
      assertTrue(afterSave.contains(catalogReference(added)), "saving the manifest editor writes the extensions of the added catalog:\n" + afterSave);
    } finally {
      close(editor);
    }
  }

  /**
   * A text editor without unsaved changes shows the extensions that the build wrote.
   */
  @Test
  public void testEditorWithoutChanges() throws Exception {
    prepareProject("CleanEditorExisting");
    ITextEditor editor = openTextEditor();
    try {
      String added = "CleanEditorOne";
      writeCatalogs(List.of(added), true);

      assertAutoBuildSettles();
      assertHasExtensions(added);
      assertTrue(waitFor(() -> getText(editor).contains(catalogReference(added))), "the editor shows the new extensions:\n" + getText(editor));
      assertFalse(onUiThread(editor::isDirty), "the editor has no unsaved changes");
    } finally {
      close(editor);
    }
  }

  /**
   * Unsaved changes in a text editor stay in the editor: the build writes its extensions to the file and does not save the editor.
   */
  @Test
  public void testEditorWithUnsavedChanges() throws Exception {
    prepareProject("DirtyEditorExisting");
    ITextEditor editor = openTextEditor();
    try {
      onUiThread(() -> {
        IDocument document = getDocument(editor);
        try {
          document.replace(document.getLength(), 0, UNSAVED);
        } catch (BadLocationException e) {
          throw new IllegalStateException(e);
        }
        return null;
      });
      assertTrue(onUiThread(editor::isDirty), "precondition: the editor has unsaved changes");

      String added = "DirtyEditorOne";
      writeCatalogs(List.of(added), true);

      assertAutoBuildSettles();
      assertHasExtensions(added);
      assertFalse(getContents(pluginXml()).contains(UNSAVED), "the build does not save the editor");
      assertTrue(onUiThread(editor::isDirty), "the editor keeps its unsaved changes");
      assertTrue(getText(editor).contains(UNSAVED), "the editor keeps its text:\n" + getText(editor));
    } finally {
      close(editor);
    }
  }

  /**
   * A deleted catalog loses its extensions, its help topic and its help contexts, and the other catalogs keep theirs.
   */
  @Test
  public void testDeleteCatalog() throws Exception {
    String kept = "DeleteExisting";
    prepareProject(kept);
    String deleted = "DeleteOne";
    addCatalog(deleted);

    project().getFile(catalogPath(deleted)).delete(true, new NullProgressMonitor());

    assertAutoBuildSettles();
    assertHasExtensions(kept);
    assertHasHelp(kept);
    String pluginXml = getContents(pluginXml());
    assertFalse(pluginXml.contains(catalogReference(deleted)), "plugin.xml has no extension of the deleted catalog:\n" + pluginXml);
    String toc = getContents(toc());
    assertFalse(toc.contains(helpPage(deleted)), "toc.xml has no topic of the deleted catalog:\n" + toc);
    String contexts = getContents(contexts());
    assertFalse(contexts.contains(contextId(deleted)), "contexts.xml has no context of the deleted catalog:\n" + contexts);
  }

  /**
   * A catalog moved to another package has the extensions of its new place only, and keeps its help topic and its help contexts.
   */
  @Test
  public void testMoveCatalog() throws Exception {
    prepareProject("MoveExisting");
    String moved = "MoveOne";
    addCatalog(moved);

    ResourcesPlugin.getWorkspace().run(monitor -> {
      IFolder folder = project().getFolder("src/" + MOVED_PACKAGE);
      if (!folder.exists()) {
        folder.create(true, true, monitor);
      }
      String source = catalogSource(moved, true).replace("package " + PACKAGE, "package " + MOVED_PACKAGE);
      folder.getFile(moved + ".check").create(new ByteArrayInputStream(source.getBytes(StandardCharsets.UTF_8)), true, monitor);
      project().getFile(catalogPath(moved)).delete(true, monitor);
    }, new NullProgressMonitor());

    assertAutoBuildSettles();
    String pluginXml = getContents(pluginXml());
    assertTrue(pluginXml.contains(validatorId(MOVED_PACKAGE, moved)), "plugin.xml has the validator extension of the catalog's new place:\n" + pluginXml);
    assertFalse(pluginXml.contains(validatorId(PACKAGE, moved)), "plugin.xml has no validator extension of the catalog's old place:\n" + pluginXml);
    assertHasHelp(moved);
  }

  /**
   * Deleting a catalog does not create the help files when the project has none.
   */
  @Test
  public void testDeleteCatalogWithoutHelpFiles() throws Exception {
    prepareProject("NoHelpExisting");
    String deleted = "NoHelpOne";
    addCatalog(deleted);

    ResourcesPlugin.getWorkspace().run(monitor -> {
      toc().delete(true, monitor);
      contexts().delete(true, monitor);
      project().getFile(catalogPath(deleted)).delete(true, monitor);
    }, new NullProgressMonitor());

    assertAutoBuildSettles();
    String pluginXml = getContents(pluginXml());
    assertFalse(pluginXml.contains(catalogReference(deleted)), "plugin.xml has no extension of the deleted catalog:\n" + pluginXml);
    assertFalse(toc().exists(), "toc.xml is not created");
    assertFalse(contexts().exists(), "contexts.xml is not created");
  }

  /**
   * Builds a first catalog, so that the project is set up for Check and has built state, and starts counting the runs of the auto-build job.
   *
   * @param catalog
   *          the name of the first catalog
   */
  private void prepareProject(final String catalog) throws Exception {
    assertTrue(ResourcesPlugin.getWorkspace().isAutoBuilding(), "precondition: auto-build is on");
    createFile(catalogPath(catalog), catalogSource(catalog, true));
    IResourcesSetupUtil.waitForBuild();
    assertTrue(waitForAutoBuild(), "precondition: auto-build settles after the explicit build");
    assertHasExtensions(catalog);
    Job.getJobManager().addJobChangeListener(autoBuildCounter);
  }

  /**
   * Creates or overwrites the given catalogs in one workspace operation, so that one auto-build sees them all.
   *
   * @param catalogs
   *          the names of the catalogs
   * @param withGrammar
   *          whether the catalogs name a grammar
   */
  private void writeCatalogs(final List<String> catalogs, final boolean withGrammar) throws Exception {
    ResourcesPlugin.getWorkspace().run(monitor -> {
      for (String catalog : catalogs) {
        IFile file = project().getFile(catalogPath(catalog));
        InputStream source = new ByteArrayInputStream(catalogSource(catalog, withGrammar).getBytes(StandardCharsets.UTF_8));
        if (file.exists()) {
          file.setContents(source, true, false, monitor);
        } else {
          file.create(source, true, monitor);
        }
      }
    }, new NullProgressMonitor());
  }

  /**
   * Adds a catalog, waits until it is built and starts counting the runs of the auto-build job again.
   *
   * @param catalog
   *          the name of the catalog
   */
  private void addCatalog(final String catalog) throws Exception {
    writeCatalogs(List.of(catalog), true);
    assertTrue(waitForAutoBuild(), "precondition: auto-build settles after the catalog was added");
    assertHasExtensions(catalog);
    assertHasHelp(catalog);
    autoBuilds.set(0);
  }

  private void assertHasHelp(final String catalog) throws Exception {
    String toc = getContents(toc());
    assertTrue(toc.contains(helpPage(catalog)), "toc.xml has the topic of " + catalog + ":\n" + toc);
    String contexts = getContents(contexts());
    assertTrue(contexts.contains(contextId(catalog)), "contexts.xml has the contexts of " + catalog + ":\n" + contexts);
  }

  private void setContents(final IFile file, final String contents) throws Exception {
    file.setContents(new ByteArrayInputStream(contents.getBytes(StandardCharsets.UTF_8)), true, false, new NullProgressMonitor());
  }

  private ITextEditor openTextEditor() {
    return (ITextEditor) openEditor(TEXT_EDITOR);
  }

  private IEditorPart openEditor(final String editorId) {
    return onUiThread(() -> {
      try {
        return IDE.openEditor(PlatformUI.getWorkbench().getActiveWorkbenchWindow().getActivePage(), pluginXml(), editorId);
      } catch (PartInitException e) {
        throw new IllegalStateException(e);
      }
    });
  }

  private void close(final IEditorPart editor) {
    onUiThread(() -> editor.getSite().getPage().closeEditor(editor, false));
  }

  private static IDocument getDocument(final ITextEditor editor) {
    return editor.getDocumentProvider().getDocument(editor.getEditorInput());
  }

  private String getText(final ITextEditor editor) {
    return onUiThread(() -> getDocument(editor).get());
  }

  private <T> T onUiThread(final Supplier<T> supplier) {
    AtomicReference<T> result = new AtomicReference<>();
    Display.getDefault().syncExec(() -> result.set(supplier.get()));
    return result.get();
  }

  /**
   * Waits until the condition holds.
   *
   * @param condition
   *          the condition to wait for
   * @return {@code false} if that did not happen before the timeout
   */
  private boolean waitFor(final BooleanSupplier condition) throws InterruptedException {
    long deadline = System.currentTimeMillis() + TIMEOUT_MILLIS;
    while (!condition.getAsBoolean()) {
      if (System.currentTimeMillis() >= deadline) {
        return false;
      }
      Thread.sleep(POLL_MILLIS);
    }
    return true;
  }

  private void assertAutoBuildSettles() throws Exception {
    boolean settled = waitForAutoBuild();
    int builds = autoBuilds.get();
    assertTrue(settled, "auto-build settles within " + TIMEOUT_MILLIS + " ms; runs of the auto-build job so far: " + builds);
    assertTrue(builds <= MAX_AUTO_BUILDS, "at most " + MAX_AUTO_BUILDS + " runs of the auto-build job: " + builds);
  }

  private void assertHasExtensions(final String catalog) throws Exception {
    String pluginXml = getContents(pluginXml());
    assertTrue(pluginXml.contains(catalogReference(catalog)), "plugin.xml has the extensions of " + catalog + ":\n" + pluginXml);
  }

  /**
   * Waits until no auto-build has been pending for the quiet period.
   *
   * @return {@code false} if that did not happen before the timeout
   */
  private boolean waitForAutoBuild() throws InterruptedException {
    long deadline = System.currentTimeMillis() + TIMEOUT_MILLIS;
    long quietSince = System.currentTimeMillis();
    int seenBuilds = autoBuilds.get();
    while (System.currentTimeMillis() < deadline) {
      Job[] pending = Job.getJobManager().find(ResourcesPlugin.FAMILY_AUTO_BUILD);
      if (pending.length > 0 || autoBuilds.get() != seenBuilds) {
        for (Job job : pending) {
          job.join(Math.max(1, deadline - System.currentTimeMillis()), null);
        }
        seenBuilds = autoBuilds.get();
        quietSince = System.currentTimeMillis();
      } else if (System.currentTimeMillis() - quietSince >= QUIET_MILLIS) {
        return true;
      } else {
        Thread.sleep(POLL_MILLIS);
      }
    }
    return false;
  }

  /**
   * The end of the attribute value with which an extension in {@code plugin.xml} refers to the given catalog.
   *
   * @param catalog
   *          the name of the catalog
   * @return the text to look for
   */
  private static String catalogReference(final String catalog) {
    return "/" + catalog + ".check\"";
  }

  private static String catalogPath(final String catalog) {
    return "src/" + PACKAGE + "/" + catalog + ".check";
  }

  private static String catalogSource(final String catalog, final boolean withGrammar) {
    return String.format(CATALOG, catalog, withGrammar ? FOR_GRAMMAR : "", String.format(CHECK, catalog, catalog, catalog));
  }

  private static IProject project() {
    return ResourcesPlugin.getWorkspace().getRoot().getProject(PluginTestProjectManager.TEST_PROJECT_NAME);
  }

  private static IFile pluginXml() {
    return project().getFile(PLUGIN_XML);
  }

  private static IFile manifest() {
    return project().getFile("META-INF/MANIFEST.MF");
  }

  /**
   * Returns the symbolic names of the bundles the given manifest requires.
   *
   * @param manifest
   *          the manifest text
   * @return the required bundles, without attributes
   */
  private static List<String> requiredBundles(final String manifest) throws IOException {
    String value = new Manifest(new ByteArrayInputStream(manifest.getBytes(StandardCharsets.UTF_8))).getMainAttributes().getValue(REQUIRE_BUNDLE);
    return value == null ? List.of() : Arrays.stream(value.split(",")).map(bundle -> bundle.split(";")[0].trim()).toList();
  }

  /**
   * Removes a required bundle from the given manifest and writes it with Windows line endings, as {@link Manifest} always does.
   *
   * @param manifest
   *          the manifest text
   * @param bundle
   *          the symbolic name of the bundle to remove
   * @return the manifest text without the bundle
   */
  private static String withoutRequiredBundle(final String manifest, final String bundle) throws IOException {
    Manifest parsed = new Manifest(new ByteArrayInputStream(manifest.getBytes(StandardCharsets.UTF_8)));
    String value = parsed.getMainAttributes().getValue(REQUIRE_BUNDLE);
    parsed.getMainAttributes().putValue(REQUIRE_BUNDLE, Arrays.stream(value.split(",")).filter(entry -> !entry.split(";")[0].trim().equals(bundle)).collect(Collectors.joining(",")));
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    parsed.write(out);
    return out.toString(StandardCharsets.UTF_8);
  }

  private static IFile toc() {
    return project().getFile("docs/toc.xml");
  }

  private static IFile contexts() {
    return project().getFile("docs/contexts.xml");
  }

  private static String helpPage(final String catalog) {
    return "\"docs/content/" + catalog + ".html\"";
  }

  private static String contextId(final String catalog) {
    return "\"" + catalog.toLowerCase(Locale.ENGLISH) + "_";
  }

  private static String validatorId(final String packageName, final String catalog) {
    return "\"" + packageName + "." + catalog.toLowerCase(Locale.ENGLISH) + ".validator\"";
  }

  private static int count(final String text, final String part) {
    int count = 0;
    for (int i = text.indexOf(part); i >= 0; i = text.indexOf(part, i + 1)) {
      count++;
    }
    return count;
  }
}
