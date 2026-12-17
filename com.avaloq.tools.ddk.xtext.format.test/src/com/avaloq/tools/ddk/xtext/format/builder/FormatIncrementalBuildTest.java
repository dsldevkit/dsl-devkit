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
package com.avaloq.tools.ddk.xtext.format.builder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import org.eclipse.core.resources.IContainer;
import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IFolder;
import org.eclipse.core.resources.IMarker;
import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.IResource;
import org.eclipse.core.resources.IWorkspace;
import org.eclipse.core.resources.IWorkspaceDescription;
import org.eclipse.core.resources.IWorkspaceRoot;
import org.eclipse.core.resources.IncrementalProjectBuilder;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.core.runtime.jobs.Job;
import org.eclipse.jdt.core.IJavaProject;
import org.eclipse.jdt.core.JavaCore;
import org.eclipse.pde.internal.core.ClasspathComputer;
import org.eclipse.pde.internal.core.PDECore;
import org.eclipse.pde.internal.core.PluginModelManager;
import org.eclipse.xtext.ui.XtextProjectHelper;
import org.eclipse.xtext.ui.testing.util.JavaProjectSetupUtil;
import org.eclipse.xtext.ui.util.PluginProjectFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.avaloq.tools.ddk.xtext.format.FormatConstants;
import com.avaloq.tools.ddk.xtext.format.ui.internal.FormatActivator;


/** Builds chains of formats in the workspace and compares the output of an incremental build with the output of a full build. */
@SuppressWarnings({"nls", "restriction"})
public class FormatIncrementalBuildTest {

  private static final String SINGLE_PROJECT = "format.incremental.build";

  private static final List<String> SINGLE_PROJECT_CHAIN = List.of("org.eclipse.xtext.xbase.Xtype", "org.eclipse.xtext.xbase.Xbase", "org.eclipse.xtext.xbase.annotations.XbaseWithAnnotations");

  private static final List<String> FOUR_FORMAT_CHAIN = List.of("org.eclipse.xtext.xbase.Xtype", "org.eclipse.xtext.xbase.Xbase", "org.eclipse.xtext.xbase.annotations.XbaseWithAnnotations", "com.avaloq.tools.ddk.xtext.format.Format");

  /** Grammars of three packages, so that each format has its own project at the path where the linking service looks for a base format. */
  private static final List<String> PROJECT_PER_FORMAT_CHAIN = List.of("org.eclipse.xtext.xbase.Xbase", "org.eclipse.xtext.xbase.annotations.XbaseWithAnnotations", "com.avaloq.tools.ddk.xtext.format.Format");

  private static final String BASE_DECLARATIONS = "const int SPACING = 1;\nID { rule : no_space around; }\n";

  private static final String CHANGED_BASE_DECLARATIONS = BASE_DECLARATIONS.replace("no_space around", "linewrap before");

  private static final String MIDDLE_DECLARATIONS = "const int MIDDLE = 2;\n";

  private static final String NO_DECLARATIONS = "";

  private static final String LEAF_DECLARATIONS = "const int LEAF = 3;\n";

  private static final String SRC_GEN = "src-gen";

  /** The projects that the running test created, in build order; only these are deleted. */
  private final List<IProject> projects = new ArrayList<>();

  private boolean autoBuilding;

  @BeforeEach
  public void disableAutoBuild() throws CoreException, InterruptedException {
    autoBuilding = setAutoBuilding(false);
  }

  @AfterEach
  public void deleteProjects() throws CoreException, InterruptedException {
    try {
      for (IProject project : projects) {
        if (project.exists()) {
          project.delete(true, true, null);
        }
      }
    } finally {
      projects.clear();
      setAutoBuilding(autoBuilding);
    }
  }

  @Test
  public void baseChangeReachesFormatBehindFormatWithoutDeclarations() throws CoreException, InterruptedException {
    assertBaseChangeReachesLeaf(SINGLE_PROJECT_CHAIN, false, NO_DECLARATIONS);
  }

  @Test
  public void baseChangeReachesFormatBehindFormatWithDeclarations() throws CoreException, InterruptedException {
    assertBaseChangeReachesLeaf(SINGLE_PROJECT_CHAIN, false, MIDDLE_DECLARATIONS);
  }

  @Test
  public void baseChangeReachesFormatBehindFormatWithoutDeclarationsInAnotherProject() throws CoreException, InterruptedException {
    assertBaseChangeReachesLeaf(PROJECT_PER_FORMAT_CHAIN, true, NO_DECLARATIONS);
  }

  @Test
  public void baseChangeReachesFormatBehindFormatWithDeclarationsInAnotherProject() throws CoreException, InterruptedException {
    assertBaseChangeReachesLeaf(PROJECT_PER_FORMAT_CHAIN, true, MIDDLE_DECLARATIONS);
  }

