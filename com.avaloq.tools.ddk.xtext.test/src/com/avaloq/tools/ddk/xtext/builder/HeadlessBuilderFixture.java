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

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.IWorkspace;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.ecore.resource.impl.ResourceFactoryRegistryImpl;
import org.eclipse.xtext.builder.builderState.IBuilderState;
import org.eclipse.xtext.builder.builderState.IMarkerUpdater;
import org.eclipse.xtext.builder.builderState.PersistedStateProvider;
import org.eclipse.xtext.builder.clustering.ClusteringBuilderState;
import org.eclipse.xtext.builder.debug.IBuildLogger;
import org.eclipse.xtext.builder.impl.BuildData;
import org.eclipse.xtext.builder.impl.QueuedBuildData;
import org.eclipse.xtext.builder.impl.ToBeBuilt;
import org.eclipse.xtext.builder.resourceloader.IResourceLoader;
import org.eclipse.xtext.resource.IContainer;
import org.eclipse.xtext.resource.IResourceDescription.Delta;
import org.eclipse.xtext.resource.IResourceDescriptions;
import org.eclipse.xtext.resource.IResourceFactory;
import org.eclipse.xtext.resource.IResourceServiceProvider;
import org.eclipse.xtext.resource.XtextResourceSet;
import org.eclipse.xtext.resource.containers.IAllContainersState;
import org.eclipse.xtext.resource.impl.ResourceDescriptionsData;
import org.eclipse.xtext.resource.impl.ResourceDescriptionsProvider;
import org.eclipse.xtext.resource.impl.ResourceServiceProviderRegistryImpl;
import org.eclipse.xtext.scoping.IGlobalScopeProvider;
import org.eclipse.xtext.scoping.impl.DefaultGlobalScopeProvider;
import org.eclipse.xtext.ui.resource.IResourceSetProvider;
import org.eclipse.xtext.ui.resource.IStorage2UriMapper;

import com.avaloq.tools.ddk.xtext.build.BuildPhases;
import com.avaloq.tools.ddk.xtext.builder.InMemorySources.Reader;
import com.avaloq.tools.ddk.xtext.builder.resourceloader.ResourceLoaderProviders;
import com.avaloq.tools.ddk.xtext.formatter.FormatterTestLanguageRuntimeModule;
import com.avaloq.tools.ddk.xtext.layered.DefaultXtextTargetPlatform;
import com.avaloq.tools.ddk.xtext.layered.IXtextTargetPlatform;
import com.avaloq.tools.ddk.xtext.resource.extensions.DelegatingResourceDescriptionsData;
import com.avaloq.tools.ddk.xtext.resource.extensions.IResourceDescriptionsData;
import com.google.inject.AbstractModule;
import com.google.inject.Guice;
import com.google.inject.Injector;
import com.google.inject.Module;
import com.google.inject.name.Names;
import com.google.inject.util.Modules;


/**
 * A {@link MonitoredClusteringBuilderState} as a consumer without a workbench runs it: created by a plain Guice injector and building sources kept in memory.
 * <p>
 * The target platform has no binary model store, so the builder state never stores binary resources and its binary storage executor never starts a thread.
 * </p>
 */
@SuppressWarnings({"restriction", "nls"})
public final class HeadlessBuilderFixture {

  /** The file extension of the language of the sources. */
  public static final String FILE_EXTENSION = "mydsl";

  /** Without a project name the builder state never asks the workspace; with one, {@code ClusteringBuilderState.getBuiltProject} asks it in every build. */
  private static final String NO_PROJECT = "";
  private static final String SOURCE_PROJECT = "corpus";
  private static final Runnable NO_REBUILD = () -> {
  };
  /** {@link ResourceLoaderProviders#getParallelLoader(int)} ignores its argument and derives the degree from the number of processors. */
  private static final int IGNORED_DEGREE = 0;
  private static final List<String> ENGINE_THREAD_NAMES = List.of("parallel-load-operation-", "binary-storage-executor-", "builder-watchdog");
  private static final long THREAD_END_NANOS = TimeUnit.SECONDS.toNanos(10);

