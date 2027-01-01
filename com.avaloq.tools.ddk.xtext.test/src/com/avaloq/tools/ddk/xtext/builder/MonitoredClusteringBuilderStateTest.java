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

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.core.runtime.OperationCanceledException;
import org.eclipse.emf.common.util.URI;
import org.eclipse.xtext.builder.builderState.IBuilderState;
import org.eclipse.xtext.naming.QualifiedName;
import org.eclipse.xtext.resource.IContainer;
import org.eclipse.xtext.resource.IEObjectDescription;
import org.eclipse.xtext.resource.IReferenceDescription;
import org.eclipse.xtext.resource.IResourceDescription;
import org.eclipse.xtext.resource.IResourceDescription.Delta;
import org.eclipse.xtext.resource.IResourceDescription.Event;
import org.eclipse.xtext.resource.IResourceDescriptions;
import org.eclipse.xtext.resource.IResourceServiceProvider;
import org.eclipse.xtext.ui.resource.IStorage2UriMapper;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInfo;
import org.junit.jupiter.api.Timeout;

import com.avaloq.tools.ddk.xtext.builder.HeadlessBuilderFixture.RecordingMarkerUpdater;
import com.avaloq.tools.ddk.xtext.builder.HeadlessBuilderFixture.RecordingResourceSetProvider;
import com.avaloq.tools.ddk.xtext.builder.HeadlessBuilderFixture.RecordingTargetPlatform;
import com.avaloq.tools.ddk.xtext.builder.HeadlessBuilderFixture.WorkspacePlaceholdersModule;
import com.avaloq.tools.ddk.xtext.builder.InMemorySources.Reader;
import com.avaloq.tools.ddk.xtext.formatter.formatterTestLanguage.FormatterTestLanguagePackage;
import com.avaloq.tools.ddk.xtext.resource.AbstractCachingResourceDescriptionManager;
import com.avaloq.tools.ddk.xtext.resource.extensions.IResourceDescriptions2.ReferenceMatchPolicy;
import com.google.common.collect.Iterables;
import com.google.inject.Singleton;


/**
 * Pins what a {@link MonitoredClusteringBuilderState} created by a plain Guice injector does today, without a workbench: the deltas it returns, the index it
 * leaves behind and the events it sends.
 * <p>
 * The corpus is four sources of the formatter test language: {@code b} refers to an object of {@code a}, {@code c} to one of {@code b}, and {@code d} stands
 * alone.
 * </p>
 * <p>
 * The language has the resource, the resource description manager and the deltas of Xtext; one test gives it the resource description manager of DDK. What
 * the builder state does for a language with the resource and the fingerprints of DDK ({@code LazyLinkingResource2}, {@code IFingerprintComputer}) and for a
 * target platform with stores is not pinned here. Neither are resources that fail to load, pending deltas, and the separate queues of several projects: all
 * sources share one queue.
 * </p>
 */
@SuppressWarnings({"restriction", "nls"})
@Timeout(MonitoredClusteringBuilderStateTest.TIMEOUT_SECONDS)
public class MonitoredClusteringBuilderStateTest {

  /** Far below the five minutes a resource loader waits for a load that never ends. */
  static final long TIMEOUT_SECONDS = 60;

  private static final String A_FILE = "a." + HeadlessBuilderFixture.FILE_EXTENSION;
  private static final String B_FILE = "b." + HeadlessBuilderFixture.FILE_EXTENSION;
  private static final String C_FILE = "c." + HeadlessBuilderFixture.FILE_EXTENSION;
  private static final String D_FILE = "d." + HeadlessBuilderFixture.FILE_EXTENSION;
  private static final String E_FILE = "e." + HeadlessBuilderFixture.FILE_EXTENSION;
  private static final String A_RENAMED = "test linewrap fqn alpha.Uno;";

  private static final QualifiedName ALPHA_ONE = QualifiedName.create("alpha", "One");
  private static final QualifiedName ALPHA_UNO = QualifiedName.create("alpha", "Uno");
  private static final QualifiedName BETA_TWO = QualifiedName.create("beta", "Two");
  private static final QualifiedName GAMMA_THREE = QualifiedName.create("gamma", "Three");
  private static final QualifiedName DELTA_FOUR = QualifiedName.create("delta", "Four");

  private static final String BEGIN = "begin";
  private static final String FLUSH = "flush";
  private static final String COMMIT = "commit";
  private static final String ROLLBACK = "rollback";
  private static final List<String> BUILD_TRANSACTION = List.of(BEGIN, FLUSH, FLUSH, COMMIT);
  private static final List<String> CLEAN_TRANSACTION = List.of(BEGIN, COMMIT);

  private static final String INDEX_KEPT = "the index keeps the entries it had before the build";

  /** Tag of the tests whose language has the resource description manager of DDK. */
  private static final String DDK_MANAGER = "ddk-manager";

  private static final Set<Thread> LOADER_THREADS = ConcurrentHashMap.newKeySet();
  private static Set<Thread> engineThreadsBefore;

  private final HeadlessBuilderFixture fixture;
  private final MonitoredClusteringBuilderState state;
  private final RecordingMarkerUpdater markerUpdater;
  private final RecordingResourceSetProvider resourceSetProvider;
  private final RecordingTargetPlatform targetPlatform;
  private final List<Event> events = new ArrayList<>();