  @Test
  public void baseChangeReachesFormatBehindTwoFormatsWithoutDeclarations() throws CoreException, InterruptedException {
    assertBaseChangeReachesLeaf(FOUR_FORMAT_CHAIN, false, NO_DECLARATIONS);
  }

  @Test
  public void renamedBaseReachesFormatBehindFormatWithoutDeclarations() throws CoreException, InterruptedException {
    IFile base = createChain(SINGLE_PROJECT_CHAIN, false, NO_DECLARATIONS).get(0);
    Map<String, String> before = outputs();
    // The with clause names the grammar, not the file, so the other formats still find the base, and their formatters name the file in comments.
    base.move(base.getFullPath().removeLastSegments(1).append("Renamed.format"), IResource.FORCE, null);
    assertIncrementalBuildMatchesFullBuild(before, SINGLE_PROJECT_CHAIN);
  }

  /**
   * Changes a rule of the first format of a chain and expects one incremental build to generate what a full build generates.
   *
   * @param grammars
   *          the grammars of the formats, from the base to the leaf
   * @param projectPerFormat
   *          whether each format gets its own project
   * @param middleDeclarations
   *          the declarations of each format between the base and the leaf
   */
  private void assertBaseChangeReachesLeaf(final List<String> grammars, final boolean projectPerFormat, final String middleDeclarations) throws CoreException, InterruptedException {
    List<IFile> formats = createChain(grammars, projectPerFormat, middleDeclarations);
    Map<String, String> before = outputs();
    write(formats.get(0), header(grammars, 0) + CHANGED_BASE_DECLARATIONS);
    assertIncrementalBuildMatchesFullBuild(before, grammars);
  }

  /**
   * Runs an incremental build and then a full build, and expects the same generated files from both, with a new formatter for the leaf.
   *
   * @param before
   *          the generated files before the change
   * @param grammars
   *          the grammars of the formats, from the base to the leaf
   */
  private void assertIncrementalBuildMatchesFullBuild(final Map<String, String> before, final List<String> grammars) throws CoreException {
    build(IncrementalProjectBuilder.INCREMENTAL_BUILD);
    assertNoErrors();
    Map<String, String> incremental = outputs();
    build(IncrementalProjectBuilder.FULL_BUILD);
    assertNoErrors();
    Map<String, String> full = outputs();
    Set<String> paths = new TreeSet<>(full.keySet());
    paths.addAll(incremental.keySet());
    assertEquals(List.of(), paths.stream().filter(path -> !Objects.equals(full.get(path), incremental.get(path))).toList(), "generated files that differ from a full build");
    String leaf = full.keySet().stream().filter(path -> path.endsWith("Abstract" + simpleName(grammars.get(grammars.size() - 1)) + "Formatter.java")).findFirst().orElseThrow();
    assertNotEquals(before.get(leaf), full.get(leaf), "the change must change the formatter of the leaf");
  }

  private List<IFile> createChain(final List<String> grammars, final boolean projectPerFormat, final String middleDeclarations) throws CoreException, InterruptedException {
    List<IFile> formats = new ArrayList<>();
    for (int i = 0; i < grammars.size(); i++) {
      String formatting = packageName(grammars.get(i)) + ".formatting";
      String name = simpleName(grammars.get(i));
      if (projectPerFormat) {
        createProject(packageName(grammars.get(i)) + ".core", projects.stream().map(IProject::getName).toList(), List.of(formatting));
      } else if (projects.isEmpty()) {
        createProject(SINGLE_PROJECT, List.of(), List.of());
      }
      IProject project = projects.get(projects.size() - 1);
      String folder = "src/" + formatting.replace('.', '/') + '/';
      formats.add(project.getFile(folder + name + ".format"));
      write(formats.get(i), header(grammars, i) + declarations(i, grammars.size(), middleDeclarations));
      write(project.getFile(folder + name + "Formatter.java"), "package " + formatting + ";\npublic abstract class " + name + "Formatter extends Abstract" + name
          + "Formatter {}\n");
    }
    build(IncrementalProjectBuilder.FULL_BUILD);
    build(IncrementalProjectBuilder.INCREMENTAL_BUILD);
    assertNoErrors();
    return formats;
  }

  private static String header(final List<String> grammars, final int index) {
    return "formatter for " + grammars.get(index) + (index == 0 ? "" : " with " + grammars.get(index - 1)) + '\n';
  }

  private static String declarations(final int index, final int count, final String middleDeclarations) {
    if (index == 0) {
      return BASE_DECLARATIONS;
    }
    return index == count - 1 ? LEAF_DECLARATIONS : middleDeclarations;
  }

  private static String packageName(final String grammar) {
    return grammar.substring(0, grammar.lastIndexOf('.'));
  }

