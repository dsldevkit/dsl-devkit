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
package com.avaloq.tools.ddk.xtext.builder.resourceloader;

import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.BitSet;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.eclipse.core.resources.IProject;
import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.common.util.WrappedException;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.ecore.xmi.XMLResource;
import org.eclipse.xtext.builder.resourceloader.AbstractResourceLoader;
import org.eclipse.xtext.resource.IResourceServiceProvider;
import org.eclipse.xtext.resource.XtextPlatformResourceURIHandler;
import org.eclipse.xtext.resource.impl.ResourceDescriptionsProvider;
import org.eclipse.xtext.resource.persistence.SourceLevelURIsAdapter;
import org.eclipse.xtext.ui.resource.IResourceSetProvider;
import org.eclipse.xtext.util.Triple;
import org.eclipse.xtext.util.Tuples;

import com.avaloq.tools.ddk.annotations.SuppressFBWarnings;
import com.avaloq.tools.ddk.tracing.ITraceSet;
import com.avaloq.tools.ddk.xtext.build.BuildPhases;
import com.avaloq.tools.ddk.xtext.builder.tracing.LoaderDequeueEvent;
import com.avaloq.tools.ddk.xtext.builder.tracing.ResourceLoadEvent;
import com.avaloq.tools.ddk.xtext.linking.ILazyLinkingResource2;
import com.avaloq.tools.ddk.xtext.resource.ResourceOnlyCacheAdapter;
import com.avaloq.tools.ddk.xtext.util.EmfResourceSetUtil;
import com.google.common.base.Joiner;
import com.google.common.collect.Lists;
import com.google.common.collect.Sets;
import com.google.common.util.concurrent.ThreadFactoryBuilder;
import com.google.inject.Binding;
import com.google.inject.Inject;
import com.google.inject.Injector;
import com.google.inject.Key;
import com.google.inject.name.Names;


/**
 * TODO: Delete once https://bugs.eclipse.org/bugs/show_bug.cgi?id=360445 is solved.
 */
public class ParallelResourceLoader extends AbstractResourceLoader {

  private static final long MAX_WAIT_TIME = TimeUnit.SECONDS.toMillis(300);
  private static final long SLOW_LOADING_TIME_DEFAULT = TimeUnit.SECONDS.toMillis(60);
  private static final String SLOW_LOADING_TIME_PROPERTY = "resourceloader.slowloadingtime"; //$NON-NLS-1$

  private static final Logger LOGGER = LogManager.getLogger(ParallelResourceLoader.class);

  private static final Key<Boolean> PARALLEL_LOADING_SUPPORT_KEY = Key.get(Boolean.class, Names.named(ILazyLinkingResource2.PARALLEL_LOADING_SUPPORT));

  @Inject
  private ITraceSet traceSet;

  @Inject
  private IResourceServiceProvider.Registry resourceServiceProviderRegistry;

  private final int nThreads;
  private final int queueSize;
  private long timeout;
  private final long slowLoadingTime;

  public ParallelResourceLoader(final IResourceSetProvider resourceSetProvider, final Sorter sorter, final int nThreads, final int queueSize) {
    super(resourceSetProvider, sorter);
    this.nThreads = nThreads;
    this.queueSize = queueSize;
    this.timeout = MAX_WAIT_TIME;
    this.slowLoadingTime = parseSlowLoadingTimeString(System.getProperty(SLOW_LOADING_TIME_PROPERTY));
  }

  private long parseSlowLoadingTimeString(final String slowLoadingTimeString) {
    try {
      return Long.parseLong(slowLoadingTimeString);
    } catch (NumberFormatException e) {
      if (slowLoadingTimeString != null) {
        LOGGER.warn(String.format("Slow loading timeout property '%s' is set to invalid value '%s'. Using default value of %d ms instead.", SLOW_LOADING_TIME_PROPERTY, slowLoadingTimeString, SLOW_LOADING_TIME_DEFAULT)); //$NON-NLS-1$
      }
      return SLOW_LOADING_TIME_DEFAULT;
    }
  }

  public long getTimeout() {
    return timeout;
  }