  private final URI a;
  private final URI b;
  private final URI c;
  private final URI d;
  private final Set<URI> corpus;

  /**
   * Creates the fixture and the corpus: a test tagged {@value #DDK_MANAGER} gets a language with the resource description manager of DDK.
   *
   * @param testInfo
   *          the test to run, must not be {@code null}
   */
  public MonitoredClusteringBuilderStateTest(final TestInfo testInfo) {
    fixture = testInfo.getTags().contains(DDK_MANAGER)
        ? HeadlessBuilderFixture.withLanguage(binder -> binder.bind(IResourceDescription.Manager.class).to(RecordingCachingManager.class))
        : new HeadlessBuilderFixture();
    state = fixture.getBuilderState();
    markerUpdater = fixture.getPlaceholders().getMarkerUpdater();
    resourceSetProvider = fixture.getPlaceholders().getResourceSetProvider();
    targetPlatform = fixture.getTargetPlatform();
    a = fixture.getSources().write(A_FILE, "test linewrap fqn alpha.One;");
    b = fixture.getSources().write(B_FILE, "test linewrap fqn beta.Two; fqnref alpha.One;");
    c = fixture.getSources().write(C_FILE, "test linewrap fqn gamma.Three; fqnref beta.Two;");
    d = fixture.getSources().write(D_FILE, "test linewrap fqn delta.Four;");
    corpus = Set.of(a, b, c, d);
  }

  @BeforeAll
  public static void recordEngineThreads() {
    LOADER_THREADS.clear();
    engineThreadsBefore = HeadlessBuilderFixture.liveEngineThreads();
  }

  @AfterAll
  public static void noEngineThreadSurvives() throws InterruptedException {
    Set<Thread> namedThreads = HeadlessBuilderFixture.liveEngineThreads();
    namedThreads.removeAll(engineThreadsBefore);
    assertEquals(Set.of(), HeadlessBuilderFixture.survivors(LOADER_THREADS), "the threads of the resource loaders must end with the builds");
    assertEquals(Set.of(), HeadlessBuilderFixture.survivors(namedThreads), "threads with a name of the build engine must end with the builds");
  }

  @BeforeEach
  public void listen() {
    state.addListener(events::add);
  }

  @AfterEach
  public void collectLoaderThreads() {
    LOADER_THREADS.addAll(resourceSetProvider.getThreads());
  }

  @Test
  public void fullBuildIndexesEveryResource() {
    assertTrue(state.isEmpty(), "the index of a new builder state is empty");

    List<Delta> returned = fixture.build(corpus, Set.of());

    Map<URI, Delta> deltas = byUri(returned);
    assertEquals(corpus, deltas.keySet());
    for (Delta delta : returned) {
      assertAll(delta.getUri().toString(), //
          () -> assertNull(delta.getOld()), //
          () -> assertTrue(delta.haveEObjectDescriptionsChanged()), //
          () -> assertSame(delta.getNew(), state.getResourceDescription(delta.getUri()), "the index holds the description of the delta"));
    }
    assertAll(() -> assertEquals(corpus, state.getAllURIs()), //
        () -> assertEquals(corpusExports(), exportedObjects()), //
        () -> assertEquals(List.of(object(a, 0)), objectsNamed(ALPHA_ONE)), //
        () -> assertEquals(Map.of(), references(a)), //
        () -> assertEquals(Map.of(object(b, 1), object(a, 0)), references(b)), //
        () -> assertEquals(Map.of(object(c, 1), object(b, 0)), references(c)), //
        () -> assertEquals(Map.of(), references(d)), //
        () -> assertEquals(Set.of(ALPHA_ONE.toLowerCase()), importedNames(b)), //
        () -> assertEquals(Set.of(b), referencingResources(a)), //
        () -> assertEquals(Set.of(c), referencingResources(b)), //
        () -> assertEquals(Set.of(), referencingResources(d)), //
        () -> assertEquals(Set.copyOf(returned), Set.copyOf(markerUpdater.getDeltas()), "markers are updated once for every delta"), //
        () -> assertEquals(corpus.size(), markerUpdater.getDeltas().size()), //
        () -> assertEquals(List.of(), markerUpdater.getDeltasWithoutResourceSet()), //
        () -> assertEquals(Map.of(a, 0, b, 0, c, 0, d, 0), markerUpdater.getErrorCounts(), "each resource is in the resource set and linked when its markers are updated"), //
        () -> assertEquals(BUILD_TRANSACTION, targetPlatform.getTransactions()), //
        () -> assertTrue(fixture.isQueueEmpty(), "the build drains the queue"));
  }

