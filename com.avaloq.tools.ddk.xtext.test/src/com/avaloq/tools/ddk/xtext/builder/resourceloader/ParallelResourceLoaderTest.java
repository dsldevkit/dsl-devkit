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
package com.avaloq.tools.ddk.xtext.builder.resourceloader;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;

import org.eclipse.core.resources.IProject;
import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.common.util.WrappedException;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.ecore.resource.impl.ResourceImpl;
import org.eclipse.emf.ecore.resource.impl.ResourceSetImpl;
import org.eclipse.emf.ecore.xmi.XMLResource;
import org.eclipse.xtext.builder.resourceloader.IResourceLoader.LoadOperation;
import org.eclipse.xtext.builder.resourceloader.IResourceLoader.LoadOperationException;
import org.eclipse.xtext.resource.IResourceServiceProvider;
import org.eclipse.xtext.resource.XtextPlatformResourceURIHandler;
import org.eclipse.xtext.resource.XtextResourceSet;
import org.eclipse.xtext.resource.impl.ResourceDescriptionsProvider;
import org.eclipse.xtext.resource.persistence.SourceLevelURIsAdapter;
import org.eclipse.xtext.ui.resource.IResourceSetProvider;
import org.eclipse.xtext.util.OnChangeEvictingCache;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.avaloq.tools.ddk.xtext.build.BuildPhases;
import com.avaloq.tools.ddk.xtext.resource.ResourceOnlyCacheAdapter;
import com.google.common.collect.Maps;
import com.google.common.util.concurrent.Uninterruptibles;
import com.google.inject.Guice;


/**
 * Tests for {@link ParallelResourceLoader}.
 */
@SuppressWarnings({"restriction", "nls"})
public class ParallelResourceLoaderTest {

  private static final URI SLOW_URI = URI.createURI("platform:/resource/project/slow.test");
  private static final URI OTHER_URI = URI.createURI("platform:/resource/project/other.test");
  private static final long TIMEOUT_MILLIS = 50;
  private static final long GENEROUS_TIMEOUT_MILLIS = TimeUnit.SECONDS.toMillis(10);
  private static final long SETTLE_MILLIS = 200;
  /** Unbounded result queue, and the synchronous hand-off used in production. */
  private static final int[] QUEUE_SIZES = {-1, 0};
  private static final String OTHER_OPTION = "other.option";
  private static final String LATE_OPTION = "late.option";
  private static final String NO_LOAD_AFTER_CANCEL = "no load may start after cancel";
  /** The executors of the load operations created by {@link #load}, to wait until their loads end. */
  private static final Map<LoadOperation, ExecutorService> EXECUTORS = Maps.newConcurrentMap();

  @AfterEach
  public void forgetExecutors() {
    EXECUTORS.clear();
  }

  @AfterEach
  public void clearPhaseTwoProperty() {
    System.clearProperty(ResourceOnlyCacheAdapter.PHASE_TWO_PROPERTY);
  }

  @Test
  public void timeoutAbandonsEveryOutstandingLoad() {
    for (int queueSize : QUEUE_SIZES) {
      CountDownLatch loadReleased = new CountDownLatch(1);
      Set<URI> loaded = ConcurrentHashMap.newKeySet();
      LoadOperation operation = load(List.of(SLOW_URI, OTHER_URI), queueSize, TIMEOUT_MILLIS, uri -> {
        loaded.add(uri);
        Uninterruptibles.awaitUninterruptibly(loadReleased);
        return new ResourceImpl(uri);
      });
      try {
        assertTimesOut(operation);
        assertFalse(operation.hasNext(), "one timeout must abandon all outstanding loads, not just one");

        loadReleased.countDown();
        Uninterruptibles.sleepUninterruptibly(SETTLE_MILLIS, TimeUnit.MILLISECONDS);
        assertFalse(loaded.contains(OTHER_URI), "queued loads must not start after the operation was abandoned");
      } finally {
        loadReleased.countDown();
        operation.cancel();
      }
    }
  }

  @Test
  public void interruptedWaitAbandonsEveryOutstandingLoad() {
    for (int queueSize : QUEUE_SIZES) {
      CountDownLatch loadReleased = new CountDownLatch(1);
      LoadOperation operation = load(List.of(SLOW_URI, OTHER_URI), queueSize, GENEROUS_TIMEOUT_MILLIS, uri -> {
        Uninterruptibles.awaitUninterruptibly(loadReleased);
        return new ResourceImpl(uri);
      });
      try {
        Thread.currentThread().interrupt();
        assertTimesOut(operation);
        assertTrue(Thread.interrupted(), "the interrupt must be preserved");
        assertFalse(operation.hasNext(), "an interrupted wait must abandon all outstanding loads, or the builder loops on it");
      } finally {
        Thread.interrupted();
        loadReleased.countDown();
        operation.cancel();
      }
    }
  }