  private static String simpleName(final String grammar) {
    return grammar.substring(grammar.lastIndexOf('.') + 1);
  }

  private void createProject(final String name, final List<String> requiredProjects, final List<String> exportedPackages) throws CoreException, InterruptedException {
    IWorkspaceRoot root = ResourcesPlugin.getWorkspace().getRoot();
    assertFalse(root.getProject(name).exists(), "the test must not replace an existing project: " + name);
    assertFalse(root.getLocation().append(name).toFile().exists(), "the test must not replace an existing folder: " + name);
    PluginProjectFactory factory = FormatActivator.getInstance().getInjector(FormatConstants.GRAMMAR).getInstance(PluginProjectFactory.class);
    factory.setProjectName(name);
    factory.addFolders(List.of("src", SRC_GEN));
    factory.addBuilderIds(JavaCore.BUILDER_ID, "org.eclipse.pde.ManifestBuilder", "org.eclipse.pde.SchemaBuilder", XtextProjectHelper.BUILDER_ID);
    factory.addProjectNatures(JavaCore.NATURE_ID, "org.eclipse.pde.PluginNature", XtextProjectHelper.NATURE_ID);
    factory.addRequiredBundles(List.of("org.eclipse.xtext", "org.eclipse.xtext.xbase", "org.eclipse.xtext.xbase.lib", "org.eclipse.emf.ecore", "com.avaloq.tools.ddk.xtext", "com.avaloq.tools.ddk.xtext.format", "org.eclipse.core.runtime"));
    factory.addRequiredBundles(requiredProjects);
    factory.addExportedPackages(exportedPackages);
    projects.add(root.getProject(name));
    IJavaProject javaProject = JavaCore.create(factory.createProject(new NullProgressMonitor(), null));
    JavaProjectSetupUtil.addJreClasspathEntry(javaProject);
    // PDE fills the plug-in dependencies in a background job; a build before that finds no grammar on the classpath.
    JavaCore.getClasspathContainer(PDECore.REQUIRED_PLUGINS_CONTAINER_PATH, javaProject);
    Job.getJobManager().join(PluginModelManager.class, null);
    Job.getJobManager().join(ClasspathComputer.class, null);
  }

  private boolean setAutoBuilding(final boolean enabled) throws CoreException, InterruptedException {
    IWorkspace workspace = ResourcesPlugin.getWorkspace();
    IWorkspaceDescription description = workspace.getDescription();
    final boolean previous = description.isAutoBuilding();
    description.setAutoBuilding(enabled);
    workspace.setDescription(description);
    Job.getJobManager().join(ResourcesPlugin.FAMILY_AUTO_BUILD, null);
    return previous;
  }

  private void build(final int kind) throws CoreException {
    ResourcesPlugin.getWorkspace().build(kind, new NullProgressMonitor());
  }

  private void assertNoErrors() throws CoreException {
    List<String> errors = new ArrayList<>();
    for (IProject project : projects) {
      for (IMarker marker : project.findMarkers(IMarker.PROBLEM, true, IResource.DEPTH_INFINITE)) {
        if (marker.getAttribute(IMarker.SEVERITY, 0) == IMarker.SEVERITY_ERROR) {
          errors.add(marker.getResource().getFullPath() + ": " + marker.getAttribute(IMarker.MESSAGE, ""));
        }
      }
    }
    assertEquals(List.of(), errors, "errors in the workspace");
  }

  /**
   * Reads all generated files of the projects of the running test.
   *
   * @return the content of each file in hexadecimal notation, by workspace path
   */
  private Map<String, String> outputs() throws CoreException {
    Map<String, String> result = new TreeMap<>();
    for (IProject project : projects) {
      project.getFolder(SRC_GEN).accept(resource -> {
        if (resource instanceof IFile file) {
          try (InputStream in = file.getContents()) {
            result.put(file.getFullPath().toString(), HexFormat.of().formatHex(in.readAllBytes()));
          } catch (IOException exception) {
            throw new UncheckedIOException(exception);
          }
        }
        return true;
      });
    }
    assertTrue(result.keySet().stream().anyMatch(path -> path.endsWith("._trace")), "the projects must have generated Java files and traces");
    return result;
  }

  private void write(final IFile file, final String content) throws CoreException {
    createFolder(file.getParent());
    try (InputStream in = new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8))) {
      if (file.exists()) {
        file.setContents(in, IResource.FORCE, null);
      } else {
        file.create(in, true, null);
      }
    } catch (IOException exception) {
      throw new UncheckedIOException(exception);
    }
  }

  private void createFolder(final IContainer container) throws CoreException {
    if (container instanceof IFolder folder && !folder.exists()) {
      createFolder(folder.getParent());
      folder.create(true, true, null);
    }
  }
}