  /**
   * Sets the maximum timeout which should be waited for when calling {@link ParallelLoadOperation#next()}.
   *
   * @param time
   *          time
   * @param unit
   *          unit
   */
  public void setTimeout(final long time, final TimeUnit unit) {
    this.timeout = unit.toMillis(time);
  }

  public int getNThreads() {
    return nThreads;
  }

  @Override
  public LoadOperation create(final ResourceSet parent, final IProject project) {
    return new CheckedLoadOperation(new ParallelLoadOperation(parent, project));
  }

  @Override
  protected Resource loadResource(final URI uri, final ResourceSet localResourceSet, final ResourceSet parentResourceSet) {
    Resource resource = super.loadResource(uri, localResourceSet, parentResourceSet);
    if (localResourceSet.getResources().size() > 1) {
      for (Resource loadedResource : Lists.newArrayList(localResourceSet.getResources())) {
        if (loadedResource != null && !loadedResource.equals(resource)) {
          loadedResource.unload();
        }
      }
    }
    EmfResourceSetUtil.clearResourceSetWithoutNotifications(localResourceSet);
    return resource;
  }

  /**
   * Whether the given load option value is the URI handler that every {@link org.eclipse.xtext.resource.XtextResourceSet} registers by default.
   *
   * @param uriHandler
   *          value of {@link XMLResource#OPTION_URI_HANDLER}, may be {@code null}
   * @return {@code true} for the stock handler, {@code false} for any other handler including subclasses
   */
  private static boolean isStockUriHandler(final Object uriHandler) {
    return uriHandler != null && XtextPlatformResourceURIHandler.class.equals(uriHandler.getClass());
  }

  /**
   * Parallel load operation implementation.
   * <p>
   * The resources scheduled by {@link #startThreads()} are handed out in the order of the workload, which the builder sorts to build the resources a resource
   * depends on before it, as far as they are loaded: a result is never held back for a resource before it which is still being loaded. Only resources within a
   * window of positions after the number of results handed out are loaded, which bounds the loaded resources not handed out yet, as the result queue does
   * otherwise. Subclasses scheduling the loads themselves get the results as they come.
   * </p>
   */
  @SuppressWarnings("PMD.PublicMemberInNonPublicType") // Public methods needed for subclass access in other packages
  protected class ParallelLoadOperation implements LoadOperation {

    private final BlockingQueue<Triple<URI, Resource, Throwable>> resourceQueue;
    private final Set<URI> currentlyProcessedUris = Collections.synchronizedSet(Sets.newHashSetWithExpectedSize(getNThreads() * 2));
    private final ThreadLocal<ResourceSet> resourceSetProvider;
    private final ExecutorService executor;
    private final ResourceSet parent;
    private final long waitTime;

    private int toProcess;
    private Collection<URI> workload;
    /** The results in workload order, {@code null} unless the loads were scheduled by {@link #startThreads()}. */
    private InOrderResults inOrderResults;

