/*******************************************************************************
 * Copyright (c) 2016 Avaloq Group AG and others.
 * All rights reserved. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v1.0
 * which accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v10.html
 *
 * Contributors:
 *     Avaloq Evolution AG - initial API and implementation
 *******************************************************************************/

package com.avaloq.tools.ddk.xtext.resource;

import java.util.Map;
import java.util.function.Supplier;

import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.jdt.annotation.NonNull;
import org.eclipse.jdt.annotation.Nullable;


/**
 * A class to set and get DDK specific options over an EMF ResourceSet, similar to {@link org.eclipse.xtext.resource.ResourceSetContext}.
 */
@SuppressWarnings("nls")
public final class ResourceSetOptions {

  private static final String INSTALL_DERIVED_STATE = "com.avaloq.tools.ddk.xtext.resource.ResourceSetOptions.installDerivedState";
  private static final String SKIP_MODEL = "com.avaloq.tools.ddk.xtext.resource.ResourceSetOptions.skipModel";

  private ResourceSetOptions() {
    // utility class
  }

  /**
   * If the derived state should be installed.
   *
   * @param resourceSet
   *          the resource set
   * @return true, If the derived state should be installed
   */
  public static boolean installDerivedState(final @NonNull ResourceSet resourceSet) {
    Object object = resourceSet.getLoadOptions().get(INSTALL_DERIVED_STATE);
    return object == null || (boolean) object;
  }

  /**
   * Sets the install derived state property.
   *
   * @param resourceSet
   *          the resource set
   * @param installDerivedState
   *          {@code true} if the derived state should be installed
   */
  public static void setInstallDerivedState(final @NonNull ResourceSet resourceSet, final @Nullable Boolean installDerivedState) {
    resourceSet.getLoadOptions().put(INSTALL_DERIVED_STATE, installDerivedState);
  }

  /**
   * Returns whether model loading should be skipped for the given resource set.
   *
   * @param resourceSet
   *          the resource set to query
   * @return {@code true} if model loading is skipped; {@code false} by default
   */
  public static boolean skipModel(final @NonNull ResourceSet resourceSet) {
    Object object = resourceSet.getLoadOptions().get(SKIP_MODEL);
    return object != null && (boolean) object; // default is false
  }

  /**
   * Sets whether model loading should be skipped for the given resource set.
   *
   * @param resourceSet
   *          the resource set to configure
   * @param skipModel
   *          {@code true} to skip model loading
   */
  public static void setSkipModel(final @NonNull ResourceSet resourceSet, final @Nullable Boolean skipModel) {
    resourceSet.getLoadOptions().put(SKIP_MODEL, skipModel);
  }

  /**
   * Runs the given action with the skip model property set to the given value, then restores the previous state of the property.
   *
   * @param resourceSet
   *          the resource set to configure
   * @param skipModel
   *          {@code true} to skip model loading while the action runs
   * @param action
   *          the action to run
   */
  public static void withSkipModel(final @NonNull ResourceSet resourceSet, final boolean skipModel, final @NonNull Runnable action) {
    callWithSkipModel(resourceSet, skipModel, () -> {
      action.run();
      return null;
    });
  }

  /**
   * Computes a value with the skip model property set to the given value, then restores the previous state of the property.
   *
   * @param <T>
   *          the type of the computed value
   * @param resourceSet
   *          the resource set to configure
   * @param skipModel
   *          {@code true} to skip model loading while the value is computed
   * @param supplier
   *          computes the value
   * @return the computed value
   */
  public static <T> T callWithSkipModel(final @NonNull ResourceSet resourceSet, final boolean skipModel, final @NonNull Supplier<T> supplier) {
    Map<Object, Object> options = resourceSet.getLoadOptions();
    boolean wasSet = options.containsKey(SKIP_MODEL);
    Object previous = options.get(SKIP_MODEL);
    options.put(SKIP_MODEL, skipModel);
    try {
      return supplier.get();
    } finally {
      if (wasSet) {
        options.put(SKIP_MODEL, previous);
      } else {
        options.remove(SKIP_MODEL);
      }
    }
  }
}