  @Test
  public void failedLoadDoesNotAbandonTheOperation() {
    for (int queueSize : QUEUE_SIZES) {
      LoadOperation operation = load(List.of(SLOW_URI, OTHER_URI), queueSize, GENEROUS_TIMEOUT_MILLIS, uri -> {
        if (SLOW_URI.equals(uri)) {
          throw new WrappedException(new IOException("cannot read"));
        }
        return new ResourceImpl(uri);
      });
      try {
        LoadOperationException failure = assertThrows(LoadOperationException.class, operation::next);
        assertSame(SLOW_URI, failure.getUri());
        assertInstanceOf(IOException.class, failure.getCause());
        assertTrue(operation.hasNext(), "a failed load must not abandon the remaining loads");
        assertSame(OTHER_URI, operation.next().getResource().getURI());
      } finally {
        operation.cancel();
      }
    }
  }

  @Test
  public void resultWithinTimeoutIsDelivered() {
    for (int queueSize : QUEUE_SIZES) {
      LoadOperation operation = load(List.of(SLOW_URI), queueSize, GENEROUS_TIMEOUT_MILLIS, ResourceImpl::new);
      try {
        assertSame(SLOW_URI, operation.next().getResource().getURI());
        assertFalse(operation.hasNext(), "the single result has been delivered");
      } finally {
        operation.cancel();
      }
    }
  }

  @Test
  public void loadedResultsAreHandedOutInWorkloadOrder() throws InterruptedException {
    // four threads and a synchronous hand-off: eight positions after the results handed out, so all load before any is taken
    List<URI> uris = uris(8);
    for (int queueSize : QUEUE_SIZES) {
      LoadOperation operation = load(uris, queueSize, 4, GENEROUS_TIMEOUT_MILLIS, uri -> {
        // the earlier resources take longer, so the threads finish them out of workload order
        Uninterruptibles.sleepUninterruptibly(10L * (uris.size() - uris.indexOf(uri)), TimeUnit.MILLISECONDS);
        return new ResourceImpl(uri);
      });
      try {
        assertTrue(EXECUTORS.remove(operation).awaitTermination(GENEROUS_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS), "all loads must end before any result is taken");
        List<URI> handedOut = new ArrayList<>();
        while (operation.hasNext()) {
          handedOut.add(operation.next().getResource().getURI());
        }
        assertEquals(uris, handedOut, "results must be handed out in workload order, whatever order the threads finished in");
      } finally {
        operation.cancel();
      }
    }
  }

  @Test
  public void resultIsNotHeldBackForAnEarlierResourceStillLoading() {
    List<URI> uris = uris(2);
    CountDownLatch firstReleased = new CountDownLatch(1);
    LoadOperation operation = load(uris, 0, 2, GENEROUS_TIMEOUT_MILLIS, uri -> {
      if (uris.get(0).equals(uri)) {
        Uninterruptibles.awaitUninterruptibly(firstReleased);
      }
      return new ResourceImpl(uri);
    });
    try {
      assertSame(uris.get(1), operation.next().getResource().getURI(), "a loaded result must not wait for the resource before it");
      firstReleased.countDown();
      assertSame(uris.get(0), operation.next().getResource().getURI());
    } finally {
      firstReleased.countDown();
      operation.cancel();
    }
  }