    public ParallelLoadOperation(final ResourceSet parent, final IProject project) {
      this.parent = parent;
      this.resourceQueue = createResultQueue(queueSize);
      final boolean parentIsIndexing = BuildPhases.isIndexing(parent);
      // the resources loaded in the second build phase get the resource-only cache adapter if those of the parent do
      final boolean parentHasPhaseTwoInstaller = ResourceOnlyCacheAdapter.PhaseTwoInstaller.isInstalled(parent);
      final Set<URI> parentSourceLevelUris = SourceLevelURIsAdapter.findInstalledAdapter(parent).getSourceLevelURIs();
      // copied on the calling thread, which keeps changing the parent's options while the workers start
      final Map<Object, Object> inheritedOptions = new HashMap<>(parent.getLoadOptions());
      // we are not loading as part of a build
      inheritedOptions.remove(ResourceDescriptionsProvider.NAMED_BUILDER_SCOPE);
      // the stock handler keeps the base URI of the resource being loaded, so workers must not share the parent's
      final Object parentStockUriHandler = isStockUriHandler(inheritedOptions.get(XMLResource.OPTION_URI_HANDLER))
          ? inheritedOptions.remove(XMLResource.OPTION_URI_HANDLER)
          : null;
      this.resourceSetProvider = new ThreadLocal<ResourceSet>() {
        @Override
        protected ResourceSet initialValue() {
          ResourceSet resourceSet = getResourceSetProvider().get(project);
          BuildPhases.setIndexing(resourceSet, parentIsIndexing);
          if (parentHasPhaseTwoInstaller) {
            ResourceOnlyCacheAdapter.PhaseTwoInstaller.addTo(resourceSet);
          }
          SourceLevelURIsAdapter.setSourceLevelUrisWithoutCopy(resourceSet, parentSourceLevelUris);
          resourceSet.getLoadOptions().putAll(inheritedOptions);
          if (parentStockUriHandler != null) {
            resourceSet.getLoadOptions().putIfAbsent(XMLResource.OPTION_URI_HANDLER, parentStockUriHandler);
          }
          resourceSet.setURIConverter(parent.getURIConverter());
          return resourceSet;
        }
      };
      this.executor = Executors.newFixedThreadPool(nThreads, new ThreadFactoryBuilder().setNameFormat("parallel-load-operation-%d").build()); //$NON-NLS-1$
      this.waitTime = getTimeout();
    }

    public ExecutorService getExecutor() {
      return executor;
    }

    public Collection<URI> getWorkload() {
      return workload;
    }

    /**
     * Resource load job to load a single resource.
     */
    private class ResourceLoadJob implements Runnable {
      private final URI uri;
      private final int index;

      ResourceLoadJob(final URI uri, final int index) {
        this.uri = uri;
        this.index = index;
      }

      @Override
      public void run() {
        if (inOrderResults.awaitTurn(index)) {
          inOrderResults.put(index, load(uri));
        }
      }
    }