  @Test
  public void resourceLoadersReadTheSourcesOnThreadsOfTheirOwn() {
    buildCorpus();

    Set<Thread> loaderThreads = resourceSetProvider.getThreads();
    assertAll(() -> assertEquals(Collections.singleton(null), new HashSet<>(resourceSetProvider.getProjects()), "resource sets are asked for without a project"), //
        () -> assertFalse(loaderThreads.isEmpty(), "the resource loaders work on threads of their own"), //
        () -> assertFalse(loaderThreads.contains(Thread.currentThread()), "the thread of the build asks for no resource set"));
    for (URI uri : corpus) {
      assertAll(uri.toString(), //
          () -> assertFalse(fixture.getSources().getReaders(uri, Reader.INDEXING_LOADER).isEmpty(), "is read by a thread of a resource loader in the indexing phase"), //
          () -> assertFalse(fixture.getSources().getReaders(uri, Reader.LINKING_LOADER).isEmpty(), "is read by a thread of a resource loader in the linking phase"));
    }
  }

  @Test
  public void renamedExportRebuildsItsReferrers() {
    buildCorpus();
    Map<URI, IResourceDescription> before = descriptions();
    fixture.getSources().write(A_FILE, A_RENAMED);

    List<Delta> returned = fixture.build(Set.of(a), Set.of());

    Map<URI, Delta> deltas = byUri(returned);
    assertEquals(Set.of(a, b), deltas.keySet(), "the renamed source and its referrer, but neither the referrer of the referrer nor the unrelated source");
    Delta renamed = deltas.get(a);
    Delta referrer = deltas.get(b);
    assertAll(() -> assertEquals(Set.of(ALPHA_ONE), names(renamed.getOld())), //
        () -> assertEquals(Set.of(ALPHA_UNO), names(renamed.getNew())), //
        () -> assertTrue(renamed.haveEObjectDescriptionsChanged()), //
        () -> assertEquals(Set.of(BETA_TWO), names(referrer.getOld())), //
        () -> assertEquals(Set.of(BETA_TWO), names(referrer.getNew())), //
        () -> assertFalse(referrer.haveEObjectDescriptionsChanged()), //
        () -> assertNotSame(before.get(b), referrer.getOld(), "the old side of a delta is a copy of the index entry"), //
        () -> assertEquals(List.of(), list(referrer.getOld().getReferenceDescriptions()), "which carries the exported objects only"), //
        () -> assertSame(renamed.getNew(), state.getResourceDescription(a)), //
        () -> assertSame(referrer.getNew(), state.getResourceDescription(b)), //
        () -> assertSame(before.get(c), state.getResourceDescription(c)), //
        () -> assertSame(before.get(d), state.getResourceDescription(d)), //
        () -> assertEquals(Map.of(ALPHA_UNO, object(a, 0), BETA_TWO, object(b, 0), GAMMA_THREE, object(c, 0), DELTA_FOUR, object(d, 0)), exportedObjects()), //
        () -> assertEquals(List.of(), objectsNamed(ALPHA_ONE)), //
        () -> assertEquals(Map.of(), references(b), "the reference to the old name no longer resolves"), //
        () -> assertEquals(Set.of(ALPHA_ONE.toLowerCase()), importedNames(b)), //
        () -> assertEquals(Set.of(), referencingResources(a)), //
        () -> assertEquals(List.of(returned), eventDeltas()), //
        () -> assertEquals(List.of(renamed, referrer), markerUpdater.getDeltas()), //
        () -> assertEquals(Map.of(a, 0, b, 1), markerUpdater.getErrorCounts()), //
        () -> assertEquals(BUILD_TRANSACTION, targetPlatform.getTransactions()), //
        () -> assertTrue(fixture.isQueueEmpty()));
  }

  @Test
  public void newExportRebuildsTheSourceWhichImportsItsName() {
    buildCorpus();
    fixture.getSources().write(A_FILE, A_RENAMED);
    fixture.build(Set.of(a), Set.of());
    assertAll("the rename leaves the reference of b open", //
        () -> assertEquals(Map.of(), references(b)), //
        () -> assertEquals(Set.of(ALPHA_ONE.toLowerCase()), importedNames(b)), //
        () -> assertEquals(Map.of(a, 0, b, 1), markerUpdater.getErrorCounts()));
    clearRecordings();
    Map<URI, IResourceDescription> before = descriptions();
    URI e = fixture.getSources().write(E_FILE, "test linewrap fqn alpha.One;");

    List<Delta> returned = fixture.build(Set.of(e), Set.of());

    Map<URI, Delta> deltas = byUri(returned);
    assertEquals(Set.of(e, b), deltas.keySet(), "the new source and the source with an open reference to its name, found through its imported names");
    Delta added = deltas.get(e);
    Delta importer = deltas.get(b);
    assertAll(() -> assertNull(added.getOld()), //
        () -> assertEquals(Set.of(ALPHA_ONE), names(added.getNew())), //
        () -> assertTrue(added.haveEObjectDescriptionsChanged()), //
        () -> assertEquals(Set.of(BETA_TWO), names(importer.getOld())), //
        () -> assertEquals(Set.of(BETA_TWO), names(importer.getNew())), //
        () -> assertFalse(importer.haveEObjectDescriptionsChanged()), //
        () -> assertEquals(Set.of(a, b, c, d, e), state.getAllURIs()), //
        () -> assertSame(before.get(a), state.getResourceDescription(a)), //
        () -> assertSame(before.get(c), state.getResourceDescription(c)), //
        () -> assertSame(before.get(d), state.getResourceDescription(d)), //
        () -> assertEquals(Map.of(object(b, 1), object(e, 0)), references(b), "the open reference resolves to the new source"), //
        () -> assertEquals(Set.of(b), referencingResources(e)), //
        () -> assertEquals(List.of(returned), eventDeltas()), //
        () -> assertEquals(List.of(added, importer), markerUpdater.getDeltas()), //
        () -> assertEquals(Map.of(e, 0, b, 0), markerUpdater.getErrorCounts()), //
        () -> assertEquals(BUILD_TRANSACTION, targetPlatform.getTransactions()), //
        () -> assertTrue(fixture.isQueueEmpty()));
  }