  private final InMemorySources sources = new InMemorySources(SOURCE_PROJECT, this::currentReader);
  private final WorkspacePlaceholdersModule placeholders = new WorkspacePlaceholdersModule(this::newLoaderResourceSet);
  private final IStorage2UriMapper queueStorage2UriMapper = mock(IStorage2UriMapper.class);
  private final QueuedBuildData queuedBuildData = new QueuedBuildData(queueStorage2UriMapper);
  private final Language language;
  private final EngineModule engine;
  private final Injector injector;
  private final MonitoredClusteringBuilderState builderState;

  /**
   * Creates a builder state for a language with the bindings of {@link Language}.
   *
   * @param overrides
   *          modules which replace bindings of {@link WorkspacePlaceholdersModule} and {@link EngineModule}, must not be {@code null}
   */
  public HeadlessBuilderFixture(final Module... overrides) {
    this(List.of(), overrides);
  }

  private HeadlessBuilderFixture(final List<Module> languageOverrides, final Module... overrides) {
    language = new Language(sources, languageOverrides.toArray(Module[]::new));
    when(queueStorage2UriMapper.getStorages(any())).thenReturn(List.of());
    engine = new EngineModule(language.getRegistry());
    injector = Guice.createInjector(Modules.override(placeholders, engine).with(overrides));
    builderState = (MonitoredClusteringBuilderState) injector.getInstance(IBuilderState.class);
  }

  /**
   * Creates a builder state for a language with other bindings than those of {@link Language}.
   *
   * @param languageOverrides
   *          modules which replace bindings of the runtime module and of {@link BuilderScopeModule}, must not be {@code null}
   * @return the fixture, never {@code null}
   */
  public static HeadlessBuilderFixture withLanguage(final Module... languageOverrides) {
    return new HeadlessBuilderFixture(List.of(languageOverrides));
  }

  public MonitoredClusteringBuilderState getBuilderState() {
    return builderState;
  }

  public Injector getInjector() {
    return injector;
  }

  public Language getLanguage() {
    return language;
  }

  public InMemorySources getSources() {
    return sources;
  }

  public WorkspacePlaceholdersModule getPlaceholders() {
    return placeholders;
  }

  public RecordingTargetPlatform getTargetPlatform() {
    return engine.getTargetPlatform();
  }

  /**
   * Returns the mapper of the queue of the builds, which is not the one bound for the builder state.
   *
   * @return the Mockito mock, never {@code null}
   */
  public IStorage2UriMapper getQueueStorage2UriMapper() {
    return queueStorage2UriMapper;
  }

  /**
   * Runs a build the way the Xtext builder does: a fresh resource set in builder scope and the queue shared by all builds.
   *
   * @param toBeUpdated
   *          the URIs of the new or changed sources, must not be {@code null}
   * @param toBeDeleted
   *          the URIs of the deleted sources, must not be {@code null}
   * @return the deltas the builder state returns, never {@code null}
   */
  public List<Delta> build(final Collection<URI> toBeUpdated, final Collection<URI> toBeDeleted) {
    ToBeBuilt toBeBuilt = new ToBeBuilt();
    toBeBuilt.getToBeUpdated().addAll(toBeUpdated);
    toBeBuilt.getToBeDeleted().addAll(toBeDeleted);
    ResourceSet resourceSet = newResourceSet();
    resourceSet.getLoadOptions().put(ResourceDescriptionsProvider.NAMED_BUILDER_SCOPE, Boolean.TRUE);
    BuildData buildData = new BuildData(NO_PROJECT, resourceSet, toBeBuilt, queuedBuildData, false, NO_REBUILD);
    return builderState.update(buildData, new NullProgressMonitor());
  }

  /**
   * Whether no URI is left in the queue of the builder.
   *
   * @return {@code true} if the queue is empty
   */
  public boolean isQueueEmpty() {
    return queuedBuildData.getQueue(NO_PROJECT).isEmpty();
  }

  /**
   * Creates a resource set for a build, which reads the sources in memory and gets the resource factory of the language from the registry of the fixture.
   *
   * @return the resource set, never {@code null}
   */
  public XtextResourceSet newResourceSet() {
    XtextResourceSet resourceSet = newLoaderResourceSet();
    resourceSet.getURIConverter().getURIHandlers().add(0, sources);
    return resourceSet;
  }

