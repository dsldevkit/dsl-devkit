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
package com.avaloq.tools.ddk.xtext.builder;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.fail;
import static org.mockito.Mockito.mock;

import java.util.Set;
import java.util.function.Function;

import org.eclipse.emf.common.util.URI;
import org.eclipse.xtext.resource.IResourceDescription;
import org.eclipse.xtext.resource.IResourceDescription.Delta;
import org.junit.jupiter.api.Test;


/**
 * Tests for {@link MonitoredClusteringBuilderState#createLoadFailureDelta(URI, Set, Function)}.
 */
@SuppressWarnings("nls")
public class BuilderLoadFailureDeltaTest {

  private static final URI FAILED = URI.createURI("platform:/resource/project/failed.test");
  private static final URI OTHER = URI.createURI("platform:/resource/project/other.test");
  private static final Function<URI, IResourceDescription> NOT_ASKED = uri -> fail("the old description of " + uri + " is not looked up");

  @Test
  public void failedLoadRemovesTheResourceFromTheIndex() {
    IResourceDescription old = mock(IResourceDescription.class);

    Delta delta = MonitoredClusteringBuilderState.createLoadFailureDelta(FAILED, Set.of(OTHER), uri -> FAILED.equals(uri) ? old : null);

    assertSame(old, delta.getOld(), "the delta has the old description");
    assertNull(delta.getNew(), "the delta has no new description");
  }

  @Test
  public void failedLoadOfADeletedResourceGetsNoSecondDelta() {
    assertNull(MonitoredClusteringBuilderState.createLoadFailureDelta(FAILED, Set.of(FAILED), NOT_ASKED), "the build has already recorded the deletion");
  }

  @Test
  public void failedLoadOfAResourceThatWasNotIndexedGetsNoDelta() {
    assertNull(MonitoredClusteringBuilderState.createLoadFailureDelta(FAILED, Set.of(), uri -> null), "there is nothing to remove from the index");
  }

  @Test
  public void failedLoadOfAnUnknownResourceGetsNoDelta() {
    assertNull(MonitoredClusteringBuilderState.createLoadFailureDelta(null, Set.of(), NOT_ASKED), "there is no resource to remove from the index");
  }

}