  @Test
  public void unchangedSourceQueuedAgainIsRebuiltAlone() {
    buildCorpus();
    Map<URI, IResourceDescription> before = descriptions();

    List<Delta> returned = fixture.build(Set.of(a), Set.of());

    assertEquals(Set.of(a), byUri(returned).keySet(), "the referrer of an unchanged source is not rebuilt");
    Delta delta = returned.get(0);
    assertAll(() -> assertEquals(Set.of(ALPHA_ONE), names(delta.getOld())), //
        () -> assertEquals(Set.of(ALPHA_ONE), names(delta.getNew())), //
        () -> assertFalse(delta.haveEObjectDescriptionsChanged()), //
        () -> assertNotSame(before.get(a), state.getResourceDescription(a), "the index entry is replaced although nothing changed"), //
        () -> assertSame(delta.getNew(), state.getResourceDescription(a)), //
        () -> assertSame(before.get(b), state.getResourceDescription(b)), //
        () -> assertSame(before.get(c), state.getResourceDescription(c)), //
        () -> assertSame(before.get(d), state.getResourceDescription(d)), //
        () -> assertEquals(Map.of(object(b, 1), object(a, 0)), references(b)), //
        () -> assertEquals(List.of(returned), eventDeltas(), "an event is sent although no exported object changed"), //
        () -> assertEquals(returned, markerUpdater.getDeltas()), //
        () -> assertEquals(BUILD_TRANSACTION, targetPlatform.getTransactions()));

    fixture.getSources().write(A_FILE, A_RENAMED);
    assertEquals(Set.of(a, b), byUri(fixture.build(Set.of(a), Set.of())).keySet(), "the same state does rebuild the referrer once the source changes");
  }

  @Test
  public void deletedSourceLeavesTheIndexAndRebuildsItsReferrers() {
    Delta deleted = assertDeletionRebuildsTheReferrer();

    assertEquals(Set.of(BETA_TWO), names(deleted.getOld()));
  }

  @Test
  @Tag(DDK_MANAGER)
  public void deletedSourceRebuildsItsReferrersThroughTheBulkQueryOfDdk() {
    // the builder state looks up the manager of an old description in the global registry, not in the injected one
    Map<String, Object> globalProviders = IResourceServiceProvider.Registry.INSTANCE.getExtensionToFactoryMap();
    Object languageProvider = fixture.getLanguage().getRegistry().getExtensionToFactoryMap().get(HeadlessBuilderFixture.FILE_EXTENSION);
    Object globalProvider = globalProviders.put(HeadlessBuilderFixture.FILE_EXTENSION, languageProvider);
    try {
      Delta deleted = assertDeletionRebuildsTheReferrer();

      IResourceDescription old = assertInstanceOf(FingerprintResourceDescription.class, deleted.getOld(), "the old side has only what the invalidation needs");
      assertEquals(Set.of(object(b, 0)), objectUris(old));
    } finally {
      if (globalProvider == null) {
        globalProviders.remove(HeadlessBuilderFixture.FILE_EXTENSION);
      } else {
        globalProviders.put(HeadlessBuilderFixture.FILE_EXTENSION, globalProvider);
      }
    }

    RecordingCachingManager manager = (RecordingCachingManager) fixture.getLanguage().getInjector().getInstance(IResourceDescription.Manager.class);
    assertAll(() -> assertEquals(List.of(Set.of(a, c, d), Set.of(a, d)), manager.getBulkCandidates(), "the referrer is found by the bulk query of the manager"), //
        () -> assertEquals(List.of(), manager.getSingleCandidates(), "and not by asking it about each candidate"));
  }

  @Test
  public void sourceToBeUpdatedAndDeletedIsUpdated() {
    buildCorpus();
    fixture.getSources().write(A_FILE, A_RENAMED);

    List<Delta> returned = fixture.build(Set.of(a), Set.of(a));

    Map<URI, Delta> deltas = byUri(returned);
    assertEquals(Set.of(a, b), deltas.keySet(), "the update wins: the source is rebuilt with its referrer, like one that is only to be updated");
    Delta updated = deltas.get(a);
    Delta referrer = deltas.get(b);
    assertAll(() -> assertEquals(Set.of(ALPHA_ONE), names(updated.getOld())), //
        () -> assertEquals(Set.of(ALPHA_UNO), names(updated.getNew())), //
        () -> assertSame(updated.getNew(), state.getResourceDescription(a)), //
        () -> assertEquals(corpus, state.getAllURIs()), //
        () -> assertEquals(Map.of(ALPHA_UNO, object(a, 0), BETA_TWO, object(b, 0), GAMMA_THREE, object(c, 0), DELTA_FOUR, object(d, 0)), exportedObjects()), //
        () -> assertEquals(List.of(returned), eventDeltas()), //
        () -> assertEquals(List.of(updated, referrer), markerUpdater.getDeltas()), //
        () -> assertEquals(List.of(), markerUpdater.getDeltasWithoutResourceSet()), //
        () -> assertEquals(Map.of(a, 0, b, 1), markerUpdater.getErrorCounts()), //
        () -> assertEquals(BUILD_TRANSACTION, targetPlatform.getTransactions()), //
        () -> assertTrue(fixture.isQueueEmpty()));
  }