  /**
   * Creates a resource set for a resource loader, which cannot read the sources in memory unless the loader gives it the URI converter of the build.
   *
   * @return the resource set, never {@code null}
   */
  private XtextResourceSet newLoaderResourceSet() {
    XtextResourceSet resourceSet = new XtextResourceSet();
    resourceSet.setResourceFactoryRegistry(language.getResourceFactories());
    return resourceSet;
  }

  /**
   * Tells what reads on the calling thread: a resource loader, in the build phase of the resource set it got for that thread, or something else.
   *
   * @return the kind of reader, never {@code null}
   */
  private Reader currentReader() {
    ResourceSet resourceSet = placeholders.getResourceSetProvider().getResourceSet(Thread.currentThread());
    if (resourceSet == null) {
      return Reader.OTHER;
    }
    return BuildPhases.isIndexing(resourceSet) ? Reader.INDEXING_LOADER : Reader.LINKING_LOADER;
  }

  /**
   * Returns the live threads which carry a name of the build engine: resource loaders, binary storage and watchdogs.
   *
   * @return the threads, never {@code null}
   */
  public static Set<Thread> liveEngineThreads() {
    Set<Thread> threads = new HashSet<>();
    for (Thread thread : Thread.getAllStackTraces().keySet()) {
      if (thread.isAlive() && ENGINE_THREAD_NAMES.stream().anyMatch(thread.getName()::startsWith)) {
        threads.add(thread);
      }
    }
    return threads;
  }