  @Test
  public void loadsAheadOfTheResultsHandedOutAreBounded() {
    List<URI> uris = uris(10);
    Set<URI> loaded = ConcurrentHashMap.newKeySet();
    CountDownLatch fourLoaded = new CountDownLatch(4);
    CountDownLatch fiveLoaded = new CountDownLatch(5);
    // two threads and a synchronous hand-off: four positions after the results handed out
    LoadOperation operation = load(uris, 0, 2, GENEROUS_TIMEOUT_MILLIS, uri -> {
      loaded.add(uri);
      fourLoaded.countDown();
      fiveLoaded.countDown();
      return new ResourceImpl(uri);
    });
    try {
      assertAwaited(fourLoaded);
      // a load beyond the window would start right after these
      Uninterruptibles.sleepUninterruptibly(SETTLE_MILLIS, TimeUnit.MILLISECONDS);
      assertEquals(Set.copyOf(uris.subList(0, 4)), loaded, "loaded before any result is handed out");

      assertTrue(uris.subList(0, 4).contains(operation.next().getResource().getURI()));
      assertAwaited(fiveLoaded);
      Uninterruptibles.sleepUninterruptibly(SETTLE_MILLIS, TimeUnit.MILLISECONDS);
      assertEquals(Set.copyOf(uris.subList(0, 5)), loaded, "loaded after one result is handed out");

      assertEquals(Set.copyOf(uris.subList(5, 10)), Set.copyOf(operation.cancel()), "cancel must return the resources not loaded");
      Uninterruptibles.sleepUninterruptibly(SETTLE_MILLIS, TimeUnit.MILLISECONDS);
      assertEquals(5, loaded.size(), NO_LOAD_AFTER_CANCEL);
    } finally {
      operation.cancel();
    }
  }

  @Test
  public void onlyTheLoadsWithinTheWindowAreSubmitted() throws InterruptedException {
    List<URI> uris = uris(5);
    CountDownLatch firstStarted = new CountDownLatch(1);
    CountDownLatch firstReleased = new CountDownLatch(1);
    // one thread and a synchronous hand-off: two positions after the results handed out
    LoadOperation operation = load(uris, 0, 1, GENEROUS_TIMEOUT_MILLIS, uri -> {
      if (uris.get(0).equals(uri)) {
        firstStarted.countDown();
        Uninterruptibles.awaitUninterruptibly(firstReleased);
      }
      return new ResourceImpl(uri);
    });
    ThreadPoolExecutor executor = (ThreadPoolExecutor) EXECUTORS.get(operation);
    try {
      assertAwaited(firstStarted);
      assertEquals(1, executor.getQueue().size(), "only the window must be submitted, so that no thread waits for its turn");
      assertFalse(executor.isShutdown(), "the executor must take the loads submitted as results are handed out");

      firstReleased.countDown();
      List<URI> handedOut = new ArrayList<>();
      while (operation.hasNext()) {
        handedOut.add(operation.next().getResource().getURI());
      }
      assertEquals(uris, handedOut);
      assertTrue(executor.awaitTermination(GENEROUS_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS), "the executor must be shut down once the last load is submitted");
    } finally {
      firstReleased.countDown();
      operation.cancel();
    }
  }

  @Test
  public void loadsStayWithinTheWindowThroughoutTheOperation() {
    List<URI> uris = uris(40);
    Set<URI> taken = ConcurrentHashMap.newKeySet();
    List<String> violations = Collections.synchronizedList(new ArrayList<>());
    // two threads and a synchronous hand-off: four positions after the results handed out
    int window = 4;
    LoadOperation operation = load(uris, 0, 2, GENEROUS_TIMEOUT_MILLIS, uri -> {
      int index = uris.indexOf(uri);
      int handedOut = taken.size();
      // the next() in progress may already have moved the window, before the test counts its result
      if (index >= handedOut + 1 + window) {
        violations.add(index + " started after " + handedOut + " results");
      }
      // the threads finish out of workload order
      Uninterruptibles.sleepUninterruptibly(index % 3, TimeUnit.MILLISECONDS);
      return new ResourceImpl(uri);
    });
    try {
      while (operation.hasNext()) {
        taken.add(operation.next().getResource().getURI());
      }
      assertEquals(Set.copyOf(uris), taken, "every resource must be handed out once");
      assertEquals(List.of(), violations, "no load may start beyond the window");
    } finally {
      operation.cancel();
    }
  }

  @Test
  public void cancelReturnsExactlyTheLoadsNotStarted() throws InterruptedException {
    List<URI> uris = uris(5);
    Set<URI> loaded = ConcurrentHashMap.newKeySet();
    CountDownLatch firstStarted = new CountDownLatch(1);
    CountDownLatch firstReleased = new CountDownLatch(1);
    // one thread and a synchronous hand-off: the second load is queued in the executor, the others are not submitted yet
    LoadOperation operation = load(uris, 0, 1, GENEROUS_TIMEOUT_MILLIS, uri -> {
      loaded.add(uri);
      firstStarted.countDown();
      Uninterruptibles.awaitUninterruptibly(firstReleased);
      return new ResourceImpl(uri);
    });
    ExecutorService executor = EXECUTORS.get(operation);
    try {
      assertAwaited(firstStarted);
      assertEquals(uris.subList(1, 5), List.copyOf(operation.cancel()), "cancel must return the queued and the unsubmitted loads, in workload order");
      firstReleased.countDown();
      assertTrue(executor.awaitTermination(GENEROUS_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS));
      assertEquals(Set.of(uris.get(0)), loaded, NO_LOAD_AFTER_CANCEL);
    } finally {
      firstReleased.countDown();
      operation.cancel();
    }
  }

