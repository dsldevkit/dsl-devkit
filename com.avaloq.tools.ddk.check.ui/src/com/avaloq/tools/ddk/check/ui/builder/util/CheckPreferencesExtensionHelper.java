/*******************************************************************************
 * Copyright (c) 2016 Avaloq Group AG and others.
 * All rights reserved. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v1.0
 * which accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v10.html
 *
 * Contributors:
 *     Avaloq Group AG - initial API and implementation
 *******************************************************************************/
package com.avaloq.tools.ddk.check.ui.builder.util;

import java.util.List;

import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.emf.common.util.URI;
import org.eclipse.jdt.core.IJavaProject;
import org.eclipse.jdt.core.JavaCore;
import org.eclipse.jdt.core.JavaModelException;
import org.eclipse.pde.core.plugin.IPluginElement;
import org.eclipse.pde.core.plugin.IPluginExtension;
import org.eclipse.xtext.util.Strings;

import com.avaloq.tools.ddk.check.check.CheckCatalog;
import com.avaloq.tools.ddk.check.generator.CheckGeneratorNaming;
import com.google.common.collect.Lists;


/**
 * The extension point utility class for preference initializers. Intended to be used by the Check builder participant.
 */
@SuppressWarnings("nls")
public final class CheckPreferencesExtensionHelper extends AbstractCheckExtensionHelper {

  public static final String GENERATE_PREFERENCES_EXTENSION_PREFERENCE = "generatePreferencesExtension";

  private static final String CHECK_CONFIGURATION_PREFS = "com.avaloq.tools.targetdefinition.check.configuration.CheckConfigurationPreferences";
  // See also com.avaloq.tools.targetdefinition.ui.check.preferences.CheckConfigurationProjectScope.SCOPE
  private static final String CHECK_CONFIGURATION_SCOPE = "checkcfgproject";

  public static final String PREFERENCES_EXTENSION_POINT_ID = "org.eclipse.core.runtime.preferences";

  private static final String EXTENSION_NAME_PREFIX = "Preferences extension for ";
  private static final String SCOPE_ELEMENT_TAG = "scope";
  private static final String INITIALIZER_ELEMENT_TAG = "initializer";
  private static final String CLASS_ATTRIBUTE_TAG = "class";
  private static final String NAME_ATTRIBUTE_TAG = "name";

  @Override
  protected String getExtensionEnablementPreferenceName() {
    return GENERATE_PREFERENCES_EXTENSION_PREFERENCE;
  }

  /**
   * Updates the preferences extension with current values as provided by given check catalog.
   *
   * @param catalog
   *          the check catalog
   * @param extension
   *          the extension to be updated
   * @param elements
   *          the elements
   * @throws CoreException
   *           a core exception
   */
  @Override
  protected void doUpdateExtension(final CheckCatalog catalog, final IPluginExtension extension, final Iterable<IPluginElement> elements) throws CoreException {
    // The preference extension defines an initializer, and the check configuration scope if its class is available
    extension.setName(getExtensionPointName(catalog));
    IPluginElement initializer = getInitializerElement(elements);
    if (initializer == null) {
      extension.add(updateInitializerElement(catalog, extension.getModel().getFactory().createElement(extension)));
    } else {
      updateInitializerElement(catalog, initializer);
    }
    // An existing scope is kept: the class may not be found while the classpath is still being resolved
    if (isScopeMissing(catalog, elements)) {
      extension.add(updateScopeElement(extension.getModel().getFactory().createElement(extension)));
    }
  }

  /**
   * Whether the check configuration scope class is on the Java build path of the catalog's project.
   *
   * @param catalog
   *          the check catalog
   * @return {@code true} if the preferences extension can declare the check configuration scope
   */
  private boolean isScopeAvailable(final CheckCatalog catalog) {
    URI uri = catalog.eResource() == null ? null : catalog.eResource().getURI();
    if (uri == null || !uri.isPlatformResource()) {
      return false;
    }
    IProject project = ResourcesPlugin.getWorkspace().getRoot().getProject(URI.decode(uri.segment(1)));
    IJavaProject javaProject = JavaCore.create(project);
    try {
      return javaProject.exists() && javaProject.findType(CHECK_CONFIGURATION_PREFS) != null;
    } catch (JavaModelException e) {
      return false;
    }
  }

  /**
   * Updates the initializer plug-in element.
   *
   * @param catalog
   *          the catalog
   * @param element
   *          the element
   * @return the i plugin element
   * @throws CoreException
   *           the core exception
   */
  private IPluginElement updateInitializerElement(final CheckCatalog catalog, final IPluginElement element) throws CoreException {
    element.setName(INITIALIZER_ELEMENT_TAG);
    element.setAttribute(CLASS_ATTRIBUTE_TAG, getTargetClassName(catalog));
    return element;
  }