    @Override
    @SuppressFBWarnings("AT_NONATOMIC_OPERATIONS_ON_SHARED_VARIABLE")
    public LoadResult next() {
      try {
        traceSet.started(LoaderDequeueEvent.class);
        if (!hasNext()) {
          throw new NoSuchElementException("The resource queue is empty or the execution was cancelled."); //$NON-NLS-1$
        }
        Triple<URI, Resource, Throwable> result = null;
        try {
          result = inOrderResults != null ? inOrderResults.take(waitTime) : resourceQueue.poll(waitTime, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
        }
        if (result == null) {
          String currentUris;
          synchronized (currentlyProcessedUris) {
            currentUris = Joiner.on(", ").join(currentlyProcessedUris); //$NON-NLS-1$
          }
          // a timeout or interrupt cannot be attributed to a URI and a hung load would never finish, so abandon the whole operation
          cancel();
          throw new LoadOperationException(null, new TimeoutException(String.format("Resource load job didn't return a result after %d ms. Resources being currently loaded: %s. The remaining loads are abandoned.", waitTime, currentUris))); //$NON-NLS-1$
        }
        toProcess--;

        URI uri = result.getFirst();
        Throwable throwable = result.getThird();

        if (throwable != null) { // rethrow errors in the main thread
          if (throwable instanceof WrappedException) {
            throw new LoadOperationException(uri, ((WrappedException) throwable).exception());
          } else if (throwable instanceof Exception) {
            throw new LoadOperationException(uri, (Exception) throwable);
          } else {
            throw (Error) throwable;
          }
        }
        Resource resource = result.getSecond();
        if (resource == null) {
          // null when parallel loading is not supported
          try {
            resource = parent.getResource(uri, true);
          } catch (WrappedException e) {
            throw new LoadOperationException(uri, e.exception()); // NOPMD PreserveStackTrace - intentional unwrap of WrappedException
            // CHECKSTYLE:OFF
          } catch (Exception e) {
            // CHECKSTYLE:ON
            throw new LoadOperationException(uri, e);
          }
        }
        return new LoadResult(resource, uri);
      } finally {
        traceSet.ended(LoaderDequeueEvent.class);
      }
    }

    @Override
    public boolean hasNext() {
      return toProcess > 0;
    }

    @Override
    @SuppressFBWarnings("AT_NONATOMIC_OPERATIONS_ON_SHARED_VARIABLE")
    public void load(final Collection<URI> uris) {
      toProcess += uris.size();
      workload = getSorter().sort(uris);
      startThreads();
    }

    /**
     * Start the threads. The results are handed out in the order of the workload, as far as they are loaded.
     * <p>
     * Subclasses overriding this method have to load the resources with {@link #loadResource(URI)}; the results are then handed out as they come. They must
     * not call this implementation as well, since the results of their loads are then not handed out.
     * </p>
     */
    protected void startThreads() {
      // the positions are taken by the loads in progress as well as by the results not handed out yet: with twice as many positions as threads, the threads
      // keep loading ahead while the builder processes a resource, so that the builder does not wait for a load each time it gets ahead
      List<URI> uris = List.copyOf(workload);
      inOrderResults = new InOrderResults(uris, queueSize < 0 ? Integer.MAX_VALUE : 2 * getNThreads() + queueSize);
      for (int index = 0; index < uris.size(); index++) {
        executor.execute(new ResourceLoadJob(uris.get(index), index));
      }
      executor.shutdown();
    }

    @Override
    @SuppressFBWarnings("AT_STALE_THREAD_WRITE_OF_PRIMITIVE")
    public Collection<URI> cancel() {
      toProcess = 0;
      if (inOrderResults != null) {
        // no load may start any more before the jobs are dropped, so that a job a thread has just taken cannot slip through
        Collection<URI> notStarted = inOrderResults.cancel();
        executor.shutdownNow();
        return notStarted;
      }
      // the jobs of subclasses scheduling the loads themselves are unknown
      executor.shutdownNow();
      return Lists.newArrayList();
    }

    /**
     * Load the {@link Resource} with the given {@link URI} and publish the load result to the result queue.
     * <p>
     * Only subclasses overriding {@link #startThreads()} call this method: the loads scheduled by {@link #startThreads()} do not, so overriding it does not
     * change them.
     * </p>
     *
     * @param uri
     *          the {@link URI} of the {@link Resource} to be loaded
     */
    protected void loadResource(final URI uri) {
      publishLoadResult(load(uri));
    }

    /**
     * Load the {@link Resource} with the given {@link URI}.
     *
     * @param uri
     *          the {@link URI} of the {@link Resource} to be loaded
     * @return the URI, the resource or {@code null} if parallel loading is not supported, and the failure or {@code null}, never {@code null}
     */
    private Triple<URI, Resource, Throwable> load(final URI uri) {
      Throwable exception = null;
      Resource resource = null;
      currentlyProcessedUris.add(uri);

      if (parallelLoadingSupported(uri)) {
        try {
          resource = doLoadResource(uri);
          // CHECKSTYLE:OFF
        } catch (Throwable t) {
          // CHECKSTYLE:ON
          exception = t;
        }
      }

      currentlyProcessedUris.remove(uri);
      return Tuples.create(uri, resource, exception);
    }

    private boolean parallelLoadingSupported(final URI uri) {
      IResourceServiceProvider resourceServiceProvider = resourceServiceProviderRegistry.getResourceServiceProvider(uri);
      if (resourceServiceProvider != null) {
        Binding<Boolean> supportBinding = resourceServiceProvider.get(Injector.class).getExistingBinding(PARALLEL_LOADING_SUPPORT_KEY);
        if (supportBinding != null) {
          return supportBinding.getProvider().get();
        }
      }
      return true;
    }

    /**
     * Load the {@link Resource} with the given {@link URI}. If this is too slow, report a warning.
     *
     * @param uri
     *          the {@link URI} of the {@link Resource} to be loaded
     * @return the loaded resource
     */
    private Resource doLoadResource(final URI uri) {
      final long startElapsed = System.currentTimeMillis();
      try {
        traceSet.started(ResourceLoadEvent.class, uri);
        ResourceSet localResourceSet = resourceSetProvider.get();
        return ParallelResourceLoader.this.loadResource(uri, localResourceSet, parent);
      } finally {
        traceSet.ended(ResourceLoadEvent.class);
        final long elapsedTime = System.currentTimeMillis() - startElapsed;
        if (elapsedTime > slowLoadingTime) {
          LOGGER.warn(String.format("Slow loading of source %s: %d ms", uri, elapsedTime)); //$NON-NLS-1$
        }
      }
    }

    /**
     * Publish the result of loading a {@link Resource}.
     *
     * @param result
     *          the result of resource loading
     */
    private void publishLoadResult(final Triple<URI, Resource, Throwable> result) {
      try {
        resourceQueue.put(result); // Block here if queue is full
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }
    }
  }