  @Test
  public void workerKeepsItsOwnUriHandlerWhenParentUsesTheStockHandler() {
    ResourceSet parent = new XtextResourceSet();
    parent.getLoadOptions().put(OTHER_OPTION, Boolean.TRUE);
    parent.getLoadOptions().put(ResourceDescriptionsProvider.NAMED_BUILDER_SCOPE, Boolean.TRUE);

    ResourceSet worker = workerResourceSet(parent, XtextResourceSet::new);

    Object handler = worker.getLoadOptions().get(XMLResource.OPTION_URI_HANDLER);
    assertNotSame(parent.getLoadOptions().get(XMLResource.OPTION_URI_HANDLER), handler, "workers must not share the parent's handler, which holds the base URI of the load in progress");
    assertSame(worker, assertInstanceOf(XtextPlatformResourceURIHandler.class, handler).getResourceSet(), "the worker's handler must be bound to the worker's resource set");
    assertSame(Boolean.TRUE, worker.getLoadOptions().get(OTHER_OPTION), "the other load options must still be copied");
    assertFalse(worker.getLoadOptions().containsKey(ResourceDescriptionsProvider.NAMED_BUILDER_SCOPE), "the builder scope option must still be removed");
  }

  @Test
  public void workerGetsTheParentUriHandlerWhenItIsNotTheStockHandler() {
    ResourceSet parent = new XtextResourceSet();
    XMLResource.URIHandler customHandler = mock(XMLResource.URIHandler.class);
    parent.getLoadOptions().put(XMLResource.OPTION_URI_HANDLER, customHandler);
    XMLResource.URIHandler customSubclassHandler = new XtextPlatformResourceURIHandler() {
    };

    assertSame(customHandler, workerResourceSet(parent, XtextResourceSet::new).getLoadOptions().get(XMLResource.OPTION_URI_HANDLER), "a handler set on the parent on purpose must reach the workers");

    parent.getLoadOptions().put(XMLResource.OPTION_URI_HANDLER, customSubclassHandler);
    assertSame(customSubclassHandler, workerResourceSet(parent, XtextResourceSet::new).getLoadOptions().get(XMLResource.OPTION_URI_HANDLER), "a subclass of the stock handler is not the stock handler");
  }

  @Test
  public void workerWithoutOwnUriHandlerGetsTheParentHandler() {
    ResourceSet parent = new XtextResourceSet();

    ResourceSet worker = workerResourceSet(parent, ResourceSetImpl::new);

    assertSame(parent.getLoadOptions().get(XMLResource.OPTION_URI_HANDLER), worker.getLoadOptions().get(XMLResource.OPTION_URI_HANDLER), "a worker with no handler of its own gets the parent's");
  }

  @Test
  public void workerGetsTheOptionsTheParentHadWhenTheOperationWasCreated() {
    ResourceSet parent = new XtextResourceSet();
    parent.getLoadOptions().put(OTHER_OPTION, Boolean.TRUE);

    ResourceSet worker = workerResourceSet(parent, () -> {
      // the builder changes the parent's options while the workers start
      parent.getLoadOptions().put(LATE_OPTION, Boolean.TRUE);
      return new XtextResourceSet();
    });

    assertSame(Boolean.TRUE, worker.getLoadOptions().get(OTHER_OPTION), "the options set before the operation was created must be copied");
    assertFalse(worker.getLoadOptions().containsKey(LATE_OPTION), "workers must not read the parent's options while the builder changes them");
  }

  @Test
  public void workerGetsThePhaseTwoInstallerOfTheParent() {
    ResourceSet parent = new XtextResourceSet();
    ResourceOnlyCacheAdapter.PhaseTwoInstaller.addTo(parent);

    Resource loaded = loadedResource(parent);

    assertTrue(ResourceOnlyCacheAdapter.PhaseTwoInstaller.isInstalled(loaded.getResourceSet()), "workers must install the adapter as the parent does");
    assertInstanceOf(ResourceOnlyCacheAdapter.class, new OnChangeEvictingCache().getOrCreate(loaded), "resources loaded by workers must get the resource-only adapter");
  }

