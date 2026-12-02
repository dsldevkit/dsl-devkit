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
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.eclipse.emf.common.util.EList;
import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EcoreFactory;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.ecore.resource.impl.ResourceImpl;
import org.eclipse.emf.ecore.resource.impl.ResourceSetImpl;
import org.eclipse.xtext.resource.DerivedStateAwareResource;
import org.eclipse.xtext.resource.IDerivedStateComputer;
import org.eclipse.xtext.util.OnChangeEvictingCache;
import org.eclipse.xtext.util.OnChangeEvictingCache.CacheAdapter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.avaloq.tools.ddk.xtext.build.BuildPhases;


@SuppressWarnings("nls")
public class ResourceOnlyCacheAdapterTest {

  private static final String KEY = "key";
  private static final String VALUE = "value";
  private static final EcoreFactory FACTORY = EcoreFactory.eINSTANCE;

  private EClass root;
  private EAttribute attribute;
  private CountingResource resource;

  /** Resource counting the calls to {@link #getContents()}. */
  private static class CountingResource extends ResourceImpl {
    private int getContentsCalls;

    CountingResource() {
      super(URI.createURI("test:/r.xmi"));
    }

    @Override
    public EList<EObject> getContents() {
      getContentsCalls++;
      return super.getContents();
    }
  }

  /** Derived state aware resource which is loaded without parsing anything. */
  private static class LoadedDerivedStateResource extends DerivedStateAwareResource {
    LoadedDerivedStateResource() {
      isLoaded = true;
    }
  }

  @BeforeEach
  void setUp() {
    root = FACTORY.createEClass();
    attribute = FACTORY.createEAttribute();
    root.getEStructuralFeatures().add(attribute);
    resource = new CountingResource();
    resource.getContents().add(root);
    resource.getContentsCalls = 0;
  }

  private CacheAdapter installWithValue() {
    CacheAdapter adapter = ResourceOnlyCacheAdapter.install(resource);
    adapter.set(KEY, VALUE);
    return adapter;
  }

  @Test
  void adaptsOnlyTheResource() {
    CacheAdapter adapter = ResourceOnlyCacheAdapter.install(resource);
    assertInstanceOf(ResourceOnlyCacheAdapter.class, adapter);
    assertSame(adapter, new OnChangeEvictingCache().getOrCreate(resource));
    assertFalse(root.eAdapters().contains(adapter));
    assertFalse(attribute.eAdapters().contains(adapter));
    assertEquals(0, resource.getContentsCalls, "installing must not access the contents");

    EClass newRoot = FACTORY.createEClass();
    resource.getContents().add(newRoot);
    assertFalse(newRoot.eAdapters().contains(adapter));
  }

  @Test
  void keepsExistingCacheAdapter() {
    CacheAdapter existing = new OnChangeEvictingCache().getOrCreate(resource);
    assertSame(existing, ResourceOnlyCacheAdapter.install(resource));
    assertEquals(1, resource.eAdapters().size());
  }

  @Test
  void deepChangeKeepsValues() {
    CacheAdapter adapter = installWithValue();
    attribute.setName("changedAttribute");
    root.setName("changedClass");
    assertEquals(VALUE, adapter.get(KEY));
  }

  @Test
  void addingRootClearsValues() {
    CacheAdapter adapter = installWithValue();
    resource.getContents().add(FACTORY.createEClass());
    assertNull(adapter.get(KEY));
  }

  @Test
  void removingRootClearsValues() {
    CacheAdapter adapter = installWithValue();
    resource.getContents().remove(root);
    assertNull(adapter.get(KEY));
  }

  @Test
  void unloadClearsValues() {
    CacheAdapter adapter = installWithValue();
    resource.unload();
    assertNull(adapter.get(KEY));
  }

  @Test
  void explicitClearClearsValues() {
    CacheAdapter adapter = installWithValue();
    new OnChangeEvictingCache().clear(resource);
    assertNull(adapter.get(KEY));
  }

  @Test
  void removingAdapterDoesNotAccessContents() {
    CacheAdapter adapter = ResourceOnlyCacheAdapter.install(resource);
    resource.eAdapters().remove(adapter);
    assertEquals(0, resource.getContentsCalls);
  }

  @Test
  void derivedStateInstallAndDiscardClearValues() {
    int[] installs = new int[1];
    DerivedStateAwareResource derivedResource = new LoadedDerivedStateResource();
    derivedResource.setCache(new OnChangeEvictingCache());
    derivedResource.setDerivedStateComputer(new IDerivedStateComputer() {
      @Override
      public void installDerivedState(final DerivedStateAwareResource res, final boolean preIndexingPhase) {
        installs[0]++;
      }

      @Override
      public void discardDerivedState(final DerivedStateAwareResource res) {
        // nothing to discard
      }
    });

    CacheAdapter adapter = ResourceOnlyCacheAdapter.install(derivedResource);
    assertEquals(0, installs[0], "installing must not install the derived state");

    adapter.set(KEY, VALUE);
    derivedResource.installDerivedState(false);
    assertEquals(1, installs[0]);
    assertNull(adapter.get(KEY));

    adapter.set(KEY, VALUE);
    derivedResource.discardDerivedState();
    assertNull(adapter.get(KEY));
  }