  /**
   * Waits for the given threads to end, all of them within one time limit.
   *
   * @param threads
   *          the threads to wait for, must not be {@code null}
   * @return the names of the threads which did not end, never {@code null}
   * @throws InterruptedException
   *           if the waiting thread is interrupted
   */
  public static Set<String> survivors(final Collection<Thread> threads) throws InterruptedException {
    long deadline = System.nanoTime() + THREAD_END_NANOS;
    Set<String> survivors = new TreeSet<>();
    for (Thread thread : threads) {
      long remainingMillis = TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime());
      if (remainingMillis > 0) {
        thread.join(remainingMillis);
      }
      if (thread.isAlive()) {
        survivors.add(thread.getName());
      }
    }
    return survivors;
  }

  /**
   * Placeholders for the services which the builder state, its Xtext base classes and the resource loaders inject and which a consumer without a workbench
   * has to bind in the injector of the builder: some have no default binding, the others a default which needs the workspace or the workbench.
   * <p>
   * Not in this list: {@code AbstractBuilderState.workspaceLockAccess}, which Guice creates without a binding; the {@link IStorage2UriMapper} of the
   * {@link QueuedBuildData} of the builds; and the {@link IAllContainersState.Provider} of each language, see {@link BuilderScopeModule}.
   * </p>
   */
  public static final class WorkspacePlaceholdersModule extends AbstractModule {

    private final IWorkspace workspace = mock(IWorkspace.class);
    private final IStorage2UriMapper storage2UriMapper = mock(IStorage2UriMapper.class);
    private final PersistedStateProvider persister = mock(PersistedStateProvider.class);
    private final IBuildLogger buildLogger = mock(IBuildLogger.class);
    private final RecordingMarkerUpdater markerUpdater = new RecordingMarkerUpdater();
    private final RecordingResourceSetProvider resourceSetProvider;

    /**
     * Creates the placeholders.
     *
     * @param resourceSets
     *          creates the resource sets the resource loaders load into, must not be {@code null}
     */
    public WorkspacePlaceholdersModule(final Supplier<? extends ResourceSet> resourceSets) {
      this.resourceSetProvider = new RecordingResourceSetProvider(resourceSets);
    }

    @Override
    protected void configure() {
      // AbstractBuilderState.workspace and ClusteringBuilderState.workspace: no default
      bind(IWorkspace.class).toInstance(workspace);
      // AbstractBuilderState.storage2UriMapper: no default
      bind(IStorage2UriMapper.class).toInstance(storage2UriMapper);
      // AbstractBuilderState.markerUpdater: the default, MarkerUpdaterImpl, injects an IStorage2UriMapper and writes the markers of workspace files
      bind(IMarkerUpdater.class).toInstance(markerUpdater);
      // AbstractBuilderState.persister: the default, EMFBasedPersister, injects the IWorkspace and saves the index with it
      bind(PersistedStateProvider.class).toInstance(persister);
      // ClusteringBuilderState.buildLogger: the default, XtextBuildConsole.Logger, writes to a console of the workbench
      bind(IBuildLogger.class).toInstance(buildLogger);
      // ResourceLoaderProviders.AbstractResourceLoaderProvider.resourceSetProvider: no default
      bind(IResourceSetProvider.class).toInstance(resourceSetProvider);
    }

    public IWorkspace getWorkspace() {
      return workspace;
    }

    public IStorage2UriMapper getStorage2UriMapper() {
      return storage2UriMapper;
    }

    public PersistedStateProvider getPersister() {
      return persister;
    }

    public IBuildLogger getBuildLogger() {
      return buildLogger;
    }

    public RecordingMarkerUpdater getMarkerUpdater() {
      return markerUpdater;
    }

    public RecordingResourceSetProvider getResourceSetProvider() {
      return resourceSetProvider;
    }
  }

  /**
   * The bindings of the engine which have no default or whose default is replaced, all to implementations that run without a workbench.
   */
  public static final class EngineModule extends AbstractModule {

    private final IResourceServiceProvider.Registry registry;
    private final RecordingTargetPlatform targetPlatform = new RecordingTargetPlatform();

    /**
     * Creates the module.
     *
     * @param registry
     *          the registry which knows the languages of the sources, must not be {@code null}
     */
    public EngineModule(final IResourceServiceProvider.Registry registry) {
      this.registry = registry;
    }

    public RecordingTargetPlatform getTargetPlatform() {
      return targetPlatform;
    }

    @Override
    protected void configure() {
      bind(IBuilderState.class).to(MonitoredClusteringBuilderState.class);
      // replaces the global registry, which MonitoredClusteringBuilderState.createOldStateResourceDescription still reads
      bind(IResourceServiceProvider.Registry.class).toInstance(registry);
      // replaces DefaultXtextTargetPlatform, which has the same index but does not record
      bind(IXtextTargetPlatform.class).toInstance(targetPlatform);
      bind(IResourceLoader.class).toProvider(ResourceLoaderProviders.getParallelLoader(IGNORED_DEGREE));
      bind(IResourceLoader.class).annotatedWith(Names.named(ClusteringBuilderState.RESOURCELOADER_GLOBAL_INDEX)).toProvider(ResourceLoaderProviders.getParallelLoader(IGNORED_DEGREE));
      bind(IResourceLoader.class).annotatedWith(Names.named(ClusteringBuilderState.RESOURCELOADER_CROSS_LINKING)).toProvider(ResourceLoaderProviders.getParallelLoader(IGNORED_DEGREE));
      bind(IBuildSorter.class).annotatedWith(Names.named(MonitoredClusteringBuilderState.PHASE_ONE_BUILD_SORTER)).to(IBuildSorter.NullBuildSorter.class);
      bind(IBuildSorter.class).annotatedWith(Names.named(MonitoredClusteringBuilderState.PHASE_TWO_BUILD_SORTER)).to(IBuildSorter.NullBuildSorter.class);
    }
  }

  /**
   * The language of the sources: the formatter test language with the bindings of {@link BuilderScopeModule}, in registries of its own. Without overrides it
   * has the resource and the resource description manager of Xtext, not those of a DDK language.
   */
  public static final class Language {

    private final IResourceServiceProvider.Registry registry = new ResourceServiceProviderRegistryImpl();
    private final Resource.Factory.Registry resourceFactories = new ResourceFactoryRegistryImpl();
    private final Injector injector;

    /**
     * Creates the language.
     *
     * @param sources
     *          the sources which make up the containers of the language, must not be {@code null}
     * @param overrides
     *          modules which replace bindings of the runtime module and of {@link BuilderScopeModule}, must not be {@code null}
     */
    public Language(final InMemorySources sources, final Module... overrides) {
      Module builderScope = Modules.override(new FormatterTestLanguageRuntimeModule()).with(new BuilderScopeModule(registry, sources));
      injector = Guice.createInjector(Modules.override(builderScope).with(overrides));
      registry.getExtensionToFactoryMap().put(FILE_EXTENSION, injector.getInstance(IResourceServiceProvider.class));
      resourceFactories.getExtensionToFactoryMap().put(FILE_EXTENSION, injector.getInstance(IResourceFactory.class));
    }

    public Injector getInjector() {
      return injector;
    }

    public IResourceServiceProvider.Registry getRegistry() {
      return registry;
    }

    public Resource.Factory.Registry getResourceFactories() {
      return resourceFactories;
    }
  }

  /**
   * What a language binds on top of its runtime module to take part in a build: these bindings live in the injector of each language, not in that of the
   * builder.
   */
  public static final class BuilderScopeModule extends AbstractModule {

    private final IResourceServiceProvider.Registry registry;
    private final IAllContainersState containersState;

    /**
     * Creates the module.
     *
     * @param registry
     *          the registry the language is registered in, must not be {@code null}
     * @param sources
     *          the sources which make up the containers, must not be {@code null}
     */
    public BuilderScopeModule(final IResourceServiceProvider.Registry registry, final InMemorySources sources) {
      this.registry = registry;
      this.containersState = new SourceContainersState(sources);
    }

    @Override
    protected void configure() {
      bind(IResourceServiceProvider.Registry.class).toInstance(registry);
      // DefaultLinkingService links through the index instead of import URIs, which is the default of the runtime module
      bind(IGlobalScopeProvider.class).to(DefaultGlobalScopeProvider.class);
      // ResourceDescriptionsProvider.builderScopeResourceDescriptions
      bind(IResourceDescriptions.class).annotatedWith(Names.named(ResourceDescriptionsProvider.NAMED_BUILDER_SCOPE)).to(CurrentDescriptions2.ResourceSetAware.class);
      // DefaultGlobalScopeProvider.containerManager and DefaultResourceDescriptionManager.containerManager
      bind(IContainer.Manager.class).to(CachingStateBasedContainerManager.class);
      // StateBasedContainerManager.stateProvider: a workspace-only service, which Eclipse derives from the projects of the workspace
      bind(IAllContainersState.Provider.class).toInstance(index -> containersState);
    }
  }

  /**
   * Container state with the project of the sources as its single container, which holds the sources that exist: like the state Eclipse derives from the
   * workspace, it does not depend on the content of the index.
   */
  private static final class SourceContainersState implements IAllContainersState {

    private final InMemorySources sources;

    SourceContainersState(final InMemorySources sources) {
      this.sources = sources;
    }

    @Override
    public boolean isEmpty(final String containerHandle) {
      return getContainedURIs(containerHandle).isEmpty();
    }

    @Override
    public List<String> getVisibleContainerHandles(final String handle) {
      return List.of(handle);
    }

    @Override
    public Collection<URI> getContainedURIs(final String containerHandle) {
      return sources.getProject().equals(containerHandle) ? sources.getUris() : Set.of();
    }

    @Override
    public String getContainerHandle(final URI uri) {
      return sources.canHandle(uri) ? sources.getProject() : null;
    }
  }

  /**
   * Resource set provider which records what the resource loaders ask it for and on which threads.
   */
  public static final class RecordingResourceSetProvider implements IResourceSetProvider {

    private final Supplier<? extends ResourceSet> resourceSets;
    private final List<IProject> projects = new CopyOnWriteArrayList<>();
    private final Map<Thread, ResourceSet> resourceSetsByThread = new ConcurrentHashMap<>();

    /**
     * Creates the provider.
     *
     * @param resourceSets
     *          creates the resource sets to provide, must not be {@code null}
     */
    public RecordingResourceSetProvider(final Supplier<? extends ResourceSet> resourceSets) {
      this.resourceSets = resourceSets;
    }

    @Override
    public ResourceSet get(final IProject project) {
      projects.add(project);
      ResourceSet resourceSet = resourceSets.get();
      resourceSetsByThread.put(Thread.currentThread(), resourceSet);
      return resourceSet;
    }

    /**
     * Returns the project of every call, in the order of the calls.
     *
     * @return a copy of the projects, with {@code null} for a call without a project, never {@code null}
     */
    public List<IProject> getProjects() {
      return new ArrayList<>(projects);
    }

    /**
     * Returns the threads which asked for a resource set.
     *
     * @return a copy of the threads, never {@code null}
     */
    public Set<Thread> getThreads() {
      return Set.copyOf(resourceSetsByThread.keySet());
    }

    /**
     * Returns the resource set the given thread asked for last.
     *
     * @param thread
     *          the thread, must not be {@code null}
     * @return the resource set, or {@code null} if the thread never asked for one
     */
    public ResourceSet getResourceSet(final Thread thread) {
      return resourceSetsByThread.get(thread);
    }
  }

  /**
   * Target platform with an index in memory and no stores, like the default one, which records the transactions the builder state runs on the index.
   */
  public static final class RecordingTargetPlatform extends DefaultXtextTargetPlatform {

    private final List<String> transactions = new CopyOnWriteArrayList<>();
    private final RecordingIndex index = new RecordingIndex(new ResourceDescriptionsData(List.of()), transactions);

    @Override
    public IResourceDescriptionsData getIResourceDescriptionsData() {
      return index;
    }

    /**
     * Returns the transaction calls on the index and on its copies since the last call of {@link #clear()}, in the order of the calls.
     *
     * @return a copy of the calls, never {@code null}
     */
    public List<String> getTransactions() {
      return new ArrayList<>(transactions);
    }

    /**
     * Forgets what was recorded.
     */
    public void clear() {
      transactions.clear();
    }
  }

  /**
   * Index which records the transaction calls on itself and on its copies.
   */
  private static final class RecordingIndex extends DelegatingResourceDescriptionsData {

    private final List<String> transactions;

    RecordingIndex(final ResourceDescriptionsData data, final List<String> transactions) {
      super(data);
      this.transactions = transactions;
    }

    @Override
    public ResourceDescriptionsData copy() {
      return new RecordingIndex(getDelegate().copy(), transactions);
    }

    @Override
    public void beginChanges() {
      transactions.add("begin");
    }

    @Override
    public void flushChanges() {
      transactions.add("flush");
    }

    @Override
    public void commitChanges() {
      transactions.add("commit");
    }

    @Override
    public void rollbackChanges() {
      transactions.add("rollback");
    }
  }

  /**
   * Marker updater which records what it is asked to update the markers for, in place of the validation a consumer runs there.
   */
  public static final class RecordingMarkerUpdater implements IMarkerUpdater {

    private final List<Delta> deltas = new CopyOnWriteArrayList<>();
    private final List<Delta> deltasWithoutResourceSet = new CopyOnWriteArrayList<>();
    private final Map<URI, Integer> errorCounts = new ConcurrentHashMap<>();
    private final AtomicBoolean cancelNextUpdate = new AtomicBoolean();

    @Override
    public void updateMarkers(final Delta delta, final ResourceSet resourceSet, final IProgressMonitor monitor) {
      deltas.add(delta);
      if (cancelNextUpdate.getAndSet(false)) {
        monitor.setCanceled(true);
      }
      if (resourceSet == null) {
        deltasWithoutResourceSet.add(delta);
        return;
      }
      Resource resource = resourceSet.getResource(delta.getUri(), false);
      if (resource != null) {
        errorCounts.put(delta.getUri(), resource.getErrors().size());
      }
    }

    /**
     * Makes the next call cancel the monitor of the running build, after it has recorded its delta.
     */
    public void cancelOnNextUpdate() {
      cancelNextUpdate.set(true);
    }

    /**
     * Returns the deltas recorded since the last call of {@link #clear()}, in the order of the calls.
     *
     * @return a copy of the deltas, never {@code null}
     */
    public List<Delta> getDeltas() {
      return new ArrayList<>(deltas);
    }

    /**
     * Returns those of {@link #getDeltas()} which came without a resource set.
     *
     * @return a copy of the deltas, never {@code null}
     */
    public List<Delta> getDeltasWithoutResourceSet() {
      return new ArrayList<>(deltasWithoutResourceSet);
    }

    /**
     * Returns the number of syntax and linking errors of each resource which was in the resource set when its markers were to be updated.
     *
     * @return a copy of the error counts by URI of the resource, never {@code null}
     */
    public Map<URI, Integer> getErrorCounts() {
      return new HashMap<>(errorCounts);
    }

    /**
     * Forgets what was recorded.
     */
    public void clear() {
      deltas.clear();
      deltasWithoutResourceSet.clear();
      errorCounts.clear();
    }
  }

}
