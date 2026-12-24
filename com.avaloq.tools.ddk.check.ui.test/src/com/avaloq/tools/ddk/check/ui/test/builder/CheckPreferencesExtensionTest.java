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
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IWorkspace;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.Path;
import org.eclipse.emf.common.util.URI;
import org.eclipse.jdt.core.IJavaProject;
import org.eclipse.pde.core.plugin.IPluginElement;
import org.eclipse.pde.core.plugin.IPluginExtension;
import org.eclipse.pde.core.plugin.IPluginModelBase;
import org.eclipse.pde.internal.core.plugin.WorkspacePluginModel;
import org.eclipse.xtext.testing.InjectWith;
import org.eclipse.xtext.testing.extensions.InjectionExtension;
import org.eclipse.xtext.resource.XtextResourceSet;
import org.eclipse.xtext.testing.util.ParseHelper;
import org.eclipse.xtext.ui.testing.util.IResourcesSetupUtil;
import org.eclipse.xtext.ui.testing.util.JavaProjectSetupUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import com.avaloq.tools.ddk.check.check.CheckCatalog;
import com.avaloq.tools.ddk.check.ui.builder.util.CheckPreferencesExtensionHelper;
import com.avaloq.tools.ddk.check.ui.builder.util.ExtensionType;
import com.avaloq.tools.ddk.check.ui.test.internal.CheckWizardUiTestInjectorProvider;
import com.google.common.collect.Iterables;
import com.google.common.collect.Lists;
import com.google.inject.Inject;
import com.google.inject.Provider;


/**
 * Tests that the preferences extension declares the check configuration scope only when its class is available, and never removes it.
 */
@SuppressWarnings({"restriction", "nls"})
@InjectWith(CheckWizardUiTestInjectorProvider.class)
@ExtendWith(InjectionExtension.class)
public class CheckPreferencesExtensionTest {

  private static final String CATALOG = "package com.test catalog c for grammar g { live error \"First Check\"{ for g { issue }}}";
  private static final String INITIALIZER = "initializer";
  private static final String SCOPE = "scope";
  private static final String NAME = "name";
  private static final String CLASS = "class";
  private static final String SCOPE_NAME = "checkcfgproject";
  private static final String SCOPE_PROJECT = "scopeproject";
  private static final String SCOPE_CLASS_FILE = SCOPE_PROJECT + "/src/com/avaloq/tools/targetdefinition/check/configuration/CheckConfigurationPreferences.java";
  private static final String SCOPE_CLASS = "package com.avaloq.tools.targetdefinition.check.configuration; public class CheckConfigurationPreferences {}";
  private static final String NO_UPDATE_REQUIRED = "no update required";
  private static final String UPDATE_REQUIRED = "update required";
  private static final String ONLY_INITIALIZER = "only the initializer";
  private static final String SCOPE_KEPT = "scope kept";
  private static final String INITIALIZER_CLASS_SET = "initializer class set";

  private CheckCatalog catalog;
  private IPluginModelBase pluginModel;

  @Inject
  private ParseHelper<CheckCatalog> parser;
  @Inject
  private CheckPreferencesExtensionHelper preferencesUtil;
  @Inject
  private IWorkspace workspace;
  @Inject
  private Provider<XtextResourceSet> resourceSetProvider;

  @BeforeEach
  public void setUp() {
    try {
      catalog = parser.parse(CATALOG);
    } catch (Exception e) {
      throw new AssertionError(e);
    }
    IFile pluginxml = workspace.getRoot().getFile(new Path("/test/plugin.xml"));
    pluginModel = new WorkspacePluginModel(pluginxml, false);
  }

  /**
   * For a catalog outside the workspace, the extension has only the initializer, and needs no update.
   *
   * @throws CoreException
   *           core exception
   */
  @Test
  public void testNoScopeForCatalogOutsideWorkspace() throws CoreException {
    IPluginExtension extension = preferencesUtil.addExtensionToPluginBase(pluginModel, catalog, ExtensionType.PREFERENCE_INITIALIZER, null);
    assertEquals(1, extension.getChildCount(), ONLY_INITIALIZER);
    assertEquals(INITIALIZER, extension.getChildren()[0].getName(), "initializer element");
    assertFalse(preferencesUtil.isExtensionUpdateRequired(catalog, extension, elements(extension)), NO_UPDATE_REQUIRED);
  }