  @Test
  void installerOnlyInstallsWhileIndexing() {
    ResourceSet resourceSet = new ResourceSetImpl();
    ResourceOnlyCacheAdapter.IndexingInstaller.addTo(resourceSet);
    ResourceOnlyCacheAdapter.IndexingInstaller.addTo(resourceSet);
    assertEquals(1, resourceSet.eAdapters().size());

    Resource notIndexed = resourceSet.createResource(URI.createURI("test:/a.xmi"));
    assertFalse(new OnChangeEvictingCache().getOrCreate(notIndexed) instanceof ResourceOnlyCacheAdapter);

    BuildPhases.setIndexing(resourceSet, true);
    Resource indexed = resourceSet.createResource(URI.createURI("test:/b.xmi"));
    assertInstanceOf(ResourceOnlyCacheAdapter.class, new OnChangeEvictingCache().getOrCreate(indexed));
  }

  @AfterEach
  void clearPhaseTwoProperty() {
    System.clearProperty(ResourceOnlyCacheAdapter.PHASE_TWO_PROPERTY);
  }

  @Test
  void phaseTwoIsEnabledByDefault() {
    System.clearProperty(ResourceOnlyCacheAdapter.PHASE_TWO_PROPERTY);
    assertTrue(ResourceOnlyCacheAdapter.isPhaseTwoEnabled());
    System.setProperty(ResourceOnlyCacheAdapter.PHASE_TWO_PROPERTY, Boolean.TRUE.toString());
    assertTrue(ResourceOnlyCacheAdapter.isPhaseTwoEnabled());
    System.setProperty(ResourceOnlyCacheAdapter.PHASE_TWO_PROPERTY, Boolean.FALSE.toString());
    assertFalse(ResourceOnlyCacheAdapter.isPhaseTwoEnabled(), "the property is read whenever it is used");
  }

  @Test
  void phaseTwoIsDisabledOnlyByFalse() {
    System.setProperty(ResourceOnlyCacheAdapter.PHASE_TWO_PROPERTY, "");
    assertTrue(ResourceOnlyCacheAdapter.isPhaseTwoEnabled(), "an empty value");
    System.setProperty(ResourceOnlyCacheAdapter.PHASE_TWO_PROPERTY, "1");
    assertTrue(ResourceOnlyCacheAdapter.isPhaseTwoEnabled(), "a value other than false");
    System.setProperty(ResourceOnlyCacheAdapter.PHASE_TWO_PROPERTY, "FALSE");
    assertFalse(ResourceOnlyCacheAdapter.isPhaseTwoEnabled(), "false in upper case");
  }

  @Test
  void phaseTwoInstallerOnlyInstallsWhileNotIndexing() {
    ResourceSet resourceSet = new ResourceSetImpl();
    ResourceOnlyCacheAdapter.PhaseTwoInstaller.addTo(resourceSet);
    ResourceOnlyCacheAdapter.PhaseTwoInstaller.addTo(resourceSet);
    assertEquals(1, resourceSet.eAdapters().size());
    assertTrue(ResourceOnlyCacheAdapter.PhaseTwoInstaller.isInstalled(resourceSet));

    Resource linked = addResource(resourceSet, "test:/a.xmi");
    assertInstanceOf(ResourceOnlyCacheAdapter.class, new OnChangeEvictingCache().getOrCreate(linked));

    BuildPhases.setIndexing(resourceSet, true);
    Resource indexed = addResource(resourceSet, "test:/b.xmi");
    assertFalse(new OnChangeEvictingCache().getOrCreate(indexed) instanceof ResourceOnlyCacheAdapter, "the first build phase is left to the IndexingInstaller");
  }

  @Test
  void phaseTwoInstallerInstallsOnResourcesAddedTogether() {
    ResourceSet resourceSet = new ResourceSetImpl();
    ResourceOnlyCacheAdapter.PhaseTwoInstaller.addTo(resourceSet);
    Resource first = new ResourceImpl(URI.createURI("test:/a.xmi"));
    Resource second = new ResourceImpl(URI.createURI("test:/b.xmi"));
    resourceSet.getResources().addAll(List.of(first, second));
    assertInstanceOf(ResourceOnlyCacheAdapter.class, new OnChangeEvictingCache().getOrCreate(first));
    assertInstanceOf(ResourceOnlyCacheAdapter.class, new OnChangeEvictingCache().getOrCreate(second));
  }