  @Test
  public void cleanRemovesTheGivenSourcesWithoutRebuildingReferrers() {
    buildCorpus();
    Map<URI, IResourceDescription> before = descriptions();
    URI unknown = fixture.getSources().uri("unknown." + HeadlessBuilderFixture.FILE_EXTENSION);

    List<Delta> returned = state.clean(Set.of(a, unknown), new NullProgressMonitor());

    assertEquals(Set.of(a), byUri(returned).keySet(), "a URI that is not in the index yields no delta");
    Delta delta = returned.get(0);
    assertAll(() -> assertSame(before.get(a), delta.getOld(), "the old side is the index entry itself"), //
        () -> assertNull(delta.getNew()), //
        () -> assertNull(state.getResourceDescription(a)), //
        () -> assertEquals(Set.of(b, c, d), state.getAllURIs()), //
        () -> assertSame(before.get(b), state.getResourceDescription(b), "the referrer is not rebuilt"), //
        () -> assertEquals(Map.of(object(b, 1), object(a, 0)), references(b), "and keeps its reference to the removed source"), //
        () -> assertEquals(Map.of(BETA_TWO, object(b, 0), GAMMA_THREE, object(c, 0), DELTA_FOUR, object(d, 0)), exportedObjects()), //
        () -> assertEquals(List.of(returned), eventDeltas()), //
        () -> assertEquals(returned, markerUpdater.getDeltas()), //
        () -> assertEquals(returned, markerUpdater.getDeltasWithoutResourceSet(), "markers of cleaned sources are updated without a resource set"), //
        () -> assertEquals(CLEAN_TRANSACTION, targetPlatform.getTransactions()));
  }

  @Test
  public void cleanOfNothingSendsNoEvent() {
    buildCorpus();

    assertAll(() -> assertEquals(List.of(), state.clean(Set.of(), new NullProgressMonitor())), //
        () -> assertEquals(List.of(), state.clean(null, new NullProgressMonitor())), //
        () -> assertEquals(corpus, state.getAllURIs()), //
        () -> assertEquals(List.of(), events), //
        () -> assertEquals(List.of(), markerUpdater.getDeltas()), //
        () -> assertEquals(List.of(), targetPlatform.getTransactions(), "the index is not even copied"));
  }

  @Test
  public void emptyBuildStillSendsAnEvent() {
    buildCorpus();
    Map<URI, IResourceDescription> before = descriptions();

    List<Delta> returned = fixture.build(Set.of(), Set.of());

    assertAll(() -> assertEquals(List.of(), returned), //
        () -> assertEquals(List.of(List.of()), eventDeltas(), "listeners are notified of a build without deltas"), //
        () -> assertEquals(before, descriptions()), //
        () -> assertEquals(List.of(), markerUpdater.getDeltas()), //
        () -> assertEquals(BUILD_TRANSACTION, targetPlatform.getTransactions(), "the index is copied and committed all the same"));
  }

  @Test
  public void cancelledBuildRollsBackAndSendsNoEvent() {
    buildCorpus();
    fixture.getSources().write(A_FILE, A_RENAMED);
    markerUpdater.cancelOnNextUpdate();
    Map<URI, IResourceDescription> before = descriptions();

    assertThrows(OperationCanceledException.class, () -> fixture.build(Set.of(a), Set.of()));

    assertAll(() -> assertEquals(before, descriptions(), INDEX_KEPT), //
        () -> assertEquals(List.of(), events), //
        () -> assertEquals(List.of(BEGIN, FLUSH, FLUSH, ROLLBACK), targetPlatform.getTransactions()), //
        () -> assertEquals(Set.of(a), byUri(markerUpdater.getDeltas()).keySet(), "the markers updated before the cancellation are not taken back"), //
        () -> assertTrue(fixture.isQueueEmpty(), "the only source queued was taken from the queue before the cancellation"));
    assertEquals(Set.of(a, b), byUri(fixture.build(Set.of(a), Set.of())).keySet(), "the next build starts from the index before the cancelled one");
  }