  /**
   * Creates the queue for the results of loads scheduled by subclasses.
   *
   * @param queueSize
   *          the queue size, -1 for an unbounded queue and 0 for a synchronous hand-off
   * @return the queue, never {@code null}
   */
  private static BlockingQueue<Triple<URI, Resource, Throwable>> createResultQueue(final int queueSize) {
    if (queueSize == -1) {
      return new LinkedBlockingQueue<>();
    } else if (queueSize == 0) {
      return new SynchronousQueue<>();
    }
    return new ArrayBlockingQueue<>(queueSize);
  }

  /**
   * Hands out the load results in the order of their positions in the workload, as far as they are loaded: the result with the lowest position is handed out,
   * without waiting for a result with a lower position still being loaded. A load may start only within a window of positions after the number of results
   * handed out. The loads are started in workload order, so a load can always start while no result is available.
   */
  private static final class InOrderResults {

    private final List<URI> workload;
    private final int window;
    private final NavigableMap<Integer, Triple<URI, Resource, Throwable>> results = new TreeMap<>();
    private final BitSet started = new BitSet();
    private int handedOut;
    private boolean cancelled;

    /**
     * Creates a new instance.
     *
     * @param workload
     *          the URIs to load, must not be {@code null}
     * @param window
     *          the number of positions after the number of results handed out that may be loaded, at least 1
     */
    InOrderResults(final List<URI> workload, final int window) {
      this.workload = workload;
      this.window = window;
    }

    /**
     * Waits until the load at the given position may start.
     *
     * @param index
     *          the position in the workload
     * @return {@code true} if the load may start, {@code false} if the operation was cancelled or the thread interrupted
     */
    synchronized boolean awaitTurn(final int index) {
      try {
        while (!cancelled && (long) index - handedOut >= window) {
          wait();
        }
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        return false;
      }
      if (cancelled) {
        return false;
      }
      started.set(index);
      return true;
    }

    /**
     * Publishes the result at the given position.
     *
     * @param index
     *          the position in the workload
     * @param result
     *          the load result, must not be {@code null}
     */
    synchronized void put(final int index, final Triple<URI, Resource, Throwable> result) {
      if (!cancelled) {
        results.put(index, result);
        notifyAll();
      }
    }

    /**
     * Takes the available result with the lowest position, waiting at most the given time for one.
     *
     * @param timeoutMillis
     *          the maximum time to wait in milliseconds
     * @return the result, or {@code null} if none is available in time
     * @throws InterruptedException
     *           if the thread is interrupted while waiting
     */
    synchronized Triple<URI, Resource, Throwable> take(final long timeoutMillis) throws InterruptedException {
      long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis);
      while (results.isEmpty()) {
        long remaining = deadline - System.nanoTime();
        if (remaining <= 0) {
          return null;
        }
        TimeUnit.NANOSECONDS.timedWait(this, remaining);
      }
      handedOut++;
      notifyAll();
      return results.pollFirstEntry().getValue();
    }

    /**
     * Cancels the loads which have not started yet; no load starts afterwards.
     *
     * @return the URIs of the loads which did not start, never {@code null}
     */
    synchronized Collection<URI> cancel() {
      cancelled = true;
      results.clear();
      notifyAll();
      List<URI> notStarted = Lists.newArrayList();
      for (int index = started.nextClearBit(0); index < workload.size(); index = started.nextClearBit(index + 1)) {
        notStarted.add(workload.get(index));
      }
      return notStarted;
    }
  }

}