  /**
   * Updates the scope plug-in element.
   *
   * @param element
   *          the element
   * @return the i plugin element
   * @throws CoreException
   *           the core exception
   */
  private IPluginElement updateScopeElement(final IPluginElement element) throws CoreException {
    element.setName(SCOPE_ELEMENT_TAG);
    element.setAttribute(NAME_ATTRIBUTE_TAG, CHECK_CONFIGURATION_SCOPE);
    element.setAttribute(CLASS_ATTRIBUTE_TAG, CHECK_CONFIGURATION_PREFS);
    return element;
  }

  /**
   * Checks if the initializer class value of given plugin extension element matches with that calculated using given check catalog.
   *
   * @param element
   *          the plugin extension element
   * @param initializerClassName
   *          the initializer class FQN
   * @return {@code true}, if given plugin extension element is up to date
   */
  private boolean initializerClassMatches(final IPluginElement element, final String initializerClassName) {
    return element != null && element.getAttribute(CLASS_ATTRIBUTE_TAG) != null
        && Strings.equal(element.getAttribute(CLASS_ATTRIBUTE_TAG).getValue(), initializerClassName);
  }

  /**
   * Checks if the name of given plugin extension matches with that calculated using given check catalog.
   *
   * @param extension
   *          the plugin extension
   * @param catalog
   *          the check catalog
   * @return {@code true}, if given plugin extension element is up to date
   */
  @Override
  protected boolean extensionNameMatches(final IPluginExtension extension, final CheckCatalog catalog) {
    return Strings.equal(extension.getName(), EXTENSION_NAME_PREFIX + catalog.getName());
  }

  @Override
  public Iterable<IPluginElement> getElements(final CheckCatalog catalog, final IPluginExtension extension) throws CoreException {
    List<IPluginElement> result = Lists.newArrayList();
    result.add(updateInitializerElement(catalog, extension.getModel().getFactory().createElement(extension)));
    if (isScopeAvailable(catalog)) {
      result.add(updateScopeElement(extension.getModel().getFactory().createElement(extension)));
    }

    return result;
  }

  @Override
  public String getExtensionPointId() {
    return PREFERENCES_EXTENSION_POINT_ID;
  }

  @Override
  public String getExtensionPointName(final CheckCatalog catalog) {
    return EXTENSION_NAME_PREFIX + catalog.getName();
  }

  /**
   * Gets the target class name based on the package path of given check catalog.
   *
   * @param catalog
   *          the check catalog
   * @return the target class FQN
   */
  @Override
  protected String getTargetClassName(final CheckCatalog catalog) {
    return getFromServiceProvider(CheckGeneratorNaming.class, catalog).qualifiedPreferenceInitializerClassName(catalog);
  }

  /**
   * Gets the initializer element.
   *
   * @param elements
   *          the elements
   * @return the initializer element
   */
  private IPluginElement getInitializerElement(final Iterable<IPluginElement> elements) {
    for (IPluginElement e : elements) {
      if (INITIALIZER_ELEMENT_TAG.equals(e.getName())) {
        return e;
      }
    }
    return null;
  }

  /**
   * Gets the check configuration scope element.
   *
   * @param elements
   *          the elements
   * @return the scope element, or {@code null} if there is none
   */
  private IPluginElement getScopeElement(final Iterable<IPluginElement> elements) {
    for (IPluginElement e : elements) {
      if (SCOPE_ELEMENT_TAG.equals(e.getName()) && e.getAttribute(NAME_ATTRIBUTE_TAG) != null
          && CHECK_CONFIGURATION_SCOPE.equals(e.getAttribute(NAME_ATTRIBUTE_TAG).getValue())) {
        return e;
      }
    }
    return null;
  }

  /**
   * Whether the check configuration scope can be declared and is not declared yet.
   *
   * @param catalog
   *          the check catalog
   * @param elements
   *          the elements of the preferences extension
   * @return {@code true} if the scope has to be added
   */
  private boolean isScopeMissing(final CheckCatalog catalog, final Iterable<IPluginElement> elements) {
    return getScopeElement(elements) == null && isScopeAvailable(catalog);
  }

  @Override
  public boolean isExtensionUpdateRequired(final CheckCatalog catalog, final IPluginExtension extension, final Iterable<IPluginElement> elements) {
    // @Format-Off
    return PREFERENCES_EXTENSION_POINT_ID.equals(extension.getPoint())
        && (!extensionNameMatches(extension, catalog)
        || isScopeMissing(catalog, elements)
        || !initializerClassMatches(getInitializerElement(elements), getTargetClassName(catalog)));
    // @Format-On
  }

}