  /**
   * An existing scope is kept when its class is not available, also when it precedes the initializer and the extension is updated.
   *
   * @throws CoreException
   *           core exception
   */
  @Test
  public void testExistingScopeIsKept() throws CoreException {
    IPluginExtension extension = preferencesUtil.addExtensionToPluginBase(pluginModel, catalog, ExtensionType.PREFERENCE_INITIALIZER, null);
    IPluginElement initializer = (IPluginElement) extension.getChildren()[0];
    final String initializerClass = initializer.getAttribute(CLASS).getValue();
    extension.remove(initializer);
    extension.add(scopeElement(extension));
    extension.add(initializer);
    assertFalse(preferencesUtil.isExtensionUpdateRequired(catalog, extension, elements(extension)), NO_UPDATE_REQUIRED);

    initializer.setAttribute(CLASS, "com.test.Stale");
    assertTrue(preferencesUtil.isExtensionUpdateRequired(catalog, extension, elements(extension)), UPDATE_REQUIRED);
    preferencesUtil.updateExtension(catalog, extension);
    assertEquals(2, extension.getChildCount(), "both elements kept");
    assertEquals(SCOPE, extension.getChildren()[0].getName(), SCOPE_KEPT);
    assertEquals(SCOPE_NAME, ((IPluginElement) extension.getChildren()[0]).getAttribute(NAME).getValue(), "scope name kept");
    assertEquals(INITIALIZER, extension.getChildren()[1].getName(), "initializer kept");
    assertEquals(initializerClass, ((IPluginElement) extension.getChildren()[1]).getAttribute(CLASS).getValue(), "initializer class updated");
  }

  /**
   * An initializer without a class attribute needs an update, which sets the class.
   *
   * @throws CoreException
   *           core exception
   */
  @Test
  public void testInitializerWithoutClass() throws CoreException {
    IPluginExtension extension = preferencesUtil.addExtensionToPluginBase(pluginModel, catalog, ExtensionType.PREFERENCE_INITIALIZER, null);
    IPluginElement initializer = (IPluginElement) extension.getChildren()[0];
    final String initializerClass = initializer.getAttribute(CLASS).getValue();
    extension.remove(initializer);
    IPluginElement bare = extension.getModel().getFactory().createElement(extension);
    bare.setName(INITIALIZER);
    extension.add(bare);
    assertTrue(preferencesUtil.isExtensionUpdateRequired(catalog, extension, elements(extension)), UPDATE_REQUIRED);
    preferencesUtil.updateExtension(catalog, extension);
    assertEquals(1, extension.getChildCount(), ONLY_INITIALIZER);
    assertEquals(initializerClass, ((IPluginElement) extension.getChildren()[0]).getAttribute(CLASS).getValue(), INITIALIZER_CLASS_SET);
  }

  /**
   * A missing initializer is added by an update, which leaves the existing scope alone.
   *
   * @throws CoreException
   *           core exception
   */
  @Test
  public void testMissingInitializerIsAdded() throws CoreException {
    IPluginExtension extension = preferencesUtil.addExtensionToPluginBase(pluginModel, catalog, ExtensionType.PREFERENCE_INITIALIZER, null);
    IPluginElement initializer = (IPluginElement) extension.getChildren()[0];
    final String initializerClass = initializer.getAttribute(CLASS).getValue();
    extension.remove(initializer);
    extension.add(scopeElement(extension));
    assertTrue(preferencesUtil.isExtensionUpdateRequired(catalog, extension, elements(extension)), UPDATE_REQUIRED);

    preferencesUtil.updateExtension(catalog, extension);
    assertEquals(2, extension.getChildCount(), "scope and initializer");
    assertEquals(SCOPE_NAME, ((IPluginElement) extension.getChildren()[0]).getAttribute(NAME).getValue(), SCOPE_KEPT);
    assertEquals(INITIALIZER, extension.getChildren()[1].getName(), "initializer added");
    assertEquals(initializerClass, ((IPluginElement) extension.getChildren()[1]).getAttribute(CLASS).getValue(), INITIALIZER_CLASS_SET);
    assertFalse(preferencesUtil.isExtensionUpdateRequired(catalog, extension, elements(extension)), NO_UPDATE_REQUIRED);
  }