  /**
   * The builder state leaves the rest of the queue as it is: restoring the whole queue, as the Xtext builder does with a checkpoint, is up to the caller.
   */
  @Test
  public void cancelledBuildLeavesTheRemainingSourcesInTheQueue() {
    buildCorpus();
    fixture.getSources().write(C_FILE, "test linewrap fqn gamma.Drei; fqnref beta.Two;");
    fixture.getSources().write(D_FILE, "test linewrap fqn delta.Vier;");
    markerUpdater.cancelOnNextUpdate();
    Map<URI, IResourceDescription> before = descriptions();

    assertThrows(OperationCanceledException.class, () -> fixture.build(Set.of(c, d), Set.of()));

    Set<URI> processed = byUri(markerUpdater.getDeltas()).keySet();
    assertAll(() -> assertEquals(1, processed.size(), "the build stops before the second source"), //
        () -> assertEquals(before, descriptions(), INDEX_KEPT), //
        () -> assertEquals(List.of(), events), //
        () -> assertEquals(List.of(BEGIN, FLUSH, FLUSH, ROLLBACK), targetPlatform.getTransactions()), //
        () -> assertFalse(fixture.isQueueEmpty(), "the second source stays in the queue"));

    Set<URI> remaining = new HashSet<>(Set.of(c, d));
    remaining.removeAll(processed);
    assertEquals(remaining, byUri(fixture.build(Set.of(), Set.of())).keySet(), "the next build takes only what is left in the queue");
    assertTrue(fixture.isQueueEmpty());
  }

  @Test
  public void listenersReceiveTheReturnedDeltas() {
    List<Event> removedListenerEvents = new ArrayList<>();
    Event.Listener removedListener = removedListenerEvents::add;
    state.addListener(removedListener);
    state.removeListener(removedListener);
    List<Set<URI>> indexWhenNotified = new ArrayList<>();
    state.addListener(event -> indexWhenNotified.add(Set.copyOf(state.getAllURIs())));

    List<Delta> built = fixture.build(corpus, Set.of());
    List<Delta> cleaned = state.clean(Set.of(d), new NullProgressMonitor());

    assertAll(() -> assertEquals(List.of(built, cleaned), eventDeltas(), "one event per build and per clean, with the deltas returned"), //
        () -> assertEquals(corpus.size(), built.size()), //
        () -> assertEquals(Set.of(d), byUri(cleaned).keySet()), //
        () -> assertEquals(List.of(corpus, Set.of(a, b, c)), indexWhenNotified, "listeners are notified after the index is replaced"), //
        () -> assertEquals(List.of(), removedListenerEvents));
  }

  @Test
  public void containersOfTheIndexAreCachedUntilAnEventChangesThem() {
    buildCorpus();
    IContainer.Manager containerManager = fixture.getLanguage().getInjector().getInstance(IContainer.Manager.class);
    IContainer cached = containerManager.getContainer(state.getResourceDescription(d), state);
    Set<IResourceDescription> contentBefore = Set.copyOf(list(cached.getResourceDescriptions()));
    assertAll(() -> assertEquals(Set.copyOf(descriptions().values()), contentBefore), //
        () -> assertSame(cached, containerManager.getContainer(state.getResourceDescription(d), state), "containers are cached per index"));
    fixture.getSources().write(A_FILE, A_RENAMED);

    fixture.build(Set.of(a), Set.of());

    IContainer current = containerManager.getContainer(state.getResourceDescription(d), state);
    assertAll(() -> assertNotSame(cached, current, "the event of the build discards the cached container"), //
        () -> assertEquals(Set.copyOf(descriptions().values()), Set.copyOf(list(current.getResourceDescriptions())), "the new container has the new index entries"));
  }

  @Test
  public void cleanDiscardsTheCachedContainerOfTheCleanedSource() {
    buildCorpus();
    IContainer.Manager containerManager = fixture.getLanguage().getInjector().getInstance(IContainer.Manager.class);
    IContainer cached = containerManager.getContainer(state.getResourceDescription(d), state);
    assertEquals(Set.copyOf(descriptions().values()), Set.copyOf(list(cached.getResourceDescriptions())));

    state.clean(Set.of(a), new NullProgressMonitor());

    IContainer current = containerManager.getContainer(state.getResourceDescription(d), state);
    assertAll(() -> assertNotSame(cached, current, "the cleaned source still exists, so the container state contains it and the event discards the cached container"), //
        () -> assertEquals(Set.copyOf(descriptions().values()), Set.copyOf(list(current.getResourceDescriptions())), "the new container does not list the cleaned source"));
  }

  @Test
  public void cachedContainerKeepsListingADeletedSourceWithoutReferrers() {
    buildCorpus();
    IContainer.Manager containerManager = fixture.getLanguage().getInjector().getInstance(IContainer.Manager.class);
    IContainer cached = containerManager.getContainer(state.getResourceDescription(a), state);
    Set<IResourceDescription> contentBefore = Set.copyOf(list(cached.getResourceDescriptions()));
    assertEquals(Set.copyOf(descriptions().values()), contentBefore);
    fixture.getSources().delete(d);

    List<Delta> returned = fixture.build(Set.of(), Set.of(d));

    assertEquals(Set.of(d), byUri(returned).keySet(), "the event of the build has the delta of the deleted source only");
    IContainer current = containerManager.getContainer(state.getResourceDescription(a), state);
    assertAll(() -> assertEquals(Set.of(a, b, c), state.getAllURIs()), //
        () -> assertSame(cached, current, "pins a stale cache: the container state no longer contains the deleted source, so its delta discards no cached container"), //
        () -> assertEquals(contentBefore, Set.copyOf(list(current.getResourceDescriptions())), "pins a stale cache: the cached container still lists the description of the deleted source"), //
        () -> assertFalse(current.hasResourceDescription(d), "by URI the cached container does not find the deleted source"), //
        () -> assertNull(current.getResourceDescription(d)));
  }

