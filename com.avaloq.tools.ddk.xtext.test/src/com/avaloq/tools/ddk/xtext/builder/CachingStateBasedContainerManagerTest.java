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

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;

import org.eclipse.emf.common.notify.Adapter;
import org.eclipse.emf.common.notify.Notification;
import org.eclipse.emf.common.notify.Notifier;
import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.ecore.resource.impl.ResourceSetImpl;
import org.eclipse.xtext.builder.clustering.CurrentDescriptions;
import org.eclipse.xtext.resource.IContainer;
import org.eclipse.xtext.resource.IResourceDescription;
import org.eclipse.xtext.resource.IResourceDescriptions;
import org.eclipse.xtext.resource.containers.IAllContainersState;
import org.eclipse.xtext.resource.impl.ResourceDescriptionChangeEvent;
import org.eclipse.xtext.resource.impl.ResourceDescriptionsData;
import org.junit.jupiter.api.Test;

import com.avaloq.tools.ddk.xtext.resource.extensions.IResourceDescriptions2;
import com.avaloq.tools.ddk.xtext.resource.extensions.ResourceDescriptions2;


/**
 * Tests the container cache of {@link CachingStateBasedContainerManager}: its key per build and its invalidation by change events.
 */
@SuppressWarnings("nls")
public class CachingStateBasedContainerManagerTest {

  private static final String FIRST = "first";
  private static final String SECOND = "second";
  private static final URI IN_FIRST = URI.createURI("platform:/resource/first/a.test");
  private static final URI IN_SECOND = URI.createURI("platform:/resource/second/b.test");

  @Test
  public void testContainerIsCachedPerBuild() {
    TestContainerManager manager = new TestContainerManager();

    CurrentDescriptions2 firstBuild = new CurrentDescriptions2(new ResourceSetImpl(), new ResourceDescriptionsData(List.of()));
    CurrentDescriptions2.ResourceSetAware firstAware = contextAware(firstBuild);
    IContainer firstContainer = manager.create(FIRST, firstAware);

    assertSame(firstBuild, firstAware.getDelegate(), "the delegate is the index of the first build");
    assertSame(firstContainer, manager.create(FIRST, firstAware), "a repeated lookup in the same build gives the cached container");
    assertSame(firstContainer, manager.create(FIRST, contextAware(firstBuild)), "another context-aware instance of the same build gives the cached container");
    assertSame(firstContainer, manager.create(FIRST, firstBuild), "the cache key is the delegate, not the context-aware instance");
    assertNotSame(firstContainer, manager.create(SECOND, firstAware), "another handle gives another container");

    CurrentDescriptions2 secondBuild = new CurrentDescriptions2(new ResourceSetImpl(), new ResourceDescriptionsData(List.of()));
    CurrentDescriptions2.ResourceSetAware secondAware = contextAware(secondBuild);
    IContainer secondContainer = manager.create(FIRST, secondAware);

    assertSame(secondBuild, secondAware.getDelegate(), "the delegate is the index of the second build");
    assertNotSame(firstAware.getDelegate(), secondAware.getDelegate(), "two builds have two delegates");
    assertNotSame(firstContainer, secondContainer, "the next build gets its own container for the same handle");
    assertSame(secondContainer, manager.create(FIRST, secondAware), "a repeated lookup in the next build gives its cached container");
    assertSame(firstContainer, manager.create(FIRST, firstAware), "the container of the first build is still cached");
  }

  @Test
  public void testContainerIsCachedPerWrapperOfXtextIndex() {
    TestContainerManager manager = new TestContainerManager();
    ResourceSet resourceSet = new ResourceSetImpl();
    new CurrentDescriptions(resourceSet, new ResourceDescriptionsData(List.of()));
    CurrentDescriptions2.ResourceSetAware aware = new CurrentDescriptions2.ResourceSetAware();
    aware.setContext(resourceSet);

    IContainer container = manager.create(FIRST, aware);

    assertInstanceOf(ResourceDescriptions2.class, aware.getDelegate(), "the delegate is the wrapper of the Xtext index");
    assertSame(container, manager.create(FIRST, aware), "a repeated lookup with the same context-aware instance gives the cached container");
    assertSame(container, manager.create(FIRST, aware.getDelegate()), "the cache key is the wrapper of the Xtext index");

    CurrentDescriptions2.ResourceSetAware other = new CurrentDescriptions2.ResourceSetAware();
    other.setContext(resourceSet);

    assertNotSame(aware.getDelegate(), other.getDelegate(), "every context-aware instance wraps the Xtext index anew");
    assertNotSame(container, manager.create(FIRST, other), "another context-aware instance of the same build gets its own container");
  }