  @Test
  public void workerOfAParentWithoutPhaseTwoInstallerKeepsTheXtextCacheAdapter() {
    Resource loaded = loadedResource(new XtextResourceSet());

    assertFalse(ResourceOnlyCacheAdapter.PhaseTwoInstaller.isInstalled(loaded.getResourceSet()));
    assertFalse(new OnChangeEvictingCache().getOrCreate(loaded) instanceof ResourceOnlyCacheAdapter);
  }

  @Test
  public void workerOfAnIndexingParentDoesNotInstallTheResourceOnlyAdapter() {
    ResourceSet parent = new XtextResourceSet();
    ResourceOnlyCacheAdapter.PhaseTwoInstaller.addTo(parent);
    BuildPhases.setIndexing(parent, true);

    Resource loaded = loadedResource(parent);

    assertFalse(new OnChangeEvictingCache().getOrCreate(loaded) instanceof ResourceOnlyCacheAdapter, "the first build phase must be unchanged");
  }

  @Test
  public void workerDoesNotGetThePhaseTwoInstallerIfDisabled() {
    ResourceSet parent = new XtextResourceSet();
    ResourceOnlyCacheAdapter.PhaseTwoInstaller.addTo(parent);
    System.setProperty(ResourceOnlyCacheAdapter.PHASE_TWO_PROPERTY, "false");

    Resource loaded = loadedResource(parent);

    assertFalse(ResourceOnlyCacheAdapter.PhaseTwoInstaller.isInstalled(loaded.getResourceSet()));
    assertFalse(new OnChangeEvictingCache().getOrCreate(loaded) instanceof ResourceOnlyCacheAdapter);
  }

  /**
   * Loads one resource into the worker's resource set, as the linker of the second build phase does, and returns it.
   *
   * @param parent
   *          the parent resource set, must not be {@code null}
   * @return the loaded resource, in the worker's resource set, never {@code null}
   */
  private static Resource loadedResource(final ResourceSet parent) {
    AtomicReference<Resource> loaded = new AtomicReference<>();
    LoadOperation operation = load(parent, XtextResourceSet::new, List.of(SLOW_URI), -1, GENEROUS_TIMEOUT_MILLIS, (uri, localResourceSet) -> {
      Resource resource = new ResourceImpl(uri);
      localResourceSet.getResources().add(resource);
      loaded.set(resource);
      return resource;
    });
    try {
      operation.next();
      return loaded.get();
    } finally {
      operation.cancel();
    }
  }

  @Test
  public void workerGetsTheParentSourceLevelUris() {
    ResourceSet parent = new XtextResourceSet();
    SourceLevelURIsAdapter.setSourceLevelUris(parent, Set.of(SLOW_URI));

    ResourceSet worker = workerResourceSet(parent, XtextResourceSet::new);

    assertEquals(Set.of(SLOW_URI), SourceLevelURIsAdapter.findInstalledAdapter(worker).getSourceLevelURIs(), "workers must load the same resources from source as the parent");
  }

  @Test
  public void workerOfAParentWithoutSourceLevelUrisHasNone() {
    ResourceSet worker = workerResourceSet(new XtextResourceSet(), XtextResourceSet::new);

    assertNull(SourceLevelURIsAdapter.findInstalledAdapter(worker), "without source level URIs the worker loads from source, as the parent does");
  }

  @Test
  public void workerOfAParentWithUnsetSourceLevelUrisHasNone() {
    ResourceSet parent = new XtextResourceSet();
    SourceLevelURIsAdapter unset = mock(SourceLevelURIsAdapter.class);
    when(unset.getSourceLevelURIs()).thenReturn(null);
    parent.eAdapters().add(unset);

    assertNull(SourceLevelURIsAdapter.findInstalledAdapter(workerResourceSet(parent, XtextResourceSet::new)), "an adapter without URIs must not fail the load operation");
  }

  /**
   * Loads one resource and returns the resource set of the worker that loaded it.
   *
   * @param parent
   *          the parent resource set, must not be {@code null}
   * @param workerResourceSets
   *          creates the worker resource sets, must not be {@code null}
   * @return the worker's resource set, never {@code null}
   */
  private static ResourceSet workerResourceSet(final ResourceSet parent, final Supplier<ResourceSet> workerResourceSets) {
    AtomicReference<ResourceSet> worker = new AtomicReference<>();
    LoadOperation operation = loadAsIs(parent, workerResourceSets, List.of(SLOW_URI), -1, 1, GENEROUS_TIMEOUT_MILLIS, (uri, localResourceSet) -> {
      worker.set(localResourceSet);
      return new ResourceImpl(uri);
    });
    try {
      operation.next();
      return worker.get();
    } finally {
      operation.cancel();
    }
  }