  @Test
  public void queueAsksItsStorageMapperOncePerSource() {
    IStorage2UriMapper queueStorage2UriMapper = fixture.getQueueStorage2UriMapper();

    buildCorpus();

    for (URI uri : corpus) {
      verify(queueStorage2UriMapper).getStorages(uri);
    }
    verifyNoMoreInteractions(queueStorage2UriMapper);
  }

  @Test
  public void mockedWorkspacePlaceholdersAreNeverAsked() {
    buildCorpus();
    fixture.getSources().delete(d);
    List<Delta> built = fixture.build(Set.of(a), Set.of(d));
    assertAll("the update and the deletion are built", //
        () -> assertEquals(Set.of(a, d), byUri(built).keySet()), //
        () -> assertEquals(Set.of(a, b, c), state.getAllURIs()), //
        () -> assertEquals(Map.of(ALPHA_ONE, object(a, 0), BETA_TWO, object(b, 0), GAMMA_THREE, object(c, 0)), exportedObjects()), //
        () -> assertEquals(Map.of(a, 0), markerUpdater.getErrorCounts()));
    List<Delta> cleaned = state.clean(Set.of(c), new NullProgressMonitor());
    assertAll("the source is cleaned", //
        () -> assertEquals(Set.of(c), byUri(cleaned).keySet()), //
        () -> assertEquals(Set.of(a, b), state.getAllURIs()));

    WorkspacePlaceholdersModule placeholders = fixture.getPlaceholders();
    verifyNoInteractions(placeholders.getWorkspace(), placeholders.getStorage2UriMapper(), placeholders.getPersister(), placeholders.getBuildLogger());
  }

  @Test
  public void builderStateIsOneInstancePerInjector() {
    assertAll(() -> assertSame(state, fixture.getInjector().getInstance(IBuilderState.class)), //
        () -> assertSame(state, fixture.getInjector().getInstance(MonitoredClusteringBuilderState.class)));
  }

  /**
   * Builds the whole corpus, checks that the index has all of it and forgets what the listener, the marker updater and the target platform recorded.
   */
  private void buildCorpus() {
    List<Delta> built = fixture.build(corpus, Set.of());
    assertAll("the corpus is built", //
        () -> assertEquals(corpus, byUri(built).keySet()), //
        () -> assertEquals(corpus, state.getAllURIs()), //
        () -> assertEquals(corpusExports(), exportedObjects()), //
        () -> assertEquals(Map.of(a, 0, b, 0, c, 0, d, 0), markerUpdater.getErrorCounts()));
    clearRecordings();
  }

  /**
   * Builds the corpus, deletes {@code b} and asserts what that build does, as far as it does not depend on the resource description manager of the language.
   *
   * @return the delta of {@code b}, whose old side depends on that manager, never {@code null}
   */
  private Delta assertDeletionRebuildsTheReferrer() {
    buildCorpus();
    Map<URI, IResourceDescription> before = descriptions();
    fixture.getSources().delete(b);

    List<Delta> returned = fixture.build(Set.of(), Set.of(b));

    Map<URI, Delta> deltas = byUri(returned);
    assertEquals(Set.of(b, c), deltas.keySet());
    Delta deleted = deltas.get(b);
    Delta referrer = deltas.get(c);
    assertAll(() -> assertNull(deleted.getNew()), //
        () -> assertTrue(deleted.haveEObjectDescriptionsChanged()), //
        () -> assertEquals(Set.of(GAMMA_THREE), names(referrer.getOld())), //
        () -> assertEquals(Set.of(GAMMA_THREE), names(referrer.getNew())), //
        () -> assertFalse(referrer.haveEObjectDescriptionsChanged()), //
        () -> assertNull(state.getResourceDescription(b)), //
        () -> assertEquals(Set.of(a, c, d), state.getAllURIs()), //
        () -> assertSame(before.get(a), state.getResourceDescription(a)), //
        () -> assertSame(referrer.getNew(), state.getResourceDescription(c)), //
        () -> assertSame(before.get(d), state.getResourceDescription(d)), //
        () -> assertEquals(Map.of(ALPHA_ONE, object(a, 0), GAMMA_THREE, object(c, 0), DELTA_FOUR, object(d, 0)), exportedObjects()), //
        () -> assertEquals(Map.of(), references(c), "the reference to the deleted source no longer resolves"), //
        () -> assertEquals(Set.of(BETA_TWO.toLowerCase()), importedNames(c)), //
        () -> assertEquals(List.of(returned), eventDeltas()), //
        () -> assertEquals(List.of(deleted, referrer), markerUpdater.getDeltas()), //
        () -> assertEquals(List.of(), markerUpdater.getDeltasWithoutResourceSet()), //
        () -> assertEquals(Map.of(c, 1), markerUpdater.getErrorCounts(), "the deleted source is not in the resource set"), //
        () -> assertEquals(BUILD_TRANSACTION, targetPlatform.getTransactions()), //
        () -> assertTrue(fixture.isQueueEmpty()));
    return deleted;
  }