  @Test
  public void testChangeEventDiscardsOnlyTheContainerOfTheChangedUri() {
    TestContainerManager manager = new TestContainerManager();
    EventSourceDescriptions descriptions = new EventSourceDescriptions();
    IContainer first = manager.create(FIRST, descriptions);
    IContainer second = manager.create(SECOND, descriptions);
    assertSame(first, manager.create(FIRST, descriptions), "the first container is cached");
    assertSame(second, manager.create(SECOND, descriptions), "the second container is cached");

    descriptions.fireChanged(IN_FIRST);

    assertNotSame(first, manager.create(FIRST, descriptions), "the container of the changed URI is discarded");
    assertSame(second, manager.create(SECOND, descriptions), "the other container stays cached");
  }

  @Test
  public void testChangeEventOfTheDelegateDiscardsTheContainer() {
    EventSourceDescriptions descriptions = new EventSourceDescriptions();
    ResourceSet resourceSet = new ResourceSetImpl();
    resourceSet.eAdapters().add(descriptions);
    CurrentDescriptions2.ResourceSetAware aware = new CurrentDescriptions2.ResourceSetAware();
    aware.setContext(resourceSet);
    assertSame(descriptions, aware.getDelegate(), "the delegate is the index which sends the events");
    TestContainerManager manager = new TestContainerManager();
    IContainer first = manager.create(FIRST, aware);
    IContainer second = manager.create(SECOND, aware);

    descriptions.fireChanged(IN_FIRST);

    assertNotSame(first, manager.create(FIRST, aware), "the container of the URI changed in the delegate is discarded");
    assertSame(second, manager.create(SECOND, aware), "the other container of the delegate stays cached");
  }

  private static CurrentDescriptions2.ResourceSetAware contextAware(final CurrentDescriptions2 build) {
    CurrentDescriptions2.ResourceSetAware aware = new CurrentDescriptions2.ResourceSetAware();
    aware.setContext((ResourceSet) build.getTarget());
    return aware;
  }

  /**
   * Exposes the protected container factory method, with two containers of one URI each.
   */
  private static final class TestContainerManager extends CachingStateBasedContainerManager {

    TestContainerManager() {
      setStateProvider(descriptions -> new TwoContainersState());
    }

    IContainer create(final String handle, final IResourceDescriptions descriptions) {
      return createContainer(handle, descriptions);
    }
  }

  /**
   * Container state with the two containers {@link #FIRST} and {@link #SECOND}.
   */
  private static final class TwoContainersState implements IAllContainersState {

    @Override
    public boolean isEmpty(final String containerHandle) {
      return getContainedURIs(containerHandle).isEmpty();
    }

    @Override
    public List<String> getVisibleContainerHandles(final String handle) {
      return List.of(FIRST, SECOND);
    }

    @Override
    public Collection<URI> getContainedURIs(final String containerHandle) {
      if (FIRST.equals(containerHandle)) {
        return Set.of(IN_FIRST);
      }
      return SECOND.equals(containerHandle) ? Set.of(IN_SECOND) : Set.of();
    }

    @Override
    public String getContainerHandle(final URI uri) {
      return IN_FIRST.equals(uri) ? FIRST : SECOND;
    }
  }

  /**
   * An empty index which can send change events, and which a resource set can hold as the index of its build.
   */
  private static final class EventSourceDescriptions extends IResourceDescriptions2.NullImpl implements IResourceDescription.Event.Source, Adapter {

    private final List<IResourceDescription.Event.Listener> listeners = new ArrayList<>();
    private Notifier target;

    @Override
    public boolean isAdapterForType(final Object type) {
      return CurrentDescriptions2.class.equals(type);
    }

    @Override
    public void notifyChanged(final Notification notification) {
      // The index does not react to changes of its resource set.
    }

    @Override
    public Notifier getTarget() {
      return target;
    }

    @Override
    public void setTarget(final Notifier newTarget) {
      target = newTarget;
    }

    @Override
    public void addListener(final IResourceDescription.Event.Listener listener) {
      listeners.add(listener);
    }

    @Override
    public void removeListener(final IResourceDescription.Event.Listener listener) {
      listeners.remove(listener);
    }

    @Override
    public void notifyListeners(final IResourceDescription.Event event) {
      for (IResourceDescription.Event.Listener listener : List.copyOf(listeners)) {
        listener.descriptionsChanged(event);
      }
    }

    void fireChanged(final URI uri) {
      IResourceDescription.Delta delta = mock(IResourceDescription.Delta.class);
      when(delta.getUri()).thenReturn(uri);
      notifyListeners(new ResourceDescriptionChangeEvent(List.of(delta)));
    }
  }

}