  /**
   * In a Java project without the check configuration scope class, the extension does not declare the scope but keeps an existing one. Once the class is on the
   * build path, a missing scope requires an update.
   *
   * @throws Exception
   *           if the project cannot be set up
   */
  @Test
  public void testScopeFollowsBuildPathOfProject() throws Exception { // NOPMD SignatureDeclareThrowsException
    IJavaProject project = JavaProjectSetupUtil.createJavaProject(SCOPE_PROJECT);
    try {
      CheckCatalog projectCatalog = parseInScopeProject();
      IPluginExtension extension = preferencesUtil.addExtensionToPluginBase(pluginModel, projectCatalog, ExtensionType.PREFERENCE_INITIALIZER, null);
      assertEquals(1, extension.getChildCount(), ONLY_INITIALIZER);
      assertEquals(INITIALIZER, extension.getChildren()[0].getName(), "initializer element without the class");
      assertFalse(preferencesUtil.isExtensionUpdateRequired(projectCatalog, extension, elements(extension)), NO_UPDATE_REQUIRED);

      IPluginElement existingScope = scopeElement(extension);
      extension.add(existingScope);
      assertFalse(preferencesUtil.isExtensionUpdateRequired(projectCatalog, extension, elements(extension)), NO_UPDATE_REQUIRED);
      preferencesUtil.updateExtension(projectCatalog, extension);
      assertEquals(2, extension.getChildCount(), "existing scope kept without the class");
      extension.remove(existingScope);

      IResourcesSetupUtil.createFile(SCOPE_CLASS_FILE, SCOPE_CLASS);
      assertTrue(preferencesUtil.isExtensionUpdateRequired(projectCatalog, extension, elements(extension)), UPDATE_REQUIRED);
    } finally {
      project.getProject().delete(true, true, null);
    }
  }

  /**
   * With the check configuration scope class on the build path, the extension declares the scope, and an update adds a missing scope once.
   *
   * @throws Exception
   *           if the project cannot be set up
   */
  @Test
  public void testScopeDeclaredWhenClassAvailable() throws Exception { // NOPMD SignatureDeclareThrowsException
    IJavaProject project = JavaProjectSetupUtil.createJavaProject(SCOPE_PROJECT);
    try {
      IResourcesSetupUtil.createFile(SCOPE_CLASS_FILE, SCOPE_CLASS);
      CheckCatalog scoped = parseInScopeProject();
      IPluginExtension extension = preferencesUtil.addExtensionToPluginBase(pluginModel, scoped, ExtensionType.PREFERENCE_INITIALIZER, null);
      assertEquals(2, extension.getChildCount(), "initializer and scope");
      assertEquals(SCOPE, extension.getChildren()[1].getName(), "scope element");
      assertFalse(preferencesUtil.isExtensionUpdateRequired(scoped, extension, elements(extension)), NO_UPDATE_REQUIRED);

      extension.remove(extension.getChildren()[1]);
      assertTrue(preferencesUtil.isExtensionUpdateRequired(scoped, extension, elements(extension)), UPDATE_REQUIRED);
      preferencesUtil.updateExtension(scoped, extension);
      preferencesUtil.updateExtension(scoped, extension);
      assertEquals(2, extension.getChildCount(), "scope added once");
      assertEquals(SCOPE, extension.getChildren()[1].getName(), "scope added");
    } finally {
      project.getProject().delete(true, true, null);
    }
  }

  private CheckCatalog parseInScopeProject() throws Exception { // NOPMD SignatureDeclareThrowsException
    return parser.parse(CATALOG, URI.createPlatformResourceURI(SCOPE_PROJECT + "/src/com/test/c.check", true), resourceSetProvider.get());
  }

  private static IPluginElement scopeElement(final IPluginExtension extension) throws CoreException {
    IPluginElement scope = extension.getModel().getFactory().createElement(extension);
    scope.setName(SCOPE);
    scope.setAttribute(NAME, SCOPE_NAME);
    return scope;
  }

  private static Iterable<IPluginElement> elements(final IPluginExtension extension) {
    return Iterables.filter(Lists.newArrayList(extension.getChildren()), IPluginElement.class);
  }
}