  private void clearRecordings() {
    events.clear();
    markerUpdater.clear();
    targetPlatform.clear();
  }

  private Map<QualifiedName, URI> corpusExports() {
    return Map.of(ALPHA_ONE, object(a, 0), BETA_TWO, object(b, 0), GAMMA_THREE, object(c, 0), DELTA_FOUR, object(d, 0));
  }

  private static URI object(final URI resource, final int index) {
    return resource.appendFragment("//@items." + index);
  }

  private static Map<URI, Delta> byUri(final List<Delta> deltas) {
    Map<URI, Delta> result = new HashMap<>();
    for (Delta delta : deltas) {
      assertNull(result.put(delta.getUri(), delta), "one delta per resource");
    }
    return result;
  }

  private static <T> List<T> list(final Iterable<T> elements) {
    List<T> result = new ArrayList<>();
    Iterables.addAll(result, elements);
    return result;
  }

  private static Set<QualifiedName> names(final IResourceDescription description) {
    Set<QualifiedName> result = new HashSet<>();
    for (IEObjectDescription object : description.getExportedObjects()) {
      result.add(object.getName());
    }
    return result;
  }

  private static Set<URI> objectUris(final IResourceDescription description) {
    Set<URI> result = new HashSet<>();
    for (IEObjectDescription object : description.getExportedObjects()) {
      result.add(object.getEObjectURI());
    }
    return result;
  }

  private List<List<Delta>> eventDeltas() {
    List<List<Delta>> result = new ArrayList<>();
    for (Event event : events) {
      result.add(event.getDeltas());
    }
    return result;
  }

  private Map<URI, IResourceDescription> descriptions() {
    Map<URI, IResourceDescription> result = new HashMap<>();
    for (IResourceDescription description : state.getAllResourceDescriptions()) {
      assertNull(result.put(description.getURI(), description), "one description per resource");
    }
    return result;
  }

  private Map<QualifiedName, URI> exportedObjects() {
    Map<QualifiedName, URI> result = new HashMap<>();
    for (IEObjectDescription object : state.getExportedObjects()) {
      assertSame(FormatterTestLanguagePackage.Literals.FQN_OBJ, object.getEClass());
      assertNull(result.put(object.getName(), object.getEObjectURI()), "one exported object per name");
    }
    return result;
  }

  private List<URI> objectsNamed(final QualifiedName name) {
    List<URI> result = new ArrayList<>();
    for (IEObjectDescription object : state.getExportedObjects(FormatterTestLanguagePackage.Literals.FQN_OBJ, name, false)) {
      result.add(object.getEObjectURI());
    }
    return result;
  }

  private Map<URI, URI> references(final URI resource) {
    Map<URI, URI> result = new HashMap<>();
    for (IReferenceDescription reference : state.getResourceDescription(resource).getReferenceDescriptions()) {
      assertSame(FormatterTestLanguagePackage.Literals.FQN_REF__REF, reference.getEReference());
      assertNull(result.put(reference.getSourceEObjectUri(), reference.getTargetEObjectUri()), "one reference per source object");
    }
    return result;
  }

  private Set<QualifiedName> importedNames(final URI resource) {
    Set<QualifiedName> result = new HashSet<>();
    Iterables.addAll(result, state.getResourceDescription(resource).getImportedNames());
    return result;
  }

  private Set<URI> referencingResources(final URI target) {
    Set<URI> result = new HashSet<>();
    for (IResourceDescription description : state.findAllReferencingResources(Set.of(state.getResourceDescription(target)), ReferenceMatchPolicy.REFERENCES)) {
      result.add(description.getURI());
    }
    return result;
  }

  /**
   * Resource description manager of DDK which records what the builder state asks it about affected resources.
   */
  @Singleton
  static final class RecordingCachingManager extends AbstractCachingResourceDescriptionManager {

    private final List<Set<URI>> bulkCandidates = new CopyOnWriteArrayList<>();
    private final List<URI> singleCandidates = new CopyOnWriteArrayList<>();

    @Override
    public Collection<URI> getAffectedResources(final Collection<Delta> deltas, final Collection<URI> candidates, final IResourceDescriptions context) {
      bulkCandidates.add(Set.copyOf(candidates));
      return super.getAffectedResources(deltas, candidates, context);
    }

    @Override
    public boolean isAffected(final Collection<Delta> deltas, final IResourceDescription candidate, final IResourceDescriptions context) {
      singleCandidates.add(candidate.getURI());
      return super.isAffected(deltas, candidate, context);
    }

    /**
     * Returns the candidates of each bulk query, in the order of the queries.
     *
     * @return a copy of the candidates, never {@code null}
     */
    List<Set<URI>> getBulkCandidates() {
      return new ArrayList<>(bulkCandidates);
    }

    /**
     * Returns the candidate of each query about a single candidate, in the order of the queries.
     *
     * @return a copy of the candidates, never {@code null}
     */
    List<URI> getSingleCandidates() {
      return new ArrayList<>(singleCandidates);
    }
  }

}