  @Test
  void phaseTwoInstallerKeepsExistingCacheAdapter() {
    CacheAdapter existing = new OnChangeEvictingCache().getOrCreate(resource);
    ResourceSet resourceSet = new ResourceSetImpl();
    ResourceOnlyCacheAdapter.PhaseTwoInstaller.addTo(resourceSet);
    resourceSet.getResources().add(resource);
    assertSame(existing, new OnChangeEvictingCache().getOrCreate(resource));
  }

  @Test
  void removedPhaseTwoInstallerNoLongerInstalls() {
    ResourceSet resourceSet = new ResourceSetImpl();
    ResourceOnlyCacheAdapter.PhaseTwoInstaller.addTo(resourceSet);
    final Resource linked = addResource(resourceSet, "test:/a.xmi");
    ResourceOnlyCacheAdapter.PhaseTwoInstaller.removeFrom(resourceSet);
    assertFalse(ResourceOnlyCacheAdapter.PhaseTwoInstaller.isInstalled(resourceSet));
    assertTrue(resourceSet.eAdapters().isEmpty());

    Resource later = addResource(resourceSet, "test:/b.xmi");
    assertFalse(new OnChangeEvictingCache().getOrCreate(later) instanceof ResourceOnlyCacheAdapter);
    assertInstanceOf(ResourceOnlyCacheAdapter.class, new OnChangeEvictingCache().getOrCreate(linked), "resources keep their cache adapter");
  }

  @Test
  void phaseTwoInstallerIsNotAddedIfDisabled() {
    System.setProperty(ResourceOnlyCacheAdapter.PHASE_TWO_PROPERTY, Boolean.FALSE.toString());
    ResourceSet resourceSet = new ResourceSetImpl();
    ResourceOnlyCacheAdapter.PhaseTwoInstaller.addTo(resourceSet);
    assertFalse(ResourceOnlyCacheAdapter.PhaseTwoInstaller.isInstalled(resourceSet));
    assertTrue(resourceSet.eAdapters().isEmpty());

    Resource linked = addResource(resourceSet, "test:/a.xmi");
    assertFalse(new OnChangeEvictingCache().getOrCreate(linked) instanceof ResourceOnlyCacheAdapter);
  }

  @Test
  void phaseTwoInstallerDoesNotInstallOnceDisabled() {
    ResourceSet resourceSet = new ResourceSetImpl();
    ResourceOnlyCacheAdapter.PhaseTwoInstaller.addTo(resourceSet);
    System.setProperty(ResourceOnlyCacheAdapter.PHASE_TWO_PROPERTY, Boolean.FALSE.toString());
    Resource linked = addResource(resourceSet, "test:/a.xmi");
    assertFalse(new OnChangeEvictingCache().getOrCreate(linked) instanceof ResourceOnlyCacheAdapter);
  }

  @Test
  void indexingInstallerIsNotAffectedByThePhaseTwoProperty() {
    System.setProperty(ResourceOnlyCacheAdapter.PHASE_TWO_PROPERTY, Boolean.FALSE.toString());
    ResourceSet resourceSet = new ResourceSetImpl();
    ResourceOnlyCacheAdapter.IndexingInstaller.addTo(resourceSet);
    BuildPhases.setIndexing(resourceSet, true);
    Resource indexed = addResource(resourceSet, "test:/a.xmi");
    assertInstanceOf(ResourceOnlyCacheAdapter.class, new OnChangeEvictingCache().getOrCreate(indexed));

    BuildPhases.setIndexing(resourceSet, false);
    Resource linked = addResource(resourceSet, "test:/b.xmi");
    assertFalse(new OnChangeEvictingCache().getOrCreate(linked) instanceof ResourceOnlyCacheAdapter);
  }

  @Test
  void resourceSetWithoutInstallerKeepsTheXtextCacheAdapter() {
    // e.g. the resource sets of the language server and of editors
    ResourceSet resourceSet = new ResourceSetImpl();
    Resource other = addResource(resourceSet, "test:/a.xmi");
    CacheAdapter adapter = new OnChangeEvictingCache().getOrCreate(other);
    assertFalse(adapter instanceof ResourceOnlyCacheAdapter);
  }

  /**
   * Adds a new resource to the given resource set, independent of the registered resource factories.
   *
   * @param resourceSet
   *          the resource set, must not be {@code null}
   * @param uri
   *          the URI of the resource, must not be {@code null}
   * @return the added resource, never {@code null}
   */
  private static Resource addResource(final ResourceSet resourceSet, final String uri) {
    Resource added = new ResourceImpl(URI.createURI(uri));
    resourceSet.getResources().add(added);
    return added;
  }

  @Test
  void resourceCacheStatisticsReadAdapterFields() {
    ResourceOnlyCacheAdapter.install(resource);
    ResourceCache<String, String> cache = new ResourceCache<>(resource, false);
    cache.set(KEY, VALUE);
    assertEquals(1, cache.getStatistics().getEntries());
  }
}