  private static List<URI> uris(final int count) {
    List<URI> uris = new ArrayList<>();
    for (int i = 0; i < count; i++) {
      uris.add(URI.createURI("platform:/resource/project/resource" + i + ".test"));
    }
    return uris;
  }

  private static LoadOperation load(final List<URI> uris, final int queueSize, final long timeoutMillis, final Function<URI, Resource> loadFunction) {
    return load(uris, queueSize, 1, timeoutMillis, loadFunction);
  }

  private static LoadOperation load(final List<URI> uris, final int queueSize, final int nThreads, final long timeoutMillis, final Function<URI, Resource> loadFunction) {
    return load(new ResourceSetImpl(), ResourceSetImpl::new, uris, queueSize, nThreads, timeoutMillis, (uri, localResourceSet) -> loadFunction.apply(uri));
  }

  private static LoadOperation load(final ResourceSet parent, final Supplier<ResourceSet> workerResourceSets, final List<URI> uris, final int queueSize, final long timeoutMillis, final BiFunction<URI, ResourceSet, Resource> loadFunction) {
    return load(parent, workerResourceSets, uris, queueSize, 1, timeoutMillis, loadFunction);
  }

  private static LoadOperation load(final ResourceSet parent, final Supplier<ResourceSet> workerResourceSets, final List<URI> uris, final int queueSize, final int nThreads, final long timeoutMillis, final BiFunction<URI, ResourceSet, Resource> loadFunction) {
    SourceLevelURIsAdapter.setSourceLevelUris(parent, Collections.emptySet());
    return loadAsIs(parent, workerResourceSets, uris, queueSize, nThreads, timeoutMillis, loadFunction);
  }

  private static LoadOperation loadAsIs(final ResourceSet parent, final Supplier<ResourceSet> workerResourceSets, final List<URI> uris, final int queueSize, final int nThreads, final long timeoutMillis, final BiFunction<URI, ResourceSet, Resource> loadFunction) {
    ParallelResourceLoader loader = new TestLoader(resourceSetProvider(workerResourceSets), nThreads, queueSize, loadFunction);
    IResourceServiceProvider.Registry registry = mock(IResourceServiceProvider.Registry.class);
    Guice.createInjector(binder -> binder.bind(IResourceServiceProvider.Registry.class).toInstance(registry)).injectMembers(loader);
    loader.setTimeout(timeoutMillis, TimeUnit.MILLISECONDS);

    LoadOperation operation = loader.create(parent, null);
    operation.load(uris);
    return operation;
  }

  private static void assertTimesOut(final LoadOperation operation) {
    LoadOperationException timeout = assertThrows(LoadOperationException.class, operation::next);
    assertInstanceOf(TimeoutException.class, timeout.getCause());
  }

  private static void assertAwaited(final CountDownLatch loads) {
    assertTrue(Uninterruptibles.awaitUninterruptibly(loads, GENEROUS_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS), "the expected loads did not happen");
  }

  private static IResourceSetProvider resourceSetProvider(final Supplier<ResourceSet> workerResourceSets) {
    IResourceSetProvider provider = mock(IResourceSetProvider.class);
    when(provider.get(any())).thenAnswer(invocation -> workerResourceSets.get());
    return provider;
  }

  /**
   * Loads with a given function, and records the executor of each load operation in {@link #EXECUTORS}.
   */
  private static final class TestLoader extends ParallelResourceLoader {

    private final BiFunction<URI, ResourceSet, Resource> loadFunction;

    TestLoader(final IResourceSetProvider resourceSetProvider, final int nThreads, final int queueSize, final BiFunction<URI, ResourceSet, Resource> loadFunction) {
      super(resourceSetProvider, new Sorter.NoSorting(), nThreads, queueSize);
      this.loadFunction = loadFunction;
    }

    @Override
    public LoadOperation create(final ResourceSet parent, final IProject project) {
      ParallelLoadOperation operation = new ParallelLoadOperation(parent, project);
      LoadOperation checked = new CheckedLoadOperation(operation);
      EXECUTORS.put(checked, operation.getExecutor());
      return checked;
    }

    @Override
    protected Resource loadResource(final URI uri, final ResourceSet localResourceSet, final ResourceSet parentResourceSet) {
      return loadFunction.apply(uri, localResourceSet);
    }
  }

}
