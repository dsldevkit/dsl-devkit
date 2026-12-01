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
package com.avaloq.tools.ddk.xtext.resource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.ecore.resource.impl.ResourceSetImpl;
import org.junit.jupiter.api.Test;


/**
 * Tests the scoped skip model property of {@link ResourceSetOptions}.
 */
@SuppressWarnings("nls")
public class ResourceSetOptionsTest {

  private static final String SKIP_MODEL_KEY = "com.avaloq.tools.ddk.xtext.resource.ResourceSetOptions.skipModel";

  private final ResourceSet resourceSet = new ResourceSetImpl();

  @Test
  public void setsTheValueWhileTheActionRuns() {
    ResourceSetOptions.setSkipModel(resourceSet, false);

    ResourceSetOptions.withSkipModel(resourceSet, true, () -> assertTrue(ResourceSetOptions.skipModel(resourceSet)));
  }

  @Test
  public void restoresThePreviousValue() {
    ResourceSetOptions.setSkipModel(resourceSet, true);

    ResourceSetOptions.withSkipModel(resourceSet, false, () -> assertFalse(ResourceSetOptions.skipModel(resourceSet)));

    assertTrue(ResourceSetOptions.skipModel(resourceSet));
  }

  @Test
  public void removesThePropertyThatWasNotSet() {
    ResourceSetOptions.withSkipModel(resourceSet, true, () -> assertTrue(ResourceSetOptions.skipModel(resourceSet)));

    assertFalse(resourceSet.getLoadOptions().containsKey(SKIP_MODEL_KEY));
  }

  @Test
  public void restoresThePreviousValueWhenTheActionFails() {
    ResourceSetOptions.setSkipModel(resourceSet, true);

    assertThrows(IllegalStateException.class, () -> ResourceSetOptions.withSkipModel(resourceSet, false, () -> {
      throw new IllegalStateException("failure in the action");
    }));

    assertTrue(ResourceSetOptions.skipModel(resourceSet));
  }

  @Test
  public void restoresThePreviousValueOfTheOuterCall() {
    ResourceSetOptions.withSkipModel(resourceSet, true, () -> {
      ResourceSetOptions.withSkipModel(resourceSet, false, () -> assertFalse(ResourceSetOptions.skipModel(resourceSet)));
      assertTrue(ResourceSetOptions.skipModel(resourceSet));
    });

    assertFalse(ResourceSetOptions.skipModel(resourceSet));
  }

  @Test
  public void returnsTheComputedValue() {
    assertEquals(Boolean.TRUE, ResourceSetOptions.callWithSkipModel(resourceSet, true, () -> ResourceSetOptions.skipModel(resourceSet)));
  }

}
